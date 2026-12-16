package com.thapp.gamebooster.engines.guard

import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import com.thapp.gamebooster.R
import com.thapp.gamebooster.core.dispatchers.DispatcherProvider
import com.thapp.gamebooster.infrastructure.persistence.NativeGuardTicket
import com.thapp.gamebooster.infrastructure.persistence.NativePersistenceBridge
import com.thapp.gamebooster.presentation.AppStrings
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface PostOptimizeGuardState {
    data object Idle : PostOptimizeGuardState
    data class Active(
        val actionId: String,
        val actionLabel: String,
        val startedAtMillis: Long,
        val deadlineMillis: Long,
        val ticketId: String = actionId,
        val deadlineMonoMillis: Long = 0L,
    ) : PostOptimizeGuardState {
        fun remainingMillis(nowMillis: Long): Long = if (deadlineMonoMillis > 0L) {
            (deadlineMonoMillis - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
        } else {
            (deadlineMillis - nowMillis).coerceAtLeast(0L)
        }
    }

    data class RollbackExecuted(
        val actionId: String,
        val reason: String,
        val executedAtMillis: Long,
    ) : PostOptimizeGuardState

    data class Confirmed(val actionId: String, val confirmedAtMillis: Long) : PostOptimizeGuardState
}

@Singleton
@Suppress("TooGenericExceptionCaught")
class PostOptimizeGuard @Inject constructor(
    @ApplicationContext private val context: Context,
    private val strings: AppStrings,
    private val guardTimer: PostOptimizeGuardTimer,
    dispatcherProvider: DispatcherProvider,
) {
    private val scope = CoroutineScope(SupervisorJob() + dispatcherProvider.default)
    private val guardPath: String = File(context.noBackupFilesDir, GUARD_FILE_NAME).absolutePath
    private val callbacks = linkedMapOf<String, suspend () -> String>()
    private val stateLock = Any()

    private val mutableState = MutableStateFlow<PostOptimizeGuardState>(PostOptimizeGuardState.Idle)
    val state: StateFlow<PostOptimizeGuardState> = mutableState.asStateFlow()
    private val mutablePending = MutableStateFlow<List<PostOptimizeGuardState.Active>>(emptyList())
    val pendingGuards: StateFlow<List<PostOptimizeGuardState.Active>> = mutablePending.asStateFlow()

    init {
        val persisted = runCatching { NativePersistenceBridge.listGuardTickets(guardPath) }
            .getOrDefault(emptyList())
        if (persisted.isNotEmpty()) {
            synchronized(stateLock) {
                publishTickets(persisted, null)
            }
        }
    }

    fun begin(
        actionId: String,
        actionLabel: String,
        onRollback: suspend () -> String,
        windowMillis: Long = DEFAULT_WINDOW_MILLIS,
    ) {
        require(actionId.isNotBlank())
        require(windowMillis in 1L..MAX_WINDOW_MILLIS)
        val nowWall = System.currentTimeMillis()
        val nowMono = SystemClock.elapsedRealtime()
        val ticketId = UUID.randomUUID().toString()
        val nativeTicket = NativeGuardTicket(
            ticketId = ticketId,
            actionId = actionId,
            actionLabel = actionLabel,
            startedMonoMs = nowMono,
            deadlineMonoMs = nowMono + windowMillis,
            startedWallMs = nowWall,
            bootCount = currentBootCount(),
        )
        synchronized(stateLock) {
            val allTickets = NativePersistenceBridge.registerGuardTicket(guardPath, nativeTicket)
            callbacks[ticketId] = onRollback
            publishTickets(allTickets, nativeTicket.toActiveState())
            guardTimer.scheduleRollback(ticketId, windowMillis) { expire(ticketId) }
        }
    }

    private fun expire(ticketId: String) {
        val claimed = synchronized(stateLock) { claimTicketLocked(ticketId) } ?: return
        runRollbackAsync(claimed.first, claimed.second)
    }

    fun confirmPostOptimizeGuard() {
        val ticket = (mutableState.value as? PostOptimizeGuardState.Active)?.ticketId ?: return
        confirmPostOptimizeGuard(ticket)
    }

    fun confirmPostOptimizeGuard(ticketId: String): Boolean = synchronized(stateLock) {
        val (taken, remaining) = runCatching {
            NativePersistenceBridge.takeGuardTicket(guardPath, ticketId)
        }.getOrNull() ?: return@synchronized false
        if (taken == null) return@synchronized false
        callbacks.remove(ticketId)
        guardTimer.confirmGuardTicket(ticketId)
        publishTickets(
            remaining,
            PostOptimizeGuardState.Confirmed(taken.actionId, System.currentTimeMillis()),
        )
        true
    }

    fun revertNow(): Boolean {
        val ticket = (mutableState.value as? PostOptimizeGuardState.Active)?.ticketId ?: return false
        return revertNow(ticket)
    }

    fun revertNow(ticketId: String): Boolean {
        val claimed = synchronized(stateLock) {
            guardTimer.cancelGuardTicket(ticketId)
            claimTicketLocked(ticketId)
        } ?: return false
        runRollbackAsync(claimed.first, claimed.second)
        return true
    }

    fun cancelPostOptimizeGuard() {
        synchronized(stateLock) {
            val removed = runCatching {
                NativePersistenceBridge.clearAllGuardTickets(guardPath)
            }.getOrDefault(emptyList())
            for (ticket in removed) {
                guardTimer.cancelGuardTicket(ticket.ticketId)
                callbacks.remove(ticket.ticketId)
            }
            for (orphanId in callbacks.keys.toList()) {
                guardTimer.cancelGuardTicket(orphanId)
            }
            callbacks.clear()
            publishTickets(emptyList(), null)
        }
    }

    fun reset() = cancelPostOptimizeGuard()

    fun hasPendingTickets(): Boolean = try {
        NativePersistenceBridge.listGuardTickets(guardPath).isNotEmpty()
    } catch (_: Exception) {
        true
    }

    /**
     * Drains any tickets whose monotonic deadline elapsed or that belong to a prior boot
     * (e.g., after LMK termination or unexpected reboot).
     */
    fun drainExpiredPersistedTickets(): List<NativeGuardTicket> = synchronized(stateLock) {
        val (expired, remaining) = runCatching {
            NativePersistenceBridge.drainExpiredGuardTickets(
                path = guardPath,
                nowMonoMs = SystemClock.elapsedRealtime(),
                currentBoot = currentBootCount(),
            )
        }.getOrDefault(emptyList<NativeGuardTicket>() to emptyList())
        for (ticket in expired) {
            guardTimer.cancelGuardTicket(ticket.ticketId)
            callbacks.remove(ticket.ticketId)
        }
        publishTickets(remaining, null)
        expired
    }

    private fun claimTicketLocked(
        ticketId: String,
    ): Pair<NativeGuardTicket, (suspend () -> String)?>? {
        val (taken, remaining) = runCatching {
            NativePersistenceBridge.takeGuardTicket(guardPath, ticketId)
        }.getOrNull() ?: return null
        if (taken == null) return null
        val callback = callbacks.remove(ticketId)
        publishTickets(remaining, null)
        return taken to callback
    }

    private fun runRollbackAsync(
        ticket: NativeGuardTicket,
        rollback: (suspend () -> String)?,
    ) {
        if (rollback == null) return
        scope.launch {
            val result = try {
                strings.get(
                    R.string.policy_message_recovery_callback_completed_verify_the_setting_1_s_17,
                    rollback(),
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (exception: Exception) {
                strings.get(
                    R.string.policy_message_recovery_callback_failed_1_s_manual_review_required_18,
                    exception.message ?: exception.javaClass.simpleName,
                )
            }
            synchronized(stateLock) {
                val remaining = runCatching {
                    NativePersistenceBridge.listGuardTickets(guardPath)
                }.getOrDefault(emptyList())
                publishTickets(
                    remaining,
                    PostOptimizeGuardState.RollbackExecuted(
                        ticket.actionId,
                        result,
                        System.currentTimeMillis(),
                    ),
                )
            }
        }
    }

    private fun publishTickets(
        tickets: List<NativeGuardTicket>,
        event: PostOptimizeGuardState?,
    ) {
        val active = tickets.map { it.toActiveState() }.sortedBy { it.deadlineMonoMillis }
        mutablePending.value = active
        mutableState.value = active.firstOrNull() ?: event ?: PostOptimizeGuardState.Idle
    }

    private fun NativeGuardTicket.toActiveState(): PostOptimizeGuardState.Active {
        val windowMs = (deadlineMonoMs - startedMonoMs).coerceAtLeast(0L)
        return PostOptimizeGuardState.Active(
            actionId = actionId,
            actionLabel = actionLabel,
            startedAtMillis = startedWallMs,
            deadlineMillis = startedWallMs + windowMs,
            ticketId = ticketId,
            deadlineMonoMillis = deadlineMonoMs,
        )
    }

    private fun currentBootCount(): Int =
        Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1)

    companion object {
        const val DEFAULT_WINDOW_MILLIS = 5 * 60 * 1000L
        const val MAX_WINDOW_MILLIS = 24 * 60 * 60 * 1000L
        private const val GUARD_FILE_NAME = "post-optimize-guard.v1"
    }
}
