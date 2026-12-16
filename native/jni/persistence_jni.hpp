#pragma once

#include <jni.h>

namespace gb::jni {

[[nodiscard]] bool registerPersistenceNatives(JNIEnv* env) noexcept;

}  // namespace gb::jni
