#pragma once

#include <jni.h>

namespace lspd {

    void RegisterSeccompV(JNIEnv* env);
    int OpenReadOnlyBypassingSeccomp(const char* pathname);
    void RefreshSeccompModuleRanges();

} // namespace lspd
