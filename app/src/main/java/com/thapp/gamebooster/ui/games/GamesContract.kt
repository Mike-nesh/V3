package com.thapp.gamebooster.ui.games

import com.thapp.gamebooster.core.mvi.UiEffect
import com.thapp.gamebooster.core.mvi.UiIntent
import com.thapp.gamebooster.core.mvi.UiState
import com.thapp.gamebooster.session.detection.MultiProfileScanner
import com.thapp.gamebooster.session.profile.GameProfile

enum class GameLibraryFilter { ALL, WITH_PROFILE, PROTECTED }

enum class GameLibrarySort { RECENT, NAME }

data class InstalledGame(
    val packageName: String,
    val label: String,
    val isCategorizedAsGame: Boolean,
    val isManuallyAdded: Boolean = false,
    val installedAtMillis: Long = 0L,
)

object GamesContract {

    data class State(
        val isLoading: Boolean = true,
        val isLaunching: Boolean = false,
        val searchQuery: String = "",
        val filter: GameLibraryFilter = GameLibraryFilter.ALL,
        val sort: GameLibrarySort = GameLibrarySort.RECENT,
        val showAddSheet: Boolean = false,
        val addQuery: String = "",
        val packageInput: String = "",
        val hasUsagePermission: Boolean = true,
        val foregroundGamePackage: String? = null,
        val allApps: List<InstalledGame> = emptyList(),
        val displayedGames: List<InstalledGame> = emptyList(),
        val addCandidates: List<InstalledGame> = emptyList(),
        val activeSessionPackage: String? = null,
        val neverOptimizePackages: Set<String> = emptySet(),
        val hiddenPackages: Set<String> = emptySet(),
        val profiles: Map<String, GameProfile> = emptyMap(),
        val lastPlayed: Map<String, Long> = emptyMap(),
        val profileScope: MultiProfileScanner.ProfileScanResult? = null,
        val openProfilePackage: String? = null,
        val deleteProfileTarget: InstalledGame? = null,
    ) : UiState

    sealed interface Intent : UiIntent {
        data object Refresh : Intent
        data class UpdateSearchQuery(val query: String) : Intent
        data class SetFilter(val filter: GameLibraryFilter) : Intent
        data class SetSort(val sort: GameLibrarySort) : Intent
        data object OpenAddSheet : Intent
        data object DismissAddSheet : Intent
        data class UpdateAddQuery(val query: String) : Intent
        data class UpdatePackageInput(val packageName: String) : Intent
        data class AddApp(val packageName: String) : Intent
        data class RemoveManualGame(val packageName: String) : Intent
        data class HideGame(val packageName: String) : Intent
        data class StartSessionAndLaunch(val game: InstalledGame) : Intent
        data class OpenProfile(val game: InstalledGame) : Intent
        data class ProfileShown(val packageName: String) : Intent
        data object ProfileClosed : Intent
        data object StopActiveSession : Intent
        data class SetNeverOptimize(val packageName: String, val enabled: Boolean) : Intent
        data class OpenGame(val packageName: String) : Intent
        data class GameLaunchFailed(val packageName: String) : Intent
        data class RequestDeleteProfile(val game: InstalledGame) : Intent
        data object ConfirmDeleteProfile : Intent
        data object DismissDeleteProfile : Intent
    }

    sealed interface Effect : UiEffect {
        data class LaunchGamePackage(val packageName: String) : Effect
        data class ShowMessage(val text: String) : Effect
    }
}
