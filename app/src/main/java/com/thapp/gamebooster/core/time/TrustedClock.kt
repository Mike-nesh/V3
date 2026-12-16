package com.thapp.gamebooster.core.time

import com.thapp.gamebooster.R
import com.thapp.gamebooster.core.dispatchers.DispatcherProvider
import com.thapp.gamebooster.infrastructure.security.NativeSecurityBridge
import com.thapp.gamebooster.presentation.AppStrings
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.withContext

enum class ClockTrustSource {
    NTP_ANCHORED,
    RECEIPT_ANCHORED,
    SYSTEM_UNVERIFIED,
}

data class NtpSample(
    val serverHost: String,
    val networkTimeMillis: Long,
    val elapsedRealtimeMillis: Long,
    val roundTripMillis: Long,
    val consensusCount: Int = 1,
)

sealed interface NtpSyncResult {
    data class Success(val sample: NtpSample) : NtpSyncResult
    data class Unavailable(val reason: String) : NtpSyncResult
}

data class TrustedTimeReading(
    val timeMillis: Long,
    val elapsedRealtimeMillis: Long,
    val source: ClockTrustSource,
    val systemClockDriftMillis: Long,
    val isClockTampered: Boolean,
    val isNtpSynchronized: Boolean = source == ClockTrustSource.NTP_ANCHORED && !isClockTampered,
) {
    val isTrusted: Boolean
        get() = (source == ClockTrustSource.NTP_ANCHORED || source == ClockTrustSource.RECEIPT_ANCHORED) &&
            !isClockTampered
}

/**
 * Thin Kotlin facade over the Rust `time` engine (`CLOCK_BOOTTIME`, kernel `boot_id`,
 * multi-server SNTPv4 client, and drift/tamper detection in `libgb_vpn_core.so`).
 */
@Singleton
class TrustedClock @Inject constructor(
    private val strings: AppStrings,
    private val dispatcherProvider: DispatcherProvider,
) {

    suspend fun synchronizeTrustedClock(
        servers: List<String> = emptyList(),
        timeoutMillis: Int = DEFAULT_TIMEOUT_MILLIS,
    ): NtpSyncResult = withContext(dispatcherProvider.io) {
        val outcome = NativeSecurityBridge.syncNtp(servers, timeoutMillis)
        if (outcome.isSuccess) {
            NtpSyncResult.Success(
                NtpSample(
                    serverHost = outcome.serverHost,
                    networkTimeMillis = outcome.networkTimeMillis,
                    elapsedRealtimeMillis = outcome.boottimeMillis,
                    roundTripMillis = outcome.roundTripMillis,
                    consensusCount = outcome.consensusCount,
                ),
            )
        } else {
            val reason = when (outcome.statusCode) {
                NativeSecurityBridge.TIME_ERR_INVALID_INPUT ->
                    strings.get(R.string.lowlevel_message_no_ntp_servers_specified_14)
                NativeSecurityBridge.TIME_ERR_CONSENSUS_MISMATCH ->
                    strings.get(R.string.lowlevel_message_inconsistent_ntp_timestamps_27)
                NativeSecurityBridge.TIME_ERR_INVALID_PACKET ->
                    strings.get(R.string.lowlevel_message_excessive_ntp_offset_check_the_device_clock_28)
                else ->
                    strings.get(R.string.lowlevel_message_ntp_query_failed_for_1_s_15, "ntp")
            }
            NtpSyncResult.Unavailable(reason)
        }
    }

    fun readNow(): TrustedTimeReading {
        val native = NativeSecurityBridge.readNow()
        val source = when (native.sourceCode) {
            NativeSecurityBridge.SOURCE_NTP_ANCHORED -> ClockTrustSource.NTP_ANCHORED
            NativeSecurityBridge.SOURCE_RECEIPT_ANCHORED -> ClockTrustSource.RECEIPT_ANCHORED
            else -> ClockTrustSource.SYSTEM_UNVERIFIED
        }
        return TrustedTimeReading(
            timeMillis = native.timeMillis,
            elapsedRealtimeMillis = native.boottimeMillis,
            source = source,
            systemClockDriftMillis = native.systemClockDriftMillis,
            isClockTampered = native.isClockTampered,
            isNtpSynchronized = native.isNtpSynchronized,
        )
    }

    suspend fun nowTrustedOrSync(): TrustedTimeReading {
        val current = readNow()
        if (current.source == ClockTrustSource.NTP_ANCHORED && current.isTrusted) {
            return current
        }
        synchronizeTrustedClock()
        return readNow()
    }

    fun boottimeMillis(): Long = NativeSecurityBridge.boottimeMillis()

    fun isSynchronized(): Boolean = NativeSecurityBridge.isClockSynchronized()

    fun isNtpSynchronized(): Boolean = NativeSecurityBridge.isNtpSynchronized()

    companion object {
        const val MAX_ALLOWED_DRIFT_MILLIS = 5 * 60 * 1000L
        const val DEFAULT_TIMEOUT_MILLIS = 2_500
    }
}
