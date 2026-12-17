#pragma once
#include "core/EpollReactor.hpp"
#include "core/ThreadPoolManager.hpp"
#include "ipc/CommandDispatcher.hpp"
#include <atomic>
#include <cstdint>
#include <string>
#include <vector>

namespace gb::ipc {

class LocalSocketServer final {
public:
    LocalSocketServer(std::uint32_t expectedClientUid,
                      core::ThreadPoolManager& workers,
                      CommandDispatcher& dispatcher,
                      std::uint16_t loopbackPort = 0,
                      std::vector<std::uint8_t> loopbackToken = {});
    ~LocalSocketServer();
    LocalSocketServer(const LocalSocketServer&) = delete;
    LocalSocketServer& operator=(const LocalSocketServer&) = delete;

    [[nodiscard]] bool run(const std::atomic<bool>& externalStop);
    [[nodiscard]] static std::string socketName(std::uint32_t expectedClientUid);

private:
    void acceptReady(int listeningSocket, std::uint32_t events);
    void acceptLoopbackReady(int listeningSocket, std::uint32_t events);
    void processLoopbackClient(int clientSocket) noexcept;
    void processClient(int clientSocket, PeerCredentials acceptedPeer) noexcept;

    std::uint32_t expectedClientUid_{};
    core::ThreadPoolManager& workers_;
    CommandDispatcher& dispatcher_;
    core::EpollReactor reactor_;
    std::atomic<bool> listenerFailed_{false};
    int listeningSocket_{-1};
    int loopbackSocket_{-1};
    std::uint16_t loopbackPort_{0};
    std::vector<std::uint8_t> loopbackToken_{};
    std::uint64_t startTimeSeconds_{};
};

}
