#include "jni/persistence_jni.hpp"

#include <cstddef>
#include <cstdint>
#include <string>
#include <vector>

extern "C" {

struct GbStrSlice {
    const std::uint8_t* ptr;
    std::size_t len;
};

struct GbProfileInput {
    const std::uint8_t* package_ptr;
    std::size_t package_len;
    const std::uint8_t* display_name_ptr;
    std::size_t display_name_len;
    bool has_target_fps;
    std::int32_t target_fps;
    bool has_refresh_rate;
    float refresh_rate_hz;
    bool has_resolution;
    const std::uint8_t* resolution_ptr;
    std::size_t resolution_len;
    std::uint8_t thermal_mode;
    bool has_dns;
    const std::uint8_t* dns_ptr;
    std::size_t dns_len;
    bool dnd_enabled;
    std::uint8_t game_mode;
};

struct GbTuningEntryInput {
    const std::uint8_t* key_ptr;
    std::size_t key_len;
    const std::uint8_t* before_ptr;
    std::size_t before_len;
    const std::uint8_t* requested_ptr;
    std::size_t requested_len;
    std::int32_t boot;
    std::int32_t owner_action_number;
};

struct GbExtendedEntryInput {
    const std::uint8_t* key_ptr;
    std::size_t key_len;
    const std::uint8_t* kind_ptr;
    std::size_t kind_len;
    const std::uint8_t* previous_value_ptr;
    std::size_t previous_value_len;
    const std::uint8_t* extra_ptr;
    std::size_t extra_len;
    std::int32_t owner_action_number;
};

struct GbGuardTicketInput {
    const std::uint8_t* ticket_id_ptr;
    std::size_t ticket_id_len;
    const std::uint8_t* action_id_ptr;
    std::size_t action_id_len;
    const std::uint8_t* action_label_ptr;
    std::size_t action_label_len;
    std::int64_t started_mono_ms;
    std::int64_t deadline_mono_ms;
    std::int64_t started_wall_ms;
    std::int32_t boot_count;
};

using GbProfileVisitor = bool (*)(void* ctx,
                                  const std::uint8_t* package_ptr,
                                  std::size_t package_len,
                                  const std::uint8_t* display_name_ptr,
                                  std::size_t display_name_len,
                                  bool has_target_fps,
                                  std::uint16_t target_fps,
                                  bool has_refresh_rate,
                                  float refresh_rate_hz,
                                  bool has_resolution,
                                  const std::uint8_t* resolution_ptr,
                                  std::size_t resolution_len,
                                  std::uint8_t thermal_mode,
                                  bool has_dns,
                                  const std::uint8_t* dns_ptr,
                                  std::size_t dns_len,
                                  bool dnd_enabled,
                                  std::uint8_t game_mode);

using GbStringVisitor = bool (*)(void* ctx, const std::uint8_t* data_ptr, std::size_t data_len);

using GbTuningEntryVisitor = bool (*)(void* ctx,
                                      const std::uint8_t* key_ptr,
                                      std::size_t key_len,
                                      const std::uint8_t* before_ptr,
                                      std::size_t before_len,
                                      const std::uint8_t* requested_ptr,
                                      std::size_t requested_len,
                                      std::int32_t boot,
                                      std::int32_t owner_action_number);

using GbExtendedEntryVisitor = bool (*)(void* ctx,
                                        const std::uint8_t* key_ptr,
                                        std::size_t key_len,
                                        const std::uint8_t* kind_ptr,
                                        std::size_t kind_len,
                                        const std::uint8_t* previous_value_ptr,
                                        std::size_t previous_value_len,
                                        const std::uint8_t* extra_ptr,
                                        std::size_t extra_len,
                                        std::int32_t owner_action_number);

using GbRollbackStepVisitor = bool (*)(void* ctx,
                                       std::uint8_t step_kind,
                                       const std::uint8_t* key_ptr,
                                       std::size_t key_len,
                                       const std::uint8_t* before_ptr,
                                       std::size_t before_len,
                                       const std::uint8_t* requested_ptr,
                                       std::size_t requested_len,
                                       std::int32_t boot,
                                       std::int32_t owner_action_number);

using GbGuardTicketVisitor = bool (*)(void* ctx,
                                      const std::uint8_t* ticket_id_ptr,
                                      std::size_t ticket_id_len,
                                      const std::uint8_t* action_id_ptr,
                                      std::size_t action_id_len,
                                      const std::uint8_t* action_label_ptr,
                                      std::size_t action_label_len,
                                      std::int64_t started_mono_ms,
                                      std::int64_t deadline_mono_ms,
                                      std::int64_t started_wall_ms,
                                      std::int32_t boot_count);

std::int32_t gb_persist_profile_load_snapshot(const std::uint8_t* path_ptr,
                                              std::size_t path_len,
                                              void* ctx,
                                              GbStringVisitor selected_visitor,
                                              GbProfileVisitor profile_visitor) noexcept;

std::int32_t gb_persist_profile_get(const std::uint8_t* path_ptr,
                                    std::size_t path_len,
                                    const std::uint8_t* pkg_ptr,
                                    std::size_t pkg_len,
                                    void* ctx,
                                    GbProfileVisitor profile_visitor,
                                    bool* out_found) noexcept;

std::int32_t gb_persist_profile_upsert(const std::uint8_t* path_ptr,
                                       std::size_t path_len,
                                       const GbProfileInput* input,
                                       bool select,
                                       void* ctx,
                                       GbStringVisitor selected_visitor,
                                       GbProfileVisitor profile_visitor) noexcept;

std::int32_t gb_persist_profile_remove(const std::uint8_t* path_ptr,
                                       std::size_t path_len,
                                       const std::uint8_t* pkg_ptr,
                                       std::size_t pkg_len,
                                       bool* out_removed,
                                       void* ctx,
                                       GbStringVisitor selected_visitor,
                                       GbProfileVisitor profile_visitor) noexcept;

std::int32_t gb_persist_profile_quarantine(const std::uint8_t* path_ptr,
                                           std::size_t path_len,
                                           std::uint64_t timestamp_ms,
                                           void* ctx,
                                           GbStringVisitor archived_name_visitor) noexcept;

std::int32_t gb_persist_profile_encode_base64(const GbProfileInput* input,
                                              void* ctx,
                                              GbStringVisitor out_visitor) noexcept;

std::int32_t gb_persist_profile_decode_base64(const std::uint8_t* encoded_ptr,
                                              std::size_t encoded_len,
                                              void* ctx,
                                              GbProfileVisitor profile_visitor) noexcept;

std::int32_t gb_persist_journal_load(const std::uint8_t* path_ptr,
                                     std::size_t path_len,
                                     std::uint64_t* out_generation,
                                     std::uint8_t* out_tx_state,
                                     void* ctx,
                                     GbStringVisitor pkg_visitor,
                                     GbStringVisitor channel_visitor,
                                     GbTuningEntryVisitor tuning_visitor,
                                     GbExtendedEntryVisitor extended_visitor) noexcept;

std::int32_t gb_persist_journal_has_pending(const std::uint8_t* path_ptr,
                                            std::size_t path_len,
                                            bool* out_pending) noexcept;

std::int32_t gb_persist_journal_set_session_meta(const std::uint8_t* path_ptr,
                                                 std::size_t path_len,
                                                 bool has_pkg,
                                                 const std::uint8_t* pkg_ptr,
                                                 std::size_t pkg_len,
                                                 bool has_channel,
                                                 const std::uint8_t* channel_ptr,
                                                 std::size_t channel_len) noexcept;

std::int32_t gb_persist_journal_replace_tuning(const std::uint8_t* path_ptr,
                                               std::size_t path_len,
                                               const GbTuningEntryInput* entries_ptr,
                                               std::size_t entries_len,
                                               std::uint8_t tx_state,
                                               std::uint64_t* out_generation) noexcept;

std::int32_t gb_persist_journal_record_extended(const std::uint8_t* path_ptr,
                                                std::size_t path_len,
                                                const GbExtendedEntryInput* entries_ptr,
                                                std::size_t entries_len,
                                                bool* out_recorded) noexcept;

std::int32_t gb_persist_journal_remove_extended(const std::uint8_t* path_ptr,
                                                std::size_t path_len,
                                                const std::uint8_t* key_ptr,
                                                std::size_t key_len,
                                                bool* out_removed) noexcept;

std::int32_t gb_persist_tx_begin_apply(const std::uint8_t* path_ptr,
                                       std::size_t path_len,
                                       const GbTuningEntryInput* entries_ptr,
                                       std::size_t entries_len,
                                       std::uint64_t* out_generation) noexcept;

std::int32_t gb_persist_tx_commit_apply(const std::uint8_t* path_ptr,
                                        std::size_t path_len,
                                        std::uint64_t* out_generation) noexcept;

std::int32_t gb_persist_tx_begin_rollback(const std::uint8_t* path_ptr,
                                          std::size_t path_len,
                                          std::int32_t current_boot,
                                          bool has_filter,
                                          const GbStrSlice* filter_ptr,
                                          std::size_t filter_len,
                                          std::uint64_t* out_generation,
                                          std::uint8_t* out_tx_state,
                                          void* ctx,
                                          GbRollbackStepVisitor step_visitor) noexcept;

std::int32_t gb_persist_tx_complete_rollback(const std::uint8_t* path_ptr,
                                             std::size_t path_len,
                                             const GbStrSlice* resolved_ptr,
                                             std::size_t resolved_len,
                                             bool has_filter,
                                             const GbStrSlice* filter_ptr,
                                             std::size_t filter_len,
                                             std::uint64_t* out_generation,
                                             std::uint8_t* out_tx_state,
                                             std::size_t* out_remaining_filter,
                                             std::size_t* out_total_remaining) noexcept;

std::int32_t gb_persist_guard_list(const std::uint8_t* path_ptr,
                                   std::size_t path_len,
                                   void* ctx,
                                   GbGuardTicketVisitor ticket_visitor) noexcept;

std::int32_t gb_persist_guard_register(const std::uint8_t* path_ptr,
                                       std::size_t path_len,
                                       const GbGuardTicketInput* ticket_input,
                                       void* ctx,
                                       GbGuardTicketVisitor ticket_visitor) noexcept;

std::int32_t gb_persist_guard_take(const std::uint8_t* path_ptr,
                                   std::size_t path_len,
                                   const std::uint8_t* ticket_id_ptr,
                                   std::size_t ticket_id_len,
                                   bool* out_taken,
                                   void* ctx,
                                   GbGuardTicketVisitor taken_visitor,
                                   GbGuardTicketVisitor remaining_visitor) noexcept;

std::int32_t gb_persist_guard_drain_expired(const std::uint8_t* path_ptr,
                                            std::size_t path_len,
                                            std::int64_t now_mono_ms,
                                            std::int32_t current_boot,
                                            void* ctx,
                                            GbGuardTicketVisitor expired_visitor,
                                            GbGuardTicketVisitor remaining_visitor) noexcept;

std::int32_t gb_persist_guard_clear_all(const std::uint8_t* path_ptr,
                                        std::size_t path_len,
                                        void* ctx,
                                        GbGuardTicketVisitor removed_visitor) noexcept;
}

namespace {

constexpr std::int32_t kErrInvalidInput = -1;

jclass gBridgeClass = nullptr;
jmethodID gCreateProfileMethod = nullptr;
jmethodID gCreateTuningMethod = nullptr;
jmethodID gCreateExtendedMethod = nullptr;
jmethodID gCreateRollbackStepMethod = nullptr;
jmethodID gCreateGuardTicketMethod = nullptr;
jmethodID gArrayListAddMethod = nullptr;

bool jstringToUtf8(JNIEnv* env, jstring input, std::string& out) noexcept {
    out.clear();
    if (input == nullptr) return false;
    const jsize len = env->GetStringLength(input);
    if (len < 0) return false;
    if (len == 0) return true;
    const jchar* chars = env->GetStringChars(input, nullptr);
    if (chars == nullptr) {
        if (env->ExceptionCheck()) env->ExceptionClear();
        return false;
    }
    try {
        out.reserve(static_cast<std::size_t>(len));
        for (jsize i = 0; i < len; ++i) {
            std::uint32_t cp = chars[i];
            if (cp >= 0xD800u && cp <= 0xDBFFu && (i + 1) < len) {
                const std::uint32_t low = chars[i + 1];
                if (low >= 0xDC00u && low <= 0xDFFFu) {
                    cp = 0x10000u + (((cp - 0xD800u) << 10) | (low - 0xDC00u));
                    ++i;
                }
            }
            if (cp <= 0x7Fu) {
                out.push_back(static_cast<char>(cp));
            } else if (cp <= 0x7FFu) {
                out.push_back(static_cast<char>(0xC0u | (cp >> 6)));
                out.push_back(static_cast<char>(0x80u | (cp & 0x3Fu)));
            } else if (cp <= 0xFFFFu) {
                out.push_back(static_cast<char>(0xE0u | (cp >> 12)));
                out.push_back(static_cast<char>(0x80u | ((cp >> 6) & 0x3Fu)));
                out.push_back(static_cast<char>(0x80u | (cp & 0x3Fu)));
            } else {
                out.push_back(static_cast<char>(0xF0u | (cp >> 18)));
                out.push_back(static_cast<char>(0x80u | ((cp >> 12) & 0x3Fu)));
                out.push_back(static_cast<char>(0x80u | ((cp >> 6) & 0x3Fu)));
                out.push_back(static_cast<char>(0x80u | (cp & 0x3Fu)));
            }
        }
    } catch (...) {
        env->ReleaseStringChars(input, chars);
        out.clear();
        return false;
    }
    env->ReleaseStringChars(input, chars);
    return true;
}

jstring utf8ToJstring(JNIEnv* env, const std::uint8_t* ptr, std::size_t len) noexcept {
    if (len == 0) {
        return env->NewString(nullptr, 0);
    }
    if (ptr == nullptr) {
        return nullptr;
    }
    try {
        std::u16string u16;
        u16.reserve(len);
        std::size_t i = 0;
        while (i < len) {
            const std::uint8_t b0 = ptr[i];
            std::uint32_t cp = 0xFFFDu;
            if (b0 < 0x80u) {
                cp = b0;
                i += 1;
            } else if ((b0 & 0xE0u) == 0xC0u && (i + 1) < len) {
                cp = (static_cast<std::uint32_t>(b0 & 0x1Fu) << 6) |
                     static_cast<std::uint32_t>(ptr[i + 1] & 0x3Fu);
                i += 2;
            } else if ((b0 & 0xF0u) == 0xE0u && (i + 2) < len) {
                cp = (static_cast<std::uint32_t>(b0 & 0x0Fu) << 12) |
                     (static_cast<std::uint32_t>(ptr[i + 1] & 0x3Fu) << 6) |
                     static_cast<std::uint32_t>(ptr[i + 2] & 0x3Fu);
                i += 3;
            } else if ((b0 & 0xF8u) == 0xF0u && (i + 3) < len) {
                cp = (static_cast<std::uint32_t>(b0 & 0x07u) << 18) |
                     (static_cast<std::uint32_t>(ptr[i + 1] & 0x3Fu) << 12) |
                     (static_cast<std::uint32_t>(ptr[i + 2] & 0x3Fu) << 6) |
                     static_cast<std::uint32_t>(ptr[i + 3] & 0x3Fu);
                i += 4;
            } else {
                i += 1;
            }
            if (cp <= 0xFFFFu) {
                u16.push_back(static_cast<char16_t>(cp));
            } else {
                cp -= 0x10000u;
                u16.push_back(static_cast<char16_t>(0xD800u | (cp >> 10)));
                u16.push_back(static_cast<char16_t>(0xDC00u | (cp & 0x3FFu)));
            }
        }
        jstring result = env->NewString(
            reinterpret_cast<const jchar*>(u16.data()),
            static_cast<jsize>(u16.size()));
        if (env->ExceptionCheck()) {
            env->ExceptionClear();
            return nullptr;
        }
        return result;
    } catch (...) {
        return nullptr;
    }
}

void writeOutBool(JNIEnv* env, jbooleanArray target, jsize index, bool value) noexcept {
    if (target == nullptr || env->GetArrayLength(target) <= index) return;
    const jboolean jval = value ? JNI_TRUE : JNI_FALSE;
    env->SetBooleanArrayRegion(target, index, 1, &jval);
    if (env->ExceptionCheck()) env->ExceptionClear();
}

void writeOutInt(JNIEnv* env, jintArray target, jsize index, jint value) noexcept {
    if (target == nullptr || env->GetArrayLength(target) <= index) return;
    env->SetIntArrayRegion(target, index, 1, &value);
    if (env->ExceptionCheck()) env->ExceptionClear();
}

void writeOutLong(JNIEnv* env, jlongArray target, jsize index, jlong value) noexcept {
    if (target == nullptr || env->GetArrayLength(target) <= index) return;
    env->SetLongArrayRegion(target, index, 1, &value);
    if (env->ExceptionCheck()) env->ExceptionClear();
}

bool readStringArray(JNIEnv* env,
                     jobjectArray array,
                     std::vector<std::string>& storage,
                     std::vector<GbStrSlice>& slices) noexcept {
    storage.clear();
    slices.clear();
    if (array == nullptr) return true;
    const jsize count = env->GetArrayLength(array);
    if (count < 0) return false;
    try {
        storage.resize(static_cast<std::size_t>(count));
        slices.reserve(static_cast<std::size_t>(count));
        for (jsize i = 0; i < count; ++i) {
            auto elem = static_cast<jstring>(env->GetObjectArrayElement(array, i));
            if (env->ExceptionCheck()) {
                env->ExceptionClear();
                return false;
            }
            const bool ok = jstringToUtf8(env, elem, storage[static_cast<std::size_t>(i)]);
            if (elem != nullptr) env->DeleteLocalRef(elem);
            if (!ok) return false;
        }
        for (const auto& s : storage) {
            slices.push_back(GbStrSlice{
                reinterpret_cast<const std::uint8_t*>(s.data()),
                s.size(),
            });
        }
        return true;
    } catch (...) {
        storage.clear();
        slices.clear();
        return false;
    }
}

bool readTuningArrays(JNIEnv* env,
                      jobjectArray jKeys,
                      jobjectArray jBefores,
                      jobjectArray jRequesteds,
                      jintArray jBoots,
                      jintArray jOwners,
                      std::vector<std::string>& keysStore,
                      std::vector<std::string>& beforesStore,
                      std::vector<std::string>& reqStore,
                      std::vector<GbTuningEntryInput>& outEntries) noexcept {
    if (jKeys == nullptr || jBefores == nullptr || jRequesteds == nullptr ||
        jBoots == nullptr || jOwners == nullptr) {
        return false;
    }
    const jsize count = env->GetArrayLength(jKeys);
    if (count < 0 ||
        env->GetArrayLength(jBefores) != count ||
        env->GetArrayLength(jRequesteds) != count ||
        env->GetArrayLength(jBoots) != count ||
        env->GetArrayLength(jOwners) != count) {
        return false;
    }
    std::vector<GbStrSlice> keySlices;
    std::vector<GbStrSlice> beforeSlices;
    std::vector<GbStrSlice> reqSlices;
    if (!readStringArray(env, jKeys, keysStore, keySlices) ||
        !readStringArray(env, jBefores, beforesStore, beforeSlices) ||
        !readStringArray(env, jRequesteds, reqStore, reqSlices)) {
        return false;
    }
    try {
        std::vector<jint> boots(static_cast<std::size_t>(count));
        std::vector<jint> owners(static_cast<std::size_t>(count));
        if (count > 0) {
            env->GetIntArrayRegion(jBoots, 0, count, boots.data());
            env->GetIntArrayRegion(jOwners, 0, count, owners.data());
            if (env->ExceptionCheck()) {
                env->ExceptionClear();
                return false;
            }
        }
        outEntries.clear();
        outEntries.reserve(static_cast<std::size_t>(count));
        for (std::size_t i = 0; i < static_cast<std::size_t>(count); ++i) {
            outEntries.push_back(GbTuningEntryInput{
                keySlices[i].ptr,
                keySlices[i].len,
                beforeSlices[i].ptr,
                beforeSlices[i].len,
                reqSlices[i].ptr,
                reqSlices[i].len,
                static_cast<std::int32_t>(boots[i]),
                static_cast<std::int32_t>(owners[i]),
            });
        }
        return true;
    } catch (...) {
        outEntries.clear();
        return false;
    }
}

bool readExtendedArrays(JNIEnv* env,
                        jobjectArray jKeys,
                        jobjectArray jKinds,
                        jobjectArray jPrevs,
                        jobjectArray jExtras,
                        jintArray jOwners,
                        std::vector<std::string>& keysStore,
                        std::vector<std::string>& kindsStore,
                        std::vector<std::string>& prevsStore,
                        std::vector<std::string>& extrasStore,
                        std::vector<GbExtendedEntryInput>& outEntries) noexcept {
    if (jKeys == nullptr || jKinds == nullptr || jPrevs == nullptr ||
        jExtras == nullptr || jOwners == nullptr) {
        return false;
    }
    const jsize count = env->GetArrayLength(jKeys);
    if (count < 0 ||
        env->GetArrayLength(jKinds) != count ||
        env->GetArrayLength(jPrevs) != count ||
        env->GetArrayLength(jExtras) != count ||
        env->GetArrayLength(jOwners) != count) {
        return false;
    }
    std::vector<GbStrSlice> keySlices;
    std::vector<GbStrSlice> kindSlices;
    std::vector<GbStrSlice> prevSlices;
    std::vector<GbStrSlice> extraSlices;
    if (!readStringArray(env, jKeys, keysStore, keySlices) ||
        !readStringArray(env, jKinds, kindsStore, kindSlices) ||
        !readStringArray(env, jPrevs, prevsStore, prevSlices) ||
        !readStringArray(env, jExtras, extrasStore, extraSlices)) {
        return false;
    }
    try {
        std::vector<jint> owners(static_cast<std::size_t>(count));
        if (count > 0) {
            env->GetIntArrayRegion(jOwners, 0, count, owners.data());
            if (env->ExceptionCheck()) {
                env->ExceptionClear();
                return false;
            }
        }
        outEntries.clear();
        outEntries.reserve(static_cast<std::size_t>(count));
        for (std::size_t i = 0; i < static_cast<std::size_t>(count); ++i) {
            outEntries.push_back(GbExtendedEntryInput{
                keySlices[i].ptr,
                keySlices[i].len,
                kindSlices[i].ptr,
                kindSlices[i].len,
                prevSlices[i].ptr,
                prevSlices[i].len,
                extraSlices[i].ptr,
                extraSlices[i].len,
                static_cast<std::int32_t>(owners[i]),
            });
        }
        return true;
    } catch (...) {
        outEntries.clear();
        return false;
    }
}

bool appendObjectToList(JNIEnv* env, jobject list, jobject item) noexcept {
    if (list == nullptr || item == nullptr || gArrayListAddMethod == nullptr) return false;
    const jboolean added = env->CallBooleanMethod(list, gArrayListAddMethod, item);
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        return false;
    }
    return added == JNI_TRUE;
}

bool writeStringToArraySlot(JNIEnv* env,
                            jobjectArray array,
                            jsize index,
                            const std::uint8_t* ptr,
                            std::size_t len) noexcept {
    if (array == nullptr || env->GetArrayLength(array) <= index) return false;
    jstring value = utf8ToJstring(env, ptr, len);
    if (value == nullptr) return false;
    env->SetObjectArrayElement(array, index, value);
    env->DeleteLocalRef(value);
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        return false;
    }
    return true;
}

struct SnapshotEmitContext {
    JNIEnv* env{};
    jobjectArray outSelected{};
    jobject outProfiles{};
};

struct JournalEmitContext {
    JNIEnv* env{};
    jobjectArray outMeta{};
    jobject outTuning{};
    jobject outExtended{};
};

struct GuardEmitContext {
    JNIEnv* env{};
    jobject primaryList{};
    jobject secondaryList{};
};

bool onStringToSlot0(void* opaque, const std::uint8_t* ptr, std::size_t len) noexcept {
    auto* ctx = static_cast<SnapshotEmitContext*>(opaque);
    return ctx != nullptr && ctx->env != nullptr &&
           writeStringToArraySlot(ctx->env, ctx->outSelected, 0, ptr, len);
}

bool onJournalPkgToMeta0(void* opaque, const std::uint8_t* ptr, std::size_t len) noexcept {
    auto* ctx = static_cast<JournalEmitContext*>(opaque);
    return ctx != nullptr && ctx->env != nullptr &&
           writeStringToArraySlot(ctx->env, ctx->outMeta, 0, ptr, len);
}

bool onJournalChannelToMeta1(void* opaque, const std::uint8_t* ptr, std::size_t len) noexcept {
    auto* ctx = static_cast<JournalEmitContext*>(opaque);
    return ctx != nullptr && ctx->env != nullptr &&
           writeStringToArraySlot(ctx->env, ctx->outMeta, 1, ptr, len);
}

bool onProfileToList(void* opaque,
                     const std::uint8_t* package_ptr,
                     std::size_t package_len,
                     const std::uint8_t* display_name_ptr,
                     std::size_t display_name_len,
                     bool has_target_fps,
                     std::uint16_t target_fps,
                     bool has_refresh_rate,
                     float refresh_rate_hz,
                     bool has_resolution,
                     const std::uint8_t* resolution_ptr,
                     std::size_t resolution_len,
                     std::uint8_t thermal_mode,
                     bool has_dns,
                     const std::uint8_t* dns_ptr,
                     std::size_t dns_len,
                     bool dnd_enabled,
                     std::uint8_t game_mode) noexcept {
    auto* ctx = static_cast<SnapshotEmitContext*>(opaque);
    if (ctx == nullptr || ctx->env == nullptr || ctx->outProfiles == nullptr ||
        gBridgeClass == nullptr || gCreateProfileMethod == nullptr) {
        return false;
    }
    JNIEnv* env = ctx->env;
    jstring jPkg = utf8ToJstring(env, package_ptr, package_len);
    jstring jName = utf8ToJstring(env, display_name_ptr, display_name_len);
    jstring jRes = has_resolution ? utf8ToJstring(env, resolution_ptr, resolution_len) : nullptr;
    jstring jDns = has_dns ? utf8ToJstring(env, dns_ptr, dns_len) : nullptr;
    if (jPkg == nullptr || jName == nullptr ||
        (has_resolution && jRes == nullptr) || (has_dns && jDns == nullptr)) {
        if (jPkg != nullptr) env->DeleteLocalRef(jPkg);
        if (jName != nullptr) env->DeleteLocalRef(jName);
        if (jRes != nullptr) env->DeleteLocalRef(jRes);
        if (jDns != nullptr) env->DeleteLocalRef(jDns);
        return false;
    }

    jobject record = env->CallStaticObjectMethod(
        gBridgeClass,
        gCreateProfileMethod,
        jPkg,
        jName,
        has_target_fps ? JNI_TRUE : JNI_FALSE,
        static_cast<jint>(target_fps),
        has_refresh_rate ? JNI_TRUE : JNI_FALSE,
        static_cast<jfloat>(refresh_rate_hz),
        jRes,
        static_cast<jint>(thermal_mode),
        jDns,
        dnd_enabled ? JNI_TRUE : JNI_FALSE,
        static_cast<jint>(game_mode));

    env->DeleteLocalRef(jPkg);
    env->DeleteLocalRef(jName);
    if (jRes != nullptr) env->DeleteLocalRef(jRes);
    if (jDns != nullptr) env->DeleteLocalRef(jDns);

    if (env->ExceptionCheck() || record == nullptr) {
        if (env->ExceptionCheck()) env->ExceptionClear();
        if (record != nullptr) env->DeleteLocalRef(record);
        return false;
    }
    const bool ok = appendObjectToList(env, ctx->outProfiles, record);
    env->DeleteLocalRef(record);
    return ok;
}

bool onTuningToList(void* opaque,
                    const std::uint8_t* key_ptr,
                    std::size_t key_len,
                    const std::uint8_t* before_ptr,
                    std::size_t before_len,
                    const std::uint8_t* requested_ptr,
                    std::size_t requested_len,
                    std::int32_t boot,
                    std::int32_t owner_action_number) noexcept {
    auto* ctx = static_cast<JournalEmitContext*>(opaque);
    if (ctx == nullptr || ctx->env == nullptr || ctx->outTuning == nullptr ||
        gBridgeClass == nullptr || gCreateTuningMethod == nullptr) {
        return false;
    }
    JNIEnv* env = ctx->env;
    jstring jKey = utf8ToJstring(env, key_ptr, key_len);
    jstring jBefore = utf8ToJstring(env, before_ptr, before_len);
    jstring jReq = utf8ToJstring(env, requested_ptr, requested_len);
    if (jKey == nullptr || jBefore == nullptr || jReq == nullptr) {
        if (jKey != nullptr) env->DeleteLocalRef(jKey);
        if (jBefore != nullptr) env->DeleteLocalRef(jBefore);
        if (jReq != nullptr) env->DeleteLocalRef(jReq);
        return false;
    }
    jobject record = env->CallStaticObjectMethod(
        gBridgeClass,
        gCreateTuningMethod,
        jKey,
        jBefore,
        jReq,
        static_cast<jint>(boot),
        static_cast<jint>(owner_action_number));
    env->DeleteLocalRef(jKey);
    env->DeleteLocalRef(jBefore);
    env->DeleteLocalRef(jReq);
    if (env->ExceptionCheck() || record == nullptr) {
        if (env->ExceptionCheck()) env->ExceptionClear();
        if (record != nullptr) env->DeleteLocalRef(record);
        return false;
    }
    const bool ok = appendObjectToList(env, ctx->outTuning, record);
    env->DeleteLocalRef(record);
    return ok;
}

bool onExtendedToList(void* opaque,
                      const std::uint8_t* key_ptr,
                      std::size_t key_len,
                      const std::uint8_t* kind_ptr,
                      std::size_t kind_len,
                      const std::uint8_t* previous_value_ptr,
                      std::size_t previous_value_len,
                      const std::uint8_t* extra_ptr,
                      std::size_t extra_len,
                      std::int32_t owner_action_number) noexcept {
    auto* ctx = static_cast<JournalEmitContext*>(opaque);
    if (ctx == nullptr || ctx->env == nullptr || ctx->outExtended == nullptr ||
        gBridgeClass == nullptr || gCreateExtendedMethod == nullptr) {
        return false;
    }
    JNIEnv* env = ctx->env;
    jstring jKey = utf8ToJstring(env, key_ptr, key_len);
    jstring jKind = utf8ToJstring(env, kind_ptr, kind_len);
    jstring jPrev = utf8ToJstring(env, previous_value_ptr, previous_value_len);
    jstring jExtra = utf8ToJstring(env, extra_ptr, extra_len);
    if (jKey == nullptr || jKind == nullptr || jPrev == nullptr || jExtra == nullptr) {
        if (jKey != nullptr) env->DeleteLocalRef(jKey);
        if (jKind != nullptr) env->DeleteLocalRef(jKind);
        if (jPrev != nullptr) env->DeleteLocalRef(jPrev);
        if (jExtra != nullptr) env->DeleteLocalRef(jExtra);
        return false;
    }
    jobject record = env->CallStaticObjectMethod(
        gBridgeClass,
        gCreateExtendedMethod,
        jKey,
        jKind,
        jPrev,
        jExtra,
        static_cast<jint>(owner_action_number));
    env->DeleteLocalRef(jKey);
    env->DeleteLocalRef(jKind);
    env->DeleteLocalRef(jPrev);
    env->DeleteLocalRef(jExtra);
    if (env->ExceptionCheck() || record == nullptr) {
        if (env->ExceptionCheck()) env->ExceptionClear();
        if (record != nullptr) env->DeleteLocalRef(record);
        return false;
    }
    const bool ok = appendObjectToList(env, ctx->outExtended, record);
    env->DeleteLocalRef(record);
    return ok;
}

bool onRollbackStepToList(void* opaque,
                          std::uint8_t step_kind,
                          const std::uint8_t* key_ptr,
                          std::size_t key_len,
                          const std::uint8_t* before_ptr,
                          std::size_t before_len,
                          const std::uint8_t* requested_ptr,
                          std::size_t requested_len,
                          std::int32_t boot,
                          std::int32_t owner_action_number) noexcept {
    auto* ctx = static_cast<JournalEmitContext*>(opaque);
    if (ctx == nullptr || ctx->env == nullptr || ctx->outTuning == nullptr ||
        gBridgeClass == nullptr || gCreateRollbackStepMethod == nullptr) {
        return false;
    }
    JNIEnv* env = ctx->env;
    jstring jKey = utf8ToJstring(env, key_ptr, key_len);
    jstring jBefore = utf8ToJstring(env, before_ptr, before_len);
    jstring jReq = utf8ToJstring(env, requested_ptr, requested_len);
    if (jKey == nullptr || jBefore == nullptr || jReq == nullptr) {
        if (jKey != nullptr) env->DeleteLocalRef(jKey);
        if (jBefore != nullptr) env->DeleteLocalRef(jBefore);
        if (jReq != nullptr) env->DeleteLocalRef(jReq);
        return false;
    }
    jobject step = env->CallStaticObjectMethod(
        gBridgeClass,
        gCreateRollbackStepMethod,
        static_cast<jint>(step_kind),
        jKey,
        jBefore,
        jReq,
        static_cast<jint>(boot),
        static_cast<jint>(owner_action_number));
    env->DeleteLocalRef(jKey);
    env->DeleteLocalRef(jBefore);
    env->DeleteLocalRef(jReq);
    if (env->ExceptionCheck() || step == nullptr) {
        if (env->ExceptionCheck()) env->ExceptionClear();
        if (step != nullptr) env->DeleteLocalRef(step);
        return false;
    }
    const bool ok = appendObjectToList(env, ctx->outTuning, step);
    env->DeleteLocalRef(step);
    return ok;
}

bool emitGuardTicketTo(JNIEnv* env,
                       jobject targetList,
                       const std::uint8_t* ticket_id_ptr,
                       std::size_t ticket_id_len,
                       const std::uint8_t* action_id_ptr,
                       std::size_t action_id_len,
                       const std::uint8_t* action_label_ptr,
                       std::size_t action_label_len,
                       std::int64_t started_mono_ms,
                       std::int64_t deadline_mono_ms,
                       std::int64_t started_wall_ms,
                       std::int32_t boot_count) noexcept {
    if (env == nullptr || targetList == nullptr ||
        gBridgeClass == nullptr || gCreateGuardTicketMethod == nullptr) {
        return false;
    }
    jstring jTicket = utf8ToJstring(env, ticket_id_ptr, ticket_id_len);
    jstring jAction = utf8ToJstring(env, action_id_ptr, action_id_len);
    jstring jLabel = utf8ToJstring(env, action_label_ptr, action_label_len);
    if (jTicket == nullptr || jAction == nullptr || jLabel == nullptr) {
        if (jTicket != nullptr) env->DeleteLocalRef(jTicket);
        if (jAction != nullptr) env->DeleteLocalRef(jAction);
        if (jLabel != nullptr) env->DeleteLocalRef(jLabel);
        return false;
    }
    jobject ticket = env->CallStaticObjectMethod(
        gBridgeClass,
        gCreateGuardTicketMethod,
        jTicket,
        jAction,
        jLabel,
        static_cast<jlong>(started_mono_ms),
        static_cast<jlong>(deadline_mono_ms),
        static_cast<jlong>(started_wall_ms),
        static_cast<jint>(boot_count));
    env->DeleteLocalRef(jTicket);
    env->DeleteLocalRef(jAction);
    env->DeleteLocalRef(jLabel);
    if (env->ExceptionCheck() || ticket == nullptr) {
        if (env->ExceptionCheck()) env->ExceptionClear();
        if (ticket != nullptr) env->DeleteLocalRef(ticket);
        return false;
    }
    const bool ok = appendObjectToList(env, targetList, ticket);
    env->DeleteLocalRef(ticket);
    return ok;
}

bool onGuardPrimary(void* opaque,
                    const std::uint8_t* ticket_id_ptr,
                    std::size_t ticket_id_len,
                    const std::uint8_t* action_id_ptr,
                    std::size_t action_id_len,
                    const std::uint8_t* action_label_ptr,
                    std::size_t action_label_len,
                    std::int64_t started_mono_ms,
                    std::int64_t deadline_mono_ms,
                    std::int64_t started_wall_ms,
                    std::int32_t boot_count) noexcept {
    auto* ctx = static_cast<GuardEmitContext*>(opaque);
    return ctx != nullptr && emitGuardTicketTo(
                                 ctx->env,
                                 ctx->primaryList,
                                 ticket_id_ptr,
                                 ticket_id_len,
                                 action_id_ptr,
                                 action_id_len,
                                 action_label_ptr,
                                 action_label_len,
                                 started_mono_ms,
                                 deadline_mono_ms,
                                 started_wall_ms,
                                 boot_count);
}

bool onGuardSecondary(void* opaque,
                      const std::uint8_t* ticket_id_ptr,
                      std::size_t ticket_id_len,
                      const std::uint8_t* action_id_ptr,
                      std::size_t action_id_len,
                      const std::uint8_t* action_label_ptr,
                      std::size_t action_label_len,
                      std::int64_t started_mono_ms,
                      std::int64_t deadline_mono_ms,
                      std::int64_t started_wall_ms,
                      std::int32_t boot_count) noexcept {
    auto* ctx = static_cast<GuardEmitContext*>(opaque);
    return ctx != nullptr && emitGuardTicketTo(
                                 ctx->env,
                                 ctx->secondaryList,
                                 ticket_id_ptr,
                                 ticket_id_len,
                                 action_id_ptr,
                                 action_id_len,
                                 action_label_ptr,
                                 action_label_len,
                                 started_mono_ms,
                                 deadline_mono_ms,
                                 started_wall_ms,
                                 boot_count);
}

// ---------- Profile JNI Handlers ----------

jint nativeLoadProfileSnapshot(JNIEnv* env,
                               jclass,
                               jstring jPath,
                               jobjectArray outSelected,
                               jobject outProfiles) {
    std::string path;
    if (!jstringToUtf8(env, jPath, path) || path.empty() || outProfiles == nullptr) {
        return kErrInvalidInput;
    }
    SnapshotEmitContext ctx{env, outSelected, outProfiles};
    return static_cast<jint>(gb_persist_profile_load_snapshot(
        reinterpret_cast<const std::uint8_t*>(path.data()),
        path.size(),
        &ctx,
        outSelected != nullptr ? onStringToSlot0 : nullptr,
        onProfileToList));
}

jint nativeGetProfile(JNIEnv* env,
                      jclass,
                      jstring jPath,
                      jstring jPackageName,
                      jbooleanArray outFound,
                      jobject outProfiles) {
    std::string path;
    std::string pkg;
    if (!jstringToUtf8(env, jPath, path) || path.empty() ||
        !jstringToUtf8(env, jPackageName, pkg) || outProfiles == nullptr) {
        return kErrInvalidInput;
    }
    bool found = false;
    SnapshotEmitContext ctx{env, nullptr, outProfiles};
    const std::int32_t rc = gb_persist_profile_get(
        reinterpret_cast<const std::uint8_t*>(path.data()),
        path.size(),
        reinterpret_cast<const std::uint8_t*>(pkg.data()),
        pkg.size(),
        &ctx,
        onProfileToList,
        &found);
    writeOutBool(env, outFound, 0, found);
    return static_cast<jint>(rc);
}

jint nativeUpsertProfile(JNIEnv* env,
                         jclass,
                         jstring jPath,
                         jstring jPackageName,
                         jstring jDisplayName,
                         jboolean hasTargetFps,
                         jint targetFps,
                         jboolean hasRefreshRate,
                         jfloat refreshRateHz,
                         jstring jResolution,
                         jint thermalMode,
                         jstring jDns,
                         jboolean dndEnabled,
                         jint gameMode,
                         jboolean select,
                         jobjectArray outSelected,
                         jobject outProfiles) {
    std::string path;
    std::string pkg;
    std::string name;
    if (!jstringToUtf8(env, jPath, path) || path.empty() ||
        !jstringToUtf8(env, jPackageName, pkg) ||
        !jstringToUtf8(env, jDisplayName, name) ||
        thermalMode < 0 || thermalMode > 255 ||
        gameMode < 0 || gameMode > 255 ||
        outProfiles == nullptr) {
        return kErrInvalidInput;
    }
    std::string res;
    const bool hasRes = jResolution != nullptr;
    if (hasRes && !jstringToUtf8(env, jResolution, res)) {
        return kErrInvalidInput;
    }
    std::string dns;
    const bool hasDns = jDns != nullptr;
    if (hasDns && !jstringToUtf8(env, jDns, dns)) {
        return kErrInvalidInput;
    }

    const GbProfileInput input{
        reinterpret_cast<const std::uint8_t*>(pkg.data()),
        pkg.size(),
        reinterpret_cast<const std::uint8_t*>(name.data()),
        name.size(),
        hasTargetFps == JNI_TRUE,
        static_cast<std::int32_t>(targetFps),
        hasRefreshRate == JNI_TRUE,
        static_cast<float>(refreshRateHz),
        hasRes,
        hasRes ? reinterpret_cast<const std::uint8_t*>(res.data()) : nullptr,
        res.size(),
        static_cast<std::uint8_t>(thermalMode),
        hasDns,
        hasDns ? reinterpret_cast<const std::uint8_t*>(dns.data()) : nullptr,
        dns.size(),
        dndEnabled == JNI_TRUE,
        static_cast<std::uint8_t>(gameMode),
    };

    SnapshotEmitContext ctx{env, outSelected, outProfiles};
    return static_cast<jint>(gb_persist_profile_upsert(
        reinterpret_cast<const std::uint8_t*>(path.data()),
        path.size(),
        &input,
        select == JNI_TRUE,
        &ctx,
        outSelected != nullptr ? onStringToSlot0 : nullptr,
        onProfileToList));
}

jint nativeRemoveProfile(JNIEnv* env,
                         jclass,
                         jstring jPath,
                         jstring jPackageName,
                         jbooleanArray outRemoved,
                         jobjectArray outSelected,
                         jobject outProfiles) {
    std::string path;
    std::string pkg;
    if (!jstringToUtf8(env, jPath, path) || path.empty() ||
        !jstringToUtf8(env, jPackageName, pkg) || pkg.empty() ||
        outProfiles == nullptr) {
        return kErrInvalidInput;
    }
    bool removed = false;
    SnapshotEmitContext ctx{env, outSelected, outProfiles};
    const std::int32_t rc = gb_persist_profile_remove(
        reinterpret_cast<const std::uint8_t*>(path.data()),
        path.size(),
        reinterpret_cast<const std::uint8_t*>(pkg.data()),
        pkg.size(),
        &removed,
        &ctx,
        outSelected != nullptr ? onStringToSlot0 : nullptr,
        onProfileToList);
    writeOutBool(env, outRemoved, 0, removed);
    return static_cast<jint>(rc);
}

jint nativeQuarantineProfileStore(JNIEnv* env,
                                  jclass,
                                  jstring jPath,
                                  jlong timestampMs,
                                  jobjectArray outArchivedName) {
    std::string path;
    if (!jstringToUtf8(env, jPath, path) || path.empty() ||
        timestampMs < 0 || outArchivedName == nullptr) {
        return kErrInvalidInput;
    }
    SnapshotEmitContext ctx{env, outArchivedName, nullptr};
    return static_cast<jint>(gb_persist_profile_quarantine(
        reinterpret_cast<const std::uint8_t*>(path.data()),
        path.size(),
        static_cast<std::uint64_t>(timestampMs),
        &ctx,
        onStringToSlot0));
}

jint nativeEncodeProfileBase64(JNIEnv* env,
                               jclass,
                               jstring jPackageName,
                               jstring jDisplayName,
                               jboolean hasTargetFps,
                               jint targetFps,
                               jboolean hasRefreshRate,
                               jfloat refreshRateHz,
                               jstring jResolution,
                               jint thermalMode,
                               jstring jDns,
                               jboolean dndEnabled,
                               jint gameMode,
                               jobjectArray outBase64) {
    std::string pkg;
    std::string name;
    if (!jstringToUtf8(env, jPackageName, pkg) ||
        !jstringToUtf8(env, jDisplayName, name) ||
        thermalMode < 0 || thermalMode > 255 ||
        gameMode < 0 || gameMode > 255 ||
        outBase64 == nullptr) {
        return kErrInvalidInput;
    }
    std::string res;
    const bool hasRes = jResolution != nullptr;
    if (hasRes && !jstringToUtf8(env, jResolution, res)) {
        return kErrInvalidInput;
    }
    std::string dns;
    const bool hasDns = jDns != nullptr;
    if (hasDns && !jstringToUtf8(env, jDns, dns)) {
        return kErrInvalidInput;
    }

    const GbProfileInput input{
        reinterpret_cast<const std::uint8_t*>(pkg.data()),
        pkg.size(),
        reinterpret_cast<const std::uint8_t*>(name.data()),
        name.size(),
        hasTargetFps == JNI_TRUE,
        static_cast<std::int32_t>(targetFps),
        hasRefreshRate == JNI_TRUE,
        static_cast<float>(refreshRateHz),
        hasRes,
        hasRes ? reinterpret_cast<const std::uint8_t*>(res.data()) : nullptr,
        res.size(),
        static_cast<std::uint8_t>(thermalMode),
        hasDns,
        hasDns ? reinterpret_cast<const std::uint8_t*>(dns.data()) : nullptr,
        dns.size(),
        dndEnabled == JNI_TRUE,
        static_cast<std::uint8_t>(gameMode),
    };

    SnapshotEmitContext ctx{env, outBase64, nullptr};
    return static_cast<jint>(gb_persist_profile_encode_base64(&input, &ctx, onStringToSlot0));
}

jint nativeDecodeProfileBase64(JNIEnv* env,
                               jclass,
                               jstring jEncoded,
                               jobject outProfiles) {
    std::string encoded;
    if (!jstringToUtf8(env, jEncoded, encoded) || outProfiles == nullptr) {
        return kErrInvalidInput;
    }
    SnapshotEmitContext ctx{env, nullptr, outProfiles};
    return static_cast<jint>(gb_persist_profile_decode_base64(
        reinterpret_cast<const std::uint8_t*>(encoded.data()),
        encoded.size(),
        &ctx,
        onProfileToList));
}

// ---------- Unified Journal & Transaction JNI Handlers ----------

jint nativeLoadJournal(JNIEnv* env,
                       jclass,
                       jstring jPath,
                       jlongArray outGen,
                       jintArray outState,
                       jobjectArray outMeta,
                       jobject outTuning,
                       jobject outExtended) {
    std::string path;
    if (!jstringToUtf8(env, jPath, path) || path.empty()) {
        return kErrInvalidInput;
    }
    std::uint64_t genVal = 0;
    std::uint8_t stateVal = 0;
    JournalEmitContext ctx{env, outMeta, outTuning, outExtended};
    const std::int32_t rc = gb_persist_journal_load(
        reinterpret_cast<const std::uint8_t*>(path.data()),
        path.size(),
        &genVal,
        &stateVal,
        &ctx,
        outMeta != nullptr ? onJournalPkgToMeta0 : nullptr,
        outMeta != nullptr ? onJournalChannelToMeta1 : nullptr,
        outTuning != nullptr ? onTuningToList : nullptr,
        outExtended != nullptr ? onExtendedToList : nullptr);
    writeOutLong(env, outGen, 0, static_cast<jlong>(genVal));
    writeOutInt(env, outState, 0, static_cast<jint>(stateVal));
    return static_cast<jint>(rc);
}

jint nativeHasPendingRecovery(JNIEnv* env,
                              jclass,
                              jstring jPath,
                              jbooleanArray outPending) {
    std::string path;
    if (!jstringToUtf8(env, jPath, path) || path.empty()) {
        return kErrInvalidInput;
    }
    bool pending = false;
    const std::int32_t rc = gb_persist_journal_has_pending(
        reinterpret_cast<const std::uint8_t*>(path.data()),
        path.size(),
        &pending);
    writeOutBool(env, outPending, 0, pending);
    return static_cast<jint>(rc);
}

jint nativeSetSessionMetadata(JNIEnv* env,
                              jclass,
                              jstring jPath,
                              jstring jPkg,
                              jstring jChannel) {
    std::string path;
    if (!jstringToUtf8(env, jPath, path) || path.empty()) {
        return kErrInvalidInput;
    }
    std::string pkg;
    const bool hasPkg = jPkg != nullptr;
    if (hasPkg && !jstringToUtf8(env, jPkg, pkg)) {
        return kErrInvalidInput;
    }
    std::string channel;
    const bool hasChannel = jChannel != nullptr;
    if (hasChannel && !jstringToUtf8(env, jChannel, channel)) {
        return kErrInvalidInput;
    }
    return static_cast<jint>(gb_persist_journal_set_session_meta(
        reinterpret_cast<const std::uint8_t*>(path.data()),
        path.size(),
        hasPkg,
        hasPkg ? reinterpret_cast<const std::uint8_t*>(pkg.data()) : nullptr,
        pkg.size(),
        hasChannel,
        hasChannel ? reinterpret_cast<const std::uint8_t*>(channel.data()) : nullptr,
        channel.size()));
}

jint nativeReplaceTuningEntries(JNIEnv* env,
                                jclass,
                                jstring jPath,
                                jobjectArray jKeys,
                                jobjectArray jBefores,
                                jobjectArray jRequesteds,
                                jintArray jBoots,
                                jintArray jOwners,
                                jint txState,
                                jlongArray outGen) {
    std::string path;
    if (!jstringToUtf8(env, jPath, path) || path.empty() || txState < 0 || txState > 255) {
        return kErrInvalidInput;
    }
    std::vector<std::string> kStore, bStore, rStore;
    std::vector<GbTuningEntryInput> entries;
    if (!readTuningArrays(
            env, jKeys, jBefores, jRequesteds, jBoots, jOwners, kStore, bStore, rStore, entries)) {
        return kErrInvalidInput;
    }
    std::uint64_t genVal = 0;
    const std::int32_t rc = gb_persist_journal_replace_tuning(
        reinterpret_cast<const std::uint8_t*>(path.data()),
        path.size(),
        entries.empty() ? nullptr : entries.data(),
        entries.size(),
        static_cast<std::uint8_t>(txState),
        &genVal);
    writeOutLong(env, outGen, 0, static_cast<jlong>(genVal));
    return static_cast<jint>(rc);
}

jint nativeRecordExtendedEntries(JNIEnv* env,
                                 jclass,
                                 jstring jPath,
                                 jobjectArray jKeys,
                                 jobjectArray jKinds,
                                 jobjectArray jPrevs,
                                 jobjectArray jExtras,
                                 jintArray jOwners,
                                 jbooleanArray outRecorded) {
    std::string path;
    if (!jstringToUtf8(env, jPath, path) || path.empty()) {
        return kErrInvalidInput;
    }
    std::vector<std::string> kStore, kindStore, prevStore, extraStore;
    std::vector<GbExtendedEntryInput> entries;
    if (!readExtendedArrays(
            env, jKeys, jKinds, jPrevs, jExtras, jOwners,
            kStore, kindStore, prevStore, extraStore, entries)) {
        return kErrInvalidInput;
    }
    bool recorded = false;
    const std::int32_t rc = gb_persist_journal_record_extended(
        reinterpret_cast<const std::uint8_t*>(path.data()),
        path.size(),
        entries.empty() ? nullptr : entries.data(),
        entries.size(),
        &recorded);
    writeOutBool(env, outRecorded, 0, recorded);
    return static_cast<jint>(rc);
}

jint nativeRemoveExtendedEntry(JNIEnv* env,
                               jclass,
                               jstring jPath,
                               jstring jKey,
                               jbooleanArray outRemoved) {
    std::string path;
    std::string key;
    if (!jstringToUtf8(env, jPath, path) || path.empty() ||
        !jstringToUtf8(env, jKey, key) || key.empty()) {
        return kErrInvalidInput;
    }
    bool removed = false;
    const std::int32_t rc = gb_persist_journal_remove_extended(
        reinterpret_cast<const std::uint8_t*>(path.data()),
        path.size(),
        reinterpret_cast<const std::uint8_t*>(key.data()),
        key.size(),
        &removed);
    writeOutBool(env, outRemoved, 0, removed);
    return static_cast<jint>(rc);
}

jint nativeBeginApplyTransaction(JNIEnv* env,
                                 jclass,
                                 jstring jPath,
                                 jobjectArray jKeys,
                                 jobjectArray jBefores,
                                 jobjectArray jRequesteds,
                                 jintArray jBoots,
                                 jintArray jOwners,
                                 jlongArray outGen) {
    std::string path;
    if (!jstringToUtf8(env, jPath, path) || path.empty()) {
        return kErrInvalidInput;
    }
    std::vector<std::string> kStore, bStore, rStore;
    std::vector<GbTuningEntryInput> entries;
    if (!readTuningArrays(
            env, jKeys, jBefores, jRequesteds, jBoots, jOwners, kStore, bStore, rStore, entries)) {
        return kErrInvalidInput;
    }
    std::uint64_t genVal = 0;
    const std::int32_t rc = gb_persist_tx_begin_apply(
        reinterpret_cast<const std::uint8_t*>(path.data()),
        path.size(),
        entries.empty() ? nullptr : entries.data(),
        entries.size(),
        &genVal);
    writeOutLong(env, outGen, 0, static_cast<jlong>(genVal));
    return static_cast<jint>(rc);
}

jint nativeCommitApplyTransaction(JNIEnv* env,
                                  jclass,
                                  jstring jPath,
                                  jlongArray outGen) {
    std::string path;
    if (!jstringToUtf8(env, jPath, path) || path.empty()) {
        return kErrInvalidInput;
    }
    std::uint64_t genVal = 0;
    const std::int32_t rc = gb_persist_tx_commit_apply(
        reinterpret_cast<const std::uint8_t*>(path.data()),
        path.size(),
        &genVal);
    writeOutLong(env, outGen, 0, static_cast<jlong>(genVal));
    return static_cast<jint>(rc);
}

jint nativeBeginRollbackPlan(JNIEnv* env,
                             jclass,
                             jstring jPath,
                             jint currentBoot,
                             jobjectArray jFilterKeys,
                             jlongArray outGen,
                             jintArray outState,
                             jobject outSteps) {
    std::string path;
    if (!jstringToUtf8(env, jPath, path) || path.empty() || outSteps == nullptr) {
        return kErrInvalidInput;
    }
    std::vector<std::string> filterStore;
    std::vector<GbStrSlice> filterSlices;
    const bool hasFilter = jFilterKeys != nullptr;
    if (hasFilter && !readStringArray(env, jFilterKeys, filterStore, filterSlices)) {
        return kErrInvalidInput;
    }
    std::uint64_t genVal = 0;
    std::uint8_t stateVal = 0;
    JournalEmitContext ctx{env, nullptr, outSteps, nullptr};
    const std::int32_t rc = gb_persist_tx_begin_rollback(
        reinterpret_cast<const std::uint8_t*>(path.data()),
        path.size(),
        static_cast<std::int32_t>(currentBoot),
        hasFilter,
        filterSlices.empty() ? nullptr : filterSlices.data(),
        filterSlices.size(),
        &genVal,
        &stateVal,
        &ctx,
        onRollbackStepToList);
    writeOutLong(env, outGen, 0, static_cast<jlong>(genVal));
    writeOutInt(env, outState, 0, static_cast<jint>(stateVal));
    return static_cast<jint>(rc);
}

jint nativeCompleteRollback(JNIEnv* env,
                            jclass,
                            jstring jPath,
                            jobjectArray jResolvedKeys,
                            jobjectArray jFilterKeys,
                            jlongArray outGen,
                            jintArray outState,
                            jintArray outCounts) {
    std::string path;
    if (!jstringToUtf8(env, jPath, path) || path.empty() || jResolvedKeys == nullptr) {
        return kErrInvalidInput;
    }
    std::vector<std::string> resolvedStore;
    std::vector<GbStrSlice> resolvedSlices;
    if (!readStringArray(env, jResolvedKeys, resolvedStore, resolvedSlices)) {
        return kErrInvalidInput;
    }
    std::vector<std::string> filterStore;
    std::vector<GbStrSlice> filterSlices;
    const bool hasFilter = jFilterKeys != nullptr;
    if (hasFilter && !readStringArray(env, jFilterKeys, filterStore, filterSlices)) {
        return kErrInvalidInput;
    }
    std::uint64_t genVal = 0;
    std::uint8_t stateVal = 0;
    std::size_t remFilter = 0;
    std::size_t remTotal = 0;
    const std::int32_t rc = gb_persist_tx_complete_rollback(
        reinterpret_cast<const std::uint8_t*>(path.data()),
        path.size(),
        resolvedSlices.empty() ? nullptr : resolvedSlices.data(),
        resolvedSlices.size(),
        hasFilter,
        filterSlices.empty() ? nullptr : filterSlices.data(),
        filterSlices.size(),
        &genVal,
        &stateVal,
        &remFilter,
        &remTotal);
    writeOutLong(env, outGen, 0, static_cast<jlong>(genVal));
    writeOutInt(env, outState, 0, static_cast<jint>(stateVal));
    writeOutInt(env, outCounts, 0, static_cast<jint>(remFilter));
    writeOutInt(env, outCounts, 1, static_cast<jint>(remTotal));
    return static_cast<jint>(rc);
}

// ---------- Persistent Guard Registry JNI Handlers ----------

jint nativeGuardList(JNIEnv* env, jclass, jstring jPath, jobject outTickets) {
    std::string path;
    if (!jstringToUtf8(env, jPath, path) || path.empty() || outTickets == nullptr) {
        return kErrInvalidInput;
    }
    GuardEmitContext ctx{env, outTickets, nullptr};
    return static_cast<jint>(gb_persist_guard_list(
        reinterpret_cast<const std::uint8_t*>(path.data()),
        path.size(),
        &ctx,
        onGuardPrimary));
}

jint nativeGuardRegister(JNIEnv* env,
                         jclass,
                         jstring jPath,
                         jstring jTicketId,
                         jstring jActionId,
                         jstring jActionLabel,
                         jlong startedMonoMs,
                         jlong deadlineMonoMs,
                         jlong startedWallMs,
                         jint bootCount,
                         jobject outTickets) {
    std::string path;
    std::string ticketId;
    std::string actionId;
    std::string actionLabel;
    if (!jstringToUtf8(env, jPath, path) || path.empty() ||
        !jstringToUtf8(env, jTicketId, ticketId) ||
        !jstringToUtf8(env, jActionId, actionId) ||
        !jstringToUtf8(env, jActionLabel, actionLabel) ||
        outTickets == nullptr) {
        return kErrInvalidInput;
    }
    const GbGuardTicketInput input{
        reinterpret_cast<const std::uint8_t*>(ticketId.data()),
        ticketId.size(),
        reinterpret_cast<const std::uint8_t*>(actionId.data()),
        actionId.size(),
        reinterpret_cast<const std::uint8_t*>(actionLabel.data()),
        actionLabel.size(),
        static_cast<std::int64_t>(startedMonoMs),
        static_cast<std::int64_t>(deadlineMonoMs),
        static_cast<std::int64_t>(startedWallMs),
        static_cast<std::int32_t>(bootCount),
    };
    GuardEmitContext ctx{env, outTickets, nullptr};
    return static_cast<jint>(gb_persist_guard_register(
        reinterpret_cast<const std::uint8_t*>(path.data()),
        path.size(),
        &input,
        &ctx,
        onGuardPrimary));
}

jint nativeGuardTake(JNIEnv* env,
                     jclass,
                     jstring jPath,
                     jstring jTicketId,
                     jbooleanArray outTakenFlag,
                     jobject outTakenTicket,
                     jobject outRemaining) {
    std::string path;
    std::string ticketId;
    if (!jstringToUtf8(env, jPath, path) || path.empty() ||
        !jstringToUtf8(env, jTicketId, ticketId) || ticketId.empty()) {
        return kErrInvalidInput;
    }
    bool taken = false;
    GuardEmitContext ctx{env, outTakenTicket, outRemaining};
    const std::int32_t rc = gb_persist_guard_take(
        reinterpret_cast<const std::uint8_t*>(path.data()),
        path.size(),
        reinterpret_cast<const std::uint8_t*>(ticketId.data()),
        ticketId.size(),
        &taken,
        &ctx,
        outTakenTicket != nullptr ? onGuardPrimary : nullptr,
        outRemaining != nullptr ? onGuardSecondary : nullptr);
    writeOutBool(env, outTakenFlag, 0, taken);
    return static_cast<jint>(rc);
}

jint nativeGuardDrainExpired(JNIEnv* env,
                             jclass,
                             jstring jPath,
                             jlong nowMonoMs,
                             jint currentBoot,
                             jobject outExpired,
                             jobject outRemaining) {
    std::string path;
    if (!jstringToUtf8(env, jPath, path) || path.empty()) {
        return kErrInvalidInput;
    }
    GuardEmitContext ctx{env, outExpired, outRemaining};
    return static_cast<jint>(gb_persist_guard_drain_expired(
        reinterpret_cast<const std::uint8_t*>(path.data()),
        path.size(),
        static_cast<std::int64_t>(nowMonoMs),
        static_cast<std::int32_t>(currentBoot),
        &ctx,
        outExpired != nullptr ? onGuardPrimary : nullptr,
        outRemaining != nullptr ? onGuardSecondary : nullptr));
}

jint nativeGuardClearAll(JNIEnv* env, jclass, jstring jPath, jobject outRemoved) {
    std::string path;
    if (!jstringToUtf8(env, jPath, path) || path.empty()) {
        return kErrInvalidInput;
    }
    GuardEmitContext ctx{env, outRemoved, nullptr};
    return static_cast<jint>(gb_persist_guard_clear_all(
        reinterpret_cast<const std::uint8_t*>(path.data()),
        path.size(),
        &ctx,
        outRemoved != nullptr ? onGuardPrimary : nullptr));
}

JNINativeMethod kPersistenceMethods[] = {
    {const_cast<char*>("nativeLoadProfileSnapshot"),
     const_cast<char*>("(Ljava/lang/String;[Ljava/lang/String;Ljava/util/ArrayList;)I"),
     reinterpret_cast<void*>(nativeLoadProfileSnapshot)},
    {const_cast<char*>("nativeGetProfile"),
     const_cast<char*>("(Ljava/lang/String;Ljava/lang/String;[ZLjava/util/ArrayList;)I"),
     reinterpret_cast<void*>(nativeGetProfile)},
    {const_cast<char*>("nativeUpsertProfile"),
     const_cast<char*>(
         "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;ZIZFLjava/lang/String;ILjava/lang/String;ZIZ[Ljava/lang/String;Ljava/util/ArrayList;)I"),
     reinterpret_cast<void*>(nativeUpsertProfile)},
    {const_cast<char*>("nativeRemoveProfile"),
     const_cast<char*>("(Ljava/lang/String;Ljava/lang/String;[Z[Ljava/lang/String;Ljava/util/ArrayList;)I"),
     reinterpret_cast<void*>(nativeRemoveProfile)},
    {const_cast<char*>("nativeQuarantineProfileStore"),
     const_cast<char*>("(Ljava/lang/String;J[Ljava/lang/String;)I"),
     reinterpret_cast<void*>(nativeQuarantineProfileStore)},
    {const_cast<char*>("nativeEncodeProfileBase64"),
     const_cast<char*>(
         "(Ljava/lang/String;Ljava/lang/String;ZIZFLjava/lang/String;ILjava/lang/String;ZI[Ljava/lang/String;)I"),
     reinterpret_cast<void*>(nativeEncodeProfileBase64)},
    {const_cast<char*>("nativeDecodeProfileBase64"),
     const_cast<char*>("(Ljava/lang/String;Ljava/util/ArrayList;)I"),
     reinterpret_cast<void*>(nativeDecodeProfileBase64)},
    {const_cast<char*>("nativeLoadJournal"),
     const_cast<char*>(
         "(Ljava/lang/String;[J[I[Ljava/lang/String;Ljava/util/ArrayList;Ljava/util/ArrayList;)I"),
     reinterpret_cast<void*>(nativeLoadJournal)},
    {const_cast<char*>("nativeHasPendingRecovery"),
     const_cast<char*>("(Ljava/lang/String;[Z)I"),
     reinterpret_cast<void*>(nativeHasPendingRecovery)},
    {const_cast<char*>("nativeSetSessionMetadata"),
     const_cast<char*>("(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)I"),
     reinterpret_cast<void*>(nativeSetSessionMetadata)},
    {const_cast<char*>("nativeReplaceTuningEntries"),
     const_cast<char*>(
         "(Ljava/lang/String;[Ljava/lang/String;[Ljava/lang/String;[Ljava/lang/String;[I[II[J)I"),
     reinterpret_cast<void*>(nativeReplaceTuningEntries)},
    {const_cast<char*>("nativeRecordExtendedEntries"),
     const_cast<char*>(
         "(Ljava/lang/String;[Ljava/lang/String;[Ljava/lang/String;[Ljava/lang/String;[Ljava/lang/String;[I[Z)I"),
     reinterpret_cast<void*>(nativeRecordExtendedEntries)},
    {const_cast<char*>("nativeRemoveExtendedEntry"),
     const_cast<char*>("(Ljava/lang/String;Ljava/lang/String;[Z)I"),
     reinterpret_cast<void*>(nativeRemoveExtendedEntry)},
    {const_cast<char*>("nativeBeginApplyTransaction"),
     const_cast<char*>(
         "(Ljava/lang/String;[Ljava/lang/String;[Ljava/lang/String;[Ljava/lang/String;[I[I[J)I"),
     reinterpret_cast<void*>(nativeBeginApplyTransaction)},
    {const_cast<char*>("nativeCommitApplyTransaction"),
     const_cast<char*>("(Ljava/lang/String;[J)I"),
     reinterpret_cast<void*>(nativeCommitApplyTransaction)},
    {const_cast<char*>("nativeBeginRollbackPlan"),
     const_cast<char*>("(Ljava/lang/String;I[Ljava/lang/String;[J[ILjava/util/ArrayList;)I"),
     reinterpret_cast<void*>(nativeBeginRollbackPlan)},
    {const_cast<char*>("nativeCompleteRollback"),
     const_cast<char*>("(Ljava/lang/String;[Ljava/lang/String;[Ljava/lang/String;[J[I[I)I"),
     reinterpret_cast<void*>(nativeCompleteRollback)},
    {const_cast<char*>("nativeGuardList"),
     const_cast<char*>("(Ljava/lang/String;Ljava/util/ArrayList;)I"),
     reinterpret_cast<void*>(nativeGuardList)},
    {const_cast<char*>("nativeGuardRegister"),
     const_cast<char*>(
         "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;JJJILjava/util/ArrayList;)I"),
     reinterpret_cast<void*>(nativeGuardRegister)},
    {const_cast<char*>("nativeGuardTake"),
     const_cast<char*>(
         "(Ljava/lang/String;Ljava/lang/String;[ZLjava/util/ArrayList;Ljava/util/ArrayList;)I"),
     reinterpret_cast<void*>(nativeGuardTake)},
    {const_cast<char*>("nativeGuardDrainExpired"),
     const_cast<char*>("(Ljava/lang/String;JILjava/util/ArrayList;Ljava/util/ArrayList;)I"),
     reinterpret_cast<void*>(nativeGuardDrainExpired)},
    {const_cast<char*>("nativeGuardClearAll"),
     const_cast<char*>("(Ljava/lang/String;Ljava/util/ArrayList;)I"),
     reinterpret_cast<void*>(nativeGuardClearAll)},
};

}  // namespace

namespace gb::jni {

bool registerPersistenceNatives(JNIEnv* env) noexcept {
    if (env == nullptr) return false;
    jclass localBridge = env->FindClass(
        "com/thapp/gamebooster/infrastructure/persistence/NativePersistenceBridge");
    if (localBridge == nullptr) {
        if (env->ExceptionCheck()) env->ExceptionClear();
        return false;
    }

    jclass arrayListClass = env->FindClass("java/util/ArrayList");
    if (arrayListClass == nullptr) {
        if (env->ExceptionCheck()) env->ExceptionClear();
        env->DeleteLocalRef(localBridge);
        return false;
    }

    gCreateProfileMethod = env->GetStaticMethodID(
        localBridge,
        "createProfileRecord",
        "(Ljava/lang/String;Ljava/lang/String;ZIZFLjava/lang/String;ILjava/lang/String;ZI)Ljava/lang/Object;");
    gCreateTuningMethod = env->GetStaticMethodID(
        localBridge,
        "createTuningRecord",
        "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;II)Ljava/lang/Object;");
    gCreateExtendedMethod = env->GetStaticMethodID(
        localBridge,
        "createExtendedRecord",
        "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;I)Ljava/lang/Object;");
    gCreateRollbackStepMethod = env->GetStaticMethodID(
        localBridge,
        "createRollbackStep",
        "(ILjava/lang/String;Ljava/lang/String;Ljava/lang/String;II)Ljava/lang/Object;");
    gCreateGuardTicketMethod = env->GetStaticMethodID(
        localBridge,
        "createGuardTicket",
        "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;JJJI)Ljava/lang/Object;");
    gArrayListAddMethod = env->GetMethodID(arrayListClass, "add", "(Ljava/lang/Object;)Z");
    env->DeleteLocalRef(arrayListClass);

    if (gCreateProfileMethod == nullptr ||
        gCreateTuningMethod == nullptr ||
        gCreateExtendedMethod == nullptr ||
        gCreateRollbackStepMethod == nullptr ||
        gCreateGuardTicketMethod == nullptr ||
        gArrayListAddMethod == nullptr ||
        env->ExceptionCheck()) {
        if (env->ExceptionCheck()) env->ExceptionClear();
        env->DeleteLocalRef(localBridge);
        return false;
    }

    auto* globalBridge = static_cast<jclass>(env->NewGlobalRef(localBridge));
    if (globalBridge == nullptr) {
        env->DeleteLocalRef(localBridge);
        return false;
    }
    if (gBridgeClass != nullptr) {
        env->DeleteGlobalRef(gBridgeClass);
    }
    gBridgeClass = globalBridge;

    const jint registered = env->RegisterNatives(
        localBridge,
        kPersistenceMethods,
        static_cast<jint>(sizeof(kPersistenceMethods) / sizeof(kPersistenceMethods[0])));
    env->DeleteLocalRef(localBridge);
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        return false;
    }
    return registered == JNI_OK;
}

}  // namespace gb::jni
