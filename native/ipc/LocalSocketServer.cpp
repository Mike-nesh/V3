#include "ipc/LocalSocketServer.hpp"
#include "core/NativeLogger.hpp"
#include "vpn_core/src/ipc/cxx_bridge.rs.h"

#include <arpa/inet.h>
#include <cerrno>
#include <chrono>
#include <cstddef>
#include <cstdint>
#include <cstring>
#include <netinet/in.h>
#include <netinet/tcp.h>
#include <sys/epoll.h>
#include <sys/socket.h>
#include <sys/time.h>
#include <sys/types.h>
#include <sys/un.h>
#include <unistd.h>
#include <utility>

namespace gb::ipc {
namespace {

std::uint64_t monotonicSeconds() {
    return static_cast<std::uint64_t>(
        std::chrono::duration_cast<std::chrono::seconds>(
            std::chrono::steady_clock::now().time_since_epoch())
            .count());
}

timeval timeoutFromMillis(std::uint64_t millis) noexcept {
    timeval tv{};
    tv.tv_sec = static_cast<time_t>(millis / 1000ULL);
    tv.tv_usec = static_cast<suseconds_t>((millis % 1000ULL) * 1000ULL);
    return tv;
}

}  // namespace

LocalSocketServer::LocalSocketServer(
    std::uint32_t expectedClientUid,
    core::ThreadPoolManager& workers,
    CommandDispatcher& dispatcher,
    std::uint16_t loopbackPort,
    std::vector<std::uint8_t> loopbackToken)
    : expectedClientUid_(expectedClientUid),
      workers_(workers),
      dispatcher_(dispatcher),
      loopbackPort_(loopbackPort),
      loopbackToken_(std::move(loopbackToken)) {}

LocalSocketServer::~LocalSocketServer() {
    if (listeningSocket_ >= 0) {
        reactor_.unwatch(listeningSocket_);
        ::close(listeningSocket_);
    }
    if (loopbackSocket_ >= 0) {
        reactor_.unwatch(loopbackSocket_);
        ::close(loopbackSocket_);
    }
    if (!loopbackToken_.empty()) {
        std::memset(loopbackToken_.data(), 0, loopbackToken_.size());
    }
}

std::string LocalSocketServer::socketName(std::uint32_t uid) {
    const auto raw = rs::socket_abstract_name(uid);
    return std::string(raw.data(), raw.size());
}

bool LocalSocketServer::run(const std::atomic<bool>& externalStop) {
    if (!reactor_.valid() || (::geteuid() != 0 && ::geteuid() != 2000) ||
        expectedClientUid_ < 10000) {
        return false;
    }
    const std::string name = socketName(expectedClientUid_);
    sockaddr_un address{};
    if (name.empty() || name.size() + 1 > sizeof(address.sun_path)) {
        return false;
    }
    listeningSocket_ = ::socket(
        AF_UNIX, SOCK_STREAM | SOCK_CLOEXEC | SOCK_NONBLOCK, 0);
    if (listeningSocket_ < 0) return false;

    address.sun_family = AF_UNIX;
    address.sun_path[0] = '\0';
    std::memcpy(address.sun_path + 1, name.data(), name.size());
    const auto addressLength = static_cast<socklen_t>(
        offsetof(sockaddr_un, sun_path) + 1 + name.size());
    if (::bind(listeningSocket_, reinterpret_cast<sockaddr*>(&address),
               addressLength) != 0 ||
        ::listen(listeningSocket_, 16) != 0) {
        ::close(listeningSocket_);
        listeningSocket_ = -1;
        return false;
    }

    if (!reactor_.watch(
            listeningSocket_, EPOLLIN | EPOLLET | EPOLLERR | EPOLLHUP,
            [this](int fd, std::uint32_t events) {
                acceptReady(fd, events);
            })) {
        ::close(listeningSocket_);
        listeningSocket_ = -1;
        return false;
    }

    // Optional HMAC-authenticated 127.0.0.1 loopback TCP listener for Android SELinux
    // domains (e.g. untrusted_app -> shell UID 2000) where AF_UNIX connectto is denied.
    if (loopbackPort_ >= 1024 && loopbackToken_.size() == 32) {
        loopbackSocket_ = ::socket(
            AF_INET, SOCK_STREAM | SOCK_CLOEXEC | SOCK_NONBLOCK, 0);
        if (loopbackSocket_ >= 0) {
            const int reuse = 1;
            static_cast<void>(::setsockopt(
                loopbackSocket_, SOL_SOCKET, SO_REUSEADDR, &reuse, sizeof(reuse)));
            sockaddr_in loopAddr{};
            loopAddr.sin_family = AF_INET;
            loopAddr.sin_addr.s_addr = htonl(INADDR_LOOPBACK);
            loopAddr.sin_port = htons(loopbackPort_);
            if (::bind(loopbackSocket_,
                       reinterpret_cast<sockaddr*>(&loopAddr),
                       sizeof(loopAddr)) != 0 ||
                ::listen(loopbackSocket_, 16) != 0 ||
                !reactor_.watch(
                    loopbackSocket_, EPOLLIN | EPOLLET | EPOLLERR | EPOLLHUP,
                    [this](int fd, std::uint32_t events) {
                        acceptLoopbackReady(fd, events);
                    })) {
                ::close(loopbackSocket_);
                loopbackSocket_ = -1;
                reactor_.unwatch(listeningSocket_);
                ::close(listeningSocket_);
                listeningSocket_ = -1;
                return false;
            }
        } else {
            reactor_.unwatch(listeningSocket_);
            ::close(listeningSocket_);
            listeningSocket_ = -1;
            return false;
        }
    }

    startTimeSeconds_ = monotonicSeconds();
    const bool result = reactor_.run(externalStop);
    reactor_.unwatch(listeningSocket_);
    ::close(listeningSocket_);
    listeningSocket_ = -1;
    if (loopbackSocket_ >= 0) {
        reactor_.unwatch(loopbackSocket_);
        ::close(loopbackSocket_);
        loopbackSocket_ = -1;
    }

    workers_.stop();
    return result && !listenerFailed_.load(std::memory_order_acquire);
}

void LocalSocketServer::acceptLoopbackReady(int listeningSocket, std::uint32_t events) {
    if ((events & (EPOLLERR | EPOLLHUP)) != 0) {
        listenerFailed_.store(true, std::memory_order_release);
        core::NativeLogger::instance().write(
            core::LogLevel::Error, "gb.socket", "loopback listener reported EPOLLERR/EPOLLHUP");
        reactor_.requestStop();
        return;
    }
    if ((events & EPOLLIN) == 0) return;

    for (;;) {
        sockaddr_in peerAddr{};
        socklen_t peerLen = sizeof(peerAddr);
        const int client = ::accept4(
            listeningSocket,
            reinterpret_cast<sockaddr*>(&peerAddr),
            &peerLen,
            SOCK_CLOEXEC);
        if (client < 0) {
            if (errno == EINTR) continue;
            if (errno == EAGAIN || errno == EWOULDBLOCK) return;
            if (errno == EMFILE || errno == ENFILE ||
                errno == ENOBUFS || errno == ENOMEM) {
                if (!reactor_.modify(
                        listeningSocket, EPOLLIN | EPOLLET | EPOLLERR | EPOLLHUP)) {
                    listenerFailed_.store(true, std::memory_order_release);
                    core::NativeLogger::instance().write(
                        core::LogLevel::Error, "gb.socket", "loopback listener re-arm failed");
                    reactor_.requestStop();
                }
            } else {
                listenerFailed_.store(true, std::memory_order_release);
                core::NativeLogger::instance().write(
                    core::LogLevel::Error, "gb.socket", "loopback accept failed; stopping reactor");
                reactor_.requestStop();
            }
            return;
        }
        if (peerAddr.sin_family != AF_INET ||
            peerAddr.sin_addr.s_addr != htonl(INADDR_LOOPBACK)) {
            ::close(client);
            continue;
        }
        const int nodelay = 1;
        static_cast<void>(::setsockopt(
            client, IPPROTO_TCP, TCP_NODELAY, &nodelay, sizeof(nodelay)));
        if (!workers_.submit([this, client] {
                processLoopbackClient(client);
            })) {
            ::close(client);
        }
    }
}

void LocalSocketServer::processLoopbackClient(int clientSocket) noexcept {
    const timeval timeout = timeoutFromMillis(rs::server_io_timeout_ms());
    if (::setsockopt(clientSocket, SOL_SOCKET, SO_RCVTIMEO,
                     &timeout, sizeof(timeout)) != 0 ||
        ::setsockopt(clientSocket, SOL_SOCKET, SO_SNDTIMEO,
                     &timeout, sizeof(timeout)) != 0) {
        ::close(clientSocket);
        return;
    }
    const auto auth = rs::authenticate_loopback_client_fd(
        clientSocket,
        ::rust::Slice<const std::uint8_t>(loopbackToken_.data(), loopbackToken_.size()),
        expectedClientUid_,
        static_cast<std::uint32_t>(::geteuid()),
        static_cast<std::int32_t>(::getpid()));
    if (!auth.ok) {
        ::close(clientSocket);
        return;
    }
    processClient(clientSocket, auth.peer);
}

void LocalSocketServer::acceptReady(int listeningSocket, std::uint32_t events) {
    if ((events & (EPOLLERR | EPOLLHUP)) != 0) {
        listenerFailed_.store(true, std::memory_order_release);
        core::NativeLogger::instance().write(
            core::LogLevel::Error, "gb.socket", "local listener reported EPOLLERR/EPOLLHUP");
        reactor_.requestStop();
        return;
    }
    if ((events & EPOLLIN) == 0) return;

    for (;;) {
        const int client = ::accept4(
            listeningSocket, nullptr, nullptr, SOCK_CLOEXEC);
        if (client < 0) {
            if (errno == EINTR) continue;
            if (errno == EAGAIN || errno == EWOULDBLOCK) return;
            if (errno == EMFILE || errno == ENFILE ||
                errno == ENOBUFS || errno == ENOMEM) {
                core::NativeLogger::instance().write(
                    core::LogLevel::Warning,
                    "gb.socket",
                    "accept pressure encountered; re-arming listener without blocking reactor");
                if (!reactor_.modify(
                        listeningSocket, EPOLLIN | EPOLLET | EPOLLERR | EPOLLHUP)) {
                    listenerFailed_.store(true, std::memory_order_release);
                    core::NativeLogger::instance().write(
                        core::LogLevel::Error, "gb.socket", "listener re-arm failed");
                    reactor_.requestStop();
                }
            } else {
                listenerFailed_.store(true, std::memory_order_release);
                core::NativeLogger::instance().write(
                    core::LogLevel::Error, "gb.socket", "accept failed; stopping reactor");
                reactor_.requestStop();
            }
            return;
        }

        // Kernel binds SO_PEERCRED immutably at connect(2); verify once in Rust.
        const auto auth = rs::read_and_authorize_client_peer(client, expectedClientUid_);
        if (!auth.ok) {
            ::close(client);
            continue;
        }
        const PeerCredentials peer = auth.peer;
        if (!workers_.submit([this, client, peer] {
                processClient(client, peer);
            })) {
            ::close(client);
        }
    }
}

void LocalSocketServer::processClient(
    int clientSocket, PeerCredentials acceptedPeer) noexcept {
    const timeval timeout = timeoutFromMillis(rs::server_io_timeout_ms());
    if (::setsockopt(clientSocket, SOL_SOCKET, SO_RCVTIMEO,
                     &timeout, sizeof(timeout)) != 0 ||
        ::setsockopt(clientSocket, SOL_SOCKET, SO_SNDTIMEO,
                     &timeout, sizeof(timeout)) != 0) {
        ::close(clientSocket);
        return;
    }
    try {
        const auto incoming = rs::read_transport_frame_fd(clientSocket);
        if (incoming.ok) {
            if (incoming.is_v2) {
                const auto reply = dispatcher_.dispatchV2Packet(
                    incoming.v2, acceptedPeer, expectedClientUid_);
                if (reply) {
                    static_cast<void>(rs::write_v2_frame_fd(clientSocket, *reply));
                }
            } else {
                const std::uint64_t now = monotonicSeconds();
                const auto uptime = now >= startTimeSeconds_
                    ? now - startTimeSeconds_
                    : std::uint64_t{0};
                const DispatchResult result = dispatcher_.dispatchPacket(
                    ::rust::Slice<const std::uint8_t>(
                        incoming.legacy.data(), incoming.legacy.size()),
                    uptime,
                    acceptedPeer,
                    expectedClientUid_);
                if (!result.reply.empty() &&
                    rs::write_legacy_frame_fd(
                        clientSocket,
                        ::rust::Slice<const std::uint8_t>(
                            result.reply.data(), result.reply.size())) &&
                    result.shutdown) {
                    reactor_.requestStop();
                }
            }
        }
    } catch (...) {
        core::NativeLogger::instance().write(
            core::LogLevel::Warning, "gb.socket", "request processing rejected");
    }
    ::close(clientSocket);
}

}  // namespace gb::ipc
