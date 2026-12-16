package com.thapp.gamebooster.core.command

internal object LegacyTuningGrammar {
    private val settingsWriteRegex =
        Regex("settings (put|delete) (system|secure|global) ([A-Za-z_]+)(?: '([^']*)')?")
    private val gameModeWriteRegex =
        Regex("cmd game mode ([1-4]) ([A-Za-z0-9_.]+)")
    private val gameOverlayWriteRegex =
        Regex("device_config (put|delete) game_overlay ([A-Za-z0-9_.]+)(?: '([^']*)')?")
    private val maxCachedWriteRegex =
        Regex("device_config (put|delete) activity_manager max_cached_processes(?: '([^']*)')?")
    private val useFreezerWriteRegex =
        Regex("device_config (put|delete) activity_manager_native_boot use_freezer(?: '([^']*)')?")
    private val sysfsWriteRegex =
        Regex("printf '%s' '([^']*)' > ((?:/sys/|/proc/sys/)[A-Za-z0-9_/.:+,-]+)")

    private val rootListCommands = setOf(
        "ls -d /sys/devices/system/cpu/cpufreq/policy*",
        "ls -d /sys/class/devfreq/*",
        "ls -d /sys/class/kgsl/kgsl-3d0/devfreq",
    )
    private val rootExtraReadPaths = setOf(
        "/proc/sys/net/ipv4/tcp_available_congestion_control",
        "/proc/swaps",
    )
    private val cpuAuxReadNodes = setOf(
        "scaling_min_freq",
        "scaling_available_frequencies",
        "scaling_available_governors",
    )
    private val gpuAuxReadNodes = setOf(
        "min_freq",
        "available_frequencies",
        "available_governors",
    )

    private fun hasInvalidChars(command: String): Boolean =
        command.isEmpty() || command.any { it < ' ' || it == '\u007F' }

    fun allowsWrite(command: String, root: Boolean): Boolean = with(TuningSpec) {
        if (hasInvalidChars(command)) return false
        if (SessionDeviceSpec.allowsWrite(command, root)) return true
        val candidates = mutableListOf<Pair<String, String>>()
        settingsWriteRegex.matchEntire(command)?.let {
            val action = it.groupValues[1]
            val namespace = it.groupValues[2]
            val key = it.groupValues[3]
            val hasValue = it.groups[4] != null
            if ((action == "delete") == hasValue || settingsNamespace(key) != namespace) return false
            candidates += key to if (action == "delete") "null" else it.groupValues[4]
        }
        gameModeWriteRegex.matchEntire(command)?.let {
            val pkgName = it.groupValues[2]
            if (PackageNames.valid(pkgName)) {
                candidates += "game:$pkgName" to it.groupValues[1]
            }
        }
        gameOverlayWriteRegex.matchEntire(command)?.let {
            val action = it.groupValues[1]
            val pkgName = it.groupValues[2]
            val hasValue = it.groups[3] != null
            if ((action == "delete") != hasValue && PackageNames.valid(pkgName)) {
                candidates += "overlay:$pkgName" to if (action == "delete") "null" else it.groupValues[3]
            }
        }
        maxCachedWriteRegex.matchEntire(command)?.let {
            val action = it.groupValues[1]
            val hasValue = it.groups[2] != null
            if ((action == "delete") != hasValue) {
                candidates += ExtendedCatalogSpec.KEY_DEVCFG_MAX_CACHED to
                    if (action == "delete") "null" else it.groupValues[2]
            }
        }
        useFreezerWriteRegex.matchEntire(command)?.let {
            val action = it.groupValues[1]
            val hasValue = it.groups[2] != null
            if ((action == "delete") != hasValue) {
                candidates += ExtendedCatalogSpec.KEY_DEVCFG_USE_FREEZER to
                    if (action == "delete") "null" else it.groupValues[2]
            }
        }
        sysfsWriteRegex.matchEntire(command)?.let {
            val path = it.groupValues[2]
            if (!path.contains("..")) {
                candidates += path to it.groupValues[1]
            }
        }
        return candidates.any { (key, value) ->
            isRoot(key) == root && validValue(key, value) && buildWriteCommand(key, value) == command
        }
    }

    fun allowsRead(command: String, root: Boolean): Boolean = with(TuningSpec) {
        if (hasInvalidChars(command)) return false
        if (SessionDeviceSpec.allowsRead(command, root)) return true
        if (root) {
            if (command in rootListCommands) return true
            if (command.startsWith("pidof ")) {
                return PackageNames.valid(command.removePrefix("pidof "))
            }
            if (!command.startsWith("cat ")) return false
            val path = command.removePrefix("cat ")
            if (!path.startsWith("/") || path.contains("..")) return false
            if (path in rootExtraReadPaths) return true
            val base = path.substringBeforeLast('/')
            val name = path.substringAfterLast('/')
            return isRoot(path) && !processScoreKey.matches(path) && validKey(path) && buildReadCommand(path) == command ||
                validKey("$base/scaling_max_freq") && name in cpuAuxReadNodes ||
                validKey("$base/max_freq") && name in gpuAuxReadNodes
        }
        if (command.startsWith("cmd game list-configs ")) {
            return PackageNames.valid(command.removePrefix("cmd game list-configs "))
        }
        val key = when {
            command == ExtendedCatalogSpec.readCommand(ExtendedCatalogSpec.KEY_DEVCFG_MAX_CACHED) ->
                ExtendedCatalogSpec.KEY_DEVCFG_MAX_CACHED
            command == ExtendedCatalogSpec.readCommand(ExtendedCatalogSpec.KEY_DEVCFG_USE_FREEZER) ->
                ExtendedCatalogSpec.KEY_DEVCFG_USE_FREEZER
            command.startsWith("cmd game list-modes ") -> {
                val pkgName = command.removePrefix("cmd game list-modes ")
                if (!PackageNames.valid(pkgName)) return false
                "game:$pkgName"
            }
            command.startsWith("device_config get game_overlay ") -> {
                val pkgName = command.removePrefix("device_config get game_overlay ")
                if (!PackageNames.valid(pkgName)) return false
                "overlay:$pkgName"
            }
            command.startsWith("settings get ") -> command.substringAfterLast(' ')
            else -> return false
        }
        return validKey(key) && !isRoot(key) && buildReadCommand(key) == command
    }
}
