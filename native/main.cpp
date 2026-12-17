#include "core/HardwareTopologyProbe.hpp"
#include "core/NativeLogger.hpp"
#include "core/NodeSafetyValidator.hpp"
#include "core/ThreadPoolManager.hpp"
#include "ipc/CommandDispatcher.hpp"
#include "ipc/LocalSocketServer.hpp"
#include "vpn_core/src/ipc/cxx_bridge.rs.h"
#include "subsystems/01_cpu_daemon/CpuSubsystem.hpp"
#include "subsystems/02_io_daemon/IoSubsystem.hpp"
#include "subsystems/03_power_daemon/PowerSubsystem.hpp"
#include "subsystems/04_mem_daemon/MemorySubsystem.hpp"
#include "subsystems/05_vmem_daemon/VirtualMemorySubsystem.hpp"
#include "subsystems/06_freezer_daemon/FreezerSubsystem.hpp"
#include "subsystems/07_input_daemon/InputSubsystem.hpp"
#include "subsystems/08_gfx_daemon/GraphicsSubsystem.hpp"
#include "subsystems/09_net_daemon/NetworkSubsystem.hpp"
#include "subsystems/10_audio_daemon/AudioSubsystem.hpp"
#include "subsystems/11_telemetry_daemon/TelemetrySubsystem.hpp"
#include "subsystems/12_adaptive_daemon/AdaptiveSubsystem.hpp"
#include "subsystems/13_isolation_daemon/IsolationSubsystem.hpp"
#include "subsystems/14_kernel_daemon/KernelSubsystem.hpp"
#include "subsystems/15_modem_daemon/ModemSubsystem.hpp"
#include "subsystems/16_tee_daemon/TeeSubsystem.hpp"
#include "subsystems/17_hypervisor_daemon/HypervisorSubsystem.hpp"
#include <array>
#include <atomic>
#include <cerrno>
#include <chrono>
#include <csignal>
#include <cstddef>
#include <cstdint>
#include <cstdlib>
#include <cstring>
#include <fcntl.h>
#include <limits.h>
#include <limits>
#include <memory>
#include <string>
#include <string_view>
#include <sys/stat.h>
#include <thread>
#include <unistd.h>
#include <unordered_set>
#include <vector>

namespace {
std::atomic<bool> shutdownRequested{false};

extern "C" void handleShutdownSignal(int) {
    shutdownRequested.store(true, std::memory_order_relaxed);
}

std::int64_t monotonicMillis() noexcept {
    return static_cast<std::int64_t>(
        std::chrono::duration_cast<std::chrono::milliseconds>(
            std::chrono::steady_clock::now().time_since_epoch())
            .count());
}

bool ensureRootDirectory(const char* path) noexcept {
    if (::mkdir(path, 0700) != 0 && errno != EEXIST) return false;
    struct stat st {};
    if (::lstat(path, &st) != 0 || !S_ISDIR(st.st_mode)) return false;
    if (::chown(path, 0, 0) != 0) return false;
    if (::chmod(path, 0700) != 0) return false;
    return true;
}

std::string prepareRootJournalFile() {
    if (::geteuid() != 0) return {};
    static_cast<void>(ensureRootDirectory("/data/local/tmp/gamebooster"));
    if (ensureRootDirectory("/data/adb") &&
        ensureRootDirectory("/data/adb/gamebooster")) {
        return "/data/adb/gamebooster/node_backups.journal";
    }
    if (ensureRootDirectory("/data/local/tmp/gamebooster")) {
        return "/data/local/tmp/gamebooster/node_backups.journal";
    }
    return {};
}

bool candidateWritableNode(std::string_view path) {
    if (path.empty() || path.size() > 240) return false;
    const std::string raw(path);
    std::array<char, PATH_MAX> resolved{};
    if (::realpath(raw.c_str(), resolved.data()) == nullptr) return false;
    const std::string canonical(resolved.data());
    if (!canonical.starts_with("/sys/") && !canonical.starts_with("/proc/sys/")) {
        return false;
    }
    const int rfd = ::open(canonical.c_str(), O_RDONLY | O_NONBLOCK | O_CLOEXEC | O_NOFOLLOW);
    if (rfd < 0) return false;
    ::close(rfd);
    const int wfd = ::open(canonical.c_str(), O_WRONLY | O_NONBLOCK | O_CLOEXEC | O_NOFOLLOW);
    if (wfd < 0) return false;
    ::close(wfd);
    return true;
}

void configureRootWrites(
    const gb::core::HardwareTopologySnapshot& topology,
    gb::core::NodeSafetyValidator& validator) {
    const std::string journalFile = prepareRootJournalFile();
    if (journalFile.empty()) return;

    std::vector<std::string> candidates;
    candidates.reserve(128);
    for (const auto& cluster : topology.cpuClusters) {
        const std::string base = "/sys/devices/system/cpu/cpufreq/policy" +
            std::to_string(cluster.policyIndex);
        candidates.push_back(base + "/scaling_governor");
        candidates.push_back(base + "/scaling_min_freq");
        candidates.push_back(base + "/scaling_max_freq");
    }
    for (const auto& blk : topology.blockDevices) {
        const std::string base = "/sys/block/" + blk + "/queue";
        candidates.push_back(base + "/read_ahead_kb");
        candidates.push_back(base + "/nr_requests");
        candidates.push_back(base + "/iostats");
    }
    for (const auto& sup : topology.powerSupplies) {
        const std::string base = "/sys/class/power_supply/" + sup;
        candidates.push_back(base + "/current_max");
        candidates.push_back(base + "/constant_charge_current");
        candidates.push_back(base + "/battery_charging_enabled");
        candidates.push_back(base + "/charging_enabled");
    }
    const std::array<const char*, 21> staticNodes = {
        "/proc/sys/kernel/sched_autogroup_enabled",
        "/proc/sys/kernel/sched_child_runs_first",
        "/proc/sys/kernel/printk",
        "/proc/sys/kernel/panic",
        "/proc/sys/vm/swappiness",
        "/proc/sys/vm/page-cluster",
        "/proc/sys/vm/vfs_cache_pressure",
        "/proc/sys/vm/dirty_ratio",
        "/proc/sys/vm/dirty_background_ratio",
        "/proc/sys/net/ipv4/tcp_congestion_control",
        "/proc/sys/net/ipv4/tcp_low_latency",
        "/proc/sys/net/ipv4/tcp_fastopen",
        "/proc/sys/net/ipv4/tcp_timestamps",
        "/proc/sys/net/ipv4/tcp_sack",
        "/proc/sys/net/ipv4/tcp_dsack",
        "/proc/sys/net/ipv4/tcp_notsent_lowat",
        "/sys/class/kgsl/kgsl-3d0/force_rail_on",
        "/sys/class/kgsl/kgsl-3d0/force_no_nap",
        "/sys/class/kgsl/kgsl-3d0/bus_split",
        "/sys/module/simple_gpu_algorithm/parameters/simple_gpu_activate",
        "/sys/class/misc/mali0/device/power_policy"
    };
    for (const char* node : staticNodes) {
        candidates.emplace_back(node);
    }

    std::unordered_set<std::string> seen;
    std::vector<std::string> allowlist;
    allowlist.reserve(candidates.size());
    for (const auto& path : candidates) {
        if (allowlist.size() >= 256) break;
        if (seen.insert(path).second && candidateWritableNode(path)) {
            allowlist.push_back(path);
        }
    }
    if (!allowlist.empty()) {
        static_cast<void>(validator.configureWrites(journalFile, allowlist));
    }
}

bool parseCliArguments(int argc,
                       char** argv,
                       std::uint32_t& clientUid,
                       std::uint16_t& loopbackPort,
                       gb::ipc::PersistenceConfig& persistConfig) {
    if (argc < 3 || (argc % 2) == 0) return false;
    bool hasClientUid = false;
    for (int i = 1; i + 1 < argc; i += 2) {
        const std::string_view flag(argv[i]);
        const char* val = argv[i + 1];
        if (flag == "--client-uid") {
            errno = 0;
            char* end = nullptr;
            const unsigned long long parsed = std::strtoull(val, &end, 10);
            if (errno != 0 || end == val || *end != '\0' ||
                parsed < 10000ULL || parsed > std::numeric_limits<std::uint32_t>::max()) {
                return false;
            }
            clientUid = static_cast<std::uint32_t>(parsed);
            hasClientUid = true;
        } else if (flag == "--ipc-port") {
            errno = 0;
            char* end = nullptr;
            const unsigned long long parsed = std::strtoull(val, &end, 10);
            if (errno != 0 || end == val || *end != '\0' ||
                parsed < 1024ULL || parsed > 65535ULL) {
                return false;
            }
            loopbackPort = static_cast<std::uint16_t>(parsed);
        } else if (flag == "--profile-store") {
            persistConfig.profileStorePath = val;
        } else if (flag == "--recovery-journal") {
            persistConfig.recoveryJournalPath = val;
        } else if (flag == "--guard-registry") {
            persistConfig.guardRegistryPath = val;
        } else {
            return false;
        }
    }
    return hasClientUid;
}

std::vector<std::uint8_t> consumeLoopbackTokenFromEnv() {
    const char* raw = std::getenv("GB_IPC_TOKEN");
    if (raw == nullptr) return {};
    std::string hex(raw);
    static_cast<void>(::unsetenv("GB_IPC_TOKEN"));
    const auto parsed = gb::ipc::rs::parse_loopback_token_hex(
        ::rust::Str(hex.data(), hex.size()));
    std::memset(hex.data(), 0, hex.size());
    std::vector<std::uint8_t> out(parsed.begin(), parsed.end());
    return out;
}
}  // namespace

int main(int argc, char** argv) {
    static_assert(std::atomic<bool>::is_always_lock_free);
    std::uint32_t clientUid = 0;
    std::uint16_t loopbackPort = 0;
    gb::ipc::PersistenceConfig persistConfig{};
    if (!parseCliArguments(argc, argv, clientUid, loopbackPort, persistConfig)) return 2;
    if (::geteuid() != 0 && ::geteuid() != 2000) return 3;
    std::vector<std::uint8_t> loopbackToken = consumeLoopbackTokenFromEnv();
    if (loopbackPort != 0 && loopbackToken.size() != 32) {
        return 4;
    }

    struct sigaction action {};
    action.sa_handler = handleShutdownSignal;
    ::sigemptyset(&action.sa_mask);
    if (::sigaction(SIGTERM, &action, nullptr) != 0 ||
        ::sigaction(SIGINT, &action, nullptr) != 0) return 5;

    gb::core::HardwareTopologyProbe probe;
    const gb::core::HardwareTopologySnapshot topology = probe.probe();
    gb::core::NodeSafetyValidator nodeValidator;
    if (::geteuid() == 0) {
        configureRootWrites(topology, nodeValidator);
    }
    gb::ipc::CommandDispatcher dispatcher;
    dispatcher.configurePersistence(std::move(persistConfig), &nodeValidator);

    if (!dispatcher.registerSubsystem(
            std::make_unique<gb::subsystems::CpuSubsystem>()) ||
        !dispatcher.registerSubsystem(
            std::make_unique<gb::subsystems::IoSubsystem>()) ||
        !dispatcher.registerSubsystem(
            std::make_unique<gb::subsystems::PowerSubsystem>()) ||
        !dispatcher.registerSubsystem(
            std::make_unique<gb::subsystems::MemorySubsystem>()) ||
        !dispatcher.registerSubsystem(
            std::make_unique<gb::subsystems::VirtualMemorySubsystem>()) ||
        !dispatcher.registerSubsystem(
            std::make_unique<gb::subsystems::FreezerSubsystem>()) ||
        !dispatcher.registerSubsystem(
            std::make_unique<gb::subsystems::InputSubsystem>()) ||
        !dispatcher.registerSubsystem(
            std::make_unique<gb::subsystems::GraphicsSubsystem>()) ||
        !dispatcher.registerSubsystem(
            std::make_unique<gb::subsystems::NetworkSubsystem>()) ||
        !dispatcher.registerSubsystem(
            std::make_unique<gb::subsystems::AudioSubsystem>()) ||
        !dispatcher.registerSubsystem(
            std::make_unique<gb::subsystems::TelemetrySubsystem>()) ||
        !dispatcher.registerSubsystem(
            std::make_unique<gb::subsystems::AdaptiveSubsystem>()) ||
        !dispatcher.registerSubsystem(
            std::make_unique<gb::subsystems::IsolationSubsystem>()) ||
        !dispatcher.registerSubsystem(
            std::make_unique<gb::subsystems::KernelSubsystem>()) ||
        !dispatcher.registerSubsystem(
            std::make_unique<gb::subsystems::ModemSubsystem>()) ||
        !dispatcher.registerSubsystem(
            std::make_unique<gb::subsystems::TeeSubsystem>()) ||
        !dispatcher.registerSubsystem(
            std::make_unique<gb::subsystems::HypervisorSubsystem>())) {
        return 7;
    }
    if (dispatcher.registeredCount() != 17) return 7;
    if (::isatty(STDERR_FILENO) == 1) {
        gb::core::NativeLogger::instance().setStderrEnabled(true);
        gb::core::NativeLogger::instance().setMinimumLevel(gb::core::LogLevel::Debug);
    }
    const std::size_t initializedSubsystems =
        dispatcher.initializeAll(topology, nodeValidator);
    const std::size_t startedSubsystems = dispatcher.startAll();
    if (initializedSubsystems < dispatcher.registeredCount()) {
        gb::core::NativeLogger::instance().write(
            gb::core::LogLevel::Warning,
            "gb.master",
            "one or more subsystems could not initialize; unavailable features remain gated");
    }
    if (startedSubsystems < initializedSubsystems) {
        gb::core::NativeLogger::instance().write(
            gb::core::LogLevel::Warning,
            "gb.master",
            "one or more initialized subsystems failed to start; unavailable features remain gated");
    }
    if (startedSubsystems == 0) {
        gb::core::NativeLogger::instance().write(
            gb::core::LogLevel::Warning,
            "gb.master",
            "no subsystem is operational; daemon will expose status and recovery only");
    }
    static_cast<void>(dispatcher.pollExpiredGuardRollback(monotonicMillis(), -1));

    const unsigned int available = std::thread::hardware_concurrency();
    const std::size_t workers = available == 0 ? 2 :
        static_cast<std::size_t>(available > 4 ? 4 : available);
    gb::core::ThreadPoolManager workerPool(workers);
    if (workerPool.workerCount() == 0) {
        gb::core::NativeLogger::instance().write(
            gb::core::LogLevel::Error,
            "gb.master",
            "worker pool could not start; reverting daemon-managed system changes");
        dispatcher.stopAll();
        static_cast<void>(dispatcher.executeEmergencyRollback(-1));
        static_cast<void>(nodeValidator.restoreAllBackups());
        return 8;
    }

    gb::core::NativeLogger::instance().write(
        gb::core::LogLevel::Info, "gb.master",
        "native daemon starting with authorized local IPC and Rust persistence bridge");

    gb::ipc::LocalSocketServer server(
        clientUid, workerPool, dispatcher, loopbackPort, std::move(loopbackToken));
    const bool cleanExit = server.run(shutdownRequested);
    dispatcher.stopAll();
    static_cast<void>(dispatcher.executeEmergencyRollback(-1));
    static_cast<void>(nodeValidator.restoreAllBackups());
    gb::core::NativeLogger::instance().write(
        gb::core::LogLevel::Info, "gb.master", "native daemon stopped");
    return cleanExit ? 0 : 6;
}
