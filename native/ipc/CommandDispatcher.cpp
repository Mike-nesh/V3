#include "ipc/CommandDispatcher.hpp"
#include "core/NodeSafetyValidator.hpp"
#include "ipc/SubsystemCommandPolicy.hpp"

#include <algorithm>
#include <array>
#include <cstdint>
#include <optional>
#include <span>
#include <string>
#include <string_view>
#include <unistd.h>
#include <utility>
#include <vector>

namespace gb::ipc {
namespace {

constexpr std::uint8_t kGbmdResponseFlag = 0x80;
constexpr std::uint8_t kStepRestoreStandard = 0;
constexpr std::uint8_t kStepSkipDifferentBoot = 2;

constexpr std::array<std::uint16_t, 10> kTunableSubsystems = {
    1, 2, 3, 4, 6, 8, 9, 12, 13, 14
};

core::PerformanceProfile resolveProfileFromRust(
    const persistence::rs::NativeGameProfileData& profile,
    core::PerformanceProfile fallback) noexcept {
    if (profile.game_mode == 3) {
        return core::PerformanceProfile::ThermalSaver;
    }
    switch (profile.thermal_mode) {
        case 2:
            return core::PerformanceProfile::Performance;
        case 1:
            return core::PerformanceProfile::Balanced;
        default:
            return fallback;
    }
}

}  // namespace

void CommandDispatcher::configurePersistence(
    PersistenceConfig config,
    core::NodeSafetyValidator* validator) noexcept {
    try {
        std::lock_guard guard(mutex_);
        persistenceConfig_ = std::move(config);
        nodeValidator_ = validator;
    } catch (...) {
    }
}

bool CommandDispatcher::registerSubsystem(
    std::unique_ptr<core::ISubsystem> subsystem) {
    if (!subsystem) return false;
    const auto id = static_cast<std::uint16_t>(subsystem->id());
    if (id == 0 || id > 17) return false;
    std::lock_guard guard(mutex_);
    const bool duplicate = std::any_of(
        subsystems_.begin(), subsystems_.end(),
        [id](const auto& candidate) {
            return static_cast<std::uint16_t>(candidate->id()) == id;
        });
    if (duplicate || subsystems_.size() >= 17) return false;
    try {
        // Reserve all parallel registries first so an allocation failure cannot
        // leave subsystem pointers and lifecycle flags out of sync.
        const std::size_t nextSize = subsystems_.size() + 1;
        subsystems_.reserve(nextSize);
        initialized_.reserve(nextSize);
        started_.reserve(nextSize);
        subsystems_.push_back(std::move(subsystem));
        initialized_.push_back(false);
        started_.push_back(false);
        return true;
    } catch (...) {
        return false;
    }
}

std::size_t CommandDispatcher::initializeAll(
    const core::HardwareTopologySnapshot& topology,
    core::NodeSafetyValidator& validator) {
    std::lock_guard guard(mutex_);
    nodeValidator_ = &validator;
    std::size_t count = 0;
    for (std::size_t index = 0; index < subsystems_.size(); ++index) {
        if (initialized_[index]) {
            ++count;
            continue;
        }
        try {
            initialized_[index] = subsystems_[index]->initialize(topology, validator);
        } catch (...) {
            initialized_[index] = false;
        }
        if (initialized_[index]) ++count;
    }
    return count;
}

std::size_t CommandDispatcher::startAll() {
    std::lock_guard guard(mutex_);
    std::size_t count = 0;
    for (std::size_t index = 0; index < subsystems_.size(); ++index) {
        if (!initialized_[index]) continue;
        if (started_[index]) {
            ++count;
            continue;
        }
        try {
            if (subsystems_[index]->start()) {
                started_[index] = true;
                ++count;
            }
        } catch (...) {
            started_[index] = false;
        }
    }
    return count;
}

void CommandDispatcher::stopAll() noexcept {
    std::lock_guard guard(mutex_);
    for (std::size_t index = 0; index < subsystems_.size(); ++index) {
        try {
            // stop() also cleans up partially initialized implementations.
            subsystems_[index]->stop();
        } catch (...) {
        }
        started_[index] = false;
    }
}

void CommandDispatcher::onSessionUpdated(
    const core::SessionTargetContext& session) {
    std::vector<core::ISubsystem*> activeSubsystems;
    {
        std::lock_guard guard(mutex_);
        activeSubsystems.reserve(subsystems_.size());
        for (std::size_t index = 0; index < subsystems_.size(); ++index) {
            if (started_[index]) {
                activeSubsystems.push_back(subsystems_[index].get());
            }
        }
    }
    for (core::ISubsystem* subsystem : activeSubsystems) {
        subsystem->onSessionUpdated(session);
    }
}

std::vector<core::SubsystemDiagnostics> CommandDispatcher::diagnostics() const {
    std::vector<const core::ISubsystem*> snapshot;
    {
        std::lock_guard guard(mutex_);
        snapshot.reserve(subsystems_.size());
        for (const auto& subsystem : subsystems_) {
            snapshot.push_back(subsystem.get());
        }
    }
    std::vector<core::SubsystemDiagnostics> result;
    result.reserve(snapshot.size());
    for (const core::ISubsystem* subsystem : snapshot) {
        result.push_back(subsystem->diagnostics());
    }
    return result;
}

std::size_t CommandDispatcher::registeredCount() const noexcept {
    std::lock_guard guard(mutex_);
    return subsystems_.size();
}

std::optional<persistence::rs::NativeGameProfileData>
CommandDispatcher::readProfileForPackage(std::string_view packageName) const {
    if (packageName.empty()) return std::nullopt;
    std::string storePath;
    {
        std::lock_guard guard(mutex_);
        storePath = persistenceConfig_.profileStorePath;
    }
    if (storePath.empty()) return std::nullopt;
    auto profile = persistence::rs::read_profile_for_package(
        ::rust::Str(storePath.data(), storePath.size()),
        ::rust::Str(packageName.data(), packageName.size()));
    if (!profile.ok || !profile.found) return std::nullopt;
    return profile;
}

std::size_t CommandDispatcher::executeEmergencyRollback(
    std::int32_t currentBoot) noexcept {
    std::size_t restoredCount = 0;
    try {
        std::vector<core::ISubsystem*> activeSubsystems;
        std::string journalPath;
        core::NodeSafetyValidator* validator = nullptr;
        {
            std::lock_guard guard(mutex_);
            journalPath = persistenceConfig_.recoveryJournalPath;
            validator = nodeValidator_;
            activeSubsystems.reserve(subsystems_.size());
            for (std::size_t index = 0; index < subsystems_.size(); ++index) {
                if (initialized_[index]) {
                    activeSubsystems.push_back(subsystems_[index].get());
                }
            }
        }

        const core::SessionTargetContext inactive{};
        for (core::ISubsystem* subsystem : activeSubsystems) {
            try {
                subsystem->onSessionUpdated(inactive);
                const auto id = static_cast<std::uint16_t>(subsystem->id());
                const bool tunable = std::find(
                    kTunableSubsystems.begin(), kTunableSubsystems.end(), id) !=
                    kTunableSubsystems.end();
                if (tunable) {
                    std::vector<std::uint8_t> reply;
                    static_cast<void>(subsystem->handleCommand(
                        static_cast<std::uint16_t>(SubsystemOpcode::RestoreTuning),
                        std::span<const std::uint8_t>{},
                        reply));
                }
            } catch (...) {
            }
        }

        if (!journalPath.empty() && validator != nullptr && ::geteuid() == 0) {
            const auto plan = persistence::rs::load_emergency_rollback_plan(
                ::rust::Str(journalPath.data(), journalPath.size()),
                currentBoot);
            if (plan.ok && !plan.steps.empty()) {
                ::rust::Vec<::rust::String> resolvedKeys;
                for (const auto& step : plan.steps) {
                    if (!step.is_root) continue;
                    const std::string_view keyView(step.key.data(), step.key.size());
                    if (step.step_kind == kStepSkipDifferentBoot) {
                        resolvedKeys.push_back(step.key);
                        ++restoredCount;
                    } else if (step.step_kind == kStepRestoreStandard) {
                        const std::string_view origView(step.before.data(), step.before.size());
                        const std::string_view appliedView(step.requested.data(), step.requested.size());
                        if (validator->restoreEmergencyNode(keyView, origView, appliedView)) {
                            resolvedKeys.push_back(step.key);
                            ++restoredCount;
                        }
                    }
                }
                if (!resolvedKeys.empty()) {
                    static_cast<void>(persistence::rs::complete_emergency_rollback(
                        ::rust::Str(journalPath.data(), journalPath.size()),
                        ::rust::Slice<const ::rust::String>(
                            resolvedKeys.data(), resolvedKeys.size())));
                }
            }
        }

        if (validator != nullptr) {
            restoredCount += validator->restoreAllBackups();
        }
    } catch (...) {
    }
    return restoredCount;
}

bool CommandDispatcher::pollExpiredGuardRollback(
    std::int64_t nowMonoMs,
    std::int32_t currentBoot) noexcept {
    try {
        std::string guardPath;
        {
            std::lock_guard guard(mutex_);
            guardPath = persistenceConfig_.guardRegistryPath;
        }
        if (guardPath.empty()) return false;
        const auto summary = persistence::rs::check_expired_guard_tickets(
            ::rust::Str(guardPath.data(), guardPath.size()),
            nowMonoMs,
            currentBoot);
        if (summary.ok && summary.expired_count > 0) {
            static_cast<void>(executeEmergencyRollback(currentBoot));
            return true;
        }
    } catch (...) {
    }
    return false;
}

DispatchResult CommandDispatcher::dispatchPacket(
    ::rust::Slice<const std::uint8_t> request,
    std::uint64_t uptimeSeconds,
    const PeerCredentials& peer,
    std::uint32_t authorizedAppUid,
    bool allowShutdown) const {
    if (!rs::is_client_peer_authorized(peer, authorizedAppUid)) {
        return {};
    }
    auto outcome = rs::dispatch_legacy_request(
        request,
        static_cast<std::uint32_t>(::getuid()),
        static_cast<std::int32_t>(::getpid()),
        uptimeSeconds,
        allowShutdown);
    return DispatchResult{std::move(outcome.reply), outcome.shutdown};
}

std::optional<V2Packet> CommandDispatcher::dispatchV2Packet(
    const V2Packet& request,
    const PeerCredentials& peer,
    std::uint32_t authorizedAppUid) const {
    if (!rs::is_client_peer_authorized(peer, authorizedAppUid)) {
        return std::nullopt;
    }

    V2Packet reply{};
    reply.flags = kGbmdResponseFlag;
    reply.subsystem_id = request.subsystem_id;
    reply.opcode = request.opcode;
    reply.sequence = request.sequence;

    const std::uint8_t privilege = rs::privilege_from_uid(
        static_cast<std::uint32_t>(::geteuid()));
    // Query Rust VIP engine directly via cxx (never trusts Kotlin booleans).
    const bool vipActive = SubsystemCommandPolicy::isVipActiveNative();
    auto status = static_cast<SubsystemCommandStatus>(
        rs::validate_v2_envelope(
            privilege,
            request.subsystem_id,
            request.opcode,
            request.flags,
            request.payload.size(),
            vipActive));

    if (status != SubsystemCommandStatus::Ok) {
        reply.payload.push_back(static_cast<std::uint8_t>(status));
        return reply;
    }

    if (request.opcode == static_cast<std::uint16_t>(SubsystemOpcode::SyncVipProof)) {
        const bool verifiedActive = gb::security::rs::ingest_vip_proof_envelope(
            ::rust::Slice<const std::uint8_t>(
                request.payload.data(), request.payload.size()));
        reply.payload.push_back(static_cast<std::uint8_t>(
            verifiedActive
                ? SubsystemCommandStatus::Ok
                : SubsystemCommandStatus::InsufficientPrivilege));
        return reply;
    }

    if (request.opcode == static_cast<std::uint16_t>(SubsystemOpcode::SessionStart) ||
        request.opcode == static_cast<std::uint16_t>(SubsystemOpcode::SessionStop)) {
        core::SessionTargetContext session{};
        if (request.opcode == static_cast<std::uint16_t>(SubsystemOpcode::SessionStart)) {
            const auto validated = rs::parse_session_start_payload(
                ::rust::Slice<const std::uint8_t>(
                    request.payload.data(), request.payload.size()));
            session.active = validated.active;
            session.profile = static_cast<core::PerformanceProfile>(validated.profile);
            session.targetPid = validated.target_pid;
            session.packageName = std::string(
                validated.package_name.data(), validated.package_name.size());
            if (!session.packageName.empty() && validated.profile == 0) {
                if (const auto stored = readProfileForPackage(session.packageName)) {
                    session.profile = resolveProfileFromRust(*stored, session.profile);
                }
            }
        }
        try {
            std::vector<core::ISubsystem*> activeSubsystems;
            {
                std::lock_guard guard(mutex_);
                activeSubsystems.reserve(subsystems_.size());
                for (std::size_t index = 0; index < subsystems_.size(); ++index) {
                    if (started_[index]) {
                        activeSubsystems.push_back(subsystems_[index].get());
                    }
                }
            }
            for (core::ISubsystem* subsystem : activeSubsystems) {
                subsystem->onSessionUpdated(session);
            }
            reply.payload.push_back(static_cast<std::uint8_t>(SubsystemCommandStatus::Ok));
            return reply;
        } catch (...) {
            reply.payload.push_back(
                static_cast<std::uint8_t>(SubsystemCommandStatus::InternalFailure));
            return reply;
        }
    }

    // Look up the target subsystem under mutex_, then release mutex_ before invoking
    // subsystem I/O so slow subsystems (e.g., Telemetry dumpsys) cannot stall others.
    core::ISubsystem* targetSubsystem = nullptr;
    bool targetInitialized = false;
    bool targetStarted = false;
    {
        std::lock_guard guard(mutex_);
        for (std::size_t index = 0; index < subsystems_.size(); ++index) {
            if (static_cast<std::uint16_t>(subsystems_[index]->id()) ==
                request.subsystem_id) {
                targetSubsystem = subsystems_[index].get();
                targetInitialized = initialized_[index];
                targetStarted = started_[index];
                break;
            }
        }
    }

    const auto policyStatus = [&](bool supported) {
        return SubsystemCommandPolicy::evaluate(SubsystemCommandContext{
            SubsystemCommandPolicy::fromEffectiveUid(
                static_cast<std::uint32_t>(::geteuid())),
            request.subsystem_id,
            request.opcode,
            request.flags,
            request.payload.size(),
            targetSubsystem != nullptr,
            targetInitialized && targetStarted,
            supported,
            vipActive,
        });
    };

    if (targetSubsystem == nullptr || !targetInitialized || !targetStarted) {
        status = policyStatus(false);
        reply.payload.push_back(static_cast<std::uint8_t>(status));
        return reply;
    }

    std::optional<core::SubsystemDiagnostics> reading;
    std::vector<std::uint8_t> commandReply;
    try {
        auto observed = targetSubsystem->diagnostics();
        const bool identityMatches =
            static_cast<std::uint16_t>(observed.id) == request.subsystem_id;
        status = policyStatus(identityMatches && observed.supported);
        if (status == SubsystemCommandStatus::Ok) {
            reading = std::move(observed);
            const bool summaryQuery =
                request.opcode == static_cast<std::uint16_t>(SubsystemOpcode::Query) &&
                request.payload.empty();
            if (summaryQuery) {
                const auto& summary = reading->summary;
                commandReply.assign(summary.begin(), summary.end());
            } else if (request.opcode !=
                       static_cast<std::uint16_t>(SubsystemOpcode::ReadDiagnostics)) {
                const std::span<const std::uint8_t> payloadSpan(
                    request.payload.data(), request.payload.size());
                const bool handled = targetSubsystem->handleCommand(
                    request.opcode, payloadSpan, commandReply);
                if (!handled) {
                    status = SubsystemCommandStatus::CapabilityUnavailable;
                    commandReply.clear();
                }
            }
        }
    } catch (...) {
        status = SubsystemCommandStatus::InternalFailure;
        commandReply.clear();
    }

    if (status == SubsystemCommandStatus::Ok &&
        request.opcode == static_cast<std::uint16_t>(SubsystemOpcode::ReadDiagnostics) &&
        reading) {
        reply.payload = rs::encode_diagnostics_ok_payload(
            static_cast<std::uint8_t>(reading->state),
            reading->supported,
            reading->cycles,
            reading->errors);
        return reply;
    }

    reply.payload.push_back(static_cast<std::uint8_t>(status));
    if (status == SubsystemCommandStatus::Ok && !commandReply.empty()) {
        reply.payload.reserve(1 + commandReply.size());
        for (const std::uint8_t byte : commandReply) {
            reply.payload.push_back(byte);
        }
    }
    return reply;
}

}  // namespace gb::ipc
