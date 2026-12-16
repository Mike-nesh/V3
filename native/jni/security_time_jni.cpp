#include "jni/security_time_jni.hpp"

#include <cstddef>
#include <cstdint>
#include <cstring>
#include <string>
#include <vector>

extern "C" {

std::int64_t gb_time_boottime_ms() noexcept;
std::int64_t gb_time_wall_ms() noexcept;
std::int32_t gb_time_read_now(std::int64_t* out_fields, std::size_t capacity) noexcept;
std::int32_t gb_time_sync_ntp(const std::uint8_t* servers_ptr,
                              std::size_t servers_len,
                              std::int32_t timeout_ms,
                              std::int64_t* out_fields,
                              std::size_t fields_cap,
                              std::uint8_t* out_host,
                              std::size_t host_cap,
                              std::size_t* out_host_len) noexcept;
bool gb_time_is_synchronized() noexcept;
bool gb_time_is_ntp_synchronized() noexcept;
std::int32_t gb_time_boot_id(std::uint8_t* out_buf,
                             std::size_t capacity,
                             std::size_t* out_len) noexcept;

std::int32_t gb_sec_verify_apk_signature(const std::uint8_t* apk_path_ptr,
                                         std::size_t apk_path_len,
                                         const std::uint8_t* reported_pkg_ptr,
                                         std::size_t reported_pkg_len,
                                         std::int64_t installed_version_code,
                                         std::int64_t first_install_ms,
                                         std::int64_t last_update_ms,
                                         std::uint32_t* out_flags,
                                         std::int32_t* out_reason_code,
                                         std::uint8_t* out_sha_buf,
                                         std::size_t sha_cap,
                                         std::size_t* out_sha_len) noexcept;
bool gb_sec_is_release_build() noexcept;
bool gb_sec_has_embedded_receipt_key() noexcept;

std::int32_t gb_vip_init(const std::uint8_t* vault_dir_ptr,
                         std::size_t vault_dir_len,
                         const std::uint8_t* kek_ptr,
                         std::size_t kek_len,
                         const std::uint8_t* debug_spki_ptr,
                         std::size_t debug_spki_len) noexcept;

std::int32_t gb_vip_restore_cached(const std::uint8_t* expected_sub_ptr,
                                   std::size_t expected_sub_len,
                                   bool* out_found,
                                   std::int64_t* out_i64,
                                   std::size_t out_i64_cap,
                                   std::uint8_t* out_pending_buf,
                                   std::size_t pending_cap,
                                   std::size_t* out_pending_len,
                                   std::uint8_t* out_intent_buf,
                                   std::size_t intent_cap,
                                   std::size_t* out_intent_len) noexcept;

std::int32_t gb_vip_ingest_receipt(const std::uint8_t* payload_b64_ptr,
                                   std::size_t payload_b64_len,
                                   const std::uint8_t* sig_b64_ptr,
                                   std::size_t sig_b64_len,
                                   const std::uint8_t* expected_sub_ptr,
                                   std::size_t expected_sub_len,
                                   const std::uint8_t* expected_nonce_ptr,
                                   std::size_t expected_nonce_len,
                                   std::int64_t started_boottime_ms,
                                   std::int64_t* out_i64,
                                   std::size_t out_i64_cap,
                                   std::uint8_t* out_pending_buf,
                                   std::size_t pending_cap,
                                   std::size_t* out_pending_len,
                                   std::uint8_t* out_intent_buf,
                                   std::size_t intent_cap,
                                   std::size_t* out_intent_len) noexcept;

std::int32_t gb_vip_evaluate_state(bool backend_configured,
                                   std::int64_t* out_fields,
                                   std::size_t capacity) noexcept;

std::int32_t gb_vip_evaluate_grant(bool is_game_session_active,
                                   std::int64_t* out_fields,
                                   std::size_t capacity) noexcept;

bool gb_vip_is_unlocked() noexcept;

std::int32_t gb_vip_sha256_b64url(const std::uint8_t* input_ptr,
                                  std::size_t input_len,
                                  std::uint8_t* out_buf,
                                  std::size_t out_cap,
                                  std::size_t* out_len) noexcept;

std::int32_t gb_vip_generate_nonce_b64url(std::uint8_t* out_buf,
                                          std::size_t out_cap,
                                          std::size_t* out_len) noexcept;

}  // extern "C"

namespace {

constexpr std::size_t kTimeReadFieldCount = 5;
constexpr std::size_t kTimeSyncFieldCount = 4;
constexpr std::size_t kSigOutIntCount = 2;
constexpr std::size_t kVipSnapshotFieldCount = 10;
constexpr std::size_t kVipStateFieldCount = 9;
constexpr std::size_t kVipGrantFieldCount = 6;
constexpr std::size_t kVaultKekLen = 32;

constexpr std::size_t kMaxHostBytes = 256;
constexpr std::size_t kMaxBootIdBytes = 64;
constexpr std::size_t kMaxServersBytes = 2048;
constexpr std::size_t kMaxPathBytes = 4096;
constexpr std::size_t kMaxPkgBytes = 256;
constexpr std::size_t kMaxShaColonBytes = 128;
constexpr std::size_t kMaxSpkiB64Bytes = 4096;
constexpr std::size_t kMaxSubBytes = 256;
constexpr std::size_t kMaxNonceBytes = 256;
constexpr std::size_t kMaxPayloadB64Bytes = 16384;
constexpr std::size_t kMaxSigB64Bytes = 4096;
constexpr std::size_t kMaxPendingIdBytes = 64;
constexpr std::size_t kMaxIntentStateBytes = 64;
constexpr std::size_t kMaxHashInputBytes = 65536;
constexpr std::size_t kMaxB64TokenBytes = 128;
constexpr std::int32_t kErrInvalidInput = -1;

void secureZero(std::vector<std::uint8_t>& buf) noexcept {
    volatile std::uint8_t* ptr = buf.data();
    for (std::size_t i = 0; i < buf.size(); ++i) {
        ptr[i] = 0;
    }
    buf.clear();
}

jstring asciiOrUtf8ToJstring(JNIEnv* env, const std::uint8_t* ptr, std::size_t len) noexcept {
    if (len == 0) {
        return env->NewString(nullptr, 0);
    }
    if (ptr == nullptr) {
        return nullptr;
    }
    try {
        std::string safe(reinterpret_cast<const char*>(ptr), len);
        jstring result = env->NewStringUTF(safe.c_str());
        if (env->ExceptionCheck()) {
            env->ExceptionClear();
            return nullptr;
        }
        return result;
    } catch (...) {
        return nullptr;
    }
}

bool readByteArrayBounded(JNIEnv* env,
                          jbyteArray array,
                          std::size_t maxLen,
                          std::vector<std::uint8_t>& out) noexcept {
    out.clear();
    if (array == nullptr) return true;
    const jsize len = env->GetArrayLength(array);
    if (len < 0 || static_cast<std::size_t>(len) > maxLen) {
        return false;
    }
    if (len == 0) return true;
    try {
        out.resize(static_cast<std::size_t>(len));
    } catch (...) {
        return false;
    }
    env->GetByteArrayRegion(array, 0, len, reinterpret_cast<jbyte*>(out.data()));
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        out.clear();
        return false;
    }
    return true;
}

bool writeStringSlot(JNIEnv* env,
                     jobjectArray slots,
                     jsize index,
                     const std::uint8_t* ptr,
                     std::size_t len,
                     bool nullIfEmpty) noexcept {
    if (slots == nullptr || env->GetArrayLength(slots) <= index) return true;
    if (len == 0 && nullIfEmpty) {
        env->SetObjectArrayElement(slots, index, nullptr);
        if (env->ExceptionCheck()) {
            env->ExceptionClear();
            return false;
        }
        return true;
    }
    jstring str = asciiOrUtf8ToJstring(env, ptr, len);
    if (str == nullptr) return false;
    env->SetObjectArrayElement(slots, index, str);
    env->DeleteLocalRef(str);
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        return false;
    }
    return true;
}

jlong nativeBoottimeMs(JNIEnv*, jclass) {
    return static_cast<jlong>(gb_time_boottime_ms());
}

jlong nativeWallMs(JNIEnv*, jclass) {
    return static_cast<jlong>(gb_time_wall_ms());
}

jint nativeReadNow(JNIEnv* env, jclass, jlongArray outFields) {
    if (outFields == nullptr ||
        env->GetArrayLength(outFields) < static_cast<jsize>(kTimeReadFieldCount)) {
        return kErrInvalidInput;
    }
    std::int64_t fields[kTimeReadFieldCount]{};
    const std::int32_t rc = gb_time_read_now(fields, kTimeReadFieldCount);
    if (rc != 0) {
        return static_cast<jint>(rc);
    }
    jlong jfields[kTimeReadFieldCount]{};
    for (std::size_t i = 0; i < kTimeReadFieldCount; ++i) {
        jfields[i] = static_cast<jlong>(fields[i]);
    }
    env->SetLongArrayRegion(outFields, 0, static_cast<jsize>(kTimeReadFieldCount), jfields);
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        return kErrInvalidInput;
    }
    return 0;
}

jint nativeSyncNtp(JNIEnv* env,
                   jclass,
                   jbyteArray serversUtf8,
                   jint timeoutMs,
                   jlongArray outFields,
                   jobjectArray outHostSlot) {
    if (outFields == nullptr ||
        env->GetArrayLength(outFields) < static_cast<jsize>(kTimeSyncFieldCount)) {
        return kErrInvalidInput;
    }

    std::vector<std::uint8_t> serversBuf;
    if (!readByteArrayBounded(env, serversUtf8, kMaxServersBytes, serversBuf)) {
        return kErrInvalidInput;
    }

    std::int64_t fields[kTimeSyncFieldCount]{};
    std::uint8_t hostBuf[kMaxHostBytes]{};
    std::size_t hostLen = 0;

    const std::int32_t rc = gb_time_sync_ntp(
        serversBuf.empty() ? nullptr : serversBuf.data(),
        serversBuf.size(),
        static_cast<std::int32_t>(timeoutMs),
        fields,
        kTimeSyncFieldCount,
        hostBuf,
        kMaxHostBytes,
        &hostLen);

    if (rc != 0) {
        return static_cast<jint>(rc);
    }

    jlong jfields[kTimeSyncFieldCount]{};
    for (std::size_t i = 0; i < kTimeSyncFieldCount; ++i) {
        jfields[i] = static_cast<jlong>(fields[i]);
    }
    env->SetLongArrayRegion(outFields, 0, static_cast<jsize>(kTimeSyncFieldCount), jfields);
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        return kErrInvalidInput;
    }

    if (!writeStringSlot(env, outHostSlot, 0, hostBuf, hostLen, false)) {
        return kErrInvalidInput;
    }
    return 0;
}

jboolean nativeIsSynchronized(JNIEnv*, jclass) {
    return gb_time_is_synchronized() ? JNI_TRUE : JNI_FALSE;
}

jboolean nativeIsNtpSynchronized(JNIEnv*, jclass) {
    return gb_time_is_ntp_synchronized() ? JNI_TRUE : JNI_FALSE;
}

jstring nativeKernelBootId(JNIEnv* env, jclass) {
    std::uint8_t buf[kMaxBootIdBytes]{};
    std::size_t len = 0;
    if (gb_time_boot_id(buf, kMaxBootIdBytes, &len) != 0) {
        return env->NewString(nullptr, 0);
    }
    jstring result = asciiOrUtf8ToJstring(env, buf, len);
    return result != nullptr ? result : env->NewString(nullptr, 0);
}

jint nativeVerifyApkSignature(JNIEnv* env,
                              jclass,
                              jbyteArray apkPathUtf8,
                              jbyteArray reportedPkgUtf8,
                              jlong installedVersionCode,
                              jlong firstInstallMs,
                              jlong lastUpdateMs,
                              jintArray outInts,
                              jobjectArray outShaSlot) {
    if (reportedPkgUtf8 == nullptr || outInts == nullptr ||
        env->GetArrayLength(outInts) < static_cast<jsize>(kSigOutIntCount)) {
        return kErrInvalidInput;
    }

    std::vector<std::uint8_t> pathBuf;
    std::vector<std::uint8_t> pkgBuf;
    if (!readByteArrayBounded(env, apkPathUtf8, kMaxPathBytes, pathBuf) ||
        !readByteArrayBounded(env, reportedPkgUtf8, kMaxPkgBytes, pkgBuf) ||
        pkgBuf.empty()) {
        return kErrInvalidInput;
    }

    std::uint32_t flags = 0;
    std::int32_t reason = 0;
    std::uint8_t shaBuf[kMaxShaColonBytes]{};
    std::size_t shaLen = 0;

    const std::int32_t rc = gb_sec_verify_apk_signature(
        pathBuf.empty() ? nullptr : pathBuf.data(),
        pathBuf.size(),
        pkgBuf.data(),
        pkgBuf.size(),
        static_cast<std::int64_t>(installedVersionCode),
        static_cast<std::int64_t>(firstInstallMs),
        static_cast<std::int64_t>(lastUpdateMs),
        &flags,
        &reason,
        shaBuf,
        kMaxShaColonBytes,
        &shaLen);
    if (rc != 0) {
        return static_cast<jint>(rc);
    }

    const jint results[kSigOutIntCount] = {
        static_cast<jint>(flags),
        static_cast<jint>(reason),
    };
    env->SetIntArrayRegion(outInts, 0, static_cast<jsize>(kSigOutIntCount), results);
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        return kErrInvalidInput;
    }

    if (!writeStringSlot(env, outShaSlot, 0, shaBuf, shaLen, true)) {
        return kErrInvalidInput;
    }
    return 0;
}

jboolean nativeIsReleaseBuild(JNIEnv*, jclass) {
    return gb_sec_is_release_build() ? JNI_TRUE : JNI_FALSE;
}

jboolean nativeHasEmbeddedReceiptKey(JNIEnv*, jclass) {
    return gb_sec_has_embedded_receipt_key() ? JNI_TRUE : JNI_FALSE;
}

jint nativeVipInit(JNIEnv* env,
                   jclass,
                   jbyteArray vaultDirUtf8,
                   jbyteArray kekArray,
                   jbyteArray debugSpkiUtf8) {
    if (vaultDirUtf8 == nullptr || kekArray == nullptr) {
        return kErrInvalidInput;
    }
    std::vector<std::uint8_t> dirBuf;
    std::vector<std::uint8_t> kekBuf;
    std::vector<std::uint8_t> spkiBuf;
    if (!readByteArrayBounded(env, vaultDirUtf8, kMaxPathBytes, dirBuf) ||
        dirBuf.empty() ||
        !readByteArrayBounded(env, kekArray, kVaultKekLen, kekBuf) ||
        kekBuf.size() != kVaultKekLen ||
        !readByteArrayBounded(env, debugSpkiUtf8, kMaxSpkiB64Bytes, spkiBuf)) {
        secureZero(kekBuf);
        return kErrInvalidInput;
    }

    const std::int32_t rc = gb_vip_init(
        dirBuf.data(),
        dirBuf.size(),
        kekBuf.data(),
        kekBuf.size(),
        spkiBuf.empty() ? nullptr : spkiBuf.data(),
        spkiBuf.size());
    secureZero(kekBuf);
    return static_cast<jint>(rc);
}

jint nativeVipRestoreCached(JNIEnv* env,
                            jclass,
                            jbyteArray expectedSubUtf8,
                            jbooleanArray outFound,
                            jlongArray outFields,
                            jobjectArray outStrings) {
    if (expectedSubUtf8 == nullptr || outFound == nullptr || outFields == nullptr ||
        env->GetArrayLength(outFound) < 1 ||
        env->GetArrayLength(outFields) < static_cast<jsize>(kVipSnapshotFieldCount)) {
        return kErrInvalidInput;
    }

    std::vector<std::uint8_t> subBuf;
    if (!readByteArrayBounded(env, expectedSubUtf8, kMaxSubBytes, subBuf) || subBuf.empty()) {
        return kErrInvalidInput;
    }

    bool found = false;
    std::int64_t fields[kVipSnapshotFieldCount]{};
    std::uint8_t pendingBuf[kMaxPendingIdBytes]{};
    std::size_t pendingLen = 0;
    std::uint8_t intentBuf[kMaxIntentStateBytes]{};
    std::size_t intentLen = 0;

    const std::int32_t rc = gb_vip_restore_cached(
        subBuf.data(),
        subBuf.size(),
        &found,
        fields,
        kVipSnapshotFieldCount,
        pendingBuf,
        kMaxPendingIdBytes,
        &pendingLen,
        intentBuf,
        kMaxIntentStateBytes,
        &intentLen);

    const jboolean jFound = (rc == 0 && found) ? JNI_TRUE : JNI_FALSE;
    env->SetBooleanArrayRegion(outFound, 0, 1, &jFound);
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        return kErrInvalidInput;
    }
    if (rc != 0 || !found) {
        return static_cast<jint>(rc);
    }

    jlong jfields[kVipSnapshotFieldCount]{};
    for (std::size_t i = 0; i < kVipSnapshotFieldCount; ++i) {
        jfields[i] = static_cast<jlong>(fields[i]);
    }
    env->SetLongArrayRegion(outFields, 0, static_cast<jsize>(kVipSnapshotFieldCount), jfields);
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        return kErrInvalidInput;
    }
    if (!writeStringSlot(env, outStrings, 0, pendingBuf, pendingLen, true) ||
        !writeStringSlot(env, outStrings, 1, intentBuf, intentLen, false)) {
        return kErrInvalidInput;
    }
    return 0;
}

jint nativeVipIngestReceipt(JNIEnv* env,
                            jclass,
                            jbyteArray payloadB64Utf8,
                            jbyteArray sigB64Utf8,
                            jbyteArray expectedSubUtf8,
                            jbyteArray expectedNonceUtf8,
                            jlong startedBoottimeMs,
                            jlongArray outFields,
                            jobjectArray outStrings) {
    if (payloadB64Utf8 == nullptr || sigB64Utf8 == nullptr ||
        expectedSubUtf8 == nullptr || expectedNonceUtf8 == nullptr ||
        outFields == nullptr ||
        env->GetArrayLength(outFields) < static_cast<jsize>(kVipSnapshotFieldCount)) {
        return kErrInvalidInput;
    }

    std::vector<std::uint8_t> payloadBuf;
    std::vector<std::uint8_t> sigBuf;
    std::vector<std::uint8_t> subBuf;
    std::vector<std::uint8_t> nonceBuf;
    if (!readByteArrayBounded(env, payloadB64Utf8, kMaxPayloadB64Bytes, payloadBuf) ||
        payloadBuf.empty() ||
        !readByteArrayBounded(env, sigB64Utf8, kMaxSigB64Bytes, sigBuf) ||
        sigBuf.empty() ||
        !readByteArrayBounded(env, expectedSubUtf8, kMaxSubBytes, subBuf) ||
        subBuf.empty() ||
        !readByteArrayBounded(env, expectedNonceUtf8, kMaxNonceBytes, nonceBuf) ||
        nonceBuf.empty()) {
        return kErrInvalidInput;
    }

    std::int64_t fields[kVipSnapshotFieldCount]{};
    std::uint8_t pendingBuf[kMaxPendingIdBytes]{};
    std::size_t pendingLen = 0;
    std::uint8_t intentBuf[kMaxIntentStateBytes]{};
    std::size_t intentLen = 0;

    const std::int32_t rc = gb_vip_ingest_receipt(
        payloadBuf.data(),
        payloadBuf.size(),
        sigBuf.data(),
        sigBuf.size(),
        subBuf.data(),
        subBuf.size(),
        nonceBuf.data(),
        nonceBuf.size(),
        static_cast<std::int64_t>(startedBoottimeMs),
        fields,
        kVipSnapshotFieldCount,
        pendingBuf,
        kMaxPendingIdBytes,
        &pendingLen,
        intentBuf,
        kMaxIntentStateBytes,
        &intentLen);
    if (rc != 0) {
        return static_cast<jint>(rc);
    }

    jlong jfields[kVipSnapshotFieldCount]{};
    for (std::size_t i = 0; i < kVipSnapshotFieldCount; ++i) {
        jfields[i] = static_cast<jlong>(fields[i]);
    }
    env->SetLongArrayRegion(outFields, 0, static_cast<jsize>(kVipSnapshotFieldCount), jfields);
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        return kErrInvalidInput;
    }
    if (!writeStringSlot(env, outStrings, 0, pendingBuf, pendingLen, true) ||
        !writeStringSlot(env, outStrings, 1, intentBuf, intentLen, false)) {
        return kErrInvalidInput;
    }
    return 0;
}

jint nativeVipEvaluateState(JNIEnv* env, jclass, jboolean backendConfigured, jlongArray outFields) {
    if (outFields == nullptr ||
        env->GetArrayLength(outFields) < static_cast<jsize>(kVipStateFieldCount)) {
        return kErrInvalidInput;
    }
    std::int64_t fields[kVipStateFieldCount]{};
    const std::int32_t rc =
        gb_vip_evaluate_state(backendConfigured == JNI_TRUE, fields, kVipStateFieldCount);
    if (rc != 0) {
        return static_cast<jint>(rc);
    }
    jlong jfields[kVipStateFieldCount]{};
    for (std::size_t i = 0; i < kVipStateFieldCount; ++i) {
        jfields[i] = static_cast<jlong>(fields[i]);
    }
    env->SetLongArrayRegion(outFields, 0, static_cast<jsize>(kVipStateFieldCount), jfields);
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        return kErrInvalidInput;
    }
    return 0;
}

jint nativeVipEvaluateGrant(JNIEnv* env, jclass, jboolean isGameSessionActive, jlongArray outFields) {
    if (outFields == nullptr ||
        env->GetArrayLength(outFields) < static_cast<jsize>(kVipGrantFieldCount)) {
        return kErrInvalidInput;
    }
    std::int64_t fields[kVipGrantFieldCount]{};
    const std::int32_t rc =
        gb_vip_evaluate_grant(isGameSessionActive == JNI_TRUE, fields, kVipGrantFieldCount);
    if (rc != 0) {
        return static_cast<jint>(rc);
    }
    jlong jfields[kVipGrantFieldCount]{};
    for (std::size_t i = 0; i < kVipGrantFieldCount; ++i) {
        jfields[i] = static_cast<jlong>(fields[i]);
    }
    env->SetLongArrayRegion(outFields, 0, static_cast<jsize>(kVipGrantFieldCount), jfields);
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        return kErrInvalidInput;
    }
    return 0;
}

jboolean nativeVipIsUnlocked(JNIEnv*, jclass) {
    return gb_vip_is_unlocked() ? JNI_TRUE : JNI_FALSE;
}

jstring nativeSha256Base64Url(JNIEnv* env, jclass, jbyteArray inputUtf8) {
    std::vector<std::uint8_t> inBuf;
    if (!readByteArrayBounded(env, inputUtf8, kMaxHashInputBytes, inBuf)) {
        return nullptr;
    }
    std::uint8_t outBuf[kMaxB64TokenBytes]{};
    std::size_t outLen = 0;
    const std::int32_t rc = gb_vip_sha256_b64url(
        inBuf.empty() ? nullptr : inBuf.data(),
        inBuf.size(),
        outBuf,
        kMaxB64TokenBytes,
        &outLen);
    secureZero(inBuf);
    if (rc != 0) {
        return nullptr;
    }
    return asciiOrUtf8ToJstring(env, outBuf, outLen);
}

jstring nativeGenerateNonceBase64Url(JNIEnv* env, jclass) {
    std::uint8_t outBuf[kMaxB64TokenBytes]{};
    std::size_t outLen = 0;
    const std::int32_t rc = gb_vip_generate_nonce_b64url(outBuf, kMaxB64TokenBytes, &outLen);
    if (rc != 0) {
        return nullptr;
    }
    return asciiOrUtf8ToJstring(env, outBuf, outLen);
}

JNINativeMethod kSecurityTimeMethods[] = {
    {const_cast<char*>("nativeBoottimeMs"), const_cast<char*>("()J"), reinterpret_cast<void*>(nativeBoottimeMs)},
    {const_cast<char*>("nativeWallMs"), const_cast<char*>("()J"), reinterpret_cast<void*>(nativeWallMs)},
    {const_cast<char*>("nativeReadNow"), const_cast<char*>("([J)I"), reinterpret_cast<void*>(nativeReadNow)},
    {const_cast<char*>("nativeSyncNtp"), const_cast<char*>("([BI[J[Ljava/lang/String;)I"), reinterpret_cast<void*>(nativeSyncNtp)},
    {const_cast<char*>("nativeIsSynchronized"), const_cast<char*>("()Z"), reinterpret_cast<void*>(nativeIsSynchronized)},
    {const_cast<char*>("nativeIsNtpSynchronized"), const_cast<char*>("()Z"), reinterpret_cast<void*>(nativeIsNtpSynchronized)},
    {const_cast<char*>("nativeKernelBootId"), const_cast<char*>("()Ljava/lang/String;"), reinterpret_cast<void*>(nativeKernelBootId)},
    {const_cast<char*>("nativeVerifyApkSignature"), const_cast<char*>("([B[BJJJ[I[Ljava/lang/String;)I"), reinterpret_cast<void*>(nativeVerifyApkSignature)},
    {const_cast<char*>("nativeIsReleaseBuild"), const_cast<char*>("()Z"), reinterpret_cast<void*>(nativeIsReleaseBuild)},
    {const_cast<char*>("nativeHasEmbeddedReceiptKey"), const_cast<char*>("()Z"), reinterpret_cast<void*>(nativeHasEmbeddedReceiptKey)},
    {const_cast<char*>("nativeVipInit"), const_cast<char*>("([B[B[B)I"), reinterpret_cast<void*>(nativeVipInit)},
    {const_cast<char*>("nativeVipRestoreCached"), const_cast<char*>("([B[Z[J[Ljava/lang/String;)I"), reinterpret_cast<void*>(nativeVipRestoreCached)},
    {const_cast<char*>("nativeVipIngestReceipt"), const_cast<char*>("([B[B[B[BJ[J[Ljava/lang/String;)I"), reinterpret_cast<void*>(nativeVipIngestReceipt)},
    {const_cast<char*>("nativeVipEvaluateState"), const_cast<char*>("(Z[J)I"), reinterpret_cast<void*>(nativeVipEvaluateState)},
    {const_cast<char*>("nativeVipEvaluateGrant"), const_cast<char*>("(Z[J)I"), reinterpret_cast<void*>(nativeVipEvaluateGrant)},
    {const_cast<char*>("nativeVipIsUnlocked"), const_cast<char*>("()Z"), reinterpret_cast<void*>(nativeVipIsUnlocked)},
    {const_cast<char*>("nativeSha256Base64Url"), const_cast<char*>("([B)Ljava/lang/String;"), reinterpret_cast<void*>(nativeSha256Base64Url)},
    {const_cast<char*>("nativeGenerateNonceBase64Url"), const_cast<char*>("()Ljava/lang/String;"), reinterpret_cast<void*>(nativeGenerateNonceBase64Url)},
};

}  // namespace

namespace gb::jni {

bool registerSecurityTimeNatives(JNIEnv* env) noexcept {
    if (env == nullptr) return false;
    jclass bridgeClass = env->FindClass(
        "com/thapp/gamebooster/infrastructure/security/NativeSecurityBridge");
    if (bridgeClass == nullptr) {
        if (env->ExceptionCheck()) env->ExceptionClear();
        return false;
    }
    const jint rc = env->RegisterNatives(
        bridgeClass,
        kSecurityTimeMethods,
        static_cast<jint>(sizeof(kSecurityTimeMethods) / sizeof(kSecurityTimeMethods[0])));
    env->DeleteLocalRef(bridgeClass);
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        return false;
    }
    return rc == JNI_OK;
}

}  // namespace gb::jni
