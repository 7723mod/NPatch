//
// Created by VIP on 2021/4/25.
// Modified  by HSSkyBoy on 2025/12/15
//

#include "bypass_sig.h"

#include "native_util.h"
#include "seccompv.h"
#include "core/native_api.h"
#include "common/logging.h"
#include "core/context.h"
#include "elf/elf_image.h"
#include "patch_loader.h"
#include "proc_fd_path.h"
#include "sig_bypass_paths.h"
#include "utils/hook_helper.hpp"
#include "utils/jni_helper.hpp"
#include "dobby.h"
#include <dlfcn.h>
#include <algorithm>
#include <array>
#include <atomic>
#include <cctype>
#include <cerrno>
#include <charconv>
#include <cstdio>
#include <string_view>
#include <type_traits>
#include <fcntl.h>
#include <link.h>
#include <linux/memfd.h>
#include <linux/stat.h>
#include <limits.h>
#include <sys/mman.h>
#include <sys/stat.h>
#include <sys/syscall.h>
#include <sys/sysmacros.h>
#include <sys/types.h>
#include <sys/vfs.h>
#include <unistd.h>
#include <cstdarg>
#include <cstdlib>
#include <string>
#include <cstring>
#include <memory>
#include <mutex>
#include <vector>

using lsplant::operator""_sym;

namespace lspd {

    using OpenAtFn = int(*)(int, const char*, int, ...);
    using OpenFn = int(*)(const char*, int, ...);
    using Open2Fn = int(*)(const char*, int);
    using AccessFn = int(*)(const char*, int);
    using ReadlinkFn = ssize_t(*)(const char*, char*, size_t);
    using ReadlinkAtFn = ssize_t(*)(int, const char*, char*, size_t);
    using RealpathFn = char*(*)(const char*, char*);
    using StatFn = int(*)(const char*, struct stat*);
    using Stat64Fn = int(*)(const char*, struct stat64*);
    using FstatAtFn = int(*)(int, const char*, struct stat*, int);
    using FstatAt64Fn = int(*)(int, const char*, struct stat64*, int);
    using StatFsFn = int(*)(const char*, struct statfs*);
    using StatxFn = int(*)(int, const char*, int, unsigned int, struct statx*);
    using CloseFn = int(*)(int);
    using FopenFn = FILE*(*)(const char*, const char*);
    using ReadFn = ssize_t(*)(int, void*, size_t);
    using Pread64Fn = ssize_t(*)(int, void*, size_t, off64_t);
    using LseekFn = off_t(*)(int, off_t, int);
    using MmapFn = void*(*)(void*, size_t, int, int, int, off_t);
    using DlIteratePhdrFn = int(*)(int (*)(struct dl_phdr_info*, size_t, void*), void*);

    static std::string targetApkPath;
    static std::string redirectApkPath;
    static std::string currentPackageName;
    static std::vector<std::string> moduleNativeLibraryRoots;
    static std::atomic<bool> g_has_module_roots{false};
    static void *openat_target = nullptr;
    static void *openat64_target = nullptr;
    static void *open_target = nullptr;
    static void *open64_target = nullptr;
    static void *__open_2_target = nullptr;
    static void *access_target = nullptr;
    static void *readlink_target = nullptr;
    static void *readlinkat_target = nullptr;
    static void *realpath_target = nullptr;
    static void *stat_target = nullptr;
    static void *lstat_target = nullptr;
    static void *stat64_target = nullptr;
    static void *lstat64_target = nullptr;
    static void *statfs_target = nullptr;
    static void *statx_target = nullptr;
    static void *fopen_target = nullptr;
    static void *dl_iterate_phdr_target = nullptr;
    static std::atomic<OpenAtFn> openat_backup{nullptr};
    static std::atomic<OpenAtFn> openat64_backup{nullptr};
    static std::atomic<OpenFn> open_backup{nullptr};
    static std::atomic<OpenFn> open64_backup{nullptr};
    static std::atomic<Open2Fn> __open_2_backup{nullptr};
    static std::atomic<AccessFn> access_backup{nullptr};
    static std::atomic<ReadlinkFn> readlink_backup{nullptr};
    static std::atomic<ReadlinkAtFn> readlinkat_backup{nullptr};
    static std::atomic<RealpathFn> realpath_backup{nullptr};
    static std::atomic<StatFn> stat_backup{nullptr};
    static std::atomic<StatFn> lstat_backup{nullptr};
    static std::atomic<Stat64Fn> stat64_backup{nullptr};
    static std::atomic<Stat64Fn> lstat64_backup{nullptr};
    static std::atomic<FstatAtFn> fstatat_backup{nullptr};
    static std::atomic<FstatAt64Fn> fstatat64_backup{nullptr};
    static std::atomic<StatFsFn> statfs_backup{nullptr};
    static std::atomic<StatxFn> statx_backup{nullptr};
    static std::atomic<FopenFn> fopen_backup{nullptr};
    static std::atomic<DlIteratePhdrFn> dl_iterate_phdr_backup{nullptr};
    static bool openat_hook_installed = false;
    static bool openat64_hook_installed = false;
    static bool open_hook_installed = false;
    static bool open64_hook_installed = false;
    static bool __open_2_hook_installed = false;
    static bool access_hook_installed = false;
    static bool readlink_hook_installed = false;
    static bool readlinkat_hook_installed = false;
    static bool realpath_hook_installed = false;
    static bool stat_hook_installed = false;
    static bool lstat_hook_installed = false;
    static bool stat64_hook_installed = false;
    static bool lstat64_hook_installed = false;
    static bool statfs_hook_installed = false;
    static bool statx_hook_installed = false;
    static bool fopen_hook_installed = false;
    static bool dl_iterate_phdr_hook_installed = false;
    static bool minimal_file_hook_mode = false;
    static bool g_lib_hide_enabled = false;
    static std::atomic<bool> g_lib_hide_enabled_atomic{false};
    static std::mutex g_path_mutex;
    static std::mutex g_snapshot_mutex;
    static thread_local bool g_openat_reentry = false;
    static thread_local bool g_fopen_reentry = false;
    static thread_local std::array<char, PATH_MAX> g_redirect_buffer;

    struct LibSnapshot {
        const char* soname;
        char path[PATH_MAX];
        char visible_path[PATH_MAX];
        int fd = -1;
        std::atomic<bool> ready{false};
    };

    struct MapEntry {
        uintptr_t start = 0;
        uintptr_t end = 0;
        unsigned long offset = 0;
        unsigned long long inode = 0;
        char perms[5] = {0};
        char dev[32] = {0};
        char path[PATH_MAX] = {0};
    };

    static LibSnapshot g_lib_snapshots[] = {
            {"libart.so", "", ""},
            {"libbinder.so", "", ""},
            {"libselinux.so", "", ""},
            // The bootstrap library is created as libnpatch-<random>.so; match by prefix so the
            // snapshot actually resolves instead of re-scanning /proc/self/maps on every pass.
            {"libnpatch-", "", ""},
            {"libandroid_runtime.so", "", ""},
            {"libc.so", "", ""},
    };

    static const char* const kSensitiveWords[] = {
            "frida",
            "rwxp",
            "zygisk",
            "lsposed",
            "lspd",
            "edxposed",
            "xposed",
            "riru",
            "npatch",
            "vector",
            "/data/local/tmp",
            "/data/adb/",
            nullptr,
    };

    static void ensure_lib_snapshots();

    static bool needs_mode(int flags) {
        if ((flags & O_CREAT) != 0) {
            return true;
        }
#ifdef O_TMPFILE
        if ((flags & O_TMPFILE) == O_TMPFILE) {
            return true;
        }
#endif
        return false;
    }

    static void copy_path(char* dest, const char* src) {
        CopyPathBuffer(dest, PATH_MAX, src);
    }

    static std::string to_lower(std::string value) {
        std::transform(value.begin(), value.end(), value.begin(), [](unsigned char c) {
            return static_cast<char>(std::tolower(c));
        });
        return value;
    }

    static bool contains_sensitive_word(const char* text) {
        if (text == nullptr) {
            return false;
        }
        std::string lower = to_lower(text);
        for (const char* const* word = kSensitiveWords; *word != nullptr; ++word) {
            if (lower.find(*word) != std::string::npos) {
                return true;
            }
        }
        return false;
    }

    static bool is_self_proc_file(const char* pathname, const char* name) {
        if (pathname == nullptr || name == nullptr) {
            return false;
        }

        char self_path[64];
        char proc_pid_path[64];
        char task_self_path[64];
        snprintf(self_path, sizeof(self_path), "/proc/self/%s", name);
        snprintf(proc_pid_path, sizeof(proc_pid_path), "/proc/%d/%s", getpid(), name);
        snprintf(task_self_path, sizeof(task_self_path), "/proc/thread-self/%s", name);
        return strcmp(pathname, self_path) == 0
               || strcmp(pathname, proc_pid_path) == 0
               || strcmp(pathname, task_self_path) == 0;
    }

    static bool is_maps_path(const char* pathname) {
        return is_self_proc_file(pathname, "maps");
    }

    static bool is_smaps_path(const char* pathname) {
        return is_self_proc_file(pathname, "smaps");
    }

    static bool is_mem_path(const char* pathname) {
        return is_self_proc_file(pathname, "mem");
    }

    static bool is_dev_fuse_path(const char* pathname) {
        return pathname != nullptr && strcmp(pathname, "/dev/fuse") == 0;
    }

    static bool parse_decimal_fd(const char* text, int* out_fd) {
        if (text == nullptr || out_fd == nullptr || *text == '\0') {
            return false;
        }
        int value = 0;
        for (const char* p = text; *p != '\0'; ++p) {
            if (*p < '0' || *p > '9') {
                return false;
            }
            value = value * 10 + (*p - '0');
            if (value < 0 || value > 65535) {
                return false;
            }
        }
        *out_fd = value;
        return true;
    }

    static bool parse_proc_fd_path(const char* pathname, int* out_fd) {
        if (pathname == nullptr || out_fd == nullptr) {
            return false;
        }
        static constexpr char self_fd_prefix[] = "/proc/self/fd/";
        static constexpr char thread_self_fd_prefix[] = "/proc/thread-self/fd/";
        if (strncmp(pathname, self_fd_prefix, sizeof(self_fd_prefix) - 1) == 0) {
            return parse_decimal_fd(pathname + sizeof(self_fd_prefix) - 1, out_fd);
        }
        if (strncmp(pathname, thread_self_fd_prefix, sizeof(thread_self_fd_prefix) - 1) == 0) {
            return parse_decimal_fd(pathname + sizeof(thread_self_fd_prefix) - 1, out_fd);
        }
        char pid_fd_prefix[64];
        int prefix_len = snprintf(pid_fd_prefix, sizeof(pid_fd_prefix), "/proc/%d/fd/", getpid());
        if (prefix_len > 0
            && strncmp(pathname, pid_fd_prefix, static_cast<size_t>(prefix_len)) == 0) {
            return parse_decimal_fd(pathname + prefix_len, out_fd);
        }
        return false;
    }



    static bool path_matches_target_locked(const char* pathname) {
        if (targetApkPath.empty()) return false;
        return PathMatchesTarget(pathname, targetApkPath.c_str(), targetApkPath.size());
    }

    static bool path_matches_redirect_locked(const char* pathname) {
        if (redirectApkPath.empty()) return false;
        return PathMatchesTarget(pathname, redirectApkPath.c_str(), redirectApkPath.size());
    }



    static int find_lib_snapshot_index_by_fd(int fd) {
        if (fd < 0) {
            return -1;
        }
        for (size_t i = 0; i < sizeof(g_lib_snapshots) / sizeof(g_lib_snapshots[0]); ++i) {
            if (g_lib_snapshots[i].fd == fd) {
                return static_cast<int>(i);
            }
        }
        return -1;
    }


    static const char* neutral_runtime_lib_path() {
        return sizeof(void*) == 8
               ? "/apex/com.android.runtime/lib64/bionic/libc.so"
               : "/apex/com.android.runtime/lib/bionic/libc.so";
    }

    static int find_lib_snapshot_index_by_visible_path(const char* pathname) {
        if (pathname == nullptr || !g_lib_hide_enabled) {
            return -1;
        }
        for (size_t i = 0; i < sizeof(g_lib_snapshots) / sizeof(g_lib_snapshots[0]); ++i) {
            const auto& snapshot = g_lib_snapshots[i];
            if (snapshot.path[0] == '\0' || snapshot.visible_path[0] == '\0') {
                continue;
            }
            if (strcmp(pathname, snapshot.visible_path) == 0) {
                return static_cast<int>(i);
            }
        }
        return -1;
    }

    static bool try_get_lib_snapshot_visible_path(const char* pathname, std::string* out) {
        if (pathname == nullptr || out == nullptr || !g_lib_hide_enabled) {
            return false;
        }
        int fd = -1;
        if (!parse_proc_fd_path(pathname, &fd)) {
            return false;
        }
        int snapshot_index = find_lib_snapshot_index_by_fd(fd);
        if (snapshot_index < 0) {
            return false;
        }
        const auto& snapshot = g_lib_snapshots[snapshot_index];
        *out = snapshot.visible_path[0] != '\0'
               ? snapshot.visible_path
               : neutral_runtime_lib_path();
        return true;
    }

    static const char* get_visible_or_redirected_path(const char* pathname,
                                                      bool prefer_visible,
                                                      std::string* storage) {
        if (pathname == nullptr || storage == nullptr) {
            return pathname;
        }

        {
            std::scoped_lock lock(g_path_mutex);
            if (prefer_visible && path_matches_redirect_locked(pathname)) {
                *storage = targetApkPath;
                return storage->c_str();
            }
            if (!prefer_visible && path_matches_target_locked(pathname)) {
                *storage = redirectApkPath;
                return storage->c_str();
            }
        }

        if (prefer_visible && try_get_lib_snapshot_visible_path(pathname, storage)) {
            return storage->c_str();
        }



        if (!prefer_visible) {
            int snapshot_index = find_lib_snapshot_index_by_visible_path(pathname);
            if (snapshot_index >= 0) {
                *storage = g_lib_snapshots[snapshot_index].path;
                return storage->c_str();
            }
        }

        return pathname;
    }

    // Content substitution only: when visible_path has an active redirect, this borrows the
    // redirect target's st_size/st_blocks so a size-based integrity check on visible_path still
    // matches what's actually being read through it. Identity (uid/gid/mode/dev/ino) is
    // deliberately left untouched by every caller below -- see the note on
    // OriginApkHelper.enforceReadOnly() in OriginApkHelper.java for why that's safe: the
    // redirect target (the private origin.apk cache) is chmod'd read-only at the source the
    // moment it's created, so a plain, unhooked stat/fstat of it already reports what ART and
    // any self-signature-checking app need to see (the real on-disk mode bits, not a disguise).
    //
    // An earlier revision of this function also forced uid/gid/mode/dev/ino to match
    // visible_path's real system identity, to spoof the redirect target as the installed
    // base.apk for apps that inspect those fields directly. That was dropped along with
    // hooked_fstat/hooked_fstat64 (see git history): it bought defense against a narrow class
    // of self-integrity checks, but its (dev, ino) fd-identity cache went stale across
    // concurrent origin.apk replacement, and a recycled inode could then get its write bits
    // wiped by mistake -- which is exactly what SQLiteReadOnlyDatabaseException reports were
    // tracing back to. Upstream JingMatrix/LSPatch's own bypass_sig.cpp takes the same
    // position deliberately: "a stat/access of the apk is left to report the real file."
    static bool query_redirected_statx(const char* visible_path, struct statx* stx) {
        if (visible_path == nullptr || stx == nullptr) {
            return false;
        }
        std::string redirected_path;
        const char* actual_path = get_visible_or_redirected_path(visible_path, false, &redirected_path);
        if (actual_path == visible_path) {
            return false;
        }
        memset(stx, 0, sizeof(*stx));
        long rc = syscall(__NR_statx, AT_FDCWD, actual_path, 0, STATX_BASIC_STATS, stx);
        return rc == 0;
    }

    template <typename StatLike>
    static bool rewrite_stat_like_result(const char* visible_path, StatLike* st) {
        if (visible_path == nullptr || st == nullptr) {
            return false;
        }
        struct statx stx = {};
        bool has_redirect = query_redirected_statx(visible_path, &stx);
        if (has_redirect) {
            // Borrow size/blocks only, so a size-based integrity check passes; identity and
            // mode bits are whatever the real stat of visible_path already reported.
            st->st_size = stx.stx_size;
            st->st_blocks = stx.stx_blocks;
            st->st_blksize = static_cast<decltype(st->st_blksize)>(stx.stx_blksize);
        }
        return has_redirect;
    }

    static bool rewrite_statx_result(const char* visible_path, struct statx* stx) {
        if (visible_path == nullptr || stx == nullptr) {
            return false;
        }
        struct statx redirected = {};
        bool has_redirect = query_redirected_statx(visible_path, &redirected);
        if (has_redirect) {
            stx->stx_size = redirected.stx_size;
            stx->stx_blocks = redirected.stx_blocks;
            stx->stx_blksize = redirected.stx_blksize;
        }
        return has_redirect;
    }



    static bool parse_maps_entry(const char* line, MapEntry* entry) {
        if (line == nullptr || entry == nullptr) {
            return false;
        }

        std::string_view sv(line);
        while (!sv.empty() && (sv.back() == '\n' || sv.back() == '\r')) {
            sv.remove_suffix(1);
        }

        auto skip_ws = [](std::string_view& s) {
            while (!s.empty() && (s.front() == ' ' || s.front() == '\t')) {
                s.remove_prefix(1);
            }
        };
        auto next_token = [&](std::string_view& s) -> std::string_view {
            skip_ws(s);
            size_t len = 0;
            while (len < s.size() && s[len] != ' ' && s[len] != '\t') {
                ++len;
            }
            std::string_view tok = s.substr(0, len);
            s.remove_prefix(len);
            return tok;
        };

        skip_ws(sv);
        unsigned long start = 0;
        unsigned long end = 0;
        unsigned long offset = 0;
        unsigned long long inode = 0;

        auto [p1, ec1] = std::from_chars(sv.data(), sv.data() + sv.size(), start, 16);
        if (ec1 != std::errc{} || p1 == sv.data() + sv.size() || *p1 != '-') {
            return false;
        }
        auto [p2, ec2] = std::from_chars(p1 + 1, sv.data() + sv.size(), end, 16);
        if (ec2 != std::errc{} || (p2 < sv.data() + sv.size() && *p2 != ' ' && *p2 != '\t')) {
            return false;
        }
        sv.remove_prefix(static_cast<size_t>(p2 - sv.data()));

        std::string_view perms_tok = next_token(sv);
        if (perms_tok.empty() || perms_tok.size() >= sizeof(entry->perms)) {
            return false;
        }

        std::string_view offset_tok = next_token(sv);
        if (offset_tok.empty()) {
            return false;
        }
        auto [p3, ec3] = std::from_chars(offset_tok.data(), offset_tok.data() + offset_tok.size(),
                                         offset, 16);
        if (ec3 != std::errc{} || p3 != offset_tok.data() + offset_tok.size()) {
            return false;
        }

        entry->start = static_cast<uintptr_t>(start);
        entry->end = static_cast<uintptr_t>(end);
        entry->offset = offset;
        memcpy(entry->perms, perms_tok.data(), perms_tok.size());
        entry->perms[perms_tok.size()] = '\0';

        std::string_view dev_tok = next_token(sv);
        if (!dev_tok.empty()) {
            const size_t dev_len = std::min(dev_tok.size(), sizeof(entry->dev) - 1);
            memcpy(entry->dev, dev_tok.data(), dev_len);
            entry->dev[dev_len] = '\0';
        } else {
            entry->dev[0] = '\0';
        }

        std::string_view inode_tok = next_token(sv);
        if (!inode_tok.empty()) {
            auto [p4, ec4] = std::from_chars(inode_tok.data(), inode_tok.data() + inode_tok.size(),
                                             inode, 10);
            entry->inode = (ec4 == std::errc{} && p4 == inode_tok.data() + inode_tok.size())
                           ? inode : 0;
        } else {
            entry->inode = 0;
        }

        skip_ws(sv);
        if (!sv.empty()) {
            const size_t path_len = std::min(sv.size(), sizeof(entry->path) - 1);
            memcpy(entry->path, sv.data(), path_len);
            entry->path[path_len] = '\0';
        } else {
            entry->path[0] = '\0';
        }
        return true;
    }

    static int create_memfd_from_string(const char* name, const std::string& content) {
        int fd = static_cast<int>(syscall(__NR_memfd_create, name, MFD_CLOEXEC));
        if (fd < 0) {
            return -1;
        }
        const char* data = content.data();
        size_t left = content.size();
        while (left > 0) {
            ssize_t written = write(fd, data, left);
            if (written < 0) {
                if (errno == EINTR) {
                    continue;
                }
                close(fd);
                return -1;
            }
            data += written;
            left -= static_cast<size_t>(written);
        }
        lseek(fd, 0, SEEK_SET);
        return fd;
    }

    static std::string read_fd_to_string(int fd) {
        std::string content;
        char buffer[8192];
        while (true) {
            ssize_t bytes = read(fd, buffer, sizeof(buffer));
            if (bytes < 0) {
                if (errno == EINTR) {
                    continue;
                }
                break;
            }
            if (bytes == 0) {
                break;
            }
            content.append(buffer, static_cast<size_t>(bytes));
        }
        return content;
    }

    static const char* find_snapshot_path_for_line(const char* line) {
        if (line == nullptr) {
            return nullptr;
        }
        for (auto& snapshot : g_lib_snapshots) {
            if (snapshot.path[0] != '\0' && strstr(line, snapshot.soname) != nullptr) {
                return snapshot.path;
            }
        }
        return nullptr;
    }

    static constexpr char kHideLibsAnonVmaName[] = "dalvik-jit-code-cache";

    static bool is_anonymous_executable_line(const char* line, const MapEntry& entry) {
        if (line == nullptr) {
            return false;
        }
        bool executable = strstr(entry.perms, "r-xp") != nullptr || strstr(entry.perms, "--xp") != nullptr;
        return executable && (entry.path[0] == '\0'
                              || strcmp(entry.path, "[anon:dalvik-jit-code-cache]") == 0);
    }

    static bool stat_path_for_maps(const std::string& path, char* out_dev, size_t out_dev_size,
                                   unsigned long long* out_inode) {
        if (path.empty() || out_dev == nullptr || out_inode == nullptr || out_dev_size == 0) {
            return false;
        }

        struct stat st = {};
        if (stat(path.c_str(), &st) != 0) {
            return false;
        }

        snprintf(out_dev, out_dev_size, "%02x:%02x",
                 static_cast<unsigned int>(major(st.st_dev)),
                 static_cast<unsigned int>(minor(st.st_dev)));
        *out_inode = static_cast<unsigned long long>(st.st_ino);
        return true;
    }

    static bool map_path_matches_target(const char* path, const std::string& target_path) {
        if (path == nullptr || path[0] == '\0' || target_path.empty()) {
            return false;
        }
        return PathMatchesTarget(path, target_path.c_str(), target_path.size());
    }

    static std::string rewrite_apk_inode_maps_content(const std::string& content) {
        std::string target_snapshot;
        std::string redirect_snapshot;
        {
            std::scoped_lock lock(g_path_mutex);
            target_snapshot = targetApkPath;
            redirect_snapshot = redirectApkPath;
        }

        char redirect_dev[32] = {0};
        unsigned long long redirect_inode = 0;
        if (target_snapshot.empty()
            || !stat_path_for_maps(redirect_snapshot, redirect_dev, sizeof(redirect_dev), &redirect_inode)) {
            return content;
        }

        std::string rewritten_content;
        size_t pos = 0;
        while (pos < content.size()) {
            size_t end = content.find('\n', pos);
            if (end == std::string::npos) {
                end = content.size();
            }
            std::string line = content.substr(pos, end - pos);
            bool has_newline = end < content.size();
            pos = has_newline ? end + 1 : end;

            MapEntry entry;
            if (parse_maps_entry(line.c_str(), &entry) && map_path_matches_target(entry.path, target_snapshot)) {
                char rewritten[PATH_MAX + 128];
                snprintf(rewritten, sizeof(rewritten),
                         "%012lx-%012lx %s %08lx %s %llu %s",
                         static_cast<unsigned long>(entry.start),
                         static_cast<unsigned long>(entry.end),
                         entry.perms,
                         entry.offset,
                         redirect_dev,
                         redirect_inode,
                         entry.path);
                line = rewritten;
            }

            rewritten_content += line;
            if (has_newline) {
                rewritten_content += '\n';
            }
        }
        return rewritten_content;
    }

    static std::string sanitize_maps_like_content(const std::string& content) {
        ensure_lib_snapshots();

        std::string sanitized;
        size_t pos = 0;
        while (pos < content.size()) {
            size_t end = content.find('\n', pos);
            if (end == std::string::npos) {
                end = content.size();
            }
            std::string line = content.substr(pos, end - pos);
            bool has_newline = end < content.size();
            pos = has_newline ? end + 1 : end;

            if (contains_sensitive_word(line.c_str())) {
                continue;
            }

            MapEntry entry;
            if (parse_maps_entry(line.c_str(), &entry)) {
                const char* snapshot_path = find_snapshot_path_for_line(line.c_str());
                if (snapshot_path != nullptr) {
                    char rewritten[PATH_MAX + 128];
                    snprintf(rewritten, sizeof(rewritten),
                             "%012lx-%012lx %s %08lx 00:00 0 %s",
                             static_cast<unsigned long>(entry.start),
                             static_cast<unsigned long>(entry.end),
                             entry.perms,
                             entry.offset,
                             snapshot_path);
                    line = rewritten;
                } else if (is_anonymous_executable_line(line.c_str(), entry)) {
                    size_t perm_pos = line.find(entry.perms);
                    if (perm_pos != std::string::npos) {
                        line.replace(perm_pos, strlen(entry.perms), "r--p");
                    }
                }
            }

            sanitized += line;
            if (has_newline) {
                sanitized += '\n';
            }
        }
        return sanitized;
    }

    static int open_read_only_native(const char* pathname) {
        return OpenReadOnlyBypassingSeccomp(pathname);
    }

    static bool create_lib_snapshot_from_maps(const char* soname, char* out_path) {
        if (soname == nullptr || out_path == nullptr) {
            return false;
        }
        int maps_fd = open_read_only_native("/proc/self/maps");
        if (maps_fd < 0) {
            return false;
        }
        std::string maps = read_fd_to_string(maps_fd);
        close(maps_fd);

        char source_path[PATH_MAX] = {0};
        size_t pos = 0;
        while (pos < maps.size()) {
            size_t end = maps.find('\n', pos);
            if (end == std::string::npos) {
                end = maps.size();
            }
            std::string line = maps.substr(pos, end - pos);
            pos = end < maps.size() ? end + 1 : end;

            if (line.find(soname) == std::string::npos) {
                continue;
            }
            MapEntry entry;
            if (!parse_maps_entry(line.c_str(), &entry) || entry.path[0] == '\0') {
                continue;
            }
            if (entry.path[0] == '/') {
                copy_path(source_path, entry.path);
                break;
            }
        }

        if (source_path[0] == '\0') {
            return false;
        }

        int source_fd = open_read_only_native(source_path);
        if (source_fd < 0) {
            return false;
        }
        struct stat st = {};
        if (fstat(source_fd, &st) != 0 || st.st_size <= 0) {
            close(source_fd);
            return false;
        }
        void* file_data = mmap(nullptr, st.st_size, PROT_READ | PROT_WRITE,
                               MAP_PRIVATE, source_fd, 0);
        close(source_fd);
        if (file_data == MAP_FAILED) {
            return false;
        }

        auto* ehdr = reinterpret_cast<ElfW(Ehdr)*>(file_data);
        if (memcmp(ehdr->e_ident, ELFMAG, SELFMAG) == 0
                && ehdr->e_phoff > 0
                && ehdr->e_phnum > 0) {
            auto* phdr = reinterpret_cast<ElfW(Phdr)*>(
                    reinterpret_cast<char*>(file_data) + ehdr->e_phoff);

            pos = 0;
            while (pos < maps.size()) {
                size_t end = maps.find('\n', pos);
                if (end == std::string::npos) {
                    end = maps.size();
                }
                std::string line = maps.substr(pos, end - pos);
                pos = end < maps.size() ? end + 1 : end;

                MapEntry entry;
                if (!parse_maps_entry(line.c_str(), &entry)
                        || strstr(entry.path, soname) == nullptr
                        || strcmp(entry.path, source_path) != 0) {
                    continue;
                }

                // A PROT_NONE guard/alignment gap has no readable content; touching it faults.
                if (entry.perms[0] != 'r') {
                    continue;
                }

                for (int i = 0; i < ehdr->e_phnum; ++i) {
                    if (phdr[i].p_type != PT_LOAD
                            || phdr[i].p_offset != static_cast<ElfW(Off)>(entry.offset)
                            || phdr[i].p_offset >= static_cast<ElfW(Off)>(st.st_size)) {
                        continue;
                    }
                    size_t map_size = entry.end > entry.start ? entry.end - entry.start : 0;
                    // Only p_filesz bytes are backed by the file; the rest is .bss (zero-filled),
                    // already zero in the mapped file copy.
                    size_t copy_size = std::min(static_cast<size_t>(phdr[i].p_filesz), map_size);
                    copy_size = std::min(copy_size, static_cast<size_t>(st.st_size - phdr[i].p_offset));
                    memcpy(reinterpret_cast<char*>(file_data) + phdr[i].p_offset,
                           reinterpret_cast<void*>(entry.start), copy_size);
                }
            }
        }

        int snapshot_fd = static_cast<int>(syscall(__NR_memfd_create, "runtime-cache", MFD_CLOEXEC));
        if (snapshot_fd < 0) {
            munmap(file_data, st.st_size);
            return false;
        }
        const char* data = reinterpret_cast<const char*>(file_data);
        size_t left = static_cast<size_t>(st.st_size);
        while (left > 0) {
            ssize_t written = write(snapshot_fd, data, left);
            if (written < 0) {
                if (errno == EINTR) {
                    continue;
                }
                close(snapshot_fd);
                munmap(file_data, st.st_size);
                return false;
            }
            data += written;
            left -= static_cast<size_t>(written);
        }
        munmap(file_data, st.st_size);
        snprintf(out_path, PATH_MAX, "/proc/self/fd/%d", snapshot_fd);
        for (auto& snapshot : g_lib_snapshots) {
            if (snapshot.soname == soname) {
                snapshot.fd = snapshot_fd;
                copy_path(snapshot.visible_path, source_path);
                snapshot.ready.store(true, std::memory_order_release);
                break;
            }
        }
        return true;
    }

    static void ensure_lib_snapshots() {
        std::scoped_lock lock(g_snapshot_mutex);
        for (auto& snapshot : g_lib_snapshots) {
            if (snapshot.path[0] == '\0') {
                create_lib_snapshot_from_maps(snapshot.soname, snapshot.path);
            }
        }
    }

    void PrepareLibHideSnapshots() {
        g_lib_hide_enabled = true;
        g_lib_hide_enabled_atomic.store(true, std::memory_order_release);
        ensure_lib_snapshots();
    }

    void RefreshLibHideSnapshots() {
        if (!g_lib_hide_enabled) {
            return;
        }
        std::scoped_lock lock(g_snapshot_mutex);
        for (auto& snapshot : g_lib_snapshots) {
            snapshot.ready.store(false, std::memory_order_release);
            if (snapshot.fd >= 0) {
                syscall(__NR_close, snapshot.fd);
                snapshot.fd = -1;
            }
            snapshot.path[0] = '\0';
            snapshot.visible_path[0] = '\0';
            create_lib_snapshot_from_maps(snapshot.soname, snapshot.path);
        }
    }

    static bool is_jiagu_or_stub_caller(const void* caller_pc) {
        if (caller_pc == nullptr) {
            return true;
        }

        Dl_info info = {};
        if (dladdr(caller_pc, &info) == 0 || info.dli_fname == nullptr || info.dli_fname[0] == '\0') {
            return true;
        }

        const char* fname = info.dli_fname;
        if (strstr(fname, "libnpatch.so") != nullptr) {
            return true;
        }

        std::string caller_path = to_lower(fname);
        return caller_path.find("/.jiagu/") != std::string::npos
               || caller_path.find("libjiagu") != std::string::npos
               || caller_path.find("jiagu") != std::string::npos
               || caller_path.find("qihoo") != std::string::npos
               || caller_path.find("qihu") != std::string::npos
               || caller_path.find("360") != std::string::npos;
    }

    static bool path_is_under_root(const std::string& path, const std::string& root) {
        if (root.empty() || path.size() < root.size() || path.compare(0, root.size(), root) != 0) {
            return false;
        }
        return path.size() == root.size() || path[root.size()] == '/';
    }

    static bool is_npatch_module_native_caller(const void* caller_pc) {
        if (caller_pc == nullptr) return false;
        if (!g_has_module_roots.load(std::memory_order_acquire)) {
            return false;
        }
        Dl_info info = {};
        if (dladdr(caller_pc, &info) == 0 || info.dli_fname == nullptr || info.dli_fname[0] == '\0') {
            return false;
        }
        std::string caller_path(info.dli_fname);
        static constexpr char deleted_suffix[] = " (deleted)";
        if (caller_path.size() >= sizeof(deleted_suffix) - 1
            && caller_path.compare(caller_path.size() - (sizeof(deleted_suffix) - 1),
                                   sizeof(deleted_suffix) - 1, deleted_suffix) == 0) {
            caller_path.resize(caller_path.size() - (sizeof(deleted_suffix) - 1));
        }
        std::scoped_lock lock(g_path_mutex);
        for (const auto& root : moduleNativeLibraryRoots) {
            if (path_is_under_root(caller_path, root)) return true;
        }
        return false;
    }

    bool IsModuleOrFrameworkLibraryPath(const char* path) {
        if (path == nullptr || path[0] == '\0') {
            return false;
        }
        if (strstr(path, "libnpatch") != nullptr || strstr(path, "libdobby") != nullptr) {
            return true;
        }
        if (!g_has_module_roots.load(std::memory_order_acquire)) {
            return false;
        }
        std::string candidate(path);
        static constexpr char deleted_suffix[] = " (deleted)";
        if (candidate.size() >= sizeof(deleted_suffix) - 1
            && candidate.compare(candidate.size() - (sizeof(deleted_suffix) - 1),
                                 sizeof(deleted_suffix) - 1, deleted_suffix) == 0) {
            candidate.resize(candidate.size() - (sizeof(deleted_suffix) - 1));
        }
        std::scoped_lock lock(g_path_mutex);
        for (const auto& root : moduleNativeLibraryRoots) {
            if (path_is_under_root(candidate, root)) {
                return true;
            }
        }
        return false;
    }

    const char* FindLibSnapshotPathByVisiblePathSignalSafe(const char* pathname) {
        if (pathname == nullptr || !g_lib_hide_enabled_atomic.load(std::memory_order_acquire)) {
            return nullptr;
        }
        for (const auto& snapshot : g_lib_snapshots) {
            if (!snapshot.ready.load(std::memory_order_acquire)) {
                continue;
            }
            if (snapshot.path[0] == '\0' || snapshot.visible_path[0] == '\0') {
                continue;
            }
            if (strcmp(pathname, snapshot.visible_path) == 0) {
                return snapshot.path;
            }
        }
        return nullptr;
    }

    const char* FindLibSnapshotVisiblePathByFdSignalSafe(int fd) {
        if (fd < 0 || !g_lib_hide_enabled_atomic.load(std::memory_order_acquire)) {
            return nullptr;
        }
        for (const auto& snapshot : g_lib_snapshots) {
            if (!snapshot.ready.load(std::memory_order_acquire)) {
                continue;
            }
            if (snapshot.fd == fd) {
                return snapshot.visible_path[0] != '\0'
                       ? snapshot.visible_path
                       : neutral_runtime_lib_path();
            }
        }
        return nullptr;
    }

    static bool should_redirect_apk_contents(const void* caller_pc) {
        // 【重要】这里必须按调用方分流。targetApkPath 是外层修补 APK，而 redirectApkPath
        // （origin.apk）不含 NPatch 注入的模块/加固资源。若把加固模块 JNI_OnLoad 对 APK 的
        // 读取重定向到 origin.apk，会导致 JNI_OnLoad/UnsatisfiedLinkError、模块无法加载。
        // 禁止将这里简化为无条件返回 true。
        return !is_npatch_module_native_caller(caller_pc);
    }

    int open_sanitized_proc_file(const char* pathname, const void* caller_pc) {
        if (pathname == nullptr || strncmp(pathname, "/proc/", 6) != 0) {
            return -1;
        }
        if (minimal_file_hook_mode) {
            if (!is_maps_path(pathname) && !is_smaps_path(pathname)) {
                return -1;
            }
            int fd = open_read_only_native(pathname);
            if (fd < 0) {
                return -1;
            }
            std::string content = read_fd_to_string(fd);
            close(fd);
            content = rewrite_apk_inode_maps_content(content);
            if (g_lib_hide_enabled) {
                content = sanitize_maps_like_content(content);
            }
            return create_memfd_from_string("npatch_apk_maps_view",
                                            content);
        }
        if (!is_maps_path(pathname) && !is_smaps_path(pathname)) {
            return -1;
        }
        if (is_mem_path(pathname)) {
            return -1;
        }
        if (is_jiagu_or_stub_caller(caller_pc)) {
            return -1;
        }

        if (!g_lib_hide_enabled) {
            return -1;
        }

        int fd = open_read_only_native(pathname);
        if (fd < 0) {
            return -1;
        }
        std::string content = read_fd_to_string(fd);
        close(fd);
        return create_memfd_from_string("npatch_proc_view", sanitize_maps_like_content(content));
    }

    static bool is_read_only_open(int flags) {
        return (flags & O_ACCMODE) == O_RDONLY;
    }

    static const char* resolve_redirect_path(const char* pathname) {
        if (pathname == nullptr || pathname[0] != '/') {
            return pathname;
        }

        {
            std::scoped_lock lock(g_path_mutex);
            // Only redirect the patched APK itself back to the original flow.
            if (!targetApkPath.empty()
                && !redirectApkPath.empty()
                && strcmp(pathname, targetApkPath.c_str()) == 0) {
                copy_path(g_redirect_buffer.data(), redirectApkPath.c_str());
                return g_redirect_buffer.data();
            }
        }

        int snapshot_index = find_lib_snapshot_index_by_visible_path(pathname);
        if (snapshot_index >= 0) {
            copy_path(g_redirect_buffer.data(), g_lib_snapshots[snapshot_index].path);
            return g_redirect_buffer.data();
        }
        return pathname;
    }

    static int call_openat(OpenAtFn backup,
                           int dirfd,
                           const char* pathname,
                           int flags,
                           mode_t mode,
                           bool has_mode) {
        if (backup == nullptr) {
            errno = ENOSYS;
            return -1;
        }
        if (has_mode) {
            return backup(dirfd, pathname, flags, mode);
        }
        return backup(dirfd, pathname, flags);
    }

    static int hooked_openat_impl(OpenAtFn backup,
                                  const char* symbol_name,
                                  int dirfd,
                                  const char* pathname,
                                  int flags,
                                  va_list ap,
                                  const void* caller_pc) {
        const bool has_mode = needs_mode(flags);
        const mode_t mode = has_mode ? va_arg(ap, mode_t) : 0;
        const char* redirected_path = pathname;

        if (!g_openat_reentry) {
            // 某些 ROM 可能讓底層再次回到 openat，這裡先擋遞迴重入。
            g_openat_reentry = true;
            if (is_read_only_open(flags)) {
                int sanitized_fd = open_sanitized_proc_file(pathname, caller_pc);
                if (sanitized_fd >= 0) {
                    LOGD("SigBypass: Serve sanitized {} for {}", symbol_name, pathname);
                    g_openat_reentry = false;
                    return sanitized_fd;
                }
            }
            // Resolve the path first: only pay the dladdr caller check when a redirect target
            // actually matches, not on every read-only open.
            const char* candidate = resolve_redirect_path(pathname);
            if (candidate != pathname && candidate != nullptr
                    && should_redirect_apk_contents(caller_pc)) {
                redirected_path = candidate;
                LOGD("SigBypass: Redirecting {}('{}') -> '{}'",
                     symbol_name, pathname, redirected_path);
            }
            g_openat_reentry = false;
        }
        int result = call_openat(backup, dirfd, redirected_path, flags, mode, has_mode);

        return result;
    }

    static int call_open(OpenFn backup,
                         const char* pathname,
                         int flags,
                         mode_t mode,
                         bool has_mode) {
        if (backup == nullptr) {
            errno = ENOSYS;
            return -1;
        }
        if (has_mode) {
            return backup(pathname, flags, mode);
        }
        return backup(pathname, flags);
    }

    static int hooked_open_impl(OpenFn backup,
                                const char* symbol_name,
                                const char* pathname,
                                int flags,
                                va_list ap,
                                const void* caller_pc) {
        const bool has_mode = needs_mode(flags);
        const mode_t mode = has_mode ? va_arg(ap, mode_t) : 0;
        const char* redirected_path = pathname;

        if (!g_openat_reentry) {
            g_openat_reentry = true;
            if (is_read_only_open(flags)) {
                int sanitized_fd = open_sanitized_proc_file(pathname, caller_pc);
                if (sanitized_fd >= 0) {
                    LOGD("SigBypass: Serve sanitized {} for {}", symbol_name, pathname);
                    g_openat_reentry = false;
                    return sanitized_fd;
                }
            }
            const char* candidate = resolve_redirect_path(pathname);
            if (candidate != pathname && candidate != nullptr
                    && should_redirect_apk_contents(caller_pc)) {
                redirected_path = candidate;
                LOGD("SigBypass: Redirecting {}('{}') -> '{}'",
                     symbol_name, pathname, redirected_path);
            }
            g_openat_reentry = false;
        }

        int result = call_open(backup, redirected_path, flags, mode, has_mode);

        return result;
    }

    static FILE* hooked_fopen_impl(FopenFn backup,
                                   const char* pathname,
                                   const char* mode,
                                   const void* caller_pc) {
        if (backup == nullptr) {
            errno = ENOSYS;
            return nullptr;
        }

        const char* redirected_path = pathname;
        if (!g_fopen_reentry) {
            g_fopen_reentry = true;
            const bool read_only = mode != nullptr && mode[0] == 'r' && strchr(mode, '+') == nullptr;
            if (read_only) {
                g_openat_reentry = true;
                int sanitized_fd = open_sanitized_proc_file(pathname, caller_pc);
                g_openat_reentry = false;
                if (sanitized_fd >= 0) {
                    FILE* fp = fdopen(sanitized_fd, mode);
                    if (fp != nullptr) {
                        LOGD("SigBypass: Serve sanitized fopen for {}", pathname);
                        g_fopen_reentry = false;
                        return fp;
                    }
                    close(sanitized_fd);
                }
            }
            const char* candidate = resolve_redirect_path(pathname);
            if (candidate != pathname && candidate != nullptr
                    && should_redirect_apk_contents(caller_pc)) {
                redirected_path = candidate;
                LOGD("SigBypass: Redirecting fopen('{}') -> '{}'", pathname, redirected_path);
            }
            g_fopen_reentry = false;
        }

        return backup(redirected_path, mode);
    }

    static int hooked_openat(int dirfd, const char* pathname, int flags, ...) {
        va_list ap;
        va_start(ap, flags);
        const int result = hooked_openat_impl(openat_backup.load(std::memory_order_acquire),
                                              "openat", dirfd, pathname, flags, ap,
                                              __builtin_return_address(0));
        va_end(ap);
        return result;
    }

    static int hooked_open(const char* pathname, int flags, ...) {
        va_list ap;
        va_start(ap, flags);
        const int result = hooked_open_impl(open_backup.load(std::memory_order_acquire),
                                            "open", pathname, flags, ap,
                                            __builtin_return_address(0));
        va_end(ap);
        return result;
    }

    static int hooked_open64(const char* pathname, int flags, ...) {
        va_list ap;
        va_start(ap, flags);
        const int result = hooked_open_impl(open64_backup.load(std::memory_order_acquire),
                                            "open64", pathname, flags, ap,
                                            __builtin_return_address(0));
        va_end(ap);
        return result;
    }

    static int hooked___open_2(const char* pathname, int flags) {
        const void* caller_pc = __builtin_return_address(0);
        const char* redirected_path = pathname;
        if (!g_openat_reentry) {
            g_openat_reentry = true;
            if (is_read_only_open(flags)) {
                int sanitized_fd = open_sanitized_proc_file(pathname, caller_pc);
                if (sanitized_fd >= 0) {
                    LOGD("SigBypass: Serve sanitized __open_2 for {}", pathname);
                    g_openat_reentry = false;
                    return sanitized_fd;
                }
            }
            const char* candidate = resolve_redirect_path(pathname);
            if (candidate != pathname && candidate != nullptr
                    && should_redirect_apk_contents(caller_pc)) {
                redirected_path = candidate;
                LOGD("SigBypass: Redirecting __open_2('{}') -> '{}'", pathname, redirected_path);
            }
            g_openat_reentry = false;
        }

        const auto backup = __open_2_backup.load(std::memory_order_acquire);
        if (backup == nullptr) {
            errno = ENOSYS;
            return -1;
        }
        int result = backup(redirected_path, flags);

        return result;
    }

    static FILE* hooked_fopen(const char* pathname, const char* mode) {
        return hooked_fopen_impl(fopen_backup.load(std::memory_order_acquire),
                                 pathname, mode, __builtin_return_address(0));
    }

    static int hooked_access(const char* pathname, int mode) {
        const auto backup = access_backup.load(std::memory_order_acquire);
        if (backup == nullptr) {
            errno = ENOSYS;
            return -1;
        }
        if (is_dev_fuse_path(pathname)) {
            errno = ENOENT;
            return -1;
        }
        std::string redirected_path_storage;
        const char* redirected_path = get_visible_or_redirected_path(pathname, false, &redirected_path_storage);
        return backup(redirected_path, mode);
    }

    static ssize_t hooked_readlink(const char* pathname, char* buf, size_t bufsiz) {
        const auto backup = readlink_backup.load(std::memory_order_acquire);
        if (backup == nullptr) {
            errno = ENOSYS;
            return -1;
        }
        if (is_dev_fuse_path(pathname)) {
            errno = ENOENT;
            return -1;
        }
        std::string visible_path;
        if (try_get_lib_snapshot_visible_path(pathname, &visible_path)) {
            size_t len = std::min(visible_path.size(), bufsiz);
            memcpy(buf, visible_path.data(), len);
            return static_cast<ssize_t>(len);
        }

        std::string redirected_path_storage;
        const char* redirected_path = get_visible_or_redirected_path(pathname, false, &redirected_path_storage);
        ssize_t rc = backup(redirected_path, buf, bufsiz);
        if (rc > 0) {
            std::string mapped(buf, static_cast<size_t>(rc));
            std::string mapped_storage;
            const char* mapped_visible = get_visible_or_redirected_path(mapped.c_str(), true, &mapped_storage);
            size_t len = std::min(strlen(mapped_visible), bufsiz);
            memcpy(buf, mapped_visible, len);
            rc = static_cast<ssize_t>(len);
        }
        return rc;
    }

    static ssize_t hooked_readlinkat(int dirfd, const char* pathname, char* buf, size_t bufsiz) {
        const auto backup = readlinkat_backup.load(std::memory_order_acquire);
        if (backup == nullptr) {
            errno = ENOSYS;
            return -1;
        }
        ProcFdReadlinkatPath effective_path;
        prepare_proc_fd_readlinkat_path(&effective_path, dirfd, pathname,
                                        [](const char* link_path, char* resolved_path, size_t size) -> ssize_t {
                                            return syscall(__NR_readlinkat,
                                                           AT_FDCWD,
                                                           link_path,
                                                           resolved_path,
                                                           size);
                                        });
        if (is_dev_fuse_path(effective_path.path())) {
            errno = ENOENT;
            return -1;
        }
        std::string visible_path;
        if (try_get_lib_snapshot_visible_path(effective_path.path(), &visible_path)) {
            size_t len = std::min(visible_path.size(), bufsiz);
            memcpy(buf, visible_path.data(), len);
            return static_cast<ssize_t>(len);
        }

        std::string redirected_path_storage;
        const char* redirected_path = get_visible_or_redirected_path(effective_path.path(),
                                                                     false,
                                                                     &redirected_path_storage);
        ssize_t rc = backup(effective_path.dirfd, redirected_path, buf, bufsiz);
        if (rc > 0) {
            std::string raw(buf, static_cast<size_t>(rc));
            std::string mapped_storage;
            const char* mapped = get_visible_or_redirected_path(raw.c_str(), true, &mapped_storage);
            size_t len = std::min(strlen(mapped), bufsiz);
            memcpy(buf, mapped, len);
            rc = static_cast<ssize_t>(len);
        }
        return rc;
    }

    static char* hooked_realpath(const char* pathname, char* resolved_path) {
        const auto backup = realpath_backup.load(std::memory_order_acquire);
        if (backup == nullptr) {
            errno = ENOSYS;
            return nullptr;
        }
        if (is_dev_fuse_path(pathname)) {
            errno = ENOENT;
            return nullptr;
        }
        std::string redirected_path_storage;
        const char* redirected_path = get_visible_or_redirected_path(pathname, false, &redirected_path_storage);
        char* result = backup(redirected_path, resolved_path);
        if (result == nullptr) {
            return nullptr;
        }
        std::string visible_storage;
        const char* visible = get_visible_or_redirected_path(result, true, &visible_storage);
        if (visible != result) {
            if (resolved_path != nullptr) {
                strncpy(resolved_path, visible, PATH_MAX - 1);
                resolved_path[PATH_MAX - 1] = '\0';
                return resolved_path;
            }
            char* duplicated = strdup(visible);
            free(result);
            return duplicated;
        }
        return result;
    }

    static int hooked_stat(const char* pathname, struct stat* st) {
        const auto backup = stat_backup.load(std::memory_order_acquire);
        if (backup == nullptr) {
            errno = ENOSYS;
            return -1;
        }
        if (is_dev_fuse_path(pathname)) {
            errno = ENOENT;
            return -1;
        }
        std::string redirected_path_storage;
        const char* redirected_path = get_visible_or_redirected_path(pathname, false, &redirected_path_storage);
        int rc = backup(redirected_path, st);
        if (rc == 0) {
            rewrite_stat_like_result(pathname, st);
        }
        return rc;
    }

    static int hooked_lstat(const char* pathname, struct stat* st) {
        const auto backup = lstat_backup.load(std::memory_order_acquire);
        if (backup == nullptr) {
            errno = ENOSYS;
            return -1;
        }
        if (is_dev_fuse_path(pathname)) {
            errno = ENOENT;
            return -1;
        }
        std::string redirected_path_storage;
        const char* redirected_path = get_visible_or_redirected_path(pathname, false, &redirected_path_storage);
        int rc = backup(redirected_path, st);
        if (rc == 0) {
            rewrite_stat_like_result(pathname, st);
        }
        return rc;
    }

    static int hooked_stat64(const char* pathname, struct stat64* st) {
        const auto backup = stat64_backup.load(std::memory_order_acquire);
        if (backup == nullptr) {
            errno = ENOSYS;
            return -1;
        }
        if (is_dev_fuse_path(pathname)) {
            errno = ENOENT;
            return -1;
        }
        std::string redirected_path_storage;
        const char* redirected_path = get_visible_or_redirected_path(pathname, false, &redirected_path_storage);
        int rc = backup(redirected_path, st);
        if (rc == 0) {
            rewrite_stat_like_result(pathname, st);
        }
        return rc;
    }

    static int hooked_lstat64(const char* pathname, struct stat64* st) {
        const auto backup = lstat64_backup.load(std::memory_order_acquire);
        if (backup == nullptr) {
            errno = ENOSYS;
            return -1;
        }
        if (is_dev_fuse_path(pathname)) {
            errno = ENOENT;
            return -1;
        }
        std::string redirected_path_storage;
        const char* redirected_path = get_visible_or_redirected_path(pathname, false, &redirected_path_storage);
        int rc = backup(redirected_path, st);
        if (rc == 0) {
            rewrite_stat_like_result(pathname, st);
        }
        return rc;
    }

    static int hooked_fstatat(int dirfd, const char* pathname, struct stat* st, int flags) {
        const auto backup = fstatat_backup.load(std::memory_order_acquire);
        if (backup == nullptr) {
            errno = ENOSYS;
            return -1;
        }
        if (pathname != nullptr && is_dev_fuse_path(pathname)) {
            errno = ENOENT;
            return -1;
        }
        ProcFdReadlinkatPath effective_path;
        prepare_proc_fd_readlinkat_path(&effective_path, dirfd, pathname,
                                        [](const char* link_path, char* resolved_path, size_t size) -> ssize_t {
                                            return syscall(__NR_readlinkat, AT_FDCWD, link_path, resolved_path, size);
                                        });
        std::string redirected_path_storage;
        const char* redirected_path = get_visible_or_redirected_path(effective_path.path(), false, &redirected_path_storage);
        int rc = backup(effective_path.dirfd, redirected_path, st, flags);
        if (rc == 0) {
            rewrite_stat_like_result(effective_path.path(), st);
        }
        return rc;
    }

    static int hooked_fstatat64(int dirfd, const char* pathname, struct stat64* st, int flags) {
        const auto backup = fstatat64_backup.load(std::memory_order_acquire);
        if (backup == nullptr) {
            errno = ENOSYS;
            return -1;
        }
        if (pathname != nullptr && is_dev_fuse_path(pathname)) {
            errno = ENOENT;
            return -1;
        }
        ProcFdReadlinkatPath effective_path;
        prepare_proc_fd_readlinkat_path(&effective_path, dirfd, pathname,
                                        [](const char* link_path, char* resolved_path, size_t size) -> ssize_t {
                                            return syscall(__NR_readlinkat, AT_FDCWD, link_path, resolved_path, size);
                                        });
        std::string redirected_path_storage;
        const char* redirected_path = get_visible_or_redirected_path(effective_path.path(), false, &redirected_path_storage);
        int rc = backup(effective_path.dirfd, redirected_path, st, flags);
        if (rc == 0) {
            rewrite_stat_like_result(effective_path.path(), st);
        }
        return rc;
    }

    // fstat/fstat64 on an already-open fd are deliberately left unhooked (see git history for
    // the hooked_fstat/hooked_fstat64 this used to be, and the note above query_redirected_statx
    // for why): they ran on every single fstat() call process-wide -- including SQLite's own
    // db/journal/-wal fds -- and relied on a (dev, ino) cache of the redirect target that could
    // go stale across a concurrent origin.apk replacement. A recycled inode landing on an
    // unrelated, freshly-created file made this misfire and strip that file's write bits,
    // surfacing as SQLiteReadOnlyDatabaseException. The fd for the redirected origin.apk is
    // already chmod'd read-only at the source (OriginApkHelper.enforceReadOnly() in
    // OriginApkHelper.java), so a plain fstat() on it reports the correct, real mode without
    // any rewriting here.
    static int hooked_statfs(const char* pathname, struct statfs* st) {
        const auto backup = statfs_backup.load(std::memory_order_acquire);
        if (backup == nullptr) {
            errno = ENOSYS;
            return -1;
        }
        if (is_dev_fuse_path(pathname)) {
            errno = ENOENT;
            return -1;
        }
        std::string redirected_path_storage;
        const char* redirected_path = get_visible_or_redirected_path(pathname, false, &redirected_path_storage);
        return backup(redirected_path, st);
    }

    static int hooked_statx(int dirfd, const char* pathname, int flags, unsigned int mask, struct statx* stx) {
        const auto backup = statx_backup.load(std::memory_order_acquire);
        if (backup == nullptr) {
            errno = ENOSYS;
            return -1;
        }
        if (is_dev_fuse_path(pathname)) {
            errno = ENOENT;
            return -1;
        }
        std::string redirected_path_storage;
        const char* redirected_path = get_visible_or_redirected_path(pathname, false, &redirected_path_storage);
        int rc = backup(dirfd, redirected_path, flags, mask, stx);
        if (rc == 0) {
            rewrite_statx_result(pathname, stx);
        }
        return rc;
    }



    struct DlIteratePhdrCallbackContext {
        int (*callback)(struct dl_phdr_info*, size_t, void*) = nullptr;
        void* data = nullptr;
    };

    static int sanitized_dl_iterate_phdr_callback(struct dl_phdr_info* info,
                                                  size_t size,
                                                  void* data) {
        auto* context = static_cast<DlIteratePhdrCallbackContext*>(data);
        if (context == nullptr || context->callback == nullptr) {
            return 0;
        }
        if (g_lib_hide_enabled && info != nullptr && contains_sensitive_word(info->dlpi_name)) {
            return 0;
        }
        return context->callback(info, size, context->data);
    }

    static int hooked_dl_iterate_phdr(int (*callback)(struct dl_phdr_info*, size_t, void*),
                                      void* data) {
        const auto backup = dl_iterate_phdr_backup.load(std::memory_order_acquire);
        if (backup == nullptr) {
            errno = ENOSYS;
            return 0;
        }
        if (!g_lib_hide_enabled || callback == nullptr) {
            return backup(callback, data);
        }

        DlIteratePhdrCallbackContext context = {
                .callback = callback,
                .data = data,
        };
        return backup(sanitized_dl_iterate_phdr_callback, &context);
    }

    int IteratePhdrUnfiltered(int (*callback)(struct dl_phdr_info*, size_t, void*), void* data) {
        if (callback == nullptr) {
            return 0;
        }
        if (const auto backup = dl_iterate_phdr_backup.load(std::memory_order_acquire);
            backup != nullptr) {
            return backup(callback, data);
        }
        return dl_iterate_phdr(callback, data);
    }



    static int hooked_openat64(int dirfd, const char* pathname, int flags, ...) {
        va_list ap;
        va_start(ap, flags);
        const int result = hooked_openat_impl(openat64_backup.load(std::memory_order_acquire),
                                              "openat64", dirfd, pathname, flags, ap,
                                              __builtin_return_address(0));
        va_end(ap);
        return result;
    }

    static bool install_openat_hook(const char* symbol_name,
                                    int (*replacement)(int, const char*, int, ...),
                                    void** target_slot,
                                    std::atomic<OpenAtFn>* backup_slot,
                                    bool* installed_slot) {
        // 路徑可重複刷新，但 native hook 只安裝一次，避免多次 inline hook 弄亂備援鏈。
        if (*installed_slot) {
            return true;
        }

        void* symbol = dlsym(RTLD_DEFAULT, symbol_name);
        if (symbol == nullptr) {
            LOGW("SigBypass: Symbol {} not found", symbol_name);
            return false;
        }

        void* backup_raw = nullptr;
        if (HookInline(symbol, reinterpret_cast<void*>(replacement), &backup_raw) != 0) {
            LOGE("SigBypass: Failed to hook {}", symbol_name);
            return false;
        }

        backup_slot->store(reinterpret_cast<OpenAtFn>(backup_raw), std::memory_order_release);
        *target_slot = symbol;
        *installed_slot = true;
        LOGI("SigBypass: Hooked {}", symbol_name);
        return true;
    }

    static bool install_open_hook(const char* symbol_name,
                                  int (*replacement)(const char*, int, ...),
                                  void** target_slot,
                                  std::atomic<OpenFn>* backup_slot,
                                  bool* installed_slot) {
        if (*installed_slot) {
            return true;
        }

        void* symbol = dlsym(RTLD_DEFAULT, symbol_name);
        if (symbol == nullptr) {
            LOGW("SigBypass: Symbol {} not found", symbol_name);
            return false;
        }

        void* backup_raw = nullptr;
        if (HookInline(symbol, reinterpret_cast<void*>(replacement), &backup_raw) != 0) {
            LOGE("SigBypass: Failed to hook {}", symbol_name);
            return false;
        }

        backup_slot->store(reinterpret_cast<OpenFn>(backup_raw), std::memory_order_release);
        *target_slot = symbol;
        *installed_slot = true;
        LOGI("SigBypass: Hooked {}", symbol_name);
        return true;
    }

    static bool install_open2_hook() {
        if (__open_2_hook_installed) {
            return true;
        }

        void* symbol = dlsym(RTLD_DEFAULT, "__open_2");
        if (symbol == nullptr) {
            LOGW("SigBypass: Symbol __open_2 not found");
            return false;
        }

        void* backup_raw = nullptr;
        if (HookInline(symbol, reinterpret_cast<void*>(hooked___open_2), &backup_raw) != 0) {
            LOGE("SigBypass: Failed to hook __open_2");
            return false;
        }

        __open_2_backup.store(reinterpret_cast<Open2Fn>(backup_raw), std::memory_order_release);
        __open_2_target = symbol;
        __open_2_hook_installed = true;
        LOGI("SigBypass: Hooked __open_2");
        return true;
    }

    static bool install_fopen_hook() {
        if (fopen_hook_installed) {
            return true;
        }

        void* symbol = dlsym(RTLD_DEFAULT, "fopen");
        if (symbol == nullptr) {
            LOGW("SigBypass: Symbol fopen not found");
            return false;
        }

        void* backup_raw = nullptr;
        if (HookInline(symbol, reinterpret_cast<void*>(hooked_fopen), &backup_raw) != 0) {
            LOGE("SigBypass: Failed to hook fopen");
            return false;
        }

        fopen_backup.store(reinterpret_cast<FopenFn>(backup_raw), std::memory_order_release);
        fopen_target = symbol;
        fopen_hook_installed = true;
        LOGI("SigBypass: Hooked fopen");
        return true;
    }

    template <typename Fn>
    static bool install_plain_hook(const char* symbol_name,
                                   void* replacement,
                                   void** target_slot,
                                   std::atomic<Fn>* backup_slot,
                                   bool* installed_slot) {
        if (*installed_slot) {
            return true;
        }
        void* symbol = dlsym(RTLD_DEFAULT, symbol_name);
        if (symbol == nullptr) {
            LOGW("SigBypass: Symbol {} not found", symbol_name);
            return false;
        }
        void* backup_raw = nullptr;
        if (HookInline(symbol, replacement, &backup_raw) != 0) {
            LOGE("SigBypass: Failed to hook {}", symbol_name);
            return false;
        }
        backup_slot->store(reinterpret_cast<Fn>(backup_raw), std::memory_order_release);
        *target_slot = symbol;
        *installed_slot = true;
        LOGI("SigBypass: Hooked {}", symbol_name);
        return true;
    }

    // __openat is bionic's internal file-open chokepoint: open/openat/openat64/open64/fopen all
    // funnel through it before issuing the real syscall (confirmed against JingMatrix/LSPatch,
    // which hooks only this one symbol for the same redirect purpose). One inline hook here covers
    // the same ground as hooking those five public symbols individually, cutting the install/
    // failure surface for the pure "redirect APK content reads" job down to LSPatch's footprint.
    // access/readlink/realpath/stat family stay hooked individually below: those are independent
    // syscalls that never go through __openat, and NPatch (unlike LSPatch) also spoofs their
    // result for apps that stat/access their own APK natively instead of just reading it.
    // Not every bionic revision is guaranteed to export this symbol dynamically, so resolution can
    // fail; callers fall back to the previous per-symbol family when it does, never losing coverage.
    using InternalOpenAtFn = int (*)(int, const char*, int, int);
    static std::atomic<InternalOpenAtFn> openat_chokepoint_backup{nullptr};
    static bool openat_chokepoint_hook_installed = false;

    static void* resolve_openat_chokepoint() {
        static void* const cached = [] () -> void* {
            vector::native::ElfImage libc("libc.so");
            return libc.IsValid() ? libc.getSymbAddress<void*>("__openat") : nullptr;
        }();
        return cached;
    }

    static int hooked_openat_chokepoint(int dirfd, const char* pathname, int flags, int mode) {
        const void* caller_pc = __builtin_return_address(0);
        const char* redirected_path = pathname;

        if (!g_openat_reentry) {
            g_openat_reentry = true;
            if (is_read_only_open(flags)) {
                int sanitized_fd = open_sanitized_proc_file(pathname, caller_pc);
                if (sanitized_fd >= 0) {
                    LOGD("SigBypass: Serve sanitized __openat for {}", pathname);
                    g_openat_reentry = false;
                    return sanitized_fd;
                }
            }
            const char* candidate = resolve_redirect_path(pathname);
            if (candidate != pathname && candidate != nullptr
                    && should_redirect_apk_contents(caller_pc)) {
                redirected_path = candidate;
                LOGD("SigBypass: Redirecting __openat('{}') -> '{}'", pathname, redirected_path);
            }
            g_openat_reentry = false;
        }

        const auto backup = openat_chokepoint_backup.load(std::memory_order_acquire);
        if (backup == nullptr) {
            errno = ENOSYS;
            return -1;
        }
        return backup(dirfd, redirected_path, flags, mode);
    }

    static bool install_openat_chokepoint_hook() {
        if (openat_chokepoint_hook_installed) {
            return true;
        }
        void* target = resolve_openat_chokepoint();
        if (target == nullptr) {
            LOGW("SigBypass: __openat chokepoint not resolved on this bionic revision, "
                 "falling back to per-symbol hooks");
            return false;
        }
        void* backup_raw = nullptr;
        if (HookInline(target, reinterpret_cast<void*>(hooked_openat_chokepoint), &backup_raw) != 0) {
            LOGW("SigBypass: failed to install __openat chokepoint hook, "
                 "falling back to per-symbol hooks");
            return false;
        }
        openat_chokepoint_backup.store(reinterpret_cast<InternalOpenAtFn>(backup_raw),
                                       std::memory_order_release);
        openat_chokepoint_hook_installed = true;
        LOGI("SigBypass: native APK redirect installed via __openat chokepoint");
        return true;
    }

    static void enable_openat_hook_impl(JNIEnv* env,
                                        jstring jOrigApkPath,
                                        jstring jCacheApkPath,
                                        jstring jPkgName,
                                        bool minimal,
                                        bool hide) {

        if (jOrigApkPath == nullptr || jCacheApkPath == nullptr) {
            LOGE("Invalid arguments: paths cannot be null.");
            return;
        }

        lsplant::JUTFString strOrig(env, jOrigApkPath);
        lsplant::JUTFString strRedirect(env, jCacheApkPath);

        std::string target_log;
        std::string redirect_log;
        std::string pkg_log;
        bool hide_log = false;
        {
            std::scoped_lock lock(g_path_mutex);
            minimal_file_hook_mode = minimal_file_hook_mode || minimal;
            g_lib_hide_enabled = g_lib_hide_enabled || hide;
            g_lib_hide_enabled_atomic.store(g_lib_hide_enabled, std::memory_order_release);
            targetApkPath = strOrig.get();
            redirectApkPath = strRedirect.get();

            if (jPkgName != nullptr) {
                lsplant::JUTFString strPkg(env, jPkgName);
                currentPackageName = strPkg.get();
            }
            target_log = targetApkPath;
            redirect_log = redirectApkPath;
            pkg_log = currentPackageName;
            hide_log = g_lib_hide_enabled;
        }

        if (hide_log) {
            dobby_set_anon_vma_name(kHideLibsAnonVmaName);
        }

        LOGI("Enable OpenAt Hook: {} -> {} (Pkg: {}, Hide: {})",
             target_log.c_str(), redirect_log.c_str(), pkg_log.c_str(),
             hide_log);

        bool openat_ok = true;
        bool openat64_ok = true;
        bool open_ok = true;
        bool open64_ok = true;
        bool open2_ok = true;
        bool access_ok = true;
        bool readlink_ok = true;
        bool readlinkat_ok = true;
        bool realpath_ok = true;
        bool stat_ok = true;
        bool lstat_ok = true;
        bool stat64_ok = true;
        bool lstat64_ok = true;
        bool statfs_ok = true;
        bool statx_ok = true;
        bool fopen_ok = true;
        bool dl_iterate_phdr_ok = true;

        if (!minimal_file_hook_mode) {
            // LSPatch-style single chokepoint first; falls back to the five hooks it replaces
            // if __openat couldn't be resolved on this bionic revision (see the function's own
            // doc comment above for why only these five, not the stat/access family, apply).
            if (!install_openat_chokepoint_hook()) {
                openat_ok = install_openat_hook("openat", hooked_openat,
                                                &openat_target, &openat_backup,
                                                &openat_hook_installed);
                void* openat64_symbol = dlsym(RTLD_DEFAULT, "openat64");
                if (openat64_symbol != nullptr && openat64_symbol != openat_target) {
                    openat64_ok = install_openat_hook("openat64", hooked_openat64,
                                                      &openat64_target, &openat64_backup,
                                                      &openat64_hook_installed);
                }
                open_ok = install_open_hook("open", hooked_open,
                                            &open_target, &open_backup,
                                            &open_hook_installed);
                void* open64_symbol = dlsym(RTLD_DEFAULT, "open64");
                if (open64_symbol != nullptr && open64_symbol != open_target) {
                    open64_ok = install_open_hook("open64", hooked_open64,
                                                  &open64_target, &open64_backup,
                                                  &open64_hook_installed);
                }
                fopen_ok = install_fopen_hook();
            }
        } else {
            // Keep 360-like protectors on the old openat-only APK redirect path,
            // but still provide a narrow maps view for fd/inode consistency checks.
            open_ok = install_open_hook("open", hooked_open,
                                        &open_target, &open_backup,
                                        &open_hook_installed);
            void* open64_symbol = dlsym(RTLD_DEFAULT, "open64");
            if (open64_symbol != nullptr && open64_symbol != open_target) {
                open64_ok = install_open_hook("open64", hooked_open64,
                                              &open64_target, &open64_backup,
                                              &open64_hook_installed);
            }
            open2_ok = install_open2_hook();
            fopen_ok = install_fopen_hook();
        }

        if (!minimal_file_hook_mode) {
            access_ok = install_plain_hook("access", reinterpret_cast<void*>(hooked_access),
                                           &access_target, &access_backup, &access_hook_installed);
            readlink_ok = install_plain_hook("readlink", reinterpret_cast<void*>(hooked_readlink),
                                             &readlink_target, &readlink_backup, &readlink_hook_installed);
            readlinkat_ok = install_plain_hook("readlinkat", reinterpret_cast<void*>(hooked_readlinkat),
                                               &readlinkat_target, &readlinkat_backup, &readlinkat_hook_installed);
            realpath_ok = install_plain_hook("realpath", reinterpret_cast<void*>(hooked_realpath),
                                             &realpath_target, &realpath_backup, &realpath_hook_installed);
            stat_ok = install_plain_hook("stat", reinterpret_cast<void*>(hooked_stat),
                                         &stat_target, &stat_backup, &stat_hook_installed);
            lstat_ok = install_plain_hook("lstat", reinterpret_cast<void*>(hooked_lstat),
                                          &lstat_target, &lstat_backup, &lstat_hook_installed);
            void* stat64_symbol = dlsym(RTLD_DEFAULT, "stat64");
            if (stat64_symbol != nullptr && stat64_symbol != stat_target) {
                stat64_ok = install_plain_hook("stat64", reinterpret_cast<void*>(hooked_stat64),
                                               &stat64_target, &stat64_backup, &stat64_hook_installed);
            }
            void* lstat64_symbol = dlsym(RTLD_DEFAULT, "lstat64");
            if (lstat64_symbol != nullptr && lstat64_symbol != lstat_target) {
                lstat64_ok = install_plain_hook("lstat64", reinterpret_cast<void*>(hooked_lstat64),
                                                &lstat64_target, &lstat64_backup, &lstat64_hook_installed);
            }
            statfs_ok = install_plain_hook("statfs", reinterpret_cast<void*>(hooked_statfs),
                                           &statfs_target, &statfs_backup, &statfs_hook_installed);
            statx_ok = install_plain_hook("statx", reinterpret_cast<void*>(hooked_statx),
                                          &statx_target, &statx_backup, &statx_hook_installed);
        }

        if (g_lib_hide_enabled) {
            dl_iterate_phdr_ok = install_plain_hook("dl_iterate_phdr",
                                                    reinterpret_cast<void*>(hooked_dl_iterate_phdr),
                                                    &dl_iterate_phdr_target,
                                                    &dl_iterate_phdr_backup,
                                                    &dl_iterate_phdr_hook_installed);
        }

        if (!openat_ok && !openat64_ok && !open_ok && !open64_ok && !open2_ok
            && !openat_chokepoint_hook_installed
            && !access_ok && !readlink_ok && !readlinkat_ok && !realpath_ok
            && !stat_ok && !lstat_ok && !stat64_ok && !lstat64_ok
            && !statfs_ok && !statx_ok && !fopen_ok
            && !dl_iterate_phdr_ok) {
            LOGW("SigBypass: No native file hooks were installed.");
        }
    }

    static void enable_seccomp_companion_impl(JNIEnv* env,
                                              jstring jOrigApkPath,
                                              jstring jCacheApkPath,
                                              jstring jPkgName,
                                              bool hide) {
        if (jOrigApkPath == nullptr || jCacheApkPath == nullptr) {
            LOGE("SigBypass: Seccomp companion paths cannot be null.");
            return;
        }

        lsplant::JUTFString strOrig(env, jOrigApkPath);
        lsplant::JUTFString strRedirect(env, jCacheApkPath);

        std::string target_log;
        std::string redirect_log;
        std::string pkg_log;
        bool hide_log = false;
        {
            std::scoped_lock lock(g_path_mutex);
            g_lib_hide_enabled = g_lib_hide_enabled || hide;
            g_lib_hide_enabled_atomic.store(g_lib_hide_enabled, std::memory_order_release);
            targetApkPath = strOrig.get();
            redirectApkPath = strRedirect.get();

            if (jPkgName != nullptr) {
                lsplant::JUTFString strPkg(env, jPkgName);
                currentPackageName = strPkg.get();
            }
            target_log = targetApkPath;
            redirect_log = redirectApkPath;
            pkg_log = currentPackageName;
            hide_log = g_lib_hide_enabled;
        }

        LOGI("SigBypass: Seccomp companion armed: {} -> {} (Pkg: {}, Hide: {}, libc file inline hooks: 0)",
             target_log.c_str(), redirect_log.c_str(), pkg_log.c_str(),
             hide_log);

        if (hide_log) {
            dobby_set_anon_vma_name(kHideLibsAnonVmaName);
            PrepareLibHideSnapshots();
            const bool was_installed = dl_iterate_phdr_hook_installed;
            install_plain_hook("dl_iterate_phdr",
                               reinterpret_cast<void*>(hooked_dl_iterate_phdr),
                               &dl_iterate_phdr_target,
                               &dl_iterate_phdr_backup,
                               &dl_iterate_phdr_hook_installed);
            if (!was_installed && dl_iterate_phdr_hook_installed) {
                RefreshLibHideSnapshots();
            }
        }
    }

    static void set_module_native_library_roots_impl(JNIEnv* env, jobjectArray jRoots) {
        {
            std::scoped_lock lock(g_path_mutex);
            moduleNativeLibraryRoots.clear();
            if (jRoots == nullptr) {
                g_has_module_roots.store(false, std::memory_order_release);
                return;
            }
            const jsize count = env->GetArrayLength(jRoots);
            for (jsize i = 0; i < count; ++i) {
                auto root = static_cast<jstring>(env->GetObjectArrayElement(jRoots, i));
                if (root == nullptr) continue;
                // JUTFString's destructor calls ReleaseStringUTFChars(root, ...) when it goes out of
                // scope. It must do that BEFORE DeleteLocalRef(root) runs below, or it releases chars
                // through a local reference the JVM already popped -- ART's CheckJNI then aborts with
                // "jstring is an invalid local reference" (SIGABRT), exactly as reported upstream for
                // this function. Nesting it in its own block forces that ordering.
                std::string value;
                {
                    lsplant::JUTFString root_string(env, root);
                    value.assign(root_string.get());
                }
                env->DeleteLocalRef(root);
                if (!value.empty()
                    && std::find(moduleNativeLibraryRoots.begin(), moduleNativeLibraryRoots.end(), value)
                           == moduleNativeLibraryRoots.end()) {
                    moduleNativeLibraryRoots.push_back(std::move(value));
                }
            }
            g_has_module_roots.store(!moduleNativeLibraryRoots.empty(), std::memory_order_release);
            LOGI("SigBypass: registered {} module native library roots", moduleNativeLibraryRoots.size());
        }
        // Must run after g_path_mutex is released because IsModuleOrFrameworkLibraryPath locks it.
        RefreshSeccompModuleRanges();
    }

    LSP_DEF_NATIVE_METHOD(void, SigBypass, enableOpenatHook,
                          jstring jOrigApkPath,
                          jstring jCacheApkPath,
                          jstring jPkgName,
                          jboolean jHide) {
        enable_openat_hook_impl(env, jOrigApkPath, jCacheApkPath, jPkgName, false, jHide);
    }

    LSP_DEF_NATIVE_METHOD(void, SigBypass, enableOpenatHookMinimal,
                          jstring jOrigApkPath,
                          jstring jCacheApkPath,
                          jstring jPkgName,
                          jboolean jHide) {
        enable_openat_hook_impl(env, jOrigApkPath, jCacheApkPath, jPkgName, true, jHide);
    }

    LSP_DEF_NATIVE_METHOD(void, SigBypass, enableSeccompCompanion,
                          jstring jOrigApkPath,
                          jstring jCacheApkPath,
                          jstring jPkgName,
                          jboolean jHide) {
        enable_seccomp_companion_impl(env, jOrigApkPath, jCacheApkPath, jPkgName, jHide);
    }

    LSP_DEF_NATIVE_METHOD(void, SigBypass, setModuleNativeLibraryRoots, jobjectArray jRoots) {
        set_module_native_library_roots_impl(env, jRoots);
    }

    LSP_DEF_NATIVE_METHOD(void, SigBypass, disableOpenatHook) {
        LOGI("Disable OpenAt Hook requested");
        std::scoped_lock lock(g_path_mutex);
        targetApkPath.clear();
        redirectApkPath.clear();
    }

    // 註冊 JNI 方法
    static JNINativeMethod gMethods[] = {
            LSP_NATIVE_METHOD(SigBypass, enableOpenatHook, "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Z)V"),
            LSP_NATIVE_METHOD(SigBypass, enableOpenatHookMinimal, "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Z)V"),
            LSP_NATIVE_METHOD(SigBypass, enableSeccompCompanion, "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Z)V"),
            LSP_NATIVE_METHOD(SigBypass, setModuleNativeLibraryRoots, "([Ljava/lang/String;)V"),
            LSP_NATIVE_METHOD(SigBypass, disableOpenatHook, "()V")
    };

    void RegisterBypass(JNIEnv *env) { REGISTER_LSP_NATIVE_METHODS(SigBypass); }

}  // namespace lspd
