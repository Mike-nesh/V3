@file:Suppress("TooGenericExceptionCaught")

package com.thapp.gamebooster.ui.session

import android.content.Context
import com.thapp.gamebooster.R
import com.thapp.gamebooster.domain.models.compat.AuthorizationMode
import com.thapp.gamebooster.engines.network.PingMeter
import com.thapp.gamebooster.engines.thermal.ThermalEngine
import com.thapp.gamebooster.engines.thermal.ThermalStatusLevel
import com.thapp.gamebooster.monitor.SystemMonitor
import com.thapp.gamebooster.ui.session.SessionHubContract.FpsUnavailable
import com.thapp.gamebooster.ui.session.SessionHubContract.TelemetrySnapshot
import kotlin.math.round
import kotlinx.coroutines.CancellationException

/** Cada lectura devuelve un reductor, para no pisar los campos que escribe el otro bucle (muestra vs. ping). */
internal typealias TelemetryUpdate = (TelemetrySnapshot) -> TelemetrySnapshot

/** Lecturas de telemetria. Se llama siempre desde `Dispatchers.IO` y solo con la pantalla visible. */
internal class SessionTelemetrySampler(
    private val context: Context,
    private val monitor: SystemMonitor,
    private val thermal: ThermalEngine,
    private val pingMeter: PingMeter,
) {
    suspend fun sample(sessionActive: Boolean, mode: AuthorizationMode): TelemetryUpdate {
        monitor.refreshSensors()
        val sample = monitor.captureSnapshot()
        val thermalNow = thermal.readSnapshot()
        val frame = sample.frameRate?.takeIf { it.isReliable }
        val level = thermalNow.thermalStatus
            ?: sample.hardware?.thermalStatus?.let { ThermalStatusLevel.fromAndroid(it) }
        val unavailable = when {
            !sessionActive -> FpsUnavailable.NO_GAME
            mode == AuthorizationMode.NORMAL -> FpsUnavailable.NEEDS_PRIVILEGE
            else -> FpsUnavailable.MEASURING
        }
        val needsPrivilege = monitor.sensorsNeedPrivilege()
        return { current ->
            current.copy(
                fps = frame?.let { round(it.framesPerSecond).toInt() },
                fpsUnavailable = unavailable,
                tempCelsius = sample.battery?.temperatureCelsius ?: thermalNow.batteryTemperatureC,
                thermalStatusRes = level?.labelRes,
                ramFreeMb = sample.memory?.availableBytes?.div(BYTES_PER_MB),
                ramUsedPercent = sample.memory?.usedPercent,
                batteryPercent = sample.battery?.levelPercent,
                batteryCharging = sample.battery?.isCharging == true,
                sensorsNeedPrivilege = needsPrivilege,
                readError = null,
            )
        }
    }

    suspend fun ping(): TelemetryUpdate {
        val average = try {
            pingMeter.measure(PING_HOST, PING_ATTEMPTS, PING_TIMEOUT_MILLIS, PING_PORT)
                .averageMillis?.let { round(it).toLong() }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
        return { current -> current.copy(pingMillis = average, pingFailed = average == null) }
    }

    /** Un fallo de lectura vacia las medidas pero no bloquea nada: se reintenta en el siguiente ciclo. */
    fun failed(error: Exception): TelemetryUpdate = { current ->
        current.copy(
            fps = null,
            tempCelsius = null,
            ramFreeMb = null,
            ramUsedPercent = null,
            readError = context.getString(
                R.string.message_could_not_update_telemetry_will_retry_1_s_19,
                error.message,
            ),
        )
    }

    private companion object {
        const val BYTES_PER_MB = 1024L * 1024L
        const val PING_HOST = "1.1.1.1"
        const val PING_PORT = 443
        const val PING_ATTEMPTS = 2
        const val PING_TIMEOUT_MILLIS = 1500
    }
}
