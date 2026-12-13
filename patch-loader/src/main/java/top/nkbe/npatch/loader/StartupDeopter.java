package top.nkbe.npatch.loader;

import android.app.ActivityThread;
import android.app.Instrumentation;
import android.app.LoadedApk;
import android.util.Log;

import org.matrix.vector.nativebridge.HookBridge;
import top.nkbe.npatch.loader.util.XLog;

import java.lang.reflect.Executable;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;

/**
 * Proactively deoptimizes key framework startup and PackageManager callers before modules and
 * signature-bypass hooks are installed.
 *
 * <p>Matching by method name/prefix instead of hardcoded parameter lists covers AOSP and OEM ROM
 * overload variations (e.g. {@code Instrumentation.newApplication(Class, Context)} and Android
 * 14–16 {@code LoadedApk.makeApplication*} variants), inspired by FPA/OPatch's {@code preDeopt}.
 */
final class StartupDeopter {

    private static final String TAG = "NPatch-Deopt";

    @FunctionalInterface
    interface Deoptimizer {
        boolean deoptimize(Executable executable);
    }

    private StartupDeopter() {}

    static int preDeoptLifecycleMethods() {
        return preDeoptLifecycleMethods(HookBridge::deoptimizeMethod);
    }

    static int preDeoptLifecycleMethods(Deoptimizer deoptimizer) {
        int count = 0;

        // Core application lifecycle callers frequently inlined in boot image / bg-dexopt profiles.
        count += deoptExact(Instrumentation.class, "newApplication", deoptimizer);
        count += deoptExact(Instrumentation.class, "callApplicationOnCreate", deoptimizer);
        count += deoptPrefix(LoadedApk.class, "makeApplication", deoptimizer);
        count += deoptExact(LoadedApk.class, "createOrUpdateClassLoaderLocked", deoptimizer);
        count += deoptExact(LoadedApk.class, "getClassLoader", deoptimizer);
        count += deoptExact(ActivityThread.class, "handleBindApplication", deoptimizer);

        // PackageManager / ContextImpl callers for signature & APK-path hooks.
        Class<?> appPm = findClassWithoutInit("android.app.ApplicationPackageManager");
        if (appPm != null) {
            count += deoptExact(appPm, "getPackageInfo", deoptimizer);
            count += deoptExact(appPm, "getPackageInfoAsUser", deoptimizer);
            count += deoptExact(appPm, "getPackageArchiveInfo", deoptimizer);
            count += deoptExact(appPm, "hasSigningCertificate", deoptimizer);
            count += deoptExact(appPm, "getApplicationInfo", deoptimizer);
            count += deoptExact(appPm, "getApplicationInfoAsUser", deoptimizer);
        }

        Class<?> contextImpl = findClassWithoutInit("android.app.ContextImpl");
        if (contextImpl != null) {
            count += deoptExact(contextImpl, "getPackageCodePath", deoptimizer);
            count += deoptExact(contextImpl, "getPackageResourcePath", deoptimizer);
        }

        XLog.i(TAG, "Pre-deoptimized " + count + " framework startup/PM methods");
        return count;
    }

    static int deoptExact(Class<?> clazz, String methodName, Deoptimizer deoptimizer) {
        return deoptMatching(clazz, methodName, false, deoptimizer);
    }

    static int deoptPrefix(Class<?> clazz, String methodPrefix, Deoptimizer deoptimizer) {
        return deoptMatching(clazz, methodPrefix, true, deoptimizer);
    }

    private static int deoptMatching(Class<?> clazz, String target, boolean prefixMatch, Deoptimizer deoptimizer) {
        if (clazz == null || target == null || target.isEmpty() || deoptimizer == null) {
            return 0;
        }
        if (Proxy.isProxyClass(clazz)) {
            return 0;
        }
        Method[] methods;
        try {
            methods = clazz.getDeclaredMethods();
        } catch (Throwable t) {
            Log.w(TAG, "Failed to list declared methods of " + clazz.getName(), t);
            return 0;
        }

        int deoptimized = 0;
        for (Method method : methods) {
            String name = method.getName();
            boolean matched = prefixMatch ? name.startsWith(target) : name.equals(target);
            if (!matched) {
                continue;
            }
            int modifiers = method.getModifiers();
            if (Modifier.isAbstract(modifiers)
                    || Modifier.isNative(modifiers)
                    || method.isBridge()
                    || method.isSynthetic()) {
                continue;
            }
            try {
                method.setAccessible(true);
                if (deoptimizer.deoptimize(method)) {
                    deoptimized++;
                }
            } catch (Throwable t) {
                Log.w(TAG, "Failed to deoptimize " + clazz.getName() + "#" + name, t);
            }
        }
        return deoptimized;
    }

    private static Class<?> findClassWithoutInit(String className) {
        try {
            return Class.forName(className, false, StartupDeopter.class.getClassLoader());
        } catch (Throwable ignored) {
            return null;
        }
    }
}
