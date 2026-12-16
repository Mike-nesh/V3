package com.thapp.gamebooster.session.profile

import android.content.Context
import com.thapp.gamebooster.R
import com.thapp.gamebooster.infrastructure.persistence.NativePersistenceBridge
import com.thapp.gamebooster.infrastructure.persistence.NativePersistenceException
import com.thapp.gamebooster.infrastructure.persistence.NativeProfileSnapshot
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

@Singleton
class GameProfileRepository internal constructor(
    private val storePath: String,
    private val text: (Int) -> String,
) {
    private data class Snapshot(
        val profiles: Map<String, GameProfile>,
        val selectedPackage: String?,
    )

    @Inject
    constructor(@ApplicationContext context: Context) : this(
        File(context.filesDir, STORE_FILE_NAME).absolutePath,
        context::getString,
    )

    val defaultProfileName: String get() = text(R.string.profile_default_name)

    private var loadFailure: String? = null
    private var snapshot: Snapshot = try {
        NativePersistenceBridge.loadProfileSnapshot(storePath).toSnapshot()
    } catch (_: Exception) {
        loadFailure = text(
            R.string.profiles_message_could_not_read_the_profiles_the_original_data_was_prese_0,
        )
        Snapshot(emptyMap(), null)
    }

    private val mutableProfiles = MutableStateFlow(snapshot.profiles)
    val profiles: Flow<List<GameProfile>> = mutableProfiles.map { map ->
        map.values.sortedBy { it.displayName.lowercase() }
    }

    @Synchronized
    fun getProfile(packageName: String): GameProfile? = snapshot.profiles[packageName]

    @Synchronized
    fun allProfiles(): List<GameProfile> = snapshot.profiles.values.toList()

    @Synchronized
    fun selectedProfile(): GameProfile? = snapshot.profiles[snapshot.selectedPackage]

    @Synchronized
    fun storageError(): String? = loadFailure

    @Synchronized
    fun getOrCreateProfile(packageName: String, displayName: String): GameProfile {
        snapshot.profiles[packageName]?.let { return it }
        val created = ProfileDefaults.createDefaultProfile(packageName, displayName)
        val result = saveProfile(created)
        check(result is ProfileSaveResult.Saved) {
            when (result) {
                is ProfileSaveResult.Invalid -> result.reason
                is ProfileSaveResult.Failed -> result.reason
                else -> text(R.string.profiles_message_could_not_save_the_profile_1)
            }
        }
        return created
    }

    @Synchronized
    fun saveProfile(profile: GameProfile): ProfileSaveResult {
        loadFailure?.let { return ProfileSaveResult.Failed(it) }
        return try {
            val updated = NativePersistenceBridge.upsertProfile(
                path = storePath,
                profile = profile.toNativeRecord(),
                select = true,
            )
            val next = updated.toSnapshot()
            snapshot = next
            mutableProfiles.value = next.profiles
            ProfileSaveResult.Saved(profile)
        } catch (error: NativePersistenceException) {
            when (error.errorCode) {
                NativePersistenceBridge.ERR_INVALID_PACKAGE ->
                    ProfileSaveResult.Invalid(
                        text(R.string.profiles_message_the_package_name_is_invalid_2),
                    )
                NativePersistenceBridge.ERR_INVALID_DISPLAY_NAME ->
                    ProfileSaveResult.Invalid(
                        text(R.string.profiles_message_the_display_name_cannot_be_empty_3),
                    )
                NativePersistenceBridge.ERR_INVALID_TARGET_FPS ->
                    ProfileSaveResult.Invalid(
                        text(
                            R.string.profiles_message_choose_a_target_fps_between_30_and_240_or_leave_it_unse_4,
                        ),
                    )
                NativePersistenceBridge.ERR_INVALID_REFRESH_RATE ->
                    ProfileSaveResult.Invalid(
                        text(R.string.profiles_message_invalid_display_refresh_rate_5),
                    )
                NativePersistenceBridge.ERR_INVALID_INPUT ->
                    ProfileSaveResult.Invalid(
                        text(R.string.profiles_message_could_not_save_the_profile_1),
                    )
                else ->
                    ProfileSaveResult.Failed(
                        text(
                            R.string.profiles_message_could_not_save_the_profile_the_previous_version_was_pre_6,
                        ),
                    )
            }
        } catch (_: Exception) {
            ProfileSaveResult.Failed(
                text(
                    R.string.profiles_message_could_not_save_the_profile_the_previous_version_was_pre_6,
                ),
            )
        }
    }

    @Synchronized
    fun removeProfile(packageName: String): Boolean {
        if (loadFailure != null || packageName !in snapshot.profiles) return false
        return try {
            val (removed, updated) = NativePersistenceBridge.removeProfile(storePath, packageName)
            if (removed) {
                val next = updated.toSnapshot()
                snapshot = next
                mutableProfiles.value = next.profiles
            }
            removed
        } catch (_: Exception) {
            false
        }
    }

    @Synchronized
    fun recoverDamagedStore(): String {
        check(loadFailure != null) {
            text(R.string.profiles_message_the_profile_store_does_not_need_recovery_7)
        }
        val archivedName = try {
            NativePersistenceBridge.quarantineProfileStore(storePath)
        } catch (error: NativePersistenceException) {
            if (error.errorCode == NativePersistenceBridge.ERR_NOT_FOUND) {
                error(text(R.string.validation_profile_backup_missing))
            }
            throw error
        }
        snapshot = Snapshot(emptyMap(), null)
        loadFailure = null
        mutableProfiles.value = emptyMap()
        return archivedName
    }

    private fun NativeProfileSnapshot.toSnapshot(): Snapshot {
        val map = LinkedHashMap<String, GameProfile>(profiles.size)
        for (record in profiles) {
            val converted = record.toGameProfile()
            map[converted.packageName] = converted
        }
        return Snapshot(profiles = map, selectedPackage = selectedPackage)
    }

    sealed interface ProfileSaveResult {
        data object NotInitialized : ProfileSaveResult
        data class Saved(val profile: GameProfile) : ProfileSaveResult
        data class Invalid(val reason: String) : ProfileSaveResult
        data class Failed(val reason: String) : ProfileSaveResult
    }

    companion object {
        private const val STORE_FILE_NAME = "game_profiles.v1"

        fun encodeProfileToBase64(profile: GameProfile): String =
            NativePersistenceBridge.encodeProfileBase64(profile.toNativeRecord())

        fun decodeProfileFromBase64(encoded: String): GameProfile? =
            NativePersistenceBridge.decodeProfileBase64(encoded)
                ?.let { runCatching { it.toGameProfile() }.getOrNull() }
    }
}
