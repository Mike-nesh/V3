package com.thapp.gamebooster.ui.settings

import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.annotation.StringRes
import androidx.lifecycle.viewModelScope
import com.thapp.gamebooster.R
import kotlinx.coroutines.launch

internal fun SettingsViewModel.reloadWhitelist() {
    val user = neverOptimizeList.getUserWhitelistedPackages()
    val total = (neverOptimizeList.getSystemExemptPackages() + user).size
    val apps = user.map { WhitelistApp(it, appLabel(it)) }.sortedBy { it.label.lowercase() }
    setState {
        copy(
            protectedAppCount = total,
            whitelistApps = apps,
            whitelistCandidates = whitelistCandidates.filter { neverOptimizeList.isAddable(it.packageName) },
        )
    }
}

private fun SettingsViewModel.appLabel(packageName: String): String = runCatching {
    val manager = context.packageManager
    manager.getApplicationLabel(manager.getApplicationInfo(packageName, 0)).toString()
}.getOrDefault(packageName)

internal fun SettingsViewModel.openWhitelistPicker() {
    setState { copy(whitelistPickerOpen = true, whitelistQuery = "", whitelistCandidatesLoading = true) }
    viewModelScope.launch(dispatcherProvider.io) {
        val candidates = launcherPackages()
            .filter { neverOptimizeList.isAddable(it) }
            .map { WhitelistApp(it, appLabel(it)) }
            .sortedBy { it.label.lowercase() }
        setState { copy(whitelistCandidates = candidates, whitelistCandidatesLoading = false) }
    }
}

@Suppress("DEPRECATION")
private fun SettingsViewModel.launcherPackages(): Set<String> {
    val manager = context.packageManager
    val query = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    val resolved = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            manager.queryIntentActivities(query, PackageManager.ResolveInfoFlags.of(0L))
        } else {
            manager.queryIntentActivities(query, 0)
        }
    }.getOrDefault(emptyList())
    return resolved.map { it.activityInfo.packageName }.toSet()
}

internal fun SettingsViewModel.changeWhitelist(@StringRes successMessage: Int?, change: () -> Boolean) {
    if (currentState.whitelistBusy) return
    setState { copy(whitelistBusy = true) }
    viewModelScope.launch(dispatcherProvider.io) {
        val saved = runCatching(change).getOrDefault(false)
        reloadWhitelist()
        setState {
            copy(
                whitelistBusy = false,
                message = when {
                    !saved -> SettingsMessage.Res(R.string.settings_whitelist_save_failed)
                    successMessage != null -> SettingsMessage.Res(successMessage)
                    else -> message
                },
            )
        }
    }
}
