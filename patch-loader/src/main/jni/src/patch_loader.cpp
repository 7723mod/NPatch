/*
 * This file is part of LSPosed.
 *
 * LSPosed is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * LSPosed is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with LSPosed.  If not, see <https://www.gnu.org/licenses/>.
 *
 * Copyright (C) 2022 LSPosed Contributors
 */

//
// Created by Nullptr on 2022/3/17.
//

#include "patch_loader.h"

#include "art/runtime/jit/profile_saver.h"
#include "art/runtime/oat_file_manager.h"
#include "native_util.h"
#include "jni/bypass_sig.h"
#include "jni/seccompv.h"
#include "jni/svc_bypass.h"
#include "jni/resources_hook.h"
#include "elf/symbol_cache.h"
#include "utils/jni_helper.hpp"

#include <cerrno>
#include <fcntl.h>
#include <linux/memfd.h>
#include <random>
#include <string>
#include <sys/syscall.h>
#include <unistd.h>

using namespace lsplant;

namespace lspd {

    static std::string CreateAnonymousDexName() {
        static constexpr char kAlphabet[] = "abcdefghijklmnopqrstuvwxyz0123456789";
        std::random_device rd;
        std::mt19937 gen(rd());
        std::uniform_int_distribution<size_t> pick(0, sizeof(kAlphabet) - 2);

        std::string name = "npatch-cache-";
        for (int i = 0; i < 12; ++i) {
            name += kAlphabet[pick(gen)];
        }
        return name;
    }

    static int CreateDexMemFd(const void* data, size_t size) {
#if defined(__linux__)
        const auto name = CreateAnonymousDexName();
        const int fd = syscall(__NR_memfd_create, name.c_str(), MFD_CLOEXEC);
        if (fd < 0) {
            return -1;
        }
        if (ftruncate(fd, static_cast<off_t>(size)) != 0) {
            close(fd);
            return -1;
        }
        if (size > 0) {
            if (data == nullptr) {
                close(fd);
                return -1;
            }
            const auto* cursor = static_cast<const char*>(data);
            size_t remaining = size;
            while (remaining > 0) {
                const ssize_t written = write(fd, cursor, remaining);
                if (written < 0) {
                    if (errno == EINTR) {
                        continue;
                    }
                    close(fd);
                    return -1;
                }
                if (written == 0) {
                    close(fd);
                    return -1;
                }
                cursor += written;
                remaining -= static_cast<size_t>(written);
            }
        }
        if (lseek(fd, 0, SEEK_SET) < 0) {
            close(fd);
            return -1;
        }
        return fd;
#else
        (void)data;
        (void)size;
        return -1;
#endif
    }

    void PatchLoader::LoadDex(JNIEnv* env, Context::PreloadedDex&& dex) {
        auto class_activity_thread = JNI_FindClass(env, "android/app/ActivityThread");
        auto class_activity_thread_app_bind_data = JNI_FindClass(env, "android/app/ActivityThread$AppBindData");
        auto class_loaded_apk = JNI_FindClass(env, "android/app/LoadedApk");

        auto mid_current_activity_thread = JNI_GetStaticMethodID(env, class_activity_thread, "currentActivityThread", "()Landroid/app/ActivityThread;");
        auto mid_get_classloader = JNI_GetMethodID(env, class_loaded_apk, "getClassLoader", "()Ljava/lang/ClassLoader;");
        auto fid_m_bound_application = JNI_GetFieldID(env, class_activity_thread, "mBoundApplication", "Landroid/app/ActivityThread$AppBindData;");
        auto fid_info = JNI_GetFieldID(env, class_activity_thread_app_bind_data, "info", "Landroid/app/LoadedApk;");

        auto activity_thread = JNI_CallStaticObjectMethod(env, class_activity_thread, mid_current_activity_thread);
        auto m_bound_application = JNI_GetObjectField(env, activity_thread, fid_m_bound_application);
        auto info = JNI_GetObjectField(env, m_bound_application, fid_info);
        auto stub_classloader = JNI_CallObjectMethod(env, info, mid_get_classloader);

        if (!stub_classloader) {
            LOGE("getStubClassLoader failed!!!");
            return;
        }

        auto in_memory_classloader = JNI_FindClass(env, "dalvik/system/InMemoryDexClassLoader");
        auto mid_init = JNI_GetMethodID(env, in_memory_classloader, "<init>", "(Ljava/nio/ByteBuffer;Ljava/lang/ClassLoader;)V");
        auto dex_buffer = env->NewDirectByteBuffer(dex.data(), dex.size());

        ScopedLocalRef<jobject> super_loader{
            env, vector::native::jni::BuildDummySuperClassLoader(
                     env, stub_classloader.get(), "android.content.res.Resources",
                     "android.content.res.TypedArray")};
        jobject framework_parent = super_loader.get() ? super_loader.get() : stub_classloader.get();

        ScopedLocalRef<jobject> my_cl(JNI_NewObject(env, in_memory_classloader, mid_init, dex_buffer, framework_parent));
        if (!my_cl) {
            LOGE("InMemoryDexClassLoader creation failed!!!");
            return;
        }

        inject_class_loader_ = JNI_NewGlobalRef(env, my_cl.get());
    }

    void PatchLoader::InitArtHooker(JNIEnv* env, const InitInfo& initInfo) {
        handler = initInfo;
        Context::InitArtHooker(env, initInfo);
        if (!hide_libs_) {
            art::ProfileSaver::DisableInline(initInfo);
            art::FileManager::DisableBackgroundVerification(initInfo);
        }
    }

    void PatchLoader::InitHooks(JNIEnv* env) {
        Context::InitHooks(env);
        RegisterBypass(env);
        RegisterSeccompV(env);
        RegisterSvcBypass(env);
    }

    void PatchLoader::SetupEntryClass(JNIEnv* env) {
        ScopedLocalRef<jclass> entry_class(FindClassFromLoader(env, GetCurrentClassLoader(), "top.nkbe.npatch.loader.LSPApplication"));
        if (entry_class) {
            entry_class_ = JNI_NewGlobalRef(env, entry_class.get());
        } else {
            LOGE("Failed to find entry class.");
        }
    }

    void PatchLoader::Load(JNIEnv* env) {
        lsplant::InitInfo initInfo{
                .inline_hooker =
                [](auto t, auto r) {
                    void* bk = nullptr;
                    return HookInline(t, r, &bk) == 0 ? bk : nullptr;
                },
                .inline_unhooker = [](auto t) { return UnhookInline(t) == 0; },
                .art_symbol_resolver = [](auto symbol) { return GetArt()->getSymbAddress(symbol); },
                .art_symbol_prefix_resolver =
                [](auto symbol) { return GetArt()->getSymbPrefixFirstAddress(symbol); },
        };

        auto stub = JNI_FindClass(env, "top/nkbe/npatch/metaloader/LSPAppComponentFactoryStub");
#if defined(__arm__)
        hide_libs_ = false;
#else
        auto hide_libs_field = JNI_GetStaticFieldID(env, stub, "hideLibs", "Z");
        hide_libs_ = hide_libs_field != nullptr && JNI_GetStaticBooleanField(env, stub, hide_libs_field);
        if (hide_libs_) {
            PrepareLibHideSnapshots();
        }
#endif

        auto dex_field = JNI_GetStaticFieldID(env, stub, "dex", "[B");
        ScopedLocalRef<jbyteArray> array = JNI_GetStaticObjectField(env, stub, dex_field);

        if (!array) {
            LOGE("Failed to get dex byte array from stub.");
            return;
        }

        auto* dex_bytes = env->GetByteArrayElements(array.get(), nullptr);
        const auto dex_size = static_cast<size_t>(JNI_GetArrayLength(env, array.get()));
        const int dex_fd = CreateDexMemFd(dex_bytes, dex_size);
        env->ReleaseByteArrayElements(array.get(), dex_bytes, JNI_ABORT);
        JNI_SetStaticObjectField(env, stub, dex_field, nullptr);
        if (dex_fd < 0) {
            LOGE("Failed to create dex memfd.");
            return;
        }

        PreloadedDex dex(dex_fd, dex_size);
        close(dex_fd);

        InitArtHooker(env, initInfo);
        LoadDex(env, std::move(dex));
        InitHooks(env);
        RefreshLibHideSnapshots();

        GetArt(true);

        SetupEntryClass(env);
        FindAndCall(env, "onLoad", "()V");
    }
}  // namespace lspd
