package com.thapp.gamebooster.ui.games

import android.content.pm.ApplicationInfo
import androidx.core.content.edit
import androidx.lifecycle.viewModelScope
import com.thapp.gamebooster.R
import com.thapp.gamebooster.core.command.PackageNames
import com.thapp.gamebooster.ui.games.GamesViewModel.Companion.KEY_HIDDEN_PACKAGES
import com.thapp.gamebooster.ui.games.GamesViewModel.Companion.KEY_LAST_PLAYED_PREFIX
import com.thapp.gamebooster.ui.games.GamesViewModel.Companion.KEY_MANUAL_PACKAGES
import kotlinx.coroutines.launch

private fun GamesViewModel.readPackages(key: String): Set<String> =
    prefs.getStringSet(key, emptySet()).orEmpty().map { it.trim() }.filter { it.isNotBlank() }.toSet()

private fun GamesViewModel.savePackages(key: String, packages: Set<String>) {
    prefs.edit { putStringSet(key, packages) }
}

private fun GamesViewModel.readLastPlayed(): Map<String, Long> =
    prefs.all.entries
        .filter { it.key.startsWith(KEY_LAST_PLAYED_PREFIX) }
        .mapNotNull { (key, value) -> (value as? Long)?.let { key.removePrefix(KEY_LAST_PLAYED_PREFIX) to it } }
        .toMap()

internal fun GamesViewModel.recordPlayed(packageName: String) {
    val now = System.currentTimeMillis()
    prefs.edit { putLong(KEY_LAST_PLAYED_PREFIX + packageName, now) }
    setState { copy(lastPlayed = lastPlayed + (packageName to now)).filtered() }
}

internal fun GamesViewModel.loadGames() {
    viewModelScope.launch(dispatcherProvider.io) {
        setState { copy(isLoading = true) }
        val manual = readPackages(KEY_MANUAL_PACKAGES)
        val hidden = readPackages(KEY_HIDDEN_PACKAGES)
        val apps = queryLaunchableApps(manual, hidden)
        val whitelist = neverOptimize.getUserWhitelistedPackages()
        val lastPlayed = readLastPlayed()
        val usageAccess = usageStatsReader.hasUsageAccess()
        val scope = profileScanner.currentScope()
        setState {
            copy(
                isLoading = false,
                allApps = apps,
                hiddenPackages = hidden,
                neverOptimizePackages = whitelist,
                lastPlayed = lastPlayed,
                hasUsagePermission = usageAccess,
                profileScope = scope,
            ).filtered()
        }
        refreshForegroundGame()
    }
}

private fun GamesViewModel.queryLaunchableApps(manual: Set<String>, hidden: Set<String>): List<InstalledGame> {
    val pm = context.packageManager
    val games = installedGames.getVisibleGames().map { it.packageName }.toSet()
    val installed = runCatching { pm.getInstalledApplications(0) }.getOrDefault(emptyList())
    // Las apps añadidas a mano pueden no salir en la lista general: se consultan una a una.
    val extra = (manual - installed.map { it.packageName }.toSet())
        .mapNotNull { runCatching { pm.getApplicationInfo(it, 0) }.getOrNull() }
    return (installed + extra)
        .asSequence()
        .filter { it.packageName != context.packageName }
        .filter {
            (it.flags and ApplicationInfo.FLAG_SYSTEM) == 0 ||
                it.packageName in games || it.packageName in manual || it.packageName in hidden
        }
        .filter { pm.getLaunchIntentForPackage(it.packageName) != null }
        .map { info ->
            val name = info.packageName
            InstalledGame(
                packageName = name,
                label = runCatching { info.loadLabel(pm).toString() }.getOrNull()?.ifBlank { null } ?: name,
                isCategorizedAsGame = name in games || name in manual || name in hidden,
                isManuallyAdded = name in manual,
                installedAtMillis = runCatching { pm.getPackageInfo(name, 0).firstInstallTime }.getOrDefault(0L),
            )
        }
        .distinctBy { it.packageName }
        .sortedBy { it.label.lowercase() }
        .toList()
}

/** Recalcula las listas visibles. Es pura para aplicarse dentro de un solo `setState`. */
internal fun GamesContract.State.filtered(): GamesContract.State {
    val games = allApps
        .filter { it.isCategorizedAsGame && it.packageName !in hiddenPackages }
        .filter {
            when (filter) {
                GameLibraryFilter.ALL -> true
                GameLibraryFilter.WITH_PROFILE -> it.packageName in profiles
                GameLibraryFilter.PROTECTED -> it.packageName in neverOptimizePackages
            }
        }
        .filter { it.matches(searchQuery) }
    val byName = compareBy<InstalledGame> { it.label.lowercase() }
    val sorted = when (sort) {
        GameLibrarySort.NAME -> games.sortedWith(byName)
        GameLibrarySort.RECENT -> games.sortedWith(
            compareByDescending<InstalledGame> { lastPlayed[it.packageName] ?: 0L }
                .thenByDescending { it.installedAtMillis }
                .then(byName),
        )
    }
    val candidates = allApps.filter {
        (!it.isCategorizedAsGame || it.packageName in hiddenPackages) && it.matches(addQuery)
    }
    return copy(displayedGames = sorted, addCandidates = candidates)
}

private fun InstalledGame.matches(query: String): Boolean {
    val clean = query.trim()
    return clean.isEmpty() || label.contains(clean, ignoreCase = true) ||
        packageName.contains(clean, ignoreCase = true)
}

internal fun GamesViewModel.hideGame(packageName: String) {
    viewModelScope.launch(dispatcherProvider.io) {
        val updated = readPackages(KEY_HIDDEN_PACKAGES) + packageName
        savePackages(KEY_HIDDEN_PACKAGES, updated)
        setState { copy(hiddenPackages = updated).filtered() }
    }
}

internal fun GamesViewModel.addApp(rawPackageName: String) {
    val packageName = rawPackageName.trim()
    viewModelScope.launch(dispatcherProvider.io) {
        if (!PackageNames.valid(packageName) || packageName == context.packageName ||
            context.packageManager.getLaunchIntentForPackage(packageName) == null
        ) {
            showMessage(
                context.getString(
                    R.string.library_message_no_installed_launchable_app_was_found_for_that_package_0,
                ),
            )
            return@launch
        }
        savePackages(KEY_MANUAL_PACKAGES, readPackages(KEY_MANUAL_PACKAGES) + packageName)
        savePackages(KEY_HIDDEN_PACKAGES, readPackages(KEY_HIDDEN_PACKAGES) - packageName)
        setState { copy(showAddSheet = false, packageInput = "") }
        showMessage(
            context.getString(R.string.library_message_game_app_1_s_added_manually_to_your_library_1, packageName),
        )
        loadGames()
    }
}

internal fun GamesViewModel.removeManualGame(packageName: String) {
    viewModelScope.launch(dispatcherProvider.io) {
        savePackages(KEY_MANUAL_PACKAGES, readPackages(KEY_MANUAL_PACKAGES) - packageName)
        showMessage(context.getString(R.string.library_message_app_1_s_removed_from_the_manual_list_2, packageName))
        loadGames()
    }
}
