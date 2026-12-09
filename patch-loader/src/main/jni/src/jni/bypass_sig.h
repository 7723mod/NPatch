#pragma once
#include <cstdint>
#include <jni.h>
#include <link.h>

namespace lspd {

    void RegisterBypass(JNIEnv* env);
    void PrepareLibHideSnapshots();
    void RefreshLibHideSnapshots();
    // A null caller_pc denotes a trusted Seccomp request and forces sanitization.
    int open_sanitized_proc_file(const char* pathname, const void* caller_pc);
    int IteratePhdrUnfiltered(int (*callback)(struct dl_phdr_info*, size_t, void*), void* data);
    bool IsModuleOrFrameworkLibraryPath(const char* path);
    const char* FindLibSnapshotPathByVisiblePathSignalSafe(const char* pathname);
    const char* FindLibSnapshotVisiblePathByFdSignalSafe(int fd);

} // namespace lspd
