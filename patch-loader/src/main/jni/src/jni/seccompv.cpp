#include "seccompv.h"

#include "bypass_sig.h"
#include "common/logging.h"
#include "core/native_api.h"
#include "native_util.h"
#include "sig_bypass_paths.h"
#include "utils/jni_helper.hpp"

#include <atomic>
#include <cerrno>
#include <cstddef>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <fcntl.h>
#include <limits.h>
#include <link.h>
#include <linux/audit.h>
#include <linux/filter.h>
#include <linux/seccomp.h>
#include <mutex>
#include <signal.h>
#include <sys/mman.h>
#include <sys/prctl.h>
#include <sys/syscall.h>
#include <sys/uio.h>
#include <ucontext.h>
#include <unistd.h>

namespace lspd {

#if defined(__aarch64__)

#ifndef __NR_statfs
#define __NR_statfs 43
#endif
#ifndef __NR_faccessat
#define __NR_faccessat 48
#endif
#ifndef __NR_openat
#define __NR_openat 56
#endif
#ifndef __NR_close
#define __NR_close 57
#endif
#ifndef __NR_readlinkat
#define __NR_readlinkat 78
#endif
#ifndef __NR_newfstatat
#define __NR_newfstatat 79
#endif
#ifndef __NR_tgkill
#define __NR_tgkill 131
#endif
#ifndef __NR_rt_sigaction
#define __NR_rt_sigaction 134
#endif
#ifndef __NR_prctl
#define __NR_prctl 167
#endif
#ifndef __NR_getpid
#define __NR_getpid 172
#endif
#ifndef __NR_gettid
#define __NR_gettid 178
#endif
#ifndef __NR_process_vm_readv
#define __NR_process_vm_readv 270
#endif
#ifndef __NR_process_vm_writev
#define __NR_process_vm_writev 271
#endif
#ifndef __NR_seccomp
#define __NR_seccomp 277
#endif
#ifndef __NR_statx
#define __NR_statx 291
#endif
#ifndef __NR_openat2
#define __NR_openat2 437
#endif
#ifndef __NR_faccessat2
#define __NR_faccessat2 439
#endif
#ifndef SYS_SECCOMP
#define SYS_SECCOMP 1
#endif
#ifndef PR_SET_NO_NEW_PRIVS
#define PR_SET_NO_NEW_PRIVS 38
#endif
#ifndef PR_GET_NO_NEW_PRIVS
#define PR_GET_NO_NEW_PRIVS 39
#endif
#ifndef PR_SET_VMA
#define PR_SET_VMA 0x53564d41
#endif
#ifndef PR_SET_VMA_ANON_NAME
#define PR_SET_VMA_ANON_NAME 0
#endif
#ifndef SECCOMP_SET_MODE_FILTER
#define SECCOMP_SET_MODE_FILTER 1
#endif
#ifndef SECCOMP_FILTER_FLAG_TSYNC
#define SECCOMP_FILTER_FLAG_TSYNC 1
#endif

    namespace {

        using RawSyscallFn = long (*)(long nr, long a0, long a1, long a2, long a3, long a4, long a5);

        // Matches Linux UAPI struct open_how.
        struct SeccompOpenHow {
            uint64_t flags;
            uint64_t mode;
            uint64_t resolve;
        };

        // Matches Linux kernel aarch64 struct __kernel_sigaction (SA_RESTORER is defined on arm64).
        // NOTE: Bionic's user-space struct sigaction puts sa_flags BEFORE sa_handler, whereas the
        // kernel's rt_sigaction(134) syscall expects sa_handler at offset 0.
        struct KernelSigaction {
            uint64_t sa_handler;
            uint64_t sa_flags;
            uint64_t sa_restorer;
            uint64_t sa_mask;
        };
        static_assert(sizeof(KernelSigaction) == 32, "Unexpected aarch64 KernelSigaction size");

        struct CodeRange {
            uintptr_t start;
            uintptr_t end;
        };

        // Dedicated anonymous RX trampoline page whitelisted by instruction_pointer in the BPF
        // program so replayed syscalls preserve all 6 argument registers untouched and never
        // re-enter libc hooks or touch errno TLS.
        //
        //   bti c       ; 0xd503245f (NOP on pre-ARMv8.5, valid indirect-call landing pad on BTI)
        //   mov x8, x0  ; 0xaa0003e8
        //   mov x0, x1  ; 0xaa0103e0
        //   mov x1, x2  ; 0xaa0203e1
        //   mov x2, x3  ; 0xaa0303e2
        //   mov x3, x4  ; 0xaa0403e3
        //   mov x4, x5  ; 0xaa0503e4
        //   mov x5, x6  ; 0xaa0603e5
        //   svc #0      ; 0xd4000001
        //   ret         ; 0xd65f03c0
        constexpr uint32_t kOriSyscallStub[10] = {
                0xd503245fu,
                0xaa0003e8u,
                0xaa0103e0u,
                0xaa0203e1u,
                0xaa0303e2u,
                0xaa0403e3u,
                0xaa0503e4u,
                0xaa0603e5u,
                0xd4000001u,
                0xd65f03c0u,
        };

        std::mutex g_init_mutex;
        std::mutex g_module_ranges_mutex;

        std::atomic<uintptr_t> g_ori_syscall_page{0};
        std::atomic<bool> g_has_process_vm_rw{false};
        bool g_filter_enabled = false;
        bool g_sigsys_handler_ready = false;

        char g_target_path[PATH_MAX] = {0};
        char g_redirect_path[PATH_MAX] = {0};
        std::atomic<size_t> g_target_path_len{0};
        std::atomic<size_t> g_redirect_path_len{0};

        // Append-only lock-free executable range table for Xposed modules and libnpatch itself.
        // Writers append under g_module_ranges_mutex and publish with release; SIGSYS reads with
        // acquire and never takes a lock or calls dladdr().
        constexpr size_t kMaxModuleRanges = 128;
        CodeRange g_module_ranges[kMaxModuleRanges] = {};
        std::atomic<size_t> g_module_range_count{0};

        // Tracks threads currently inside Runtime.loadLibrary0/load0 initiated by an Xposed module
        // so module .init_array / JNI_OnLoad reads of base.apk are exempted even before
        // dl_iterate_phdr publishes the newly loaded .so into g_module_ranges.
        constexpr size_t kMaxModuleLoadingTids = 16;
        std::atomic<pid_t> g_module_loading_tids[kMaxModuleLoadingTids] = {};
        std::atomic<size_t> g_module_loading_tid_count{0};

        // Shadow kernel SIGSYS action guarded by an async-signal-safe atomic spin flag + seqlock.
        std::atomic_flag g_sigsys_shadow_write_lock = ATOMIC_FLAG_INIT;
        std::atomic<uint32_t> g_sigsys_shadow_seq{0};
        KernelSigaction g_shadow_kernel_sigsys_action = {};
        std::atomic<bool> g_has_shadow_sigsys_action{false};

        // Shadow PR_GET_NO_NEW_PRIVS value captured right before installing our seccomp filter.
        std::atomic<int> g_shadow_no_new_privs{0};

        void sigsys_handler(int signo, siginfo_t* info, void* context);

        inline long raw_syscall6(long nr, long a0 = 0, long a1 = 0, long a2 = 0,
                                 long a3 = 0, long a4 = 0, long a5 = 0) {
            const uintptr_t page = g_ori_syscall_page.load(std::memory_order_acquire);
            if (page == 0) {
                return -ENOSYS;
            }
            auto fn = reinterpret_cast<RawSyscallFn>(page);
            return fn(nr, a0, a1, a2, a3, a4, a5);
        }

        inline uintptr_t strip_tbi(uintptr_t addr) {
            return addr & 0x00ffffffffffffffULL;
        }

        inline bool is_plausible_user_addr(uintptr_t addr) {
            const uintptr_t untagged = strip_tbi(addr);
            return untagged >= 0x10000ULL && untagged < 0x0001000000000000ULL;
        }

        bool safe_copy_from_user(void* dst, const void* src, size_t len) {
            if (dst == nullptr || src == nullptr || len == 0) {
                return len == 0;
            }
            const uintptr_t uaddr = reinterpret_cast<uintptr_t>(src);
            if (!is_plausible_user_addr(uaddr)) {
                return false;
            }
            if (!g_has_process_vm_rw.load(std::memory_order_acquire)) {
                memcpy(dst, src, len);
                return true;
            }
            const long pid = raw_syscall6(__NR_getpid);
            if (pid <= 0) {
                return false;
            }
            struct iovec local_iov = {dst, len};
            struct iovec remote_iov = {const_cast<void*>(src), len};
            const long rc = raw_syscall6(__NR_process_vm_readv,
                                         pid,
                                         reinterpret_cast<long>(&local_iov),
                                         1,
                                         reinterpret_cast<long>(&remote_iov),
                                         1,
                                         0);
            return rc == static_cast<long>(len);
        }

        bool safe_copy_to_user(void* dst, const void* src, size_t len) {
            if (dst == nullptr || src == nullptr || len == 0) {
                return len == 0;
            }
            const uintptr_t uaddr = reinterpret_cast<uintptr_t>(dst);
            if (!is_plausible_user_addr(uaddr)) {
                return false;
            }
            if (!g_has_process_vm_rw.load(std::memory_order_acquire)) {
                memcpy(dst, src, len);
                return true;
            }
            const long pid = raw_syscall6(__NR_getpid);
            if (pid <= 0) {
                return false;
            }
            struct iovec local_iov = {const_cast<void*>(src), len};
            struct iovec remote_iov = {dst, len};
            const long rc = raw_syscall6(__NR_process_vm_writev,
                                         pid,
                                         reinterpret_cast<long>(&local_iov),
                                         1,
                                         reinterpret_cast<long>(&remote_iov),
                                         1,
                                         0);
            return rc == static_cast<long>(len);
        }

        // Reads a NUL-terminated user string page-safely so a valid string adjacent to an unmapped
        // guard page succeeds while an invalid/unmapped pointer fails cleanly without SIGSEGV.
        bool safe_read_cstr(const char* user_str, char* out, size_t out_size, size_t* out_len = nullptr) {
            if (user_str == nullptr || out == nullptr || out_size == 0) {
                return false;
            }
            const uintptr_t base = reinterpret_cast<uintptr_t>(user_str);
            if (!is_plausible_user_addr(base)) {
                return false;
            }
            if (!g_has_process_vm_rw.load(std::memory_order_acquire)) {
                size_t len = strnlen(user_str, out_size - 1);
                if (len == out_size - 1 && user_str[len] != '\0') {
                    return false;
                }
                memcpy(out, user_str, len);
                out[len] = '\0';
                if (out_len != nullptr) *out_len = len;
                return true;
            }

            const long pid = raw_syscall6(__NR_getpid);
            if (pid <= 0) {
                return false;
            }

            size_t total = 0;
            const size_t max_chars = out_size - 1;
            while (total < max_chars) {
                const uintptr_t cur = base + total;
                const size_t page_rem = 4096u - static_cast<size_t>(cur & 0xfffu);
                size_t chunk = max_chars - total;
                if (chunk > page_rem) {
                    chunk = page_rem;
                }
                struct iovec local_iov = {out + total, chunk};
                struct iovec remote_iov = {reinterpret_cast<void*>(cur), chunk};
                const long rc = raw_syscall6(__NR_process_vm_readv,
                                             pid,
                                             reinterpret_cast<long>(&local_iov),
                                             1,
                                             reinterpret_cast<long>(&remote_iov),
                                             1,
                                             0);
                if (rc <= 0) {
                    return false;
                }
                const void* nul = memchr(out + total, '\0', static_cast<size_t>(rc));
                if (nul != nullptr) {
                    const size_t len = static_cast<size_t>(reinterpret_cast<const char*>(nul) - out);
                    if (out_len != nullptr) *out_len = len;
                    return true;
                }
                total += static_cast<size_t>(rc);
            }
            out[max_chars] = '\0';
            if (out_len != nullptr) *out_len = max_chars;
            return false;
        }

        size_t format_uint_decimal(uint64_t value, char* buf, size_t buf_size) {
            if (buf == nullptr || buf_size == 0) return 0;
            char tmp[24];
            size_t n = 0;
            if (value == 0) {
                tmp[n++] = '0';
            } else {
                while (value > 0 && n < sizeof(tmp)) {
                    tmp[n++] = static_cast<char>('0' + (value % 10));
                    value /= 10;
                }
            }
            size_t out_idx = 0;
            while (n > 0 && out_idx + 1 < buf_size) {
                buf[out_idx++] = tmp[--n];
            }
            buf[out_idx] = '\0';
            return out_idx;
        }

        bool format_proc_self_fd(int fd, char* out, size_t out_size) {
            if (fd < 0 || out == nullptr || out_size < 32) return false;
            static constexpr char kPrefix[] = "/proc/self/fd/";
            constexpr size_t kPrefixLen = sizeof(kPrefix) - 1;
            memcpy(out, kPrefix, kPrefixLen);
            const size_t num_len = format_uint_decimal(static_cast<uint64_t>(fd),
                                                       out + kPrefixLen,
                                                       out_size - kPrefixLen);
            return num_len > 0;
        }

        bool parse_decimal_fd(const char* text, int* out_fd) {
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

        bool is_proc_fd_dir_path_signal_safe(const char* path) {
            if (path == nullptr) return false;
            if (strcmp(path, "/proc/self/fd") == 0 || strcmp(path, "/proc/thread-self/fd") == 0) {
                return true;
            }
            const long pid = raw_syscall6(__NR_getpid);
            if (pid <= 0) return false;
            char pid_path[64];
            static constexpr char kProc[] = "/proc/";
            static constexpr char kFdSuffix[] = "/fd";
            memcpy(pid_path, kProc, sizeof(kProc) - 1);
            const size_t num_len = format_uint_decimal(static_cast<uint64_t>(pid),
                                                       pid_path + (sizeof(kProc) - 1),
                                                       sizeof(pid_path) - (sizeof(kProc) - 1) - sizeof(kFdSuffix));
            if (num_len == 0) return false;
            memcpy(pid_path + (sizeof(kProc) - 1) + num_len, kFdSuffix, sizeof(kFdSuffix));
            return strcmp(path, pid_path) == 0;
        }

        bool parse_proc_fd_path_signal_safe(const char* pathname, int* out_fd) {
            if (pathname == nullptr || out_fd == nullptr) return false;
            static constexpr char kSelfFd[] = "/proc/self/fd/";
            static constexpr char kThreadSelfFd[] = "/proc/thread-self/fd/";
            if (strncmp(pathname, kSelfFd, sizeof(kSelfFd) - 1) == 0) {
                return parse_decimal_fd(pathname + sizeof(kSelfFd) - 1, out_fd);
            }
            if (strncmp(pathname, kThreadSelfFd, sizeof(kThreadSelfFd) - 1) == 0) {
                return parse_decimal_fd(pathname + sizeof(kThreadSelfFd) - 1, out_fd);
            }
            const long pid = raw_syscall6(__NR_getpid);
            if (pid <= 0) return false;
            char pid_prefix[64];
            static constexpr char kProc[] = "/proc/";
            static constexpr char kFdSlash[] = "/fd/";
            memcpy(pid_prefix, kProc, sizeof(kProc) - 1);
            const size_t num_len = format_uint_decimal(static_cast<uint64_t>(pid),
                                                       pid_prefix + (sizeof(kProc) - 1),
                                                       sizeof(pid_prefix) - (sizeof(kProc) - 1) - sizeof(kFdSlash));
            if (num_len == 0) return false;
            memcpy(pid_prefix + (sizeof(kProc) - 1) + num_len, kFdSlash, sizeof(kFdSlash));
            const size_t prefix_len = (sizeof(kProc) - 1) + num_len + (sizeof(kFdSlash) - 1);
            if (strncmp(pathname, pid_prefix, prefix_len) == 0) {
                return parse_decimal_fd(pathname + prefix_len, out_fd);
            }
            return false;
        }

        // Stack-only equivalent of prepare_proc_fd_readlinkat_path (zero heap allocation).
        const char* resolve_proc_fd_relative_path(int dirfd,
                                                  const char* pathname,
                                                  char* resolved_buf,
                                                  size_t resolved_buf_size,
                                                  int* out_dirfd) {
            *out_dirfd = dirfd;
            if (dirfd < 0 || pathname == nullptr || pathname[0] == '\0' || pathname[0] == '/') {
                return pathname;
            }
            char dirfd_link[64];
            if (!format_proc_self_fd(dirfd, dirfd_link, sizeof(dirfd_link))) {
                return pathname;
            }
            char dir_path[PATH_MAX];
            const long rc = raw_syscall6(__NR_readlinkat,
                                         AT_FDCWD,
                                         reinterpret_cast<long>(dirfd_link),
                                         reinterpret_cast<long>(dir_path),
                                         static_cast<long>(sizeof(dir_path) - 1));
            if (rc <= 0 || rc >= static_cast<long>(sizeof(dir_path))) {
                return pathname;
            }
            dir_path[rc] = '\0';
            if (!is_proc_fd_dir_path_signal_safe(dir_path)) {
                return pathname;
            }
            while (strncmp(pathname, "./", 2) == 0) {
                pathname += 2;
            }
            if (pathname[0] == '\0') {
                return pathname;
            }
            const size_t dir_len = static_cast<size_t>(rc);
            const size_t rel_len = strlen(pathname);
            if (dir_len + 1 + rel_len >= resolved_buf_size) {
                return pathname;
            }
            memcpy(resolved_buf, dir_path, dir_len);
            resolved_buf[dir_len] = '/';
            memcpy(resolved_buf + dir_len + 1, pathname, rel_len + 1);
            *out_dirfd = AT_FDCWD;
            return resolved_buf;
        }

        inline bool is_dev_fuse_path(const char* pathname) {
            return pathname != nullptr && strcmp(pathname, "/dev/fuse") == 0;
        }

        inline bool is_read_only_open(uint64_t flags) {
            return (flags & O_ACCMODE) == O_RDONLY
                   && (flags & O_CREAT) == 0
                   && (flags & O_TRUNC) == 0;
        }

        inline bool path_matches_target(const char* pathname) {
            const size_t target_len = g_target_path_len.load(std::memory_order_acquire);
            if (target_len == 0) return false;
            return PathMatchesTarget(pathname, g_target_path, target_len);
        }

        bool path_matches_target_fd(int fd) {
            if (fd < 0 || g_target_path_len.load(std::memory_order_acquire) == 0) {
                return false;
            }
            char fd_path[64];
            if (!format_proc_self_fd(fd, fd_path, sizeof(fd_path))) {
                return false;
            }
            char real_path[PATH_MAX];
            const long result = raw_syscall6(__NR_readlinkat,
                                             AT_FDCWD,
                                             reinterpret_cast<long>(fd_path),
                                             reinterpret_cast<long>(real_path),
                                             static_cast<long>(sizeof(real_path) - 1));
            if (result < 0 || result >= static_cast<long>(sizeof(real_path))) {
                return false;
            }
            real_path[result] = '\0';
            return path_matches_target(real_path);
        }

        bool addr_in_module_ranges(uintptr_t addr, size_t count) {
            const uintptr_t untagged = strip_tbi(addr);
            if (untagged == 0) return false;
            for (size_t i = 0; i < count; ++i) {
                if (untagged >= g_module_ranges[i].start && untagged < g_module_ranges[i].end) {
                    return true;
                }
            }
            return false;
        }

        // Async-signal-safe equivalent of bypass_sig.cpp's is_npatch_module_native_caller:
        // checks active module loadLibrary thread exemption first, then pc-4 (inline svc inside
        // module .so), lr (direct libc wrapper call from module), and up to 6 bounded
        // frame-pointer frames (e.g. fopen -> open -> __openat via bionic).
        bool is_module_native_caller_signal_safe(const ucontext_t* ctx) {
            if (g_module_loading_tid_count.load(std::memory_order_acquire) > 0) {
                const pid_t cur_tid = static_cast<pid_t>(raw_syscall6(__NR_gettid));
                if (cur_tid > 0) {
                    for (size_t i = 0; i < kMaxModuleLoadingTids; ++i) {
                        if (g_module_loading_tids[i].load(std::memory_order_acquire) == cur_tid) {
                            return true;
                        }
                    }
                }
            }
            if (ctx == nullptr) return false;
            const size_t count = g_module_range_count.load(std::memory_order_acquire);
            if (count == 0) return false;

            const uintptr_t pc = static_cast<uintptr_t>(ctx->uc_mcontext.pc);
            const uintptr_t svc_pc = pc >= 4 ? (pc - 4) : pc;
            if (addr_in_module_ranges(svc_pc, count)) {
                return true;
            }

            const uintptr_t lr = static_cast<uintptr_t>(ctx->uc_mcontext.regs[30]);
            if (addr_in_module_ranges(lr, count)) {
                return true;
            }

            const uintptr_t sp = strip_tbi(static_cast<uintptr_t>(ctx->uc_mcontext.sp));
            uintptr_t fp = strip_tbi(static_cast<uintptr_t>(ctx->uc_mcontext.regs[29]));
            const uintptr_t stack_limit = sp + 65536ULL;
            if (sp == 0 || stack_limit < sp) {
                return false;
            }

            for (int depth = 0; depth < 6; ++depth) {
                if ((fp & 0xFULL) != 0 || fp < sp || fp + 16ULL > stack_limit) {
                    break;
                }
                uintptr_t frame[2] = {0, 0};
                if (!safe_copy_from_user(frame, reinterpret_cast<const void*>(fp), sizeof(frame))) {
                    break;
                }
                if (addr_in_module_ranges(frame[1], count)) {
                    return true;
                }
                const uintptr_t next_fp = strip_tbi(frame[0]);
                if (next_fp <= fp) {
                    break;
                }
                fp = next_fp;
            }
            return false;
        }

        int module_ranges_phdr_callback(struct dl_phdr_info* info, size_t /*size*/, void* /*data*/) {
            if (info == nullptr || info->dlpi_name == nullptr || info->dlpi_name[0] == '\0') {
                return 0;
            }
            if (!IsModuleOrFrameworkLibraryPath(info->dlpi_name)) {
                return 0;
            }

            size_t count = g_module_range_count.load(std::memory_order_relaxed);
            for (int i = 0; i < info->dlpi_phnum && count < kMaxModuleRanges; ++i) {
                const ElfW(Phdr)& ph = info->dlpi_phdr[i];
                if (ph.p_type != PT_LOAD || (ph.p_flags & PF_X) == 0 || ph.p_memsz == 0) {
                    continue;
                }
                const uintptr_t start = strip_tbi(static_cast<uintptr_t>(info->dlpi_addr + ph.p_vaddr));
                const uintptr_t end = start + static_cast<uintptr_t>(ph.p_memsz);
                if (end <= start) continue;

                bool exists = false;
                for (size_t j = 0; j < count; ++j) {
                    if (g_module_ranges[j].start == start && g_module_ranges[j].end == end) {
                        exists = true;
                        break;
                    }
                }
                if (!exists) {
                    g_module_ranges[count] = CodeRange{start, end};
                    ++count;
                    g_module_range_count.store(count, std::memory_order_release);
                }
            }
            return 0;
        }

        KernelSigaction read_shadow_sigsys_action() {
            KernelSigaction snapshot = {};
            for (int attempt = 0; attempt < 64; ++attempt) {
                const uint32_t seq1 = g_sigsys_shadow_seq.load(std::memory_order_acquire);
                if ((seq1 & 1u) != 0) {
                    continue;
                }
                memcpy(&snapshot, &g_shadow_kernel_sigsys_action, sizeof(snapshot));
                const uint32_t seq2 = g_sigsys_shadow_seq.load(std::memory_order_acquire);
                if (seq1 == seq2) {
                    return snapshot;
                }
            }
            memcpy(&snapshot, &g_shadow_kernel_sigsys_action, sizeof(snapshot));
            return snapshot;
        }

        void write_shadow_sigsys_action(const KernelSigaction& action) {
            while (g_sigsys_shadow_write_lock.test_and_set(std::memory_order_acquire)) {
                // Spin briefly; concurrent rt_sigaction(SIGSYS) updates are vanishingly rare.
            }
            const uint32_t seq = g_sigsys_shadow_seq.load(std::memory_order_relaxed);
            g_sigsys_shadow_seq.store(seq + 1u, std::memory_order_release);
            memcpy(&g_shadow_kernel_sigsys_action, &action, sizeof(action));
            g_has_shadow_sigsys_action.store(true, std::memory_order_release);
            g_sigsys_shadow_seq.store(seq + 2u, std::memory_order_release);
            g_sigsys_shadow_write_lock.clear(std::memory_order_release);
        }

        void call_previous_sigsys_handler(int signo, siginfo_t* info, void* context) {
            if (g_has_shadow_sigsys_action.load(std::memory_order_acquire)) {
                const KernelSigaction prev = read_shadow_sigsys_action();
                if (prev.sa_handler == reinterpret_cast<uint64_t>(SIG_IGN)) {
                    return;
                }
                if (prev.sa_handler != reinterpret_cast<uint64_t>(SIG_DFL)
                    && prev.sa_handler != reinterpret_cast<uint64_t>(sigsys_handler)) {
                    if ((prev.sa_flags & SA_SIGINFO) != 0) {
                        auto fn = reinterpret_cast<void (*)(int, siginfo_t*, void*)>(prev.sa_handler);
                        fn(signo, info, context);
                    } else {
                        auto fn = reinterpret_cast<void (*)(int)>(prev.sa_handler);
                        fn(signo);
                    }
                    return;
                }
            }

            KernelSigaction dfl = {};
            dfl.sa_handler = reinterpret_cast<uint64_t>(SIG_DFL);
            raw_syscall6(__NR_rt_sigaction, SIGSYS, reinterpret_cast<long>(&dfl), 0, sizeof(sigset_t));
            const long pid = raw_syscall6(__NR_getpid);
            const long tid = raw_syscall6(__NR_gettid);
            if (pid > 0 && tid > 0) {
                raw_syscall6(__NR_tgkill, pid, tid, SIGSYS);
            }
        }

        long handle_openat_like(const ucontext_t* ctx, bool is_openat2) {
            const long dirfd = static_cast<long>(ctx->uc_mcontext.regs[0]);
            const auto* user_pathname = reinterpret_cast<const char*>(ctx->uc_mcontext.regs[1]);

            uint64_t open_flags = 0;
            uint64_t open_mode = 0;
            SeccompOpenHow how = {};
            if (is_openat2) {
                const auto* user_how = reinterpret_cast<const SeccompOpenHow*>(ctx->uc_mcontext.regs[2]);
                const size_t how_size = static_cast<size_t>(ctx->uc_mcontext.regs[3]);
                if (how_size < sizeof(SeccompOpenHow)) {
                    return raw_syscall6(__NR_openat2,
                                        dirfd,
                                        static_cast<long>(ctx->uc_mcontext.regs[1]),
                                        static_cast<long>(ctx->uc_mcontext.regs[2]),
                                        static_cast<long>(ctx->uc_mcontext.regs[3]));
                }
                if (!safe_copy_from_user(&how, user_how, sizeof(how))) {
                    return -EFAULT;
                }
                open_flags = how.flags;
                open_mode = how.mode;
            } else {
                open_flags = ctx->uc_mcontext.regs[2];
                open_mode = ctx->uc_mcontext.regs[3];
            }

            char path_buf[PATH_MAX];
            if (!safe_read_cstr(user_pathname, path_buf, sizeof(path_buf))) {
                return -EFAULT;
            }

            const bool may_redirect = is_read_only_open(open_flags);
            if (may_redirect) {
                if (const char* snap_path = FindLibSnapshotPathByVisiblePathSignalSafe(path_buf);
                    snap_path != nullptr) {
                    return raw_syscall6(__NR_openat,
                                        AT_FDCWD,
                                        reinterpret_cast<long>(snap_path),
                                        static_cast<long>(open_flags),
                                        static_cast<long>(open_mode));
                }

                if (g_redirect_path_len.load(std::memory_order_acquire) > 0
                    && path_matches_target(path_buf)
                    && !is_module_native_caller_signal_safe(ctx)) {
                    // Use AT_FDCWD + __NR_openat even for openat2 so RESOLVE_BENEATH /
                    // RESOLVE_IN_ROOT restrictions on the original dirfd do not fail with -EXDEV.
                    return raw_syscall6(__NR_openat,
                                        AT_FDCWD,
                                        reinterpret_cast<long>(g_redirect_path),
                                        static_cast<long>(open_flags),
                                        static_cast<long>(open_mode));
                }
            }

            long result = is_openat2
                    ? raw_syscall6(__NR_openat2,
                                   dirfd,
                                   static_cast<long>(ctx->uc_mcontext.regs[1]),
                                   static_cast<long>(ctx->uc_mcontext.regs[2]),
                                   static_cast<long>(ctx->uc_mcontext.regs[3]))
                    : raw_syscall6(__NR_openat,
                                   dirfd,
                                   static_cast<long>(ctx->uc_mcontext.regs[1]),
                                   static_cast<long>(open_flags),
                                   static_cast<long>(open_mode));

            if (may_redirect
                && result >= 0
                && g_redirect_path_len.load(std::memory_order_acquire) > 0
                && path_matches_target_fd(static_cast<int>(result))
                && !is_module_native_caller_signal_safe(ctx)) {
                raw_syscall6(__NR_close, result);
                result = raw_syscall6(__NR_openat,
                                      AT_FDCWD,
                                      reinterpret_cast<long>(g_redirect_path),
                                      static_cast<long>(open_flags),
                                      static_cast<long>(open_mode));
            }
            return result;
        }

        long handle_readlinkat(const ucontext_t* ctx) {
            const int orig_dirfd = static_cast<int>(ctx->uc_mcontext.regs[0]);
            const auto* user_pathname = reinterpret_cast<const char*>(ctx->uc_mcontext.regs[1]);
            auto* user_buf = reinterpret_cast<char*>(ctx->uc_mcontext.regs[2]);
            const size_t bufsiz = static_cast<size_t>(ctx->uc_mcontext.regs[3]);

            char path_buf[PATH_MAX];
            if (!safe_read_cstr(user_pathname, path_buf, sizeof(path_buf))) {
                return -EFAULT;
            }

            int eff_dirfd = orig_dirfd;
            char resolved_buf[PATH_MAX];
            const char* eff_path = resolve_proc_fd_relative_path(
                    orig_dirfd, path_buf, resolved_buf, sizeof(resolved_buf), &eff_dirfd);

            if (is_dev_fuse_path(eff_path)) {
                return -ENOENT;
            }

            int proc_fd = -1;
            if (parse_proc_fd_path_signal_safe(eff_path, &proc_fd)) {
                if (const char* visible = FindLibSnapshotVisiblePathByFdSignalSafe(proc_fd);
                    visible != nullptr) {
                    if (bufsiz == 0) return 0;
                    size_t copy_len = strlen(visible);
                    if (copy_len > bufsiz) copy_len = bufsiz;
                    if (!safe_copy_to_user(user_buf, visible, copy_len)) {
                        return -EFAULT;
                    }
                    return static_cast<long>(copy_len);
                }
            }

            if (bufsiz == 0) {
                return raw_syscall6(__NR_readlinkat,
                                    eff_dirfd,
                                    reinterpret_cast<long>(eff_path),
                                    reinterpret_cast<long>(user_buf),
                                    0);
            }

            char link_target[PATH_MAX];
            const size_t query_len = bufsiz < sizeof(link_target) ? bufsiz : sizeof(link_target);
            const long rc = raw_syscall6(__NR_readlinkat,
                                         eff_dirfd,
                                         reinterpret_cast<long>(eff_path),
                                         reinterpret_cast<long>(link_target),
                                         static_cast<long>(query_len));
            if (rc < 0) {
                return rc;
            }

            const size_t redirect_len = g_redirect_path_len.load(std::memory_order_acquire);
            const size_t target_len = g_target_path_len.load(std::memory_order_acquire);
            if (redirect_len > 0 && target_len > 0) {
                bool matched = false;
                bool deleted = false;
                const size_t res_len = static_cast<size_t>(rc);
                if (res_len == redirect_len
                    && memcmp(link_target, g_redirect_path, redirect_len) == 0) {
                    matched = true;
                } else if (res_len == redirect_len + 10
                           && memcmp(link_target, g_redirect_path, redirect_len) == 0
                           && memcmp(link_target + redirect_len, " (deleted)", 10) == 0) {
                    matched = true;
                    deleted = true;
                }
                if (matched) {
                    // Reuse path_buf (dead after raw_syscall6) to keep SIGSYS stack usage small.
                    size_t mapped_len = target_len;
                    if (mapped_len > sizeof(path_buf)) mapped_len = sizeof(path_buf);
                    memcpy(path_buf, g_target_path, mapped_len);
                    if (deleted && mapped_len + 10 <= sizeof(path_buf)) {
                        memcpy(path_buf + mapped_len, " (deleted)", 10);
                        mapped_len += 10;
                    }
                    size_t copy_len = mapped_len > bufsiz ? bufsiz : mapped_len;
                    if (!safe_copy_to_user(user_buf, path_buf, copy_len)) {
                        return -EFAULT;
                    }
                    return static_cast<long>(copy_len);
                }
            }

            if (!safe_copy_to_user(user_buf, link_target, static_cast<size_t>(rc))) {
                return -EFAULT;
            }
            return rc;
        }

        long handle_path_at_redirect(const ucontext_t* ctx, long nr) {
            const int orig_dirfd = static_cast<int>(ctx->uc_mcontext.regs[0]);
            const auto* user_pathname = reinterpret_cast<const char*>(ctx->uc_mcontext.regs[1]);

            char path_buf[PATH_MAX];
            if (!safe_read_cstr(user_pathname, path_buf, sizeof(path_buf))) {
                return -EFAULT;
            }

            int eff_dirfd = orig_dirfd;
            char resolved_buf[PATH_MAX];
            const char* eff_path = resolve_proc_fd_relative_path(
                    orig_dirfd, path_buf, resolved_buf, sizeof(resolved_buf), &eff_dirfd);

            if (is_dev_fuse_path(eff_path)) {
                return -ENOENT;
            }

            long final_dirfd = eff_dirfd;
            const char* final_path = eff_path;
            if (g_redirect_path_len.load(std::memory_order_acquire) > 0
                && path_matches_target(eff_path)
                && !is_module_native_caller_signal_safe(ctx)) {
                final_dirfd = AT_FDCWD;
                final_path = g_redirect_path;
            }

            return raw_syscall6(nr,
                                final_dirfd,
                                reinterpret_cast<long>(final_path),
                                static_cast<long>(ctx->uc_mcontext.regs[2]),
                                static_cast<long>(ctx->uc_mcontext.regs[3]),
                                static_cast<long>(ctx->uc_mcontext.regs[4]),
                                static_cast<long>(ctx->uc_mcontext.regs[5]));
        }

        long handle_statfs(const ucontext_t* ctx) {
            const auto* user_pathname = reinterpret_cast<const char*>(ctx->uc_mcontext.regs[0]);
            char path_buf[PATH_MAX];
            if (!safe_read_cstr(user_pathname, path_buf, sizeof(path_buf))) {
                return -EFAULT;
            }
            if (is_dev_fuse_path(path_buf)) {
                return -ENOENT;
            }
            const char* final_path = path_buf;
            if (g_redirect_path_len.load(std::memory_order_acquire) > 0
                && path_matches_target(path_buf)
                && !is_module_native_caller_signal_safe(ctx)) {
                final_path = g_redirect_path;
            }
            return raw_syscall6(__NR_statfs,
                                reinterpret_cast<long>(final_path),
                                static_cast<long>(ctx->uc_mcontext.regs[1]));
        }

        long handle_rt_sigaction_sigsys(const ucontext_t* ctx) {
            const auto* user_act = reinterpret_cast<const KernelSigaction*>(ctx->uc_mcontext.regs[1]);
            auto* user_oact = reinterpret_cast<KernelSigaction*>(ctx->uc_mcontext.regs[2]);
            const size_t sigsetsize = static_cast<size_t>(ctx->uc_mcontext.regs[3]);

            if (sigsetsize != sizeof(sigset_t)) {
                return -EINVAL;
            }

            KernelSigaction new_act = {};
            if (user_act != nullptr) {
                if (!safe_copy_from_user(&new_act, user_act, sizeof(new_act))) {
                    return -EFAULT;
                }
            }

            const KernelSigaction prev_act = g_has_shadow_sigsys_action.load(std::memory_order_acquire)
                    ? read_shadow_sigsys_action()
                    : KernelSigaction{reinterpret_cast<uint64_t>(SIG_DFL), 0, 0, 0};

            if (user_oact != nullptr) {
                if (!safe_copy_to_user(user_oact, &prev_act, sizeof(prev_act))) {
                    return -EFAULT;
                }
            }

            if (user_act != nullptr
                && new_act.sa_handler != reinterpret_cast<uint64_t>(sigsys_handler)) {
                write_shadow_sigsys_action(new_act);
            }
            return 0;
        }

        long handle_prctl_no_new_privs(const ucontext_t* ctx) {
            const long option = static_cast<long>(ctx->uc_mcontext.regs[0]);
            const uint64_t arg2 = ctx->uc_mcontext.regs[1];
            const uint64_t arg3 = ctx->uc_mcontext.regs[2];
            const uint64_t arg4 = ctx->uc_mcontext.regs[3];
            const uint64_t arg5 = ctx->uc_mcontext.regs[4];

            if (option == PR_GET_NO_NEW_PRIVS) {
                if (arg2 != 0 || arg3 != 0 || arg4 != 0 || arg5 != 0) {
                    return -EINVAL;
                }
                return g_shadow_no_new_privs.load(std::memory_order_acquire);
            }
            if (option == PR_SET_NO_NEW_PRIVS) {
                if (arg2 != 1 || arg3 != 0 || arg4 != 0 || arg5 != 0) {
                    return -EINVAL;
                }
                g_shadow_no_new_privs.store(1, std::memory_order_release);
                return 0;
            }
            return raw_syscall6(__NR_prctl,
                                option,
                                static_cast<long>(arg2),
                                static_cast<long>(arg3),
                                static_cast<long>(arg4),
                                static_cast<long>(arg5));
        }

        void sigsys_handler(int signo, siginfo_t* info, void* context) {
            if (signo != SIGSYS || info == nullptr || context == nullptr
                || info->si_code != SYS_SECCOMP) {
                call_previous_sigsys_handler(signo, info, context);
                return;
            }

            auto* ctx = reinterpret_cast<ucontext_t*>(context);
            const long nr = info->si_syscall > 0
                    ? static_cast<long>(info->si_syscall)
                    : static_cast<long>(ctx->uc_mcontext.regs[8]);

            long result = 0;
            switch (nr) {
                case __NR_openat:
                    result = handle_openat_like(ctx, false);
                    break;
                case __NR_openat2:
                    result = handle_openat_like(ctx, true);
                    break;
                case __NR_readlinkat:
                    result = handle_readlinkat(ctx);
                    break;
                case __NR_faccessat:
                case __NR_faccessat2:
                case __NR_newfstatat:
                case __NR_statx:
                    result = handle_path_at_redirect(ctx, nr);
                    break;
                case __NR_statfs:
                    result = handle_statfs(ctx);
                    break;
                case __NR_rt_sigaction:
                    if (ctx->uc_mcontext.regs[0] == SIGSYS) {
                        result = handle_rt_sigaction_sigsys(ctx);
                    } else {
                        result = raw_syscall6(nr,
                                              static_cast<long>(ctx->uc_mcontext.regs[0]),
                                              static_cast<long>(ctx->uc_mcontext.regs[1]),
                                              static_cast<long>(ctx->uc_mcontext.regs[2]),
                                              static_cast<long>(ctx->uc_mcontext.regs[3]),
                                              static_cast<long>(ctx->uc_mcontext.regs[4]),
                                              static_cast<long>(ctx->uc_mcontext.regs[5]));
                    }
                    break;
                case __NR_prctl:
                    result = handle_prctl_no_new_privs(ctx);
                    break;
                default:
                    call_previous_sigsys_handler(signo, info, context);
                    return;
            }

            ctx->uc_mcontext.regs[0] = static_cast<uint64_t>(result);
        }

        bool ensure_ori_syscall_page() {
            if (g_ori_syscall_page.load(std::memory_order_acquire) != 0) {
                return true;
            }

            long page_size_raw = sysconf(_SC_PAGESIZE);
            const size_t page_size = page_size_raw > 0 ? static_cast<size_t>(page_size_raw) : 4096u;
            void* mem = mmap(nullptr, page_size, PROT_READ | PROT_WRITE,
                             MAP_PRIVATE | MAP_ANONYMOUS, -1, 0);
            if (mem == MAP_FAILED) {
                LOGE("SeccompV: mmap ori_syscall_page failed: {}", strerror(errno));
                return false;
            }

            memcpy(mem, kOriSyscallStub, sizeof(kOriSyscallStub));
            __builtin___clear_cache(static_cast<char*>(mem),
                                    static_cast<char*>(mem) + sizeof(kOriSyscallStub));

            // Name the anonymous VMA with a static string so it does not appear as a small
            // unnamed r-xp trampoline segment in /proc/self/maps (e.g. AntiHook anonymous VMA scan).
            static constexpr char kOriSyscallVmaName[] = "dalvik-jit-code-cache";
            prctl(PR_SET_VMA, PR_SET_VMA_ANON_NAME,
                  reinterpret_cast<unsigned long>(mem),
                  static_cast<unsigned long>(page_size),
                  reinterpret_cast<unsigned long>(kOriSyscallVmaName));

            if (mprotect(mem, page_size, PROT_READ | PROT_EXEC) != 0) {
                LOGE("SeccompV: mprotect ori_syscall_page RX failed: {}", strerror(errno));
                munmap(mem, page_size);
                return false;
            }

            g_ori_syscall_page.store(reinterpret_cast<uintptr_t>(mem), std::memory_order_release);

            // Probe process_vm_readv/writev on self once; Android 9-17 allows both by default,
            // and probing avoids breaking on any unusual hardened kernel that blocks them.
            uint64_t probe_src = 0x5a5a1234deadbeefULL;
            uint64_t probe_dst = 0;
            const long pid = raw_syscall6(__NR_getpid);
            struct iovec l_iov = {&probe_dst, sizeof(probe_dst)};
            struct iovec r_iov = {&probe_src, sizeof(probe_src)};
            const long rc = raw_syscall6(__NR_process_vm_readv,
                                         pid,
                                         reinterpret_cast<long>(&l_iov),
                                         1,
                                         reinterpret_cast<long>(&r_iov),
                                         1,
                                         0);
            const bool vm_ok = (rc == static_cast<long>(sizeof(probe_dst)) && probe_dst == probe_src);
            g_has_process_vm_rw.store(vm_ok, std::memory_order_release);
            LOGI("SeccompV: ori_syscall_page ready at {:#x} (page={}, vm_rw={})",
                 reinterpret_cast<uintptr_t>(mem), page_size, vm_ok);
            return true;
        }

        bool ensure_sigsys_handler(KernelSigaction* out_previous_kernel_action) {
            if (g_sigsys_handler_ready) {
                return true;
            }

            // Capture the exact pre-existing kernel SIGSYS disposition before overwriting it.
            KernelSigaction prev_ksa = {};
            const long query_rc = raw_syscall6(__NR_rt_sigaction,
                                               SIGSYS,
                                               0,
                                               reinterpret_cast<long>(&prev_ksa),
                                               sizeof(sigset_t));
            if (query_rc == 0) {
                write_shadow_sigsys_action(prev_ksa);
                if (out_previous_kernel_action != nullptr) {
                    *out_previous_kernel_action = prev_ksa;
                }
            }

            struct sigaction sa = {};
            sa.sa_sigaction = sigsys_handler;
            sa.sa_flags = SA_SIGINFO;
            sigemptyset(&sa.sa_mask);
            if (sigaction(SIGSYS, &sa, nullptr) < 0) {
                LOGE("SeccompV: failed to register SIGSYS handler: {}", strerror(errno));
                return false;
            }

            g_sigsys_handler_ready = true;
            return true;
        }

        void rollback_sigsys_handler(const KernelSigaction& prev_ksa, bool had_prev) {
            if (!g_sigsys_handler_ready) return;
            if (had_prev) {
                raw_syscall6(__NR_rt_sigaction,
                             SIGSYS,
                             reinterpret_cast<long>(&prev_ksa),
                             0,
                             sizeof(sigset_t));
            }
            g_sigsys_handler_ready = false;
        }

        bool install_seccomp_filter() {
            if (g_filter_enabled) {
                return true;
            }

            const uintptr_t ori_page = g_ori_syscall_page.load(std::memory_order_acquire);
            if (ori_page == 0) {
                LOGE("SeccompV: ori_syscall_page unavailable");
                return false;
            }

            const uint32_t ori_ip_lo = static_cast<uint32_t>(ori_page) & ~0xFFFu;
            const uint32_t ori_ip_hi = static_cast<uint32_t>(ori_page >> 32);

            // Capture pre-install NoNewPrivs baseline before calling PR_SET_NO_NEW_PRIVS(1).
            const long initial_nnp = raw_syscall6(__NR_prctl, PR_GET_NO_NEW_PRIVS);
            g_shadow_no_new_privs.store(initial_nnp > 0 ? 1 : 0, std::memory_order_release);

            // Fixed 32-instruction BPF layout (0-indexed):
            //  [0..2]   arch == AUDIT_ARCH_AARCH64 ? next : ALLOW
            //  [3..8]   instruction_pointer in [ori_page, ori_page + 0x1000) ? ALLOW : next
            //  [9]      LD nr
            //  [10..17] 8 unconditional file syscalls -> [31] TRAP
            //  [18]     JEQ __NR_rt_sigaction -> [21]
            //  [19]     JEQ __NR_prctl        -> [25]
            //  [20]     RET ALLOW
            //  [21..24] rt_sigaction(arg0 == SIGSYS) -> [31] TRAP, else [30] ALLOW
            //  [25..29] prctl(arg0 in {PR_GET_NO_NEW_PRIVS, PR_SET_NO_NEW_PRIVS}) -> [31] TRAP
            //  [30]     RET ALLOW
            //  [31]     RET TRAP
            struct sock_filter filter[] = {
                    // [0] Check architecture (aarch64)
                    BPF_STMT(BPF_LD | BPF_W | BPF_ABS,
                             static_cast<uint32_t>(offsetof(struct seccomp_data, arch))),
                    // [1] If aarch64 -> [3], else -> [2] ALLOW
                    BPF_JUMP(BPF_JMP | BPF_JEQ | BPF_K, AUDIT_ARCH_AARCH64, 1, 0),
                    // [2] Non-aarch64 fallback
                    BPF_STMT(BPF_RET | BPF_K, SECCOMP_RET_ALLOW),

                    // [3] IP whitelist: check high 32 bits of instruction_pointer (little-endian)
                    BPF_STMT(BPF_LD | BPF_W | BPF_ABS,
                             static_cast<uint32_t>(offsetof(struct seccomp_data, instruction_pointer) + 4)),
                    // [4] Match ori_ip_hi -> [5], else -> [9] (skip 4 insns: 5,6,7,8)
                    BPF_JUMP(BPF_JMP | BPF_JEQ | BPF_K, ori_ip_hi, 0, 4),
                    // [5] Load low 32 bits of instruction_pointer
                    BPF_STMT(BPF_LD | BPF_W | BPF_ABS,
                             static_cast<uint32_t>(offsetof(struct seccomp_data, instruction_pointer))),
                    // [6] Mask to 4KB page (valid on 4KB, 16KB, and 64KB pages since stub is at +0)
                    BPF_STMT(BPF_ALU | BPF_AND | BPF_K, ~0xFFFu),
                    // [7] Match ori_ip_lo -> [8] ALLOW, else -> [9]
                    BPF_JUMP(BPF_JMP | BPF_JEQ | BPF_K, ori_ip_lo, 0, 1),
                    // [8] Whitelisted replay from ori_syscall_page
                    BPF_STMT(BPF_RET | BPF_K, SECCOMP_RET_ALLOW),

                    // [9] Load syscall number
                    BPF_STMT(BPF_LD | BPF_W | BPF_ABS,
                             static_cast<uint32_t>(offsetof(struct seccomp_data, nr))),

                    // [10..17] Unconditional file-syscall traps -> jump to [31] RET_TRAP
                    // Target index = 31; for instruction at idx, jt = 31 - (idx + 1) = 30 - idx
                    BPF_JUMP(BPF_JMP | BPF_JEQ | BPF_K, __NR_openat, 20, 0),     // [10] -> [31]
                    BPF_JUMP(BPF_JMP | BPF_JEQ | BPF_K, __NR_openat2, 19, 0),    // [11] -> [31]
                    BPF_JUMP(BPF_JMP | BPF_JEQ | BPF_K, __NR_readlinkat, 18, 0), // [12] -> [31]
                    BPF_JUMP(BPF_JMP | BPF_JEQ | BPF_K, __NR_newfstatat, 17, 0), // [13] -> [31]
                    BPF_JUMP(BPF_JMP | BPF_JEQ | BPF_K, __NR_statx, 16, 0),      // [14] -> [31]
                    BPF_JUMP(BPF_JMP | BPF_JEQ | BPF_K, __NR_faccessat, 15, 0),  // [15] -> [31]
                    BPF_JUMP(BPF_JMP | BPF_JEQ | BPF_K, __NR_faccessat2, 14, 0), // [16] -> [31]
                    BPF_JUMP(BPF_JMP | BPF_JEQ | BPF_K, __NR_statfs, 13, 0),     // [17] -> [31]

                    // [18] rt_sigaction -> [21] (skip 2 insns: 19, 20)
                    BPF_JUMP(BPF_JMP | BPF_JEQ | BPF_K, __NR_rt_sigaction, 2, 0),
                    // [19] prctl -> [25] (skip 5 insns: 20..24)
                    BPF_JUMP(BPF_JMP | BPF_JEQ | BPF_K, __NR_prctl, 5, 0),
                    // [20] Everything else -> ALLOW
                    BPF_STMT(BPF_RET | BPF_K, SECCOMP_RET_ALLOW),

                    // [21..24] rt_sigaction(arg0 == SIGSYS) -> [31] TRAP, else [30] ALLOW
                    BPF_STMT(BPF_LD | BPF_W | BPF_ABS,
                             static_cast<uint32_t>(offsetof(struct seccomp_data, args[0]) + 4)), // [21]
                    BPF_JUMP(BPF_JMP | BPF_JEQ | BPF_K, 0, 0, 7),                                // [22] else -> [30]
                    BPF_STMT(BPF_LD | BPF_W | BPF_ABS,
                             static_cast<uint32_t>(offsetof(struct seccomp_data, args[0]))),     // [23]
                    BPF_JUMP(BPF_JMP | BPF_JEQ | BPF_K, SIGSYS, 6, 5),                           // [24] -> [31] / [30]

                    // [25..29] prctl(arg0 in {PR_GET_NO_NEW_PRIVS, PR_SET_NO_NEW_PRIVS}) -> [31] TRAP
                    BPF_STMT(BPF_LD | BPF_W | BPF_ABS,
                             static_cast<uint32_t>(offsetof(struct seccomp_data, args[0]) + 4)), // [25]
                    BPF_JUMP(BPF_JMP | BPF_JEQ | BPF_K, 0, 0, 3),                                // [26] else -> [30]
                    BPF_STMT(BPF_LD | BPF_W | BPF_ABS,
                             static_cast<uint32_t>(offsetof(struct seccomp_data, args[0]))),     // [27]
                    BPF_JUMP(BPF_JMP | BPF_JEQ | BPF_K, PR_GET_NO_NEW_PRIVS, 2, 0),              // [28] -> [31] / [29]
                    BPF_JUMP(BPF_JMP | BPF_JEQ | BPF_K, PR_SET_NO_NEW_PRIVS, 1, 0),              // [29] -> [31] / [30]

                    // [30] ALLOW
                    BPF_STMT(BPF_RET | BPF_K, SECCOMP_RET_ALLOW),
                    // [31] TRAP
                    BPF_STMT(BPF_RET | BPF_K, SECCOMP_RET_TRAP),
            };
            static_assert(sizeof(filter) / sizeof(filter[0]) == 32, "BPF jump offsets expect 32 insns");

            struct sock_fprog prog = {
                    .len = static_cast<unsigned short>(sizeof(filter) / sizeof(filter[0])),
                    .filter = filter,
            };

            const long nnp_rc = raw_syscall6(__NR_prctl, PR_SET_NO_NEW_PRIVS, 1, 0, 0, 0);
            if (nnp_rc != 0) {
                LOGE("SeccompV: prctl(PR_SET_NO_NEW_PRIVS) failed: {}", strerror(static_cast<int>(-nnp_rc)));
                return false;
            }

            // Require SECCOMP_FILTER_FLAG_TSYNC atomically across all threads in the thread group.
            // If TSYNC fails, return false so SigBypass.java falls back cleanly to full EXTREME
            // instead of leaving pre-existing background threads unfiltered.
            const long seccomp_rc = raw_syscall6(__NR_seccomp,
                                                 SECCOMP_SET_MODE_FILTER,
                                                 SECCOMP_FILTER_FLAG_TSYNC,
                                                 reinterpret_cast<long>(&prog));
            if (seccomp_rc != 0) {
                LOGE("SeccompV: seccomp(SET_MODE_FILTER, TSYNC) failed: {}",
                     strerror(static_cast<int>(-seccomp_rc)));
                return false;
            }

            g_filter_enabled = true;
            LOGI("SeccompV: filter applied (32 insns, IP-whitelisted ori_syscall_page, TSYNC)");
            return true;
        }

    } // namespace

    int OpenReadOnlyBypassingSeccomp(const char* pathname) {
        if (pathname == nullptr) {
            errno = EINVAL;
            return -1;
        }
        if (g_ori_syscall_page.load(std::memory_order_acquire) != 0) {
            const long rc = raw_syscall6(__NR_openat,
                                         AT_FDCWD,
                                         reinterpret_cast<long>(pathname),
                                         O_RDONLY | O_CLOEXEC,
                                         0);
            if (rc < 0) {
                errno = static_cast<int>(-rc);
                return -1;
            }
            return static_cast<int>(rc);
        }
        return static_cast<int>(syscall(__NR_openat, AT_FDCWD, pathname, O_RDONLY | O_CLOEXEC, 0));
    }

    void RefreshSeccompModuleRanges() {
        std::scoped_lock lock(g_module_ranges_mutex);
        IteratePhdrUnfiltered(module_ranges_phdr_callback, nullptr);
    }

    static void set_module_library_loading_impl(bool loading) {
        const pid_t cur_tid = static_cast<pid_t>(syscall(__NR_gettid));
        if (cur_tid <= 0) return;
        if (loading) {
            for (size_t i = 0; i < kMaxModuleLoadingTids; ++i) {
                pid_t expected = 0;
                if (g_module_loading_tids[i].compare_exchange_strong(
                        expected, cur_tid, std::memory_order_acq_rel, std::memory_order_relaxed)) {
                    g_module_loading_tid_count.fetch_add(1, std::memory_order_release);
                    return;
                }
            }
        } else {
            for (size_t i = 0; i < kMaxModuleLoadingTids; ++i) {
                pid_t expected = cur_tid;
                if (g_module_loading_tids[i].compare_exchange_strong(
                        expected, 0, std::memory_order_acq_rel, std::memory_order_relaxed)) {
                    g_module_loading_tid_count.fetch_sub(1, std::memory_order_release);
                    return;
                }
            }
        }
    }

#else

    int OpenReadOnlyBypassingSeccomp(const char* pathname) {
        if (pathname == nullptr) {
            errno = EINVAL;
            return -1;
        }
        return static_cast<int>(syscall(__NR_openat, AT_FDCWD, pathname, O_RDONLY | O_CLOEXEC, 0));
    }

    void RefreshSeccompModuleRanges() {}

    static void set_module_library_loading_impl(bool) {}

#endif

    LSP_DEF_NATIVE_METHOD(jboolean, FunPatch, enableSeccompV2Redirect,
                          jstring current_path, jstring original_path,
                          [[maybe_unused]] jstring pkg) {
#if defined(__aarch64__)
        if (current_path == nullptr || original_path == nullptr) {
            LOGW("SeccompV: redirect paths cannot be null");
            return JNI_FALSE;
        }

        lsplant::JUTFString current(env, current_path);
        lsplant::JUTFString original(env, original_path);

        std::scoped_lock lock(g_init_mutex);
        CopyPathBuffer(g_target_path, PATH_MAX, current.get());
        CopyPathBuffer(g_redirect_path, PATH_MAX, original.get());
        g_target_path_len.store(strlen(g_target_path), std::memory_order_release);
        g_redirect_path_len.store(strlen(g_redirect_path), std::memory_order_release);
        (void) pkg;

        LOGI("SeccompV: redirect target set: {} -> {}", g_target_path, g_redirect_path);

        if (!ensure_ori_syscall_page()) {
            return JNI_FALSE;
        }

        RefreshSeccompModuleRanges();

        const bool was_sigsys_ready = g_sigsys_handler_ready;
        KernelSigaction prev_ksa = {};
        if (!ensure_sigsys_handler(&prev_ksa)) {
            return JNI_FALSE;
        }

        if (!install_seccomp_filter()) {
            if (!was_sigsys_ready) {
                rollback_sigsys_handler(prev_ksa, g_has_shadow_sigsys_action.load(std::memory_order_acquire));
            }
            return JNI_FALSE;
        }
        return JNI_TRUE;
#else
        (void) current_path;
        (void) original_path;
        (void) pkg;
        LOGI("SeccompV: skipped on non-arm64 architecture");
        return JNI_FALSE;
#endif
    }

    LSP_DEF_NATIVE_METHOD(void, FunPatch, refreshModuleLoadedRanges) {
        RefreshSeccompModuleRanges();
    }

    LSP_DEF_NATIVE_METHOD(void, FunPatch, setModuleLibraryLoading, jboolean loading) {
        set_module_library_loading_impl(loading == JNI_TRUE);
    }

    static JNINativeMethod gMethods[] = {
            LSP_NATIVE_METHOD(FunPatch, enableSeccompV2Redirect,
                              "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)Z"),
            LSP_NATIVE_METHOD(FunPatch, refreshModuleLoadedRanges, "()V"),
            LSP_NATIVE_METHOD(FunPatch, setModuleLibraryLoading, "(Z)V"),
    };

    void RegisterSeccompV(JNIEnv* env) {
        REGISTER_LSP_NATIVE_METHODS(FunPatch);
    }

} // namespace lspd
