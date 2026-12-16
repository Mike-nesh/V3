package com.thapp.gamebooster.session.profile

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

const val DEFAULT_PROFILE_PACKAGE_NAME = "com.thapp.gamebooster.default"

fun createDefaultGameProfile(
    packageName: String = DEFAULT_PROFILE_PACKAGE_NAME,
    displayName: String = "",
): GameProfile = ProfileDefaults.createDefaultProfile(packageName, displayName)

object ActiveProfileBus {
    private var repository: GameProfileRepository? = null

    @Synchronized
    fun bindProfileRepository(store: GameProfileRepository) {
        repository = store
        val loaded = store.allProfiles().associateBy { it.packageName }
        mutableSavedMap.value = loaded
        mutableSelected.value = store.selectedProfile() ?: createDefaultGameProfile(displayName = store
            .defaultProfileName)
    }

    private val mutableSelected = MutableStateFlow(createDefaultGameProfile())
    val selectedProfile: StateFlow<GameProfile> = mutableSelected.asStateFlow()

    private val mutableSavedMap = MutableStateFlow<Map<String, GameProfile>>(
        mapOf(DEFAULT_PROFILE_PACKAGE_NAME to mutableSelected.value),
    )
    val savedProfiles: StateFlow<Map<String, GameProfile>> = mutableSavedMap.asStateFlow()

    private val mutableProfileOpenRequest = MutableStateFlow<String?>(null)
    val profileOpenRequest: StateFlow<String?> = mutableProfileOpenRequest.asStateFlow()

    @Synchronized
    fun requestProfileOpen(packageName: String) {
        mutableProfileOpenRequest.value = packageName
    }

    @Synchronized
    fun consumeProfileOpenRequest(packageName: String) {
        if (mutableProfileOpenRequest.value == packageName) mutableProfileOpenRequest.value = null
    }

    @Synchronized
    fun updateSelected(profile: GameProfile) {
        mutableSelected.value = profile
        mutableSavedMap.value = mutableSavedMap.value.toMutableMap().apply {
            put(profile.packageName, profile)
        }
    }

    @Synchronized
    fun selectPackage(packageName: String, displayName: String): GameProfileRepository.ProfileSaveResult {
        val store = repository ?: return GameProfileRepository.ProfileSaveResult.NotInitialized
        val profile = try {
            store.getOrCreateProfile(packageName, displayName)
        } catch (error: IllegalStateException) {
            return GameProfileRepository.ProfileSaveResult.Failed(error.message.orEmpty())
        }
        return saveAndSelect(profile)
    }

    @Synchronized
    fun removeProfile(packageName: String): Boolean {
        val store = repository ?: return false
        if (!store.removeProfile(packageName)) return false
        mutableSavedMap.value = mutableSavedMap.value - packageName
        if (mutableSelected.value.packageName == packageName) {
            mutableSelected.value = store.selectedProfile()
                ?: createDefaultGameProfile(displayName = store.defaultProfileName)
        }
        return true
    }

    @Synchronized
    fun saveAndSelect(profile: GameProfile): GameProfileRepository.ProfileSaveResult {
        val result = repository?.saveProfile(profile)
            ?: GameProfileRepository.ProfileSaveResult.NotInitialized
        if (result is GameProfileRepository.ProfileSaveResult.Saved) {
            updateSelected(result.profile)
        }
        return result
    }
}
