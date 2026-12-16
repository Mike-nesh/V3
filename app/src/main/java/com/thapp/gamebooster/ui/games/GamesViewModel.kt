package com.thapp.gamebooster.ui.games
import com.thapp.gamebooster.R

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.createBitmap
import kotlinx.coroutines.CancellationException
import androidx.lifecycle.viewModelScope
import com.thapp.gamebooster.core.dispatchers.DispatcherProvider
import com.thapp.gamebooster.core.mvi.MviViewModel
import com.thapp.gamebooster.engines.whitelist.NeverOptimizeList
import com.thapp.gamebooster.session.GameSessionManager
import com.thapp.gamebooster.session.SessionState
import com.thapp.gamebooster.session.detection.InstalledGamesRepository
import com.thapp.gamebooster.session.detection.MultiProfileScanner
import com.thapp.gamebooster.session.detection.UsageStatsReader
import com.thapp.gamebooster.session.profile.ActiveProfileBus
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.thapp.gamebooster.session.SessionCoordinator
import com.thapp.gamebooster.session.profile.GameProfileRepository

@HiltViewModel
@Suppress("LongParameterList")
class GamesViewModel @Inject constructor(
    @ApplicationContext internal val context: Context,
    internal val coordinator: SessionCoordinator,
    internal val tuning: com.thapp.gamebooster.engines.session.SessionTuningEngine,
    internal val usageStatsReader: UsageStatsReader,
    internal val gameSessionManager: GameSessionManager,
    internal val dispatcherProvider: DispatcherProvider,
    internal val neverOptimize: NeverOptimizeList,
    internal val installedGames: InstalledGamesRepository,
    internal val profileScanner: MultiProfileScanner,
    internal val profileRepository: GameProfileRepository,
) : MviViewModel<GamesContract.State, GamesContract.Intent, GamesContract.Effect>(
    initialState = GamesContract.State(),
) {

    internal val prefs by lazy {
        context.getSharedPreferences(PREFS_MANUAL_GAMES, Context.MODE_PRIVATE)
    }

    private val icons = LruCache<String, ImageBitmap>(ICON_CACHE_ENTRIES)

    init {
        observeActiveSession()
        observeProfiles()
        observeForegroundGame()
        loadGames()
    }

    override fun onIntent(intent: GamesContract.Intent) {
        when (intent) {
            GamesContract.Intent.Refresh -> loadGames()
            is GamesContract.Intent.UpdateSearchQuery -> setState { copy(searchQuery = intent.query).filtered() }
            is GamesContract.Intent.SetFilter -> setState { copy(filter = intent.filter).filtered() }
            is GamesContract.Intent.SetSort -> setState { copy(sort = intent.sort).filtered() }
            GamesContract.Intent.OpenAddSheet ->
                setState { copy(showAddSheet = true, addQuery = "", packageInput = "").filtered() }
            GamesContract.Intent.DismissAddSheet -> setState { copy(showAddSheet = false) }
            is GamesContract.Intent.UpdateAddQuery -> setState { copy(addQuery = intent.query).filtered() }
            is GamesContract.Intent.UpdatePackageInput -> setState { copy(packageInput = intent.packageName) }
            is GamesContract.Intent.AddApp -> addApp(intent.packageName)
            is GamesContract.Intent.RemoveManualGame -> removeManualGame(intent.packageName)
            is GamesContract.Intent.HideGame -> hideGame(intent.packageName)
            is GamesContract.Intent.StartSessionAndLaunch -> startSessionAndLaunch(intent.game)
            is GamesContract.Intent.OpenProfile -> openProfile(intent.game)
            is GamesContract.Intent.ProfileShown -> setState { copy(openProfilePackage = intent.packageName) }
            GamesContract.Intent.ProfileClosed -> setState { copy(openProfilePackage = null) }
            GamesContract.Intent.StopActiveSession -> stopActiveSession()
            is GamesContract.Intent.SetNeverOptimize -> setNeverOptimize(intent.packageName, intent.enabled)
            is GamesContract.Intent.OpenGame -> openGame(intent.packageName)
            is GamesContract.Intent.GameLaunchFailed -> reportLaunchFailure(intent.packageName)
            is GamesContract.Intent.RequestDeleteProfile -> requestDeleteProfile(intent.game)
            GamesContract.Intent.ConfirmDeleteProfile -> confirmDeleteProfile()
            GamesContract.Intent.DismissDeleteProfile -> setState { copy(deleteProfileTarget = null) }
        }
    }

    internal fun showMessage(text: String) = emitEffect(GamesContract.Effect.ShowMessage(text))

    /** Icono de la app, leido en IO y cacheado. `null` si no se puede cargar. */
    suspend fun loadIcon(packageName: String): ImageBitmap? = withContext(dispatcherProvider.io) {
        icons.get(packageName) ?: runCatching {
            val drawable = context.packageManager.getApplicationIcon(packageName)
            val bitmap = createBitmap(ICON_SIZE_PX, ICON_SIZE_PX)
            drawable.setBounds(0, 0, ICON_SIZE_PX, ICON_SIZE_PX)
            drawable.draw(Canvas(bitmap))
            bitmap.asImageBitmap().also { icons.put(packageName, it) }
        }.getOrNull()
    }

    private fun openProfile(game: InstalledGame) {
        viewModelScope.launch(dispatcherProvider.io) {
            if (selectForBoost(game.packageName, game.label)) {
                ActiveProfileBus.requestProfileOpen(game.packageName)
            }
        }
    }

    private fun openGame(packageName: String) {
        viewModelScope.launch(dispatcherProvider.io) { recordPlayed(packageName) }
        emitEffect(GamesContract.Effect.LaunchGamePackage(packageName))
    }

    private fun setNeverOptimize(packageName: String, enabled: Boolean) {
        viewModelScope.launch(dispatcherProvider.io) {
            val saved = runCatching { neverOptimize.updateAndVerify(packageName, enabled) }.getOrDefault(false)
            if (saved) {
                val packages = neverOptimize.getUserWhitelistedPackages()
                setState { copy(neverOptimizePackages = packages).filtered() }
            } else {
                showMessage(context.getString(R.string.games_never_optimize_failed))
            }
        }
    }

    internal fun observeActiveSession() {
        viewModelScope.launch(dispatcherProvider.io) {
            gameSessionManager.sessionState.collectLatest { session ->
                val activePkg = (session as? SessionState.Active)?.packageName
                setState { copy(activeSessionPackage = activePkg) }
            }
        }
    }

    internal fun observeProfiles() {
        viewModelScope.launch(dispatcherProvider.io) {
            profileRepository.profiles.collectLatest { profiles ->
                setState { copy(profiles = profiles.associateBy { it.packageName }).filtered() }
            }
        }
    }

    internal fun observeForegroundGame() {
        viewModelScope.launch(dispatcherProvider.io) {
            uiSubscriptionCount.map { it > 0 }.distinctUntilChanged().collectLatest { visible ->
                while (visible && isActive) {
                    val usageAccess = usageStatsReader.hasUsageAccess()
                    setState { copy(hasUsagePermission = usageAccess) }
                    refreshForegroundGame()
                    detectNewlyInstalledGame()
                    delay(FOREGROUND_POLL_MILLIS)
                }
            }
        }
    }

    internal fun refreshForegroundGame() {
        val foreground = (usageStatsReader.readForegroundPackage() as? UsageStatsReader.ForegroundAppResult.Found)
            ?.packageName
        val game = foreground?.takeIf { pkg ->
            currentState.allApps.any { it.packageName == pkg && it.isCategorizedAsGame }
        }
        if (game != currentState.foregroundGamePackage) setState { copy(foregroundGamePackage = game) }
    }

    private fun detectNewlyInstalledGame() {
        if (currentState.isLoading) return
        val foreground = (usageStatsReader.readForegroundPackage() as? UsageStatsReader.ForegroundAppResult.Found)
            ?.packageName ?: return
        if (currentState.allApps.any { it.packageName == foreground }) return
        if (context.packageManager.getLaunchIntentForPackage(foreground) == null) return
        if (installedGames.findVisibleGame(foreground) != null) loadGames()
    }

    internal fun reportLaunchFailure(packageName: String) {
        val label = currentState.allApps.firstOrNull { it.packageName == packageName }?.label ?: packageName
        showMessage(context.getString(R.string.games_open_failed, label))
    }

    internal fun requestDeleteProfile(game: InstalledGame) {
        if (isSessionBusy(game.packageName)) {
            showMessage(context.getString(R.string.games_delete_profile_busy, game.label))
            return
        }
        setState { copy(deleteProfileTarget = game) }
    }

    internal fun confirmDeleteProfile() {
        val game = currentState.deleteProfileTarget ?: return
        setState { copy(deleteProfileTarget = null) }
        viewModelScope.launch(dispatcherProvider.io) {
            val message = when {
                isSessionBusy(game.packageName) -> context.getString(R.string.games_delete_profile_busy, game.label)
                ActiveProfileBus.removeProfile(game.packageName) ->
                    context.getString(R.string.games_profile_deleted, game.label)
                else -> context.getString(R.string.games_delete_profile_failed, game.label)
            }
            showMessage(message)
        }
    }

    private fun isSessionBusy(packageName: String): Boolean =
        when (val session = gameSessionManager.sessionState.value) {
            is SessionState.Active -> session.packageName == packageName
            is SessionState.Ending -> session.packageName == packageName
            SessionState.Idle -> false
        }

    suspend fun selectForBoost(packageName: String, label: String): Boolean = withContext(dispatcherProvider.io) {
        when (val result = ActiveProfileBus.selectPackage(packageName, label)) {
            GameProfileRepository.ProfileSaveResult.NotInitialized -> {
                showMessage(context.getString(R.string.profiles_not_ready)); false
            }
            is GameProfileRepository.ProfileSaveResult.Saved -> true
            is GameProfileRepository.ProfileSaveResult.Invalid -> {
                showMessage(result.reason); false
            }
            is GameProfileRepository.ProfileSaveResult.Failed -> {
                showMessage(result.reason); false
            }
        }
    }

    private fun startSessionAndLaunch(game: InstalledGame) {
        if (currentState.isLaunching) return
        setState { copy(isLaunching = true) }
        viewModelScope.launch(dispatcherProvider.io) {
            try {
                launchGame(game)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                showMessage(
                    error.message ?: context.getString(
                        R.string.library_message_could_not_open_the_game_session_restoration_was_attempt_6,
                    ),
                )
            } finally {
                setState { copy(isLaunching = false) }
            }
        }
    }

    private suspend fun launchGame(game: InstalledGame) {
        val launch = context.packageManager.getLaunchIntentForPackage(game.packageName)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ?: error(context.getString(R.string.library_message_the_game_is_no_longer_installed_or_cannot_be_opened_4))
        if (neverOptimize.isExempt(game.packageName)) {
            withContext(dispatcherProvider.main) { context.startActivity(launch) }
            recordPlayed(game.packageName)
            showMessage(context.getString(R.string.games_launched_plain))
            return
        }
        check(usageStatsReader.hasUsageAccess()) {
            context.getString(R.string.library_message_grant_usage_access_in_permissions_to_start_a_recoverabl_3)
        }
        if (!selectForBoost(game.packageName, game.label)) return
        coordinator.runSession(game.packageName, game.label) {
            tuning.beginProfile(game.packageName)
            withContext(dispatcherProvider.main) { context.startActivity(launch) }
        }
        recordPlayed(game.packageName)
        setState { copy(activeSessionPackage = game.packageName) }
        showMessage(context.getString(R.string.library_message_game_opened_review_confirmed_settings_on_home_5))
    }

    private fun stopActiveSession() {
        val generation = coordinator.generation.value
        viewModelScope.launch(dispatcherProvider.io) {
            coordinator.finish(generation)
            showMessage(
                context.getString(R.string.library_message_session_ended_check_recovery_on_home_if_settings_remain_7),
            )
        }
    }

    internal companion object {
        const val PREFS_MANUAL_GAMES = "gb_manual_hidden_games"
        const val KEY_MANUAL_PACKAGES = "manual_game_packages"
        const val KEY_HIDDEN_PACKAGES = "hidden_game_packages"
        const val KEY_LAST_PLAYED_PREFIX = "last_played_"
        private const val FOREGROUND_POLL_MILLIS = 5_000L
        private const val ICON_SIZE_PX = 128
        private const val ICON_CACHE_ENTRIES = 64
    }
}
