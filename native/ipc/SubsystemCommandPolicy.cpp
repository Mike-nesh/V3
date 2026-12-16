#include "ipc/SubsystemCommandPolicy.hpp"
#include "vpn_core/src/ipc/cxx_bridge.rs.h"
#include "vpn_core/src/security/cxx_bridge.rs.h"

namespace gb::ipc {

NativePrivilege SubsystemCommandPolicy::fromEffectiveUid(
    std::uint32_t uid) noexcept {
    return static_cast<NativePrivilege>(rs::privilege_from_uid(uid));
}

bool SubsystemCommandPolicy::mayInspectFromAdb(
    core::SubsystemId id) noexcept {
    return rs::may_inspect_from_adb(static_cast<std::uint16_t>(id));
}

bool SubsystemCommandPolicy::isVipActiveNative() noexcept {
    return gb::security::rs::is_vip_active_now();
}

std::int64_t SubsystemCommandPolicy::vipRemainingMillisNative() noexcept {
    return gb::security::rs::vip_remaining_millis_now();
}

bool SubsystemCommandPolicy::requiresVip(
    std::uint16_t subsystemId,
    std::uint16_t opcode) noexcept {
    return gb::security::rs::requires_vip_for_subsystem_command(
        subsystemId, opcode);
}

SubsystemCommandStatus SubsystemCommandPolicy::evaluate(
    const SubsystemCommandContext& request) noexcept {
    const rs::PolicyEvalInput input{
        static_cast<std::uint8_t>(request.daemonPrivilege),
        request.subsystemId,
        request.opcode,
        request.flags,
        request.payloadBytes,
        request.registered,
        request.initialized,
        request.supported,
        request.vipActive,
    };
    return static_cast<SubsystemCommandStatus>(
        rs::evaluate_subsystem_policy(input));
}

}  // namespace gb::ipc
