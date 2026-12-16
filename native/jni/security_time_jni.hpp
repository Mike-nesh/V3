#pragma once

#include <jni.h>

namespace gb::jni {

[[nodiscard]] bool registerSecurityTimeNatives(JNIEnv* env) noexcept;

}  // namespace gb::jni
