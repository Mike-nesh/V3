package com.thapp.gamebooster.infrastructure.security

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.io.FileOutputStream
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Thin JNI bridge into `libgb_vpn_core.so` (Rust `time` and `security` modules).
 * Handles only Android Keystore wrapping of the 32-byte vault KEK; all AES-256-GCM vault
 * cryptography, RSA-2048 receipt verification, APK Signing Block parsing, SNTPv4 networking,
 * and monotonic `CLOCK_BOOTTIME` VIP expiration logic execute exclusively in Rust.
 */
@Suppress("TooManyFunctions")
object NativeSecurityBridge {
    const val TIME_ERR_OK = 0
    const val TIME_ERR_INVALID_INPUT = -1
    const val TIME_ERR_UNREACHABLE = -2
    const val TIME_ERR_CONSENSUS_MISMATCH = -3
    const val TIME_ERR_INVALID_PACKET = -4
    const val TIME_ERR_CRYPTO_FAILURE = -5

    const val VIP_ERR_OK = 0
    const val VIP_ERR_INVALID_INPUT = -1
    const val VIP_ERR_NOT_INITIALIZED = -2
    const val VIP_ERR_MISSING_PUBLIC_KEY = -3
    const val VIP_ERR_INVALID_SIGNATURE = -4
    const val VIP_ERR_IDENTITY_MISMATCH = -5
    const val VIP_ERR_RESPONSE_TIMEOUT = -6
    const val VIP_ERR_POLICY_VIOLATION = -7
    const val VIP_ERR_INVALID_ENCODING = -8
    const val VIP_ERR_MALFORMED_JSON = -9

    const val SOURCE_SYSTEM_UNVERIFIED = 0
    const val SOURCE_RECEIPT_ANCHORED = 1
    const val SOURCE_NTP_ANCHORED = 2

    const val FLAG_CLOCK_TAMPERED = 1L shl 0
    const val FLAG_IS_TRUSTED = 1L shl 1
    const val FLAG_IS_NTP_SYNCED = 1L shl 2

    const val SIG_FLAG_VALID_SIGNATURE = 1 shl 0
    const val SIG_FLAG_EXPECTED_CERT = 1 shl 1
    const val SIG_FLAG_PACKAGE_INTACT = 1 shl 2
    const val SIG_FLAG_MULTIPLE_SIGNERS = 1 shl 3
    const val SIG_FLAG_CONFIGURED_CERT = 1 shl 4
    const val SIG_FLAG_RELEASE_BUILD = 1 shl 5

    const val SIG_REASON_VERIFIED = 0
    const val SIG_REASON_PACKAGE_IDENTITY_MISMATCH = 1
    const val SIG_REASON_MULTIPLE_SIGNERS = 2
    const val SIG_REASON_NO_CONFIGURED_CERT = 3
    const val SIG_REASON_CERTIFICATE_MISMATCH = 4
    const val SIG_REASON_NO_SIGNING_CERT = 5
    const val SIG_REASON_APK_READ_FAILURE = 6

    const val VIP_STATUS_INACTIVE = 0
    const val VIP_STATUS_ACTIVE = 1
    const val VIP_STATUS_EXPIRED = 2

    const val VIP_FLAG_UNLOCKED = 1L shl 0
    const val VIP_FLAG_CLOCK_TRUSTED = 1L shl 1
    const val VIP_FLAG_HAS_RECORD = 1L shl 2
    const val VIP_FLAG_ANCHOR_VALID = 1L shl 3
    const val VIP_FLAG_CLOCK_TAMPERED = 1L shl 4

    const val VIP_MSG_CONNECT_TO_CHECK = 0
    const val VIP_MSG_PENDING_CONFIRMATION = 1
    const val VIP_MSG_REBOOT_RESYNC_REQUIRED = 2
    const val VIP_MSG_ACTIVE = 3
    const val VIP_MSG_EXPIRED = 4
    const val VIP_MSG_INACTIVE = 5
    const val VIP_MSG_CLOCK_TAMPERED = 6

    const val GRANT_ALLOWED = 0
    const val GRANT_DENIED_MAX_REACHED = 1
    const val GRANT_DENIED_COOLDOWN = 2
    const val GRANT_DENIED_DAILY_LIMIT = 3
    const val GRANT_DENIED_UNTRUSTED_CLOCK = 4
    const val GRANT_DENIED_GAME_SESSION_ACTIVE = 5
    const val GRANT_DENIED_PENDING_REWARD = 6

    private const val READ_FIELD_COUNT = 5
    private const val IDX_READ_TIME_MS = 0
    private const val IDX_READ_BOOTTIME_MS = 1
    private const val IDX_READ_SOURCE = 2
    private const val IDX_READ_DRIFT_MS = 3
    private const val IDX_READ_FLAGS = 4

    private const val SYNC_FIELD_COUNT = 4
    private const val IDX_SYNC_NETWORK_MS = 0
    private const val IDX_SYNC_BOOTTIME_MS = 1
    private const val IDX_SYNC_RTT_MS = 2
    private const val IDX_SYNC_CONSENSUS = 3

    private const val SIG_INT_COUNT = 2
    private const val IDX_SIG_FLAGS = 0
    private const val IDX_SIG_REASON = 1

    private const val VIP_SNAPSHOT_FIELD_COUNT = 10
    private const val IDX_SNAP_ISSUED_MS = 0
    private const val IDX_SNAP_EXPIRES_MS = 1
    private const val IDX_SNAP_TOTAL_ADS = 2
    private const val IDX_SNAP_ADS_TODAY = 3
    private const val IDX_SNAP_DAY = 4
    private const val IDX_SNAP_LAST_GRANT_MS = 5
    private const val IDX_SNAP_PENDING_UNTIL_MS = 6
    private const val IDX_SNAP_APP_VERIFIED = 7
    private const val IDX_SNAP_DEVICE_OK = 8
    private const val IDX_SNAP_ANCHOR_BOOT_MS = 9

    private const val VIP_STATE_FIELD_COUNT = 9
    private const val IDX_STATE_STATUS = 0
    private const val IDX_STATE_EXPIRES_MS = 1
    private const val IDX_STATE_REMAINING_MS = 2
    private const val IDX_STATE_TOTAL_ADS = 3
    private const val IDX_STATE_ADS_TODAY = 4
    private const val IDX_STATE_MAX_ADS = 5
    private const val IDX_STATE_COOLDOWN_SECS = 6
    private const val IDX_STATE_FLAGS = 7
    private const val IDX_STATE_MESSAGE = 8

    private const val VIP_GRANT_FIELD_COUNT = 6
    private const val IDX_GRANT_VERDICT = 0
    private const val IDX_GRANT_PRIMARY_MS = 1
    private const val IDX_GRANT_ADDED_MS = 2
    private const val IDX_GRANT_UPDATED_TODAY = 3
    private const val IDX_GRANT_DAY_INDEX = 4
    private const val IDX_GRANT_MAX_PER_DAY = 5

    private const val VIP_VAULT_DIR_NAME = "gb_vip_rust_vault_v2"
    private const val VIP_KEK_FILE_NAME = "kek.wrapped"
    private const val VIP_KEYSTORE_ALIAS = "gb_vip_rust_vault_kek_v2"
    private const val VAULT_KEK_LEN = 32
    private const val KEK_IV_LEN = 12
    private const val GCM_TAG_BITS = 128
    private const val GCM_TAG_BYTES = 16
    private const val AES_KEY_BITS = 256
    private const val DEFAULT_MAX_ADS_PER_DAY = 12
    private val VIP_KEK_AAD = "com.thapp.gamebooster/vip-rust-kek-v2".encodeToByteArray()

    data class NativeClockReading(
        val timeMillis: Long,
        val boottimeMillis: Long,
        val sourceCode: Int,
        val systemClockDriftMillis: Long,
        val isClockTampered: Boolean,
        val isTrusted: Boolean,
        val isNtpSynchronized: Boolean,
    )

    data class NativeNtpSyncOutcome(
        val statusCode: Int,
        val serverHost: String,
        val networkTimeMillis: Long,
        val boottimeMillis: Long,
        val roundTripMillis: Long,
        val consensusCount: Int,
    ) {
        val isSuccess: Boolean get() = statusCode == TIME_ERR_OK
    }

    data class NativeSignatureVerification(
        val hasValidSignature: Boolean,
        val isExpectedCertificate: Boolean,
        val isPackageIdentityIntact: Boolean,
        val hasMultipleSigners: Boolean,
        val hasConfiguredCertificate: Boolean,
        val isReleaseBuild: Boolean,
        val sha256Fingerprint: String?,
        val reasonCode: Int,
        val installedVersionCode: Long,
    )

    data class NativeVipSnapshot(
        val issuedAtMs: Long,
        val expiresAtMs: Long,
        val totalAds: Int,
        val adsToday: Int,
        val day: Long,
        val lastGrantMs: Long,
        val pendingIntentId: String?,
        val pendingUntilMs: Long,
        val intentState: String,
        val appVerified: Boolean,
        val deviceOk: Boolean,
        val anchorBoottimeMs: Long,
    )

    data class NativeVipIngestResult(
        val statusCode: Int,
        val snapshot: NativeVipSnapshot?,
    )

    data class NativeVipStateEvaluation(
        val statusCode: Int,
        val expiresAtMs: Long,
        val remainingMs: Long,
        val totalAds: Int,
        val adsToday: Int,
        val maxAdsPerDay: Int,
        val cooldownRemainingSecs: Int,
        val isUnlocked: Boolean,
        val isClockTrusted: Boolean,
        val hasRecord: Boolean,
        val isAnchorValid: Boolean,
        val isClockTampered: Boolean,
        val messageCode: Int,
    )

    data class NativeVipGrantDecision(
        val verdictCode: Int,
        val primaryValueMs: Long,
        val addedMs: Long,
        val updatedAdsToday: Int,
        val currentDayIndex: Long,
        val maxAdsPerDay: Int,
    )

    @JvmField
    val isAvailable: Boolean = runCatching {
        System.loadLibrary("gb_vpn_core")
        true
    }.getOrDefault(false)

    private val vipInitLock = Any()
    @Volatile private var vipInitialized = false

    private class ThreadBuffers {
        val readFields = LongArray(READ_FIELD_COUNT)
        val syncFields = LongArray(SYNC_FIELD_COUNT)
        val vipStateFields = LongArray(VIP_STATE_FIELD_COUNT)
        val vipGrantFields = LongArray(VIP_GRANT_FIELD_COUNT)
        val hostSlot = arrayOfNulls<String>(1)
    }

    private val buffers = ThreadLocal.withInitial { ThreadBuffers() }

    fun boottimeMillis(): Long = if (isAvailable) nativeBoottimeMs() else -1L

    fun wallClockMillis(): Long = if (isAvailable) nativeWallMs() else System.currentTimeMillis()

    fun kernelBootId(): String = if (isAvailable) nativeKernelBootId() else ""

    fun isClockSynchronized(): Boolean = isAvailable && nativeIsSynchronized()

    fun isNtpSynchronized(): Boolean = isAvailable && nativeIsNtpSynchronized()

    fun isReleaseBuild(): Boolean = isAvailable && nativeIsReleaseBuild()

    fun hasEmbeddedReceiptKey(): Boolean = isAvailable && nativeHasEmbeddedReceiptKey()

    fun isVipUnlocked(): Boolean = isAvailable && nativeVipIsUnlocked()

    fun sha256Base64Url(text: String): String {
        check(isAvailable) { "Native security library libgb_vpn_core is unavailable." }
        return nativeSha256Base64Url(text.encodeToByteArray())
            ?: error("Native SHA-256 computation failed.")
    }

    fun generateNonceBase64Url(): String {
        check(isAvailable) { "Native security library libgb_vpn_core is unavailable." }
        return nativeGenerateNonceBase64Url()
            ?: error("Native CSPRNG nonce generation failed.")
    }

    fun ensureVipInitialized(context: Context, debugPublicKeyB64: String?): Boolean {
        if (vipInitialized) return true
        if (!isAvailable) return false
        return synchronized(vipInitLock) {
            if (vipInitialized) return@synchronized true
            val vaultDir = File(context.noBackupFilesDir, VIP_VAULT_DIR_NAME)
            if (!vaultDir.isDirectory && !vaultDir.mkdirs()) return@synchronized false
            val kek = runCatching { loadOrCreateVaultKek(File(vaultDir, VIP_KEK_FILE_NAME)) }.getOrNull()
                ?: return@synchronized false
            try {
                val debugSpkiBytes = debugPublicKeyB64?.takeIf(String::isNotBlank)?.encodeToByteArray()
                val rc = nativeVipInit(
                    vaultDirUtf8 = vaultDir.absolutePath.encodeToByteArray(),
                    kek = kek,
                    debugSpkiUtf8 = debugSpkiBytes,
                )
                vipInitialized = rc == VIP_ERR_OK
                vipInitialized
            } finally {
                kek.fill(0)
            }
        }
    }

    fun restoreCachedVipReceipt(expectedSubSha256: String): NativeVipIngestResult {
        if (!isAvailable || expectedSubSha256.isBlank()) {
            return NativeVipIngestResult(VIP_ERR_NOT_INITIALIZED, null)
        }
        val outFound = BooleanArray(1)
        val outFields = LongArray(VIP_SNAPSHOT_FIELD_COUNT)
        val outStrings = arrayOfNulls<String>(2)
        val rc = nativeVipRestoreCached(
            expectedSubUtf8 = expectedSubSha256.encodeToByteArray(),
            outFound = outFound,
            outFields = outFields,
            outStrings = outStrings,
        )
        if (rc != VIP_ERR_OK || !outFound[0]) {
            return NativeVipIngestResult(rc, null)
        }
        return NativeVipIngestResult(VIP_ERR_OK, unpackVipSnapshot(outFields, outStrings))
    }

    fun ingestSignedVipReceipt(
        payloadB64: String,
        signatureB64: String,
        expectedSubSha256: String,
        expectedNonce: String,
        startedBoottimeMs: Long,
    ): NativeVipIngestResult {
        if (!isAvailable) {
            return NativeVipIngestResult(VIP_ERR_NOT_INITIALIZED, null)
        }
        val outFields = LongArray(VIP_SNAPSHOT_FIELD_COUNT)
        val outStrings = arrayOfNulls<String>(2)
        val rc = nativeVipIngestReceipt(
            payloadB64Utf8 = payloadB64.encodeToByteArray(),
            sigB64Utf8 = signatureB64.encodeToByteArray(),
            expectedSubUtf8 = expectedSubSha256.encodeToByteArray(),
            expectedNonceUtf8 = expectedNonce.encodeToByteArray(),
            startedBoottimeMs = startedBoottimeMs,
            outFields = outFields,
            outStrings = outStrings,
        )
        if (rc != VIP_ERR_OK) {
            return NativeVipIngestResult(rc, null)
        }
        return NativeVipIngestResult(VIP_ERR_OK, unpackVipSnapshot(outFields, outStrings))
    }

    fun evaluateVipState(backendConfigured: Boolean): NativeVipStateEvaluation {
        if (!isAvailable) {
            return emptyVipStateEvaluation()
        }
        val tls = buffers.get()!!
        val rc = nativeVipEvaluateState(backendConfigured, tls.vipStateFields)
        if (rc != VIP_ERR_OK) {
            return emptyVipStateEvaluation()
        }
        val f = tls.vipStateFields
        val flags = f[IDX_STATE_FLAGS]
        return NativeVipStateEvaluation(
            statusCode = f[IDX_STATE_STATUS].toInt(),
            expiresAtMs = f[IDX_STATE_EXPIRES_MS],
            remainingMs = f[IDX_STATE_REMAINING_MS],
            totalAds = f[IDX_STATE_TOTAL_ADS].toInt(),
            adsToday = f[IDX_STATE_ADS_TODAY].toInt(),
            maxAdsPerDay = f[IDX_STATE_MAX_ADS].toInt(),
            cooldownRemainingSecs = f[IDX_STATE_COOLDOWN_SECS].toInt(),
            isUnlocked = (flags and VIP_FLAG_UNLOCKED) != 0L,
            isClockTrusted = (flags and VIP_FLAG_CLOCK_TRUSTED) != 0L,
            hasRecord = (flags and VIP_FLAG_HAS_RECORD) != 0L,
            isAnchorValid = (flags and VIP_FLAG_ANCHOR_VALID) != 0L,
            isClockTampered = (flags and VIP_FLAG_CLOCK_TAMPERED) != 0L,
            messageCode = f[IDX_STATE_MESSAGE].toInt(),
        )
    }

    fun evaluateVipGrant(isGameSessionActive: Boolean): NativeVipGrantDecision {
        if (!isAvailable) {
            return NativeVipGrantDecision(
                verdictCode = GRANT_DENIED_UNTRUSTED_CLOCK,
                primaryValueMs = 0L,
                addedMs = 0L,
                updatedAdsToday = 0,
                currentDayIndex = 0L,
                maxAdsPerDay = DEFAULT_MAX_ADS_PER_DAY,
            )
        }
        val tls = buffers.get()!!
        val rc = nativeVipEvaluateGrant(isGameSessionActive, tls.vipGrantFields)
        if (rc != VIP_ERR_OK) {
            return NativeVipGrantDecision(
                verdictCode = GRANT_DENIED_UNTRUSTED_CLOCK,
                primaryValueMs = 0L,
                addedMs = 0L,
                updatedAdsToday = 0,
                currentDayIndex = 0L,
                maxAdsPerDay = DEFAULT_MAX_ADS_PER_DAY,
            )
        }
        val f = tls.vipGrantFields
        return NativeVipGrantDecision(
            verdictCode = f[IDX_GRANT_VERDICT].toInt(),
            primaryValueMs = f[IDX_GRANT_PRIMARY_MS],
            addedMs = f[IDX_GRANT_ADDED_MS],
            updatedAdsToday = f[IDX_GRANT_UPDATED_TODAY].toInt(),
            currentDayIndex = f[IDX_GRANT_DAY_INDEX],
            maxAdsPerDay = f[IDX_GRANT_MAX_PER_DAY].toInt(),
        )
    }

    fun readNow(): NativeClockReading {
        if (!isAvailable) {
            return unverifiedReading()
        }
        val tls = buffers.get()!!
        val rc = nativeReadNow(tls.readFields)
        if (rc != TIME_ERR_OK) {
            return unverifiedReading()
        }
        val flags = tls.readFields[IDX_READ_FLAGS]
        return NativeClockReading(
            timeMillis = tls.readFields[IDX_READ_TIME_MS],
            boottimeMillis = tls.readFields[IDX_READ_BOOTTIME_MS],
            sourceCode = tls.readFields[IDX_READ_SOURCE].toInt(),
            systemClockDriftMillis = tls.readFields[IDX_READ_DRIFT_MS],
            isClockTampered = (flags and FLAG_CLOCK_TAMPERED) != 0L,
            isTrusted = (flags and FLAG_IS_TRUSTED) != 0L,
            isNtpSynchronized = (flags and FLAG_IS_NTP_SYNCED) != 0L,
        )
    }

    fun syncNtp(servers: List<String>, timeoutMillis: Int): NativeNtpSyncOutcome {
        if (!isAvailable) {
            return failedSyncOutcome(TIME_ERR_UNREACHABLE)
        }
        val tls = buffers.get()!!
        tls.hostSlot[0] = null
        val encodedServers = if (servers.isEmpty()) {
            null
        } else {
            servers.joinToString("\n").encodeToByteArray()
        }
        val rc = nativeSyncNtp(encodedServers, timeoutMillis, tls.syncFields, tls.hostSlot)
        if (rc != TIME_ERR_OK) {
            return failedSyncOutcome(rc)
        }
        return NativeNtpSyncOutcome(
            statusCode = TIME_ERR_OK,
            serverHost = tls.hostSlot[0].orEmpty(),
            networkTimeMillis = tls.syncFields[IDX_SYNC_NETWORK_MS],
            boottimeMillis = tls.syncFields[IDX_SYNC_BOOTTIME_MS],
            roundTripMillis = tls.syncFields[IDX_SYNC_RTT_MS],
            consensusCount = tls.syncFields[IDX_SYNC_CONSENSUS].toInt(),
        )
    }

    fun verifyApkSignature(context: Context): NativeSignatureVerification {
        if (!isAvailable) {
            return failedSignatureVerification(SIG_REASON_APK_READ_FAILURE, -1L)
        }
        val pkgName = context.packageName
        val apkPath = context.applicationInfo?.sourceDir
        val pkgInfo = runCatching { readPackageInfo(context, pkgName) }.getOrNull()
        val versionCode = pkgInfo?.let(::extractVersionCode) ?: -1L
        val firstInstall = pkgInfo?.firstInstallTime ?: 0L
        val lastUpdate = pkgInfo?.lastUpdateTime ?: 0L

        val outInts = IntArray(SIG_INT_COUNT)
        val outSha = arrayOfNulls<String>(1)
        val rc = nativeVerifyApkSignature(
            apkPathUtf8 = apkPath?.takeIf(String::isNotBlank)?.encodeToByteArray(),
            reportedPkgUtf8 = pkgName.encodeToByteArray(),
            installedVersionCode = versionCode,
            firstInstallMs = firstInstall,
            lastUpdateMs = lastUpdate,
            outInts = outInts,
            outShaSlot = outSha,
        )
        if (rc != TIME_ERR_OK) {
            return failedSignatureVerification(SIG_REASON_APK_READ_FAILURE, versionCode)
        }
        val flags = outInts[IDX_SIG_FLAGS]
        return NativeSignatureVerification(
            hasValidSignature = (flags and SIG_FLAG_VALID_SIGNATURE) != 0,
            isExpectedCertificate = (flags and SIG_FLAG_EXPECTED_CERT) != 0,
            isPackageIdentityIntact = (flags and SIG_FLAG_PACKAGE_INTACT) != 0,
            hasMultipleSigners = (flags and SIG_FLAG_MULTIPLE_SIGNERS) != 0,
            hasConfiguredCertificate = (flags and SIG_FLAG_CONFIGURED_CERT) != 0,
            isReleaseBuild = (flags and SIG_FLAG_RELEASE_BUILD) != 0,
            sha256Fingerprint = outSha[0]?.takeIf(String::isNotBlank),
            reasonCode = outInts[IDX_SIG_REASON],
            installedVersionCode = versionCode,
        )
    }

    private fun unpackVipSnapshot(
        fields: LongArray,
        strings: Array<String?>,
    ): NativeVipSnapshot = NativeVipSnapshot(
        issuedAtMs = fields[IDX_SNAP_ISSUED_MS],
        expiresAtMs = fields[IDX_SNAP_EXPIRES_MS],
        totalAds = fields[IDX_SNAP_TOTAL_ADS].toInt(),
        adsToday = fields[IDX_SNAP_ADS_TODAY].toInt(),
        day = fields[IDX_SNAP_DAY],
        lastGrantMs = fields[IDX_SNAP_LAST_GRANT_MS],
        pendingIntentId = strings[0]?.takeIf(String::isNotBlank),
        pendingUntilMs = fields[IDX_SNAP_PENDING_UNTIL_MS],
        intentState = strings[1].orEmpty(),
        appVerified = fields[IDX_SNAP_APP_VERIFIED] == 1L,
        deviceOk = fields[IDX_SNAP_DEVICE_OK] == 1L,
        anchorBoottimeMs = fields[IDX_SNAP_ANCHOR_BOOT_MS],
    )

    private fun loadOrCreateVaultKek(kekFile: File): ByteArray {
        if (kekFile.isFile) {
            val raw = kekFile.readBytes()
            if (raw.size <= KEK_IV_LEN + GCM_TAG_BYTES) {
                throw GeneralSecurityException("Corrupt wrapped VIP vault KEK")
            }
            val iv = raw.copyOfRange(0, KEK_IV_LEN)
            val ct = raw.copyOfRange(KEK_IV_LEN, raw.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, keystoreWrappingKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
            cipher.updateAAD(VIP_KEK_AAD)
            val unwrapped = cipher.doFinal(ct)
            if (unwrapped.size != VAULT_KEK_LEN) {
                unwrapped.fill(0)
                throw GeneralSecurityException("Unexpected unwrapped VIP vault KEK size")
            }
            return unwrapped
        }

        val fresh = ByteArray(VAULT_KEK_LEN)
        SecureRandom().nextBytes(fresh)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, keystoreWrappingKey())
        cipher.updateAAD(VIP_KEK_AAD)
        val encrypted = cipher.doFinal(fresh)
        val iv = cipher.iv
        if (iv == null || iv.size != KEK_IV_LEN) {
            fresh.fill(0)
            throw GeneralSecurityException("Invalid AES-GCM IV generated by Keystore")
        }

        val tmp = File(kekFile.parentFile, ".vip_kek.tmp")
        try {
            FileOutputStream(tmp).use { out ->
                out.write(iv)
                out.write(encrypted)
                out.fd.sync()
            }
            tmp.setReadable(false, false)
            tmp.setReadable(true, true)
            tmp.setWritable(true, true)
            if (!tmp.renameTo(kekFile)) {
                throw GeneralSecurityException("Atomic VIP vault KEK persistence failed")
            }
        } finally {
            if (tmp.exists()) tmp.delete()
        }
        return fresh
    }

    private fun keystoreWrappingKey(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(VIP_KEYSTORE_ALIAS, null) as? SecretKey)?.let { return it }
        val spec = KeyGenParameterSpec.Builder(
            VIP_KEYSTORE_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setKeySize(AES_KEY_BITS)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true)
            .setUserAuthenticationRequired(false)
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            .apply { init(spec) }
            .generateKey()
    }

    private fun readPackageInfo(context: Context, packageName: String): PackageInfo {
        val pm = context.packageManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(packageName, 0)
        }
    }

    private fun extractVersionCode(info: PackageInfo): Long =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        }

    private fun emptyVipStateEvaluation(): NativeVipStateEvaluation = NativeVipStateEvaluation(
        statusCode = VIP_STATUS_INACTIVE,
        expiresAtMs = 0L,
        remainingMs = 0L,
        totalAds = 0,
        adsToday = 0,
        maxAdsPerDay = DEFAULT_MAX_ADS_PER_DAY,
        cooldownRemainingSecs = 0,
        isUnlocked = false,
        isClockTrusted = false,
        hasRecord = false,
        isAnchorValid = false,
        isClockTampered = false,
        messageCode = VIP_MSG_CONNECT_TO_CHECK,
    )

    private fun unverifiedReading(): NativeClockReading = NativeClockReading(
        timeMillis = System.currentTimeMillis(),
        boottimeMillis = -1L,
        sourceCode = SOURCE_SYSTEM_UNVERIFIED,
        systemClockDriftMillis = 0L,
        isClockTampered = true,
        isTrusted = false,
        isNtpSynchronized = false,
    )

    private fun failedSyncOutcome(statusCode: Int): NativeNtpSyncOutcome = NativeNtpSyncOutcome(
        statusCode = statusCode,
        serverHost = "",
        networkTimeMillis = 0L,
        boottimeMillis = 0L,
        roundTripMillis = 0L,
        consensusCount = 0,
    )

    private fun failedSignatureVerification(
        reasonCode: Int,
        versionCode: Long,
    ): NativeSignatureVerification = NativeSignatureVerification(
        hasValidSignature = false,
        isExpectedCertificate = false,
        isPackageIdentityIntact = false,
        hasMultipleSigners = false,
        hasConfiguredCertificate = false,
        isReleaseBuild = isReleaseBuild(),
        sha256Fingerprint = null,
        reasonCode = reasonCode,
        installedVersionCode = versionCode,
    )

    @JvmStatic
    external fun nativeBoottimeMs(): Long

    @JvmStatic
    external fun nativeWallMs(): Long

    @JvmStatic
    external fun nativeReadNow(outFields: LongArray): Int

    @JvmStatic
    external fun nativeSyncNtp(
        serversUtf8: ByteArray?,
        timeoutMs: Int,
        outFields: LongArray,
        outHostSlot: Array<String?>,
    ): Int

    @JvmStatic
    external fun nativeIsSynchronized(): Boolean

    @JvmStatic
    external fun nativeIsNtpSynchronized(): Boolean

    @JvmStatic
    external fun nativeKernelBootId(): String

    @JvmStatic
    external fun nativeVerifyApkSignature(
        apkPathUtf8: ByteArray?,
        reportedPkgUtf8: ByteArray,
        installedVersionCode: Long,
        firstInstallMs: Long,
        lastUpdateMs: Long,
        outInts: IntArray,
        outShaSlot: Array<String?>,
    ): Int

    @JvmStatic
    external fun nativeIsReleaseBuild(): Boolean

    @JvmStatic
    external fun nativeHasEmbeddedReceiptKey(): Boolean

    @JvmStatic
    external fun nativeVipInit(
        vaultDirUtf8: ByteArray,
        kek: ByteArray,
        debugSpkiUtf8: ByteArray?,
    ): Int

    @JvmStatic
    external fun nativeVipRestoreCached(
        expectedSubUtf8: ByteArray,
        outFound: BooleanArray,
        outFields: LongArray,
        outStrings: Array<String?>,
    ): Int

    @Suppress("LongParameterList")
    @JvmStatic
    external fun nativeVipIngestReceipt(
        payloadB64Utf8: ByteArray,
        sigB64Utf8: ByteArray,
        expectedSubUtf8: ByteArray,
        expectedNonceUtf8: ByteArray,
        startedBoottimeMs: Long,
        outFields: LongArray,
        outStrings: Array<String?>,
    ): Int

    @JvmStatic
    external fun nativeVipEvaluateState(
        backendConfigured: Boolean,
        outFields: LongArray,
    ): Int

    @JvmStatic
    external fun nativeVipEvaluateGrant(
        isGameSessionActive: Boolean,
        outFields: LongArray,
    ): Int

    @JvmStatic
    external fun nativeVipIsUnlocked(): Boolean

    @JvmStatic
    external fun nativeSha256Base64Url(inputUtf8: ByteArray): String?

    @JvmStatic
    external fun nativeGenerateNonceBase64Url(): String?
}
