package com.thapp.gamebooster.ads.backend

import android.content.Context
import com.thapp.gamebooster.BuildConfig
import com.thapp.gamebooster.R
import com.thapp.gamebooster.core.dispatchers.DispatcherProvider
import com.thapp.gamebooster.infrastructure.security.NativeSecurityBridge
import com.thapp.gamebooster.infrastructure.security.PlayIntegrityAdapter
import dagger.hilt.android.qualifiers.ApplicationContext
import java.net.URL
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject

/**
 * HTTP + Play Integrity transport facade for the VIP reward backend.
 * All RSA-2048 receipt signature verification, JSON payload validation, AES-256-GCM vault
 * encryption, and monotonic `CLOCK_BOOTTIME` anchoring execute exclusively in Rust.
 */
@Singleton
class RewardBackend @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val credentials: RewardCredentials,
    private val integrity: PlayIntegrityAdapter,
    private val dispatchers: DispatcherProvider,
    private val http: RewardHttpClient,
) {
    val isConfigured: Boolean
        get() = BuildConfig.REWARDS_API_BASE_URL.startsWith("https://") &&
            (NativeSecurityBridge.hasEmbeddedReceiptKey() ||
                (BuildConfig.DEBUG && BuildConfig.REWARDS_RECEIPT_PUBLIC_KEY.isNotBlank())) &&
            BuildConfig.PLAY_INTEGRITY_CLOUD_PROJECT_NUMBER.toLongOrNull()?.let { it > 0L } == true

    private fun ensureVaultReady() {
        val debugSpki = if (BuildConfig.DEBUG) BuildConfig.REWARDS_RECEIPT_PUBLIC_KEY else null
        NativeSecurityBridge.ensureVipInitialized(context, debugSpki)
    }

    suspend fun restoreCached(): RewardSnapshot? = withContext(dispatchers.io) {
        try {
            ensureVaultReady()
            val expectedSub = NativeSecurityBridge.sha256Base64Url(credentials.bearer())
            val outcome = NativeSecurityBridge.restoreCachedVipReceipt(expectedSub)
            outcome.snapshot?.toRewardSnapshot()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            android.util.Log.w(
                "RewardBackend",
                context.getString(R.string.rewards_message_could_not_verify_the_vip_cache_connect_to_the_network_25),
                error,
            )
            null
        }
    }

    suspend fun readRewardStatus(intentId: String? = null): RewardSnapshot = withContext(dispatchers.io) {
        ensureVaultReady()
        val nonce = NativeSecurityBridge.generateNonceBase64Url()
        val pending = intentId ?: credentials.readPendingIntentId()
        val query = "/v1/status?nonce=$nonce" + (pending?.let { "&intentId=$it" } ?: "")
        val started = NativeSecurityBridge.boottimeMillis()
        ingestVerified(request(query), nonce, started).also { remember(it) }
    }

    suspend fun prepare(): RewardTicket = withContext(dispatchers.io) {
        check(isConfigured) {
            context.getString(R.string.rewards_message_cloudflare_and_play_integrity_require_configuration_liv_26)
        }
        ensureVaultReady()
        val signature = NativeSecurityBridge.verifyApkSignature(context)
        val enforceSignature = signature.isReleaseBuild || !BuildConfig.DEBUG
        if (enforceSignature && (!signature.hasValidSignature || !signature.isExpectedCertificate)) {
            throw RewardServiceException("SIGNATURE_MISMATCH", describeSignatureFailure(signature))
        }
        val challengeResponse = request("/v1/challenge", JSONObject())
        val challenge = challengeResponse.optString("challenge").takeIf { it.isNotBlank() }
            ?: throw RewardServiceException(
                "INVALID_RESPONSE",
                context.getString(R.string.rewards_message_the_service_did_not_return_valid_authorization_27),
            )
        val token = integrity.requestToken(NativeSecurityBridge.sha256Base64Url(challenge))
        val nonce = NativeSecurityBridge.generateNonceBase64Url()
        val started = NativeSecurityBridge.boottimeMillis()
        val result = request(
            "/v1/prepare",
            JSONObject()
                .put("challenge", challenge)
                .put("integrityToken", token)
                .put("nonce", nonce),
        )
        val id = result.optString("intentId")
        val user = result.optString("userId")
        val envelope = result.optJSONObject("receipt") ?: throw RewardServiceException(
            "INVALID_RECEIPT",
            context.getString(R.string.rewards_message_the_signed_receipt_is_missing_28),
        )
        val snapshot = ingestVerified(envelope, nonce, started)
        val expectedSub = NativeSecurityBridge.sha256Base64Url(credentials.bearer())
        check(
            id.matches(Regex("[0-9a-f-]{36}")) &&
                user == expectedSub &&
                snapshot.pendingIntentId == id,
        ) {
            context.getString(R.string.rewards_message_invalid_authorization_response_29)
        }
        credentials.savePending(id)
        RewardTicket(id, user, snapshot)
    }

    suspend fun markPresenting(ticket: RewardTicket): RewardSnapshot = withContext(dispatchers.io) {
        ensureVaultReady()
        val nonce = NativeSecurityBridge.generateNonceBase64Url()
        val started = NativeSecurityBridge.boottimeMillis()
        ingestVerified(
            request("/v1/present", JSONObject().put("intentId", ticket.intentId).put("nonce", nonce)),
            nonce,
            started,
        ).also { remember(it) }
    }

    suspend fun closePresentation(ticket: RewardTicket): RewardSnapshot = withContext(dispatchers.io) {
        ensureVaultReady()
        val nonce = NativeSecurityBridge.generateNonceBase64Url()
        val started = NativeSecurityBridge.boottimeMillis()
        ingestVerified(
            request("/v1/cancel", JSONObject().put("intentId", ticket.intentId).put("nonce", nonce)),
            nonce,
            started,
        ).also { remember(it) }
    }

    private fun ingestVerified(
        envelope: JSONObject,
        nonce: String,
        startedBoottimeMs: Long,
    ): RewardSnapshot {
        val payloadB64 = try {
            envelope.getString("payload")
        } catch (_: JSONException) {
            throw RewardServiceException(
                "INVALID_RECEIPT",
                context.getString(R.string.rewards_message_the_service_returned_an_incomplete_or_malformed_receipt_33),
            )
        }
        val signatureB64 = try {
            envelope.getString("signature")
        } catch (_: JSONException) {
            throw RewardServiceException(
                "INVALID_RECEIPT",
                context.getString(R.string.rewards_message_the_service_returned_an_incomplete_or_malformed_receipt_33),
            )
        }
        val expectedSub = NativeSecurityBridge.sha256Base64Url(credentials.bearer())
        val outcome = NativeSecurityBridge.ingestSignedVipReceipt(
            payloadB64 = payloadB64,
            signatureB64 = signatureB64,
            expectedSubSha256 = expectedSub,
            expectedNonce = nonce,
            startedBoottimeMs = startedBoottimeMs,
        )
        val verified = outcome.snapshot
            ?: throw RewardServiceException("INVALID_RECEIPT", describeReceiptFailure(outcome.statusCode))
        return verified.toRewardSnapshot()
    }

    private fun NativeSecurityBridge.NativeVipSnapshot.toRewardSnapshot(): RewardSnapshot =
        RewardSnapshot(
            issuedAtMs = issuedAtMs,
            expiresAtMs = expiresAtMs,
            totalAds = totalAds,
            adsToday = adsToday,
            day = day,
            lastGrantMs = lastGrantMs,
            pendingIntentId = pendingIntentId,
            pendingUntilMs = pendingUntilMs,
            intentState = intentState,
            appVerified = appVerified,
            deviceOk = deviceOk,
            anchorElapsedMs = anchorBoottimeMs,
            bootCount = 0,
        )

    private fun describeReceiptFailure(statusCode: Int): String = when (statusCode) {
        NativeSecurityBridge.VIP_ERR_INVALID_SIGNATURE ->
            context.getString(R.string.rewards_message_invalid_reward_signature_35)
        NativeSecurityBridge.VIP_ERR_IDENTITY_MISMATCH ->
            context.getString(R.string.rewards_message_the_reward_response_does_not_match_this_request_36)
        NativeSecurityBridge.VIP_ERR_RESPONSE_TIMEOUT ->
            context.getString(R.string.rewards_message_the_reward_response_timed_out_37)
        NativeSecurityBridge.VIP_ERR_INVALID_ENCODING ->
            context.getString(R.string.rewards_message_the_receipt_has_invalid_encoding_vip_was_not_credited_34)
        else ->
            context.getString(R.string.rewards_message_the_service_returned_an_incomplete_or_malformed_receipt_33)
    }

    private fun describeSignatureFailure(
        signature: NativeSecurityBridge.NativeSignatureVerification,
    ): String = when (signature.reasonCode) {
        NativeSecurityBridge.SIG_REASON_PACKAGE_IDENTITY_MISMATCH ->
            context.getString(
                R.string.device_message_package_identity_mismatch_pkg_1_s_versioncode_2_s_60,
                context.packageName,
                signature.installedVersionCode.toString(),
            )
        NativeSecurityBridge.SIG_REASON_MULTIPLE_SIGNERS ->
            context.getString(R.string.device_message_multiple_unauthorized_apk_signers_detected_61)
        NativeSecurityBridge.SIG_REASON_NO_CONFIGURED_CERT ->
            context.getString(R.string.device_message_this_version_has_no_valid_official_sha_256_fingerprint_62)
        NativeSecurityBridge.SIG_REASON_CERTIFICATE_MISMATCH ->
            context.getString(R.string.device_message_the_apk_sha_256_signature_differs_from_the_configured_o_63)
        NativeSecurityBridge.SIG_REASON_NO_SIGNING_CERT ->
            context.getString(R.string.device_message_no_valid_apk_signing_certificate_found_56)
        else ->
            context.getString(
                R.string.device_message_apk_signature_verification_failed_1_s_65,
                context.getString(R.string.diagnostics_message_unknown_42),
            )
    }

    private fun remember(snapshot: RewardSnapshot) {
        credentials.savePending(snapshot.pendingIntentId)
    }

    private suspend fun request(path: String, body: JSONObject? = null): JSONObject {
        check(isConfigured) { context.getString(R.string.rewards_message_configure_the_rewards_service_first_30) }
        val base = URL(BuildConfig.REWARDS_API_BASE_URL)
        check(
            base.protocol == "https" &&
                base.userInfo == null &&
                base.query == null &&
                base.ref == null &&
                base.path in listOf("", "/"),
        )
        val reply = http.request(base.toString().trimEnd('/') + path, credentials.bearer(), body?.toString())
        val value = try {
            JSONObject(reply.text)
        } catch (_: JSONException) {
            throw RewardServiceException(
                "INVALID_RESPONSE",
                context.getString(R.string.rewards_message_the_rewards_service_returned_an_invalid_response_31),
            )
        }
        if (reply.status !in 200..299) {
            val code = value.optString("error", "SERVICE_UNAVAILABLE")
            throw RewardServiceException(code, messageFor(code))
        }
        return value
    }

    private fun messageFor(code: String): String = when (code) {
        "PENDING_REWARD" -> context.getString(
            R.string.rewards_message_a_reward_is_pending_tap_refresh_to_check_its_status_you_38,
        )
        "DAILY_LIMIT" -> context.getString(
            R.string.rewards_message_you_reached_the_daily_quota_of_24_rewards_or_pending_at_39,
        )
        "VIP_CAP" -> context.getString(R.string.gb3_vip_cap_reached)
        "COOLDOWN", "RATE_LIMIT" -> context.getString(R.string.rewards_message_wait_one_minute_before_trying_again_41)
        "APP_NOT_RECOGNIZED", "PLAY_LICENSE_REQUIRED" -> context.getString(
            R.string.rewards_message_install_or_update_the_official_version_from_google_play_42,
        )
        "DEVICE_INTEGRITY_REQUIRED" -> context.getString(
            R.string.rewards_message_this_device_does_not_meet_the_configured_reward_integri_43,
        )
        "SERVER_CONFIGURATION" -> context.getString(
            R.string.rewards_message_the_developer_needs_to_configure_the_rewards_service_44,
        )
        else -> context.getString(
            R.string.rewards_message_could_not_confirm_the_reward_yet_check_your_connection_45,
        )
    }
}
