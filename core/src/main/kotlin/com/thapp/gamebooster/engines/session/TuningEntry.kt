package com.thapp.gamebooster.engines.session

data class TuningEntry(
    val key: String,
    val before: String,
    val requested: String,
    val boot: Int,
    val ownerActionNumber: Int? = null,
)

data class ExtendedRecoveryRecord(
    val key: String,
    val kind: String,
    val previousValue: String,
    val extra: String = "",
    val ownerActionNumber: Int? = null,
) {
    companion object {
        const val KIND_NETPOLICY = "netpolicy"
        const val KIND_APPOP = "appop"
        const val KIND_WIFICTL_SCAN = "wifictl_scan"
        const val KIND_WIFICTL_PS = "wifictl_ps"
        const val KIND_AFFINITY = "affinity"
        const val KIND_PRIORITY = "priority"
        const val KIND_DAEMON = "daemon"
        const val KIND_SYSPROP = "sysprop"
        const val KIND_SF_HW_OVERLAY = "sf_hw_overlay"
    }
}

enum class RollbackStepKind {
    RESTORE_STANDARD,
    RESTORE_ANGLE,
    SKIP_DIFFERENT_BOOT,
    ERROR_UNKNOWN_BOOT,
    ERROR_INCOMPLETE_ANGLE_PAIR,
}

data class RollbackPlanStep(
    val kind: RollbackStepKind,
    val entry: TuningEntry,
)

data class RollbackPlanResult(
    val generation: Long,
    val txState: Int,
    val steps: List<RollbackPlanStep>,
)

data class RollbackCompletionResult(
    val generation: Long,
    val txState: Int,
    val remainingForFilter: Int,
    val totalRemaining: Int,
)
