package com.thapp.gamebooster.infrastructure.normal.actions

import android.app.NotificationManager
import android.content.Context
import android.os.Build
import com.thapp.gamebooster.R
import com.thapp.gamebooster.core.operation.OperationId
import com.thapp.gamebooster.core.result.OperationReport
import com.thapp.gamebooster.core.result.VerificationStatus
import com.thapp.gamebooster.engines.dnd.DndEngine
import com.thapp.gamebooster.engines.dnd.DndMode
import com.thapp.gamebooster.engines.dnd.DndResult
import com.thapp.gamebooster.infrastructure.persistence.normal.NormalPreferencesStore
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Normal-mode NotificationManager.Policy controllers for non-priority call filtering (#6)
 * and streamer visual popup suppression (#7), with snapshot, readback verification, and rollback.
 */
@Singleton
class NormalPolicyControllers @Inject constructor(
    @ApplicationContext private val context: Context,
    private val store: NormalPreferencesStore,
    private val dnd: DndEngine,
) {
    suspend fun applyPriorityCallFilter(mode: String?): OperationReport {
        val title = context.getString(R.string.catalog_info_title_call_filter_375)
        val nm = context.getSystemService(NotificationManager::class.java)
            ?: return denied(title, METHOD_CALL_POLICY, context.getString(R.string.legacy_message_notificationmanager_is_unavailable_16), VerificationStatus.FAILED)
        if (!nm.isNotificationPolicyAccessGranted) {
            return denied(title, METHOD_CALL_POLICY, context.getString(R.string.compat_gate_permission), VerificationStatus.AUTHORIZATION_DENIED)
        }
        val sender = if (mode == "contacts") {
            NotificationManager.Policy.PRIORITY_SENDERS_CONTACTS
        } else {
            NotificationManager.Policy.PRIORITY_SENDERS_STARRED
        }
        val before = nm.notificationPolicy
        val beforeFilter = nm.currentInterruptionFilter
        if (!snapshotPolicyIfNeeded(before, beforeFilter)) {
            return denied(title, METHOD_CALL_POLICY, "Snapshot failed", VerificationStatus.FAILED)
        }
        val nextCategories = before.priorityCategories or NotificationManager.Policy.PRIORITY_CATEGORY_CALLS
        val updated = NotificationManager.Policy(
            nextCategories,
            sender,
            before.priorityMessageSenders,
            before.suppressedVisualEffects,
        )
        val applyOk = runCatching {
            nm.setNotificationPolicy(updated)
            true
        }.getOrDefault(false)
        val dndRes = if (applyOk) dnd.enable(DndMode.PRIORITY_ONLY) else DndResult.Failed("Policy update failed")
        val observed = nm.notificationPolicy
        val verified = applyOk &&
            (dndRes is DndResult.Applied || dndRes is DndResult.AlreadyActive) &&
            observed.priorityCallSenders == sender &&
            (observed.priorityCategories and NotificationManager.Policy.PRIORITY_CATEGORY_CALLS) != 0
        if (verified) store.putBooleanAndVerify(KEY_CALL_FILTER_ACTIVE, true)
        return policyReport(
            title = title,
            method = METHOD_CALL_POLICY,
            before = "calls=${senderLabel(before.priorityCallSenders)}, filter=$beforeFilter",
            after = "calls=${senderLabel(observed.priorityCallSenders)}, filter=${nm.currentInterruptionFilter}",
            verified = verified,
        )
    }

    suspend fun applyStreamerPopupSuppression(): OperationReport {
        val title = context.getString(R.string.catalog_info_title_stream_hide_376)
        val nm = context.getSystemService(NotificationManager::class.java)
            ?: return denied(title, METHOD_STREAMER_POLICY, context.getString(R.string.legacy_message_notificationmanager_is_unavailable_16), VerificationStatus.FAILED)
        if (!nm.isNotificationPolicyAccessGranted) {
            return denied(title, METHOD_STREAMER_POLICY, context.getString(R.string.compat_gate_permission), VerificationStatus.AUTHORIZATION_DENIED)
        }
        val before = nm.notificationPolicy
        val beforeFilter = nm.currentInterruptionFilter
        if (!snapshotPolicyIfNeeded(before, beforeFilter)) {
            return denied(title, METHOD_STREAMER_POLICY, "Snapshot failed", VerificationStatus.FAILED)
        }
        val suppressMask = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            NotificationManager.Policy.SUPPRESSED_EFFECT_PEEK or
                NotificationManager.Policy.SUPPRESSED_EFFECT_FULL_SCREEN_INTENT or
                NotificationManager.Policy.SUPPRESSED_EFFECT_LIGHTS
        } else {
            @Suppress("DEPRECATION")
            NotificationManager.Policy.SUPPRESSED_EFFECT_SCREEN_ON
        }
        val updated = NotificationManager.Policy(
            before.priorityCategories,
            before.priorityCallSenders,
            before.priorityMessageSenders,
            before.suppressedVisualEffects or suppressMask,
        )
        val applyOk = runCatching {
            nm.setNotificationPolicy(updated)
            true
        }.getOrDefault(false)
        val dndRes = if (applyOk) dnd.enable(DndMode.PRIORITY_ONLY) else DndResult.Failed("Policy update failed")
        val observed = nm.notificationPolicy
        val verified = applyOk &&
            (dndRes is DndResult.Applied || dndRes is DndResult.AlreadyActive) &&
            (observed.suppressedVisualEffects and suppressMask) == suppressMask
        if (verified) store.putBooleanAndVerify(KEY_STREAMER_HIDE_ACTIVE, true)
        return policyReport(
            title = title,
            method = METHOD_STREAMER_POLICY,
            before = "visualEffects=0x${before.suppressedVisualEffects.toString(16)}",
            after = "visualEffects=0x${observed.suppressedVisualEffects.toString(16)}",
            verified = verified,
        )
    }

    fun hasActionRecovery(action: OperationId): Boolean = when (action) {
        OperationId.BLOQUEO_DE_LLAMADAS_NO_PRIORITARIAS -> store.getBoolean(KEY_CALL_FILTER_ACTIVE, false)
        OperationId.MODO_ESPEJO_PARA_STREAMERS_OCULTAR_POPUPS -> store.getBoolean(KEY_STREAMER_HIDE_ACTIVE, false)
        else -> false
    }

    fun hasPendingControls(): Boolean =
        store.getBoolean(KEY_CALL_FILTER_ACTIVE, false) || store.getBoolean(KEY_STREAMER_HIDE_ACTIVE, false)

    suspend fun restoreAction(action: OperationId): Boolean = when (action) {
        OperationId.BLOQUEO_DE_LLAMADAS_NO_PRIORITARIAS -> restoreSingle(KEY_CALL_FILTER_ACTIVE)
        OperationId.MODO_ESPEJO_PARA_STREAMERS_OCULTAR_POPUPS -> restoreSingle(KEY_STREAMER_HIDE_ACTIVE)
        else -> false
    }

    suspend fun restoreAll(): Boolean {
        if (!hasPendingControls() && !store.getBoolean(KEY_SNAPSHOT_SAVED, false)) return true
        val ok = restoreSavedPolicy()
        if (ok) {
            store.putBooleanAndVerify(KEY_CALL_FILTER_ACTIVE, false)
            store.putBooleanAndVerify(KEY_STREAMER_HIDE_ACTIVE, false)
            clearSnapshot()
        }
        return ok
    }

    private suspend fun restoreSingle(flagKey: String): Boolean {
        if (!store.getBoolean(flagKey, false)) return true
        val otherKey = if (flagKey == KEY_CALL_FILTER_ACTIVE) KEY_STREAMER_HIDE_ACTIVE else KEY_CALL_FILTER_ACTIVE
        val otherStillActive = store.getBoolean(otherKey, false)
        val ok = if (otherStillActive) {
            // Re-apply baseline for the disabled flag while preserving the other flag
            restoreSavedPolicy() && store.putBooleanAndVerify(flagKey, false).also {
                if (it) {
                    if (otherKey == KEY_CALL_FILTER_ACTIVE) applyPriorityCallFilter(null)
                    else applyStreamerPopupSuppression()
                }
            }
        } else {
            restoreSavedPolicy() && store.putBooleanAndVerify(flagKey, false) && clearSnapshot()
        }
        return ok
    }

    private fun snapshotPolicyIfNeeded(policy: NotificationManager.Policy, filter: Int): Boolean {
        if (store.getBoolean(KEY_SNAPSHOT_SAVED, false)) return true
        return store.putIntAndVerify(KEY_PREV_CATS, policy.priorityCategories) &&
            store.putIntAndVerify(KEY_PREV_CALLS, policy.priorityCallSenders) &&
            store.putIntAndVerify(KEY_PREV_MSGS, policy.priorityMessageSenders) &&
            store.putIntAndVerify(KEY_PREV_VISUAL, policy.suppressedVisualEffects) &&
            store.putIntAndVerify(KEY_PREV_FILTER, filter) &&
            store.putBooleanAndVerify(KEY_SNAPSHOT_SAVED, true)
    }

    private suspend fun restoreSavedPolicy(): Boolean {
        if (!store.getBoolean(KEY_SNAPSHOT_SAVED, false)) return true
        val nm = context.getSystemService(NotificationManager::class.java) ?: return false
        if (!nm.isNotificationPolicyAccessGranted) return false
        val saved = NotificationManager.Policy(
            store.getInt(KEY_PREV_CATS, nm.notificationPolicy.priorityCategories),
            store.getInt(KEY_PREV_CALLS, nm.notificationPolicy.priorityCallSenders),
            store.getInt(KEY_PREV_MSGS, nm.notificationPolicy.priorityMessageSenders),
            store.getInt(KEY_PREV_VISUAL, nm.notificationPolicy.suppressedVisualEffects),
        )
        val prevFilter = store.getInt(KEY_PREV_FILTER, NotificationManager.INTERRUPTION_FILTER_ALL)
        val policyOk = runCatching {
            nm.setNotificationPolicy(saved)
            true
        }.getOrDefault(false)
        val filterOk = when (dnd.restore(prevFilter)) {
            is DndResult.Restored, is DndResult.AlreadyActive -> true
            else -> false
        }
        return policyOk && filterOk
    }

    private fun clearSnapshot(): Boolean = listOf(
        KEY_SNAPSHOT_SAVED,
        KEY_PREV_CATS,
        KEY_PREV_CALLS,
        KEY_PREV_MSGS,
        KEY_PREV_VISUAL,
        KEY_PREV_FILTER,
    ).map(store::removeKeyAndVerify).all { it }

    private fun senderLabel(sender: Int): String = when (sender) {
        NotificationManager.Policy.PRIORITY_SENDERS_STARRED -> "starred"
        NotificationManager.Policy.PRIORITY_SENDERS_CONTACTS -> "contacts"
        else -> "anyone"
    }

    private fun policyReport(
        title: String,
        method: String,
        before: String,
        after: String,
        verified: Boolean,
    ) = OperationReport(
        action = title,
        method = method,
        authorizationRequirement = OperationReport.AuthorizationRequirement.NORMAL,
        compatibility = OperationReport.CompatibilityAssessment.SUPPORTED,
        execution = if (verified) OperationReport.ExecutionOutcome.APPLIED else OperationReport.ExecutionOutcome.FAILED,
        verification = if (verified) VerificationStatus.APPLIED_VERIFIED else VerificationStatus.FAILED,
        previousState = before,
        newState = after,
        reversible = verified,
        restoration = null,
        error = null,
    )

    private fun denied(
        title: String,
        method: String,
        reason: String,
        status: VerificationStatus,
    ) = OperationReport.notExecuted(
        action = title,
        method = method,
        reason = reason,
        verificationStatus = status,
    )

    private companion object {
        const val METHOD_CALL_POLICY = "NotificationManager.Policy (priorityCallSenders)"
        const val METHOD_STREAMER_POLICY = "NotificationManager.Policy (suppressedVisualEffects)"
        const val KEY_CALL_FILTER_ACTIVE = "normal_n6_call_filter_active"
        const val KEY_STREAMER_HIDE_ACTIVE = "normal_n7_streamer_hide_active"
        const val KEY_SNAPSHOT_SAVED = "normal_policy_snap_saved"
        const val KEY_PREV_CATS = "normal_policy_prev_cats"
        const val KEY_PREV_CALLS = "normal_policy_prev_calls"
        const val KEY_PREV_MSGS = "normal_policy_prev_msgs"
        const val KEY_PREV_VISUAL = "normal_policy_prev_visual"
        const val KEY_PREV_FILTER = "normal_policy_prev_filter"
    }
}
