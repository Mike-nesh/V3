package com.thapp.gamebooster.core.command

object ExtendedCatalogSpec {
    const val KEY_WIFI_SCAN_THROTTLE = "wifi_scan_throttle_enabled"
    const val KEY_BLE_SCAN_ALWAYS = "ble_scan_always_enabled"
    const val KEY_AM_CONSTANTS = "activity_manager_constants"
    const val KEY_DEVCFG_MAX_CACHED = "devcfg:activity_manager:max_cached_processes"
    const val KEY_DEVCFG_USE_FREEZER = "devcfg:activity_manager_native_boot:use_freezer"
    const val KEY_CACHED_APPS_FREEZER = "cached_apps_freezer"
    const val KEY_NET_RECOMMENDATIONS = "network_recommendations_enabled"
    const val KEY_NET_SCORING_UI = "network_scoring_ui_enabled"
    const val KEY_UPDATABLE_DRIVER_OPT_IN = "updatable_driver_production_opt_in_apps"
    const val KEY_GAME_DRIVER_OPT_IN = "game_driver_opt_in_apps"
    const val KEY_ADAPTIVE_BATTERY = "adaptive_battery_management_enabled"
    const val KEY_XIAOMI_GPU_TUNER = "GPUTUNER_SWITCH"
    const val KEY_SAMSUNG_ENHANCED_CPU = "sem_enhanced_cpu_responsiveness"
    const val KEY_POINTER_SPEED = "pointer_speed"
    const val KEY_INCREASE_TOUCH = "increase_touch_sensibility"
    const val KEY_SPEED_MODE = "speed_mode"
    const val KEY_POWER_MODE = "power_mode"
    const val KEY_XIAOMI_POWER_PERF = "POWER_PERFORMANCE_MODE_OPEN"
    const val KEY_HIGH_PERF_OPLUS = "high_performance_mode_on"
    const val KEY_THREE_GESTURE_SCREENSHOT = "three_gesture_screenshot"
    const val KEY_ENABLE_THREE_FINGER = "enable_three_finger_screenshot"
    const val KEY_BACK_INSET_LEFT = "back_gesture_inset_scale_left"
    const val KEY_BACK_INSET_RIGHT = "back_gesture_inset_scale_right"
    const val KEY_REFRESH_RATE_MODE = "refresh_rate_mode"
    const val KEY_NAVIGATION_MODE = "navigation_mode"
    const val KEY_SAMSUNG_GAME_AUTO_TEMP = "game_auto_temperature_control"

    const val NODE_SIMPLE_GPU_ACTIVATE = "/sys/module/simple_gpu_algorithm/parameters/simple_gpu_activate"
    const val NODE_MALI_POWER_POLICY = "/sys/class/misc/mali0/device/power_policy"
    const val NODE_LMK_MINFREE = "/sys/module/lowmemorykiller/parameters/minfree"

    val cpuOnlineNodePattern = Regex("/sys/devices/system/cpu/cpu([1-9][0-9]?)/online")
    val thermalTripTempPattern = Regex("/sys/class/thermal/thermal_zone([0-9]{1,3})/trip_point_([0-9]{1,2})_temp")

    val globalKeys = setOf(
        KEY_WIFI_SCAN_THROTTLE,
        KEY_BLE_SCAN_ALWAYS,
        KEY_AM_CONSTANTS,
        KEY_CACHED_APPS_FREEZER,
        KEY_NET_RECOMMENDATIONS,
        KEY_NET_SCORING_UI,
        KEY_UPDATABLE_DRIVER_OPT_IN,
        KEY_GAME_DRIVER_OPT_IN,
        KEY_ADAPTIVE_BATTERY,
        KEY_XIAOMI_GPU_TUNER,
        KEY_SAMSUNG_ENHANCED_CPU,
    )
    val systemKeys = setOf(
        KEY_POINTER_SPEED,
        KEY_INCREASE_TOUCH,
        KEY_SPEED_MODE,
        KEY_POWER_MODE,
        KEY_XIAOMI_POWER_PERF,
        KEY_HIGH_PERF_OPLUS,
        KEY_THREE_GESTURE_SCREENSHOT,
        KEY_ENABLE_THREE_FINGER,
    )
    val secureKeys = setOf(
        KEY_BACK_INSET_LEFT,
        KEY_BACK_INSET_RIGHT,
        KEY_REFRESH_RATE_MODE,
        KEY_NAVIGATION_MODE,
        KEY_SAMSUNG_GAME_AUTO_TEMP,
    )
    val rootNodes = setOf(NODE_SIMPLE_GPU_ACTIVATE, NODE_MALI_POWER_POLICY, NODE_LMK_MINFREE)

    val allSettingKeys = globalKeys + systemKeys + secureKeys + KEY_DEVCFG_MAX_CACHED + KEY_DEVCFG_USE_FREEZER

    private val boolPattern = Regex("[01]")
    private val trueFalseValues = setOf("true", "false")
    private val freezerValues = setOf("enabled", "disabled", "default")
    private val pkgListPattern = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+(,[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+)*$")
    private val lmkMinfreePattern = Regex("^[0-9]{1,7}(,[0-9]{1,7}){5}$")
    private val pointerPattern = Regex("(?:-[1-7]|[0-7])")
    private val floatInsetPattern = Regex("(?:[0-2]\\.[0-9]{1,6}|3\\.0{1,6}|[1-3])")
    private val amConstantsPattern = Regex("[A-Za-z0-9_=.,:/+-]{1,512}")
    private val maxCachedPattern = Regex("(?:[4-9]|[1-5][0-9]|6[0-4])")
    private val oemWordPattern = Regex("[A-Za-z0-9_]{1,24}")
    private val maliPolicyPattern = Regex("[A-Za-z0-9_]{1,64}")
    private val maliActivePolicyPattern = Regex("\\[([A-Za-z0-9_]+)]")
    private val triStateValues = setOf("0", "1", "2")
    private val simpleGpuValues = setOf("0", "1", "Y", "N")
    private const val MIN_TRIP_MILLIDEGREES = 30_000L
    private const val MAX_TRIP_MILLIDEGREES = 90_000L

    fun isDynamicRootNode(key: String): Boolean =
        cpuOnlineNodePattern.matches(key) || thermalTripTempPattern.matches(key)

    fun validKey(key: String): Boolean =
        key in allSettingKeys || key in rootNodes || isDynamicRootNode(key)

    fun isRoot(key: String): Boolean = key in rootNodes || isDynamicRootNode(key)

    fun settingsNamespace(
        key: String,
        system: Set<String> = systemKeys,
        secure: Set<String> = secureKeys,
    ): String = when (key) {
        in system -> "system"
        in secure -> "secure"
        else -> "global"
    }

    fun validValue(key: String, value: String): Boolean = when {
        key in setOf(
            KEY_WIFI_SCAN_THROTTLE,
            KEY_BLE_SCAN_ALWAYS,
            KEY_NET_RECOMMENDATIONS,
            KEY_NET_SCORING_UI,
            KEY_ADAPTIVE_BATTERY,
            KEY_SAMSUNG_ENHANCED_CPU,
            KEY_SAMSUNG_GAME_AUTO_TEMP,
            KEY_XIAOMI_POWER_PERF,
            KEY_INCREASE_TOUCH,
            KEY_HIGH_PERF_OPLUS,
            KEY_THREE_GESTURE_SCREENSHOT,
            KEY_ENABLE_THREE_FINGER,
        ) -> value == "null" || boolPattern.matches(value)
        key == KEY_CACHED_APPS_FREEZER -> value == "null" || value in freezerValues
        key == KEY_DEVCFG_USE_FREEZER || key == KEY_XIAOMI_GPU_TUNER ->
            value == "null" || value in trueFalseValues
        key == KEY_UPDATABLE_DRIVER_OPT_IN || key == KEY_GAME_DRIVER_OPT_IN ->
            value == "null" || value.isEmpty() || (value.length <= 2048 && pkgListPattern.matches(value))
        key == KEY_POINTER_SPEED -> value == "null" || pointerPattern.matches(value)
        key == KEY_BACK_INSET_LEFT || key == KEY_BACK_INSET_RIGHT ->
            value == "null" || (floatInsetPattern.matches(value) && value.toFloatOrNull()?.let { it in 0.1f..3.0f } == true)
        key == KEY_REFRESH_RATE_MODE || key == KEY_NAVIGATION_MODE -> value == "null" || value in triStateValues
        key == KEY_SPEED_MODE || key == KEY_POWER_MODE -> value == "null" || oemWordPattern.matches(value)
        key == KEY_AM_CONSTANTS -> value == "null" || amConstantsPattern.matches(value)
        key == KEY_DEVCFG_MAX_CACHED -> value == "null" || maxCachedPattern.matches(value)
        key == NODE_SIMPLE_GPU_ACTIVATE -> value in simpleGpuValues
        key == NODE_MALI_POWER_POLICY -> value != "null" && maliPolicyPattern.matches(value)
        key == NODE_LMK_MINFREE -> lmkMinfreePattern.matches(value)
        cpuOnlineNodePattern.matches(key) -> value in setOf("0", "1")
        thermalTripTempPattern.matches(key) ->
            value.toLongOrNull()?.let { it in MIN_TRIP_MILLIDEGREES..MAX_TRIP_MILLIDEGREES } == true
        else -> false
    }

    fun normalizeRead(key: String, value: String): String {
        val trimmed = value.trim()
        if ((key == KEY_DEVCFG_MAX_CACHED || key == KEY_DEVCFG_USE_FREEZER) && trimmed.isEmpty()) return "null"
        if (key == NODE_MALI_POWER_POLICY) {
            val active = maliActivePolicyPattern.find(trimmed)?.groupValues?.get(1)
            if (active != null) return active
        }
        return trimmed
    }

    fun readCommand(key: String): String {
        require(validKey(key))
        return when {
            key == KEY_DEVCFG_MAX_CACHED -> "device_config get activity_manager max_cached_processes"
            key == KEY_DEVCFG_USE_FREEZER -> "device_config get activity_manager_native_boot use_freezer"
            key in systemKeys || key in secureKeys || key in globalKeys -> "settings get ${settingsNamespace(key)} $key"
            isRoot(key) -> "cat $key"
            else -> error("Unsupported extended catalog key: $key")
        }
    }

    fun writeCommand(key: String, value: String): String {
        require(validValue(key, value))
        return when {
            key == KEY_DEVCFG_MAX_CACHED && value == "null" ->
                "device_config delete activity_manager max_cached_processes"
            key == KEY_DEVCFG_MAX_CACHED ->
                "device_config put activity_manager max_cached_processes '$value'"
            key == KEY_DEVCFG_USE_FREEZER && value == "null" ->
                "device_config delete activity_manager_native_boot use_freezer"
            key == KEY_DEVCFG_USE_FREEZER ->
                "device_config put activity_manager_native_boot use_freezer '$value'"
            isRoot(key) -> "printf '%s' '$value' > $key"
            value == "null" -> "settings delete ${settingsNamespace(key)} $key"
            else -> "settings put ${settingsNamespace(key)} $key '$value'"
        }
    }
}
