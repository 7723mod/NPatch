#include "bypass_sig.h"
#include "seccompv.h"
#include "svc_bypass.h"

#include "common/logging.h"
#include "native_util.h"

#include <link.h>

namespace lspd {

    void PrepareLibHideSnapshots() {}

    void RefreshLibHideSnapshots() {}

    int open_sanitized_proc_file(const char*, const void*) {
        return -1;
    }

    int IteratePhdrUnfiltered(int (*callback)(struct dl_phdr_info*, size_t, void*), void* data) {
        return dl_iterate_phdr(callback, data);
    }

    bool IsModuleOrFrameworkLibraryPath(const char*) {
        return false;
    }

    const char* FindLibSnapshotPathByVisiblePathSignalSafe(const char*) {
        return nullptr;
    }

    const char* FindLibSnapshotVisiblePathByFdSignalSafe(int) {
        return nullptr;
    }

    int OpenReadOnlyBypassingSeccomp(const char*) {
        return -1;
    }

    void RefreshSeccompModuleRanges() {}

    LSP_DEF_NATIVE_METHOD(void, SigBypass, enableOpenatHook,
                          [[maybe_unused]] jstring jOrigApkPath,
                          [[maybe_unused]] jstring jCacheApkPath,
                          [[maybe_unused]] jstring jPkgName,
                          [[maybe_unused]] jboolean jHide) {}

    LSP_DEF_NATIVE_METHOD(void, SigBypass, enableOpenatHookMinimal,
                          [[maybe_unused]] jstring jOrigApkPath,
                          [[maybe_unused]] jstring jCacheApkPath,
                          [[maybe_unused]] jstring jPkgName,
                          [[maybe_unused]] jboolean jHide) {}

    LSP_DEF_NATIVE_METHOD(void, SigBypass, enableSeccompCompanion,
                          [[maybe_unused]] jstring jOrigApkPath,
                          [[maybe_unused]] jstring jCacheApkPath,
                          [[maybe_unused]] jstring jPkgName,
                          [[maybe_unused]] jboolean jHide) {}

    LSP_DEF_NATIVE_METHOD(void, SigBypass, setModuleNativeLibraryRoots,
                          [[maybe_unused]] jobjectArray jRoots) {}

    LSP_DEF_NATIVE_METHOD(void, SigBypass, disableOpenatHook) {}

    LSP_DEF_NATIVE_METHOD(jboolean, SigBypass, enableSvcRedirect,
                          [[maybe_unused]] jstring jTargetPath,
                          [[maybe_unused]] jstring jRedirectPath,
                          [[maybe_unused]] jstring jPkgName) {
        return JNI_FALSE;
    }

    LSP_DEF_NATIVE_METHOD(jboolean, FunPatch, enableSeccompV2Redirect,
                          [[maybe_unused]] jstring jCurrentPath,
                          [[maybe_unused]] jstring jOriginalPath,
                          [[maybe_unused]] jstring jPkgName) {
        return JNI_FALSE;
    }

    LSP_DEF_NATIVE_METHOD(void, FunPatch, refreshModuleLoadedRanges) {}

    LSP_DEF_NATIVE_METHOD(void, FunPatch, setModuleLibraryLoading,
                          [[maybe_unused]] jboolean loading) {}

    namespace {
        JNINativeMethod gSigBypassMethods[] = {
            LSP_NATIVE_METHOD(SigBypass, enableOpenatHook, "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Z)V"),
            LSP_NATIVE_METHOD(SigBypass, enableOpenatHookMinimal, "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Z)V"),
            LSP_NATIVE_METHOD(SigBypass, enableSeccompCompanion, "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Z)V"),
            LSP_NATIVE_METHOD(SigBypass, setModuleNativeLibraryRoots, "([Ljava/lang/String;)V"),
            LSP_NATIVE_METHOD(SigBypass, disableOpenatHook, "()V"),
        };

        JNINativeMethod gSvcBypassMethods[] = {
            LSP_NATIVE_METHOD(SigBypass, enableSvcRedirect, "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)Z"),
        };

        JNINativeMethod gFunPatchMethods[] = {
            LSP_NATIVE_METHOD(FunPatch, enableSeccompV2Redirect, "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)Z"),
            LSP_NATIVE_METHOD(FunPatch, refreshModuleLoadedRanges, "()V"),
            LSP_NATIVE_METHOD(FunPatch, setModuleLibraryLoading, "(Z)V"),
        };
    }  // namespace

    void RegisterBypass(JNIEnv* env) {
        LOGI("SigBypass native hooks are omitted on armeabi-v7a");
        RegisterNativeMethodsInternal(
            env, GetNativeBridgeSignature() + "SigBypass", gSigBypassMethods,
            static_cast<jint>(sizeof(gSigBypassMethods) / sizeof(gSigBypassMethods[0])));
    }

    void RegisterSvcBypass(JNIEnv* env) {
        RegisterNativeMethodsInternal(
            env, GetNativeBridgeSignature() + "SigBypass", gSvcBypassMethods,
            static_cast<jint>(sizeof(gSvcBypassMethods) / sizeof(gSvcBypassMethods[0])));
    }

    void RegisterSeccompV(JNIEnv* env) {
        RegisterNativeMethodsInternal(
            env, GetNativeBridgeSignature() + "FunPatch", gFunPatchMethods,
            static_cast<jint>(sizeof(gFunPatchMethods) / sizeof(gFunPatchMethods[0])));
    }

}  // namespace lspd
