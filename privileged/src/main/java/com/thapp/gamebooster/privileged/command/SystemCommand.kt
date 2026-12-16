package com.thapp.gamebooster.privileged.command

import com.thapp.gamebooster.core.command.SessionMutationPolicy
import com.thapp.gamebooster.core.command.SurfaceFrameParser

sealed class SystemCommand {
    data object HardwareInventory : SystemCommand()
    data object RootVersion : SystemCommand()
    data class InspectCapability(val query: CapabilityQuery) : SystemCommand()
    data class ReadValue(val key: SettingKey) : SystemCommand()
    data class ApplyValue(val value: SettingValue) : SystemCommand() {
        init {
            require(SessionMutationPolicy.canApply(value.key.raw)) { "Retired setting: ${value.key.raw}" }
            require(CommandValidator.validateApplyValue(value.key.raw, value.raw)) {
                "Value outside the safe apply range: ${value.key.raw}"
            }
        }
    }
    class RestoreValue internal constructor(val value: SettingValue) : SystemCommand()
    data class ReadNode(val path: NodePath) : SystemCommand()
    data class ListNodes(val directory: Directory) : SystemCommand()
    data class GameConfigs(val pkg: PackageName) : SystemCommand()
    data class PackageDump(val pkg: PackageName) : SystemCommand()
    data class GraphicsInfo(val pkg: PackageName) : SystemCommand()
    data class ProcessId(val pkg: PackageName) : SystemCommand()
    data object SurfaceLayers : SystemCommand()
    data class SurfaceLatency(val layer: String) : SystemCommand() {
        init { require(!layer.contains("..") && !CommandValidator.rejectInjection(layer) && SurfaceFrameParser.validLayer(layer)) }
    }
    data object CurrentUser : SystemCommand()
    data object Identity : SystemCommand()
    data object SelinuxStatus : SystemCommand()
    data object WmSize : SystemCommand()
    data object WmDensity : SystemCommand()
    data object BackgroundNetworkRules : SystemCommand()
    data object IdleWhitelist : SystemCommand()
    data class NetpolicyRestrict(val uid: Int, val restrict: Boolean) : SystemCommand() {
        init { require(uid >= 10_000 && CommandValidator.validateUid(uid.toString())) }
    }
    data class AppOpControl(val kind: Kind, val pkg: PackageName) : SystemCommand() {
        enum class Kind {
            GET_RUN_ANY,
            SET_RUN_ANY_IGNORE,
            SET_RUN_ANY_ALLOW,
            SET_RUN_ANY_DEFAULT,
            GET_RUN_BG,
            SET_RUN_BG_IGNORE,
            SET_RUN_BG_ALLOW,
            SET_INACTIVE_TRUE,
            SET_INACTIVE_FALSE,
        }
    }
    data class WifiControl(val action: Action) : SystemCommand() {
        enum class Action {
            GET_SCAN_THROTTLE,
            SET_SCAN_THROTTLE_ON,
            SET_SCAN_THROTTLE_OFF,
            GET_POWER_SAVE,
            SET_POWER_SAVE_OFF,
            SET_POWER_SAVE_ON,
        }
    }
    data class MaintenanceAction(val kind: Kind, val pkg: PackageName? = null) : SystemCommand() {
        enum class Kind {
            TRIM_CACHED_MEM,
            COMPILE_SPEED_PROFILE,
            FSTRIM,
            CLEAR_DNS_ROUTES,
            CLEAR_SHADER_CACHE,
            COMPACT_MEMORY,
            DROP_CACHES,
        }
        init {
            if (kind in setOf(Kind.COMPILE_SPEED_PROFILE, Kind.CLEAR_SHADER_CACHE)) require(pkg != null)
        }
    }
    data class SurfaceFlingerControl(val disableHwOverlays: Boolean) : SystemCommand()
    data class SystemProperty(val name: String, val value: String? = null) : SystemCommand() {
        init {
            require(name in ALLOWED_PROPERTIES) { "Disallowed system property: $name" }
            if (value != null) {
                require(isValidValue(name, value)) { "Invalid value for $name" }
            }
        }
        companion object {
            const val PROP_SF_DISABLE_BACKPRESSURE = "debug.sf.disable_backpressure"
            const val PROP_SF_LATCH_UNSIGNALED = "debug.sf.latch_unsignaled"
            const val PROP_SF_EARLY_PHASE = "debug.sf.early_phase_offset_ns"
            const val PROP_SF_EARLY_APP_PHASE = "debug.sf.early_app_phase_offset_ns"
            const val PROP_SF_EARLY_GL_PHASE = "debug.sf.early_gl_phase_offset_ns"

            val ALLOWED_PROPERTIES = setOf(
                PROP_SF_DISABLE_BACKPRESSURE,
                PROP_SF_LATCH_UNSIGNALED,
                PROP_SF_EARLY_PHASE,
                PROP_SF_EARLY_APP_PHASE,
                PROP_SF_EARLY_GL_PHASE,
            )

            fun isValidValue(name: String, value: String): Boolean = when (name) {
                PROP_SF_DISABLE_BACKPRESSURE, PROP_SF_LATCH_UNSIGNALED -> value in setOf("", "0", "1")
                PROP_SF_EARLY_PHASE, PROP_SF_EARLY_APP_PHASE, PROP_SF_EARLY_GL_PHASE ->
                    value.isEmpty() || value.toLongOrNull()?.let { it in -10_000_000L..10_000_000L } == true
                else -> false
            }
        }
    }
    data class ProcessAffinity(val pid: Int, val startTick: String, val maskHex: String? = null) : SystemCommand() {
        init {
            require(pid >= 1 && Regex("[0-9]+").matches(startTick))
            require(maskHex == null || CommandValidator.validateHexMask(maskHex))
        }
    }
    data class ProcessPriority(val pid: Int, val startTick: String, val nice: Int? = null) : SystemCommand() {
        init {
            require(pid >= 1 && Regex("[0-9]+").matches(startTick))
            require(nice == null || CommandValidator.validateRenicePriority(nice))
        }
    }
    data class StartNativeDaemon(val abi: String, val clientUid: Int) : SystemCommand() {
        init {
            require(abi in setOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86"))
            require(clientUid >= 10_000 && CommandValidator.validateUid(clientUid.toString()))
        }
    }
    enum class Directory(val path: String, val pattern: String, val absolute: Boolean) {
        CPU("/sys/devices/system/cpu/cpufreq", "policy[0-9]+", true),
        GPU("/sys/class/devfreq", "[A-Za-z0-9_.:+,-]+", true),
        THERMAL("/sys/class/thermal", "thermal_zone[0-9]+", false)
    }
    val targetPackage: String? get() = when (this) {
        is AppOpControl -> pkg.value
        is MaintenanceAction -> pkg?.value
        is GameConfigs -> pkg.value
        is PackageDump -> pkg.value
        is GraphicsInfo -> pkg.value
        is ProcessId -> pkg.value
        is ReadValue -> key.targetPackage
        is ApplyValue -> value.key.targetPackage
        is RestoreValue -> value.key.targetPackage
        else -> null
    }
    val requiresRoot: Boolean get() = when (this) {
        RootVersion, is StartNativeDaemon, is ProcessAffinity, is ProcessPriority -> true
        is WifiControl -> action in setOf(
            WifiControl.Action.GET_POWER_SAVE,
            WifiControl.Action.SET_POWER_SAVE_OFF,
            WifiControl.Action.SET_POWER_SAVE_ON,
        )
        is MaintenanceAction -> kind in setOf(
            MaintenanceAction.Kind.FSTRIM,
            MaintenanceAction.Kind.CLEAR_DNS_ROUTES,
            MaintenanceAction.Kind.CLEAR_SHADER_CACHE,
            MaintenanceAction.Kind.COMPACT_MEMORY,
            MaintenanceAction.Kind.DROP_CACHES,
        )
        is SystemProperty -> value != null
        is ApplyValue -> com.thapp.gamebooster.core.command.TuningSpec.isRoot(value.key.raw)
        is RestoreValue -> com.thapp.gamebooster.core.command.TuningSpec.isRoot(value.key.raw)
        else -> false
    }
    val isMutation: Boolean get() =
        this is ApplyValue || this is RestoreValue ||
            this is StartNativeDaemon || this is NetpolicyRestrict || this is MaintenanceAction ||
            this is SurfaceFlingerControl ||
            (this is SystemProperty && value != null) ||
            (this is AppOpControl && kind !in setOf(AppOpControl.Kind.GET_RUN_ANY, AppOpControl.Kind.GET_RUN_BG)) ||
            (this is WifiControl && action !in setOf(
                WifiControl.Action.GET_SCAN_THROTTLE,
                WifiControl.Action.GET_POWER_SAVE,
            )) ||
            (this is ProcessAffinity && maskHex != null) ||
            (this is ProcessPriority && nice != null)
    val description: String get() = when (this) {
        is ReadValue -> "ReadValue ${key.raw}"
        is ApplyValue -> "ApplyValue ${value.key.raw}=${value.raw}"
        is RestoreValue -> "RestoreValue ${value.key.raw}=${value.raw}"
        is ReadNode -> "ReadNode ${path.value}"
        is ListNodes -> "ListNodes ${directory.path}"
        is StartNativeDaemon -> "StartNativeDaemon $abi uid=$clientUid"
        else -> javaClass.simpleName
    }
}
