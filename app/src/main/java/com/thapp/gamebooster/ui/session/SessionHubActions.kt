package com.thapp.gamebooster.ui.session

import com.thapp.gamebooster.R
import com.thapp.gamebooster.session.profile.ActiveProfileBus
import com.thapp.gamebooster.session.profile.GameProfileRepository.ProfileSaveResult
import com.thapp.gamebooster.ui.session.SessionHubContract.Effect
import com.thapp.gamebooster.ui.session.SessionHubContract.Intent
import kotlinx.coroutines.CancellationException

internal suspend fun SessionHubViewModel.selectGame(intent: Intent.SelectGame) {
    when (val result = ActiveProfileBus.selectPackage(intent.packageName, intent.label)) {
        is ProfileSaveResult.Saved -> Unit
        is ProfileSaveResult.Invalid -> showMessage(result.reason)
        is ProfileSaveResult.Failed -> showMessage(result.reason)
        else -> showMessage(context.getString(R.string.profiles_message_could_not_save_the_profile_1))
    }
}

internal suspend fun SessionHubViewModel.launchSelectedGame() {
    val game = currentState.session
    if (!requireGame()) return
    when (runner.launch(game.packageName, game.gameLabel)) {
        LaunchResult.LAUNCHED ->
            showMessage(context.getString(R.string.library_message_game_opened_review_confirmed_settings_on_home_5))
        LaunchResult.LAUNCHED_PLAIN -> showMessage(context.getString(R.string.games_launched_plain))
        LaunchResult.NOT_INSTALLED ->
            showMessage(
                context.getString(R.string.library_message_the_game_is_no_longer_installed_or_cannot_be_opened_4),
            )
        LaunchResult.NEEDS_USAGE_ACCESS -> {
            showMessage(context.getString(
                R.string.library_message_grant_usage_access_in_permissions_to_start_a_recoverabl_3,
            ))
            emitEffect(Effect.OpenUsagePermission)
        }
    }
}

internal suspend fun SessionHubViewModel.runQuickOptimize() {
    val game = currentState.session
    if (!requireGame()) return
    setState {
        copy(optimize = optimize.copy(
            running = true, steps = emptyList(), report = null, notes = emptyList(), restore = null,
        ))
    }
    try {
        runner.optimize(game.packageName, game.gameLabel) { event -> applyOptimizeEvent(event) }
    } finally {
        setState { copy(optimize = optimize.copy(running = false)) }
    }
}

private fun SessionHubViewModel.applyOptimizeEvent(event: OptimizeEvent) {
    when (event) {
        is OptimizeEvent.Blocked -> showMessage(event.message)
        is OptimizeEvent.Planned -> setState { copy(optimize = optimize.copy(steps = event.steps)) }
        is OptimizeEvent.Finished ->
            setState { copy(optimize = optimize.copy(report = event.report, notes = event.notes)) }
        is OptimizeEvent.StepUpdated -> setState {
            val steps = optimize.steps.mapIndexed { index, step ->
                if (index == event.index) {
                    step.copy(status = event.status, outcome = event.outcome, detail = event.detail)
                } else {
                    step
                }
            }
            copy(optimize = optimize.copy(steps = steps))
        }
    }
}

internal suspend fun SessionHubViewModel.setRefreshRate(hz: Int) {
    showMessage(runner.setRefreshRate(hz, currentState.session.packageName).newState)
}

internal suspend fun SessionHubViewModel.stopSession() {
    val finished = coordinator.finish(coordinator.generation.value)
    val pending = coordinator.hasPendingRecovery()
    setState { copy(optimize = optimize.copy(hasPendingRecovery = pending)) }
    showMessage(
        if (finished && !pending) {
            context.getString(R.string.library_message_session_ended_check_recovery_on_home_if_settings_remain_7)
        } else {
            coordinator.recoveryMessage.value
        },
    )
}

@Suppress("TooGenericExceptionCaught")
internal suspend fun SessionHubViewModel.restoreSnapshot() {
    val generation = coordinator.generation.value
    val hadPending = coordinator.hasPendingRecovery()
    val failure = try {
        actions.restoreNormalControls()
        null
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        error
    }
    val finished = coordinator.finish(generation)
    val result = recovery.format(
        hadPending = hadPending,
        finished = finished,
        stillPending = coordinator.hasPendingRecovery(),
        recoveryMessage = coordinator.recoveryMessage.value,
        failure = failure,
    )
    val pending = result.outcome == SessionRecoveryFormatter.Outcome.PENDING
    setState { copy(optimize = optimize.copy(restore = result.report, hasPendingRecovery = pending)) }
    showMessage(result.message)
}
