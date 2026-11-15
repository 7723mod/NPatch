package top.nkbe.npatch

import android.content.Intent
import android.content.pm.IPackageInstaller
import android.content.pm.IPackageManager
import android.content.pm.PackageInstaller
import android.content.pm.PackageInstallerHidden
import android.content.pm.PackageInstallerHidden.SessionParamsHidden
import android.content.pm.PackageManager
import android.content.pm.PackageManagerHidden
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.os.SystemProperties
import dev.rikka.tools.refine.Refine
import org.lsposed.hiddenapibypass.HiddenApiBypass
import rikka.shizuku.SystemServiceHelper
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.system.exitProcess
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import nkbe.util.IntentSenderHelper

class ShizukuService : INPatchShizukuService.Stub() {

    private val iPackageManager: IPackageManager
        get() = IPackageManager.Stub.asInterface(SystemServiceHelper.getSystemService("package"))

    private val iPackageInstaller: IPackageInstaller
        get() = iPackageManager.packageInstaller

    init {
        runCatching { HiddenApiBypass.addHiddenApiExemptions("") }
    }

    override fun installApks(
        apkFiles: Array<ParcelFileDescriptor>,
        names: Array<String>,
        packageName: String,
        totalSize: Long,
        userId: Int,
    ): Bundle {
        return runBlocking {
            runCatching {
                require(apkFiles.isNotEmpty()) { "No APK files provided" }
                require(apkFiles.size == names.size) { "APK file count does not match name count" }
                require(packageName.isNotBlank()) { "Package name is empty" }
                require(totalSize > 0L) { "APK set size is invalid" }
                require(names.distinct().size == names.size) { "Duplicate APK session names" }
                require(names.all { it.endsWith(".apk") && '/' !in it && '\\' !in it }) {
                    "Invalid APK session name"
                }

                savedVerifierSettings = VERIFIER_SETTINGS.associateWith(::readGlobalSetting)
                runCatching {
                    Runtime.getRuntime().exec(
                        arrayOf("sh", "-c", "settings put global verifier_verify_adb_installs 0; settings put global package_verifier_enable 0")
                    ).waitFor()
                }

                val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                    setAppPackageName(packageName)
                    setSize(totalSize)
                }
                Refine.unsafeCast<SessionParamsHidden>(params).installFlags = computeInstallFlags(false)

                createSession(params, userId).use { session ->
                    apkFiles.forEachIndexed { index, descriptor ->
                        ParcelFileDescriptor.AutoCloseInputStream(descriptor).use { input ->
                            session.openWrite(names[index], 0, -1).use { output ->
                                input.copyTo(output, COPY_BUFFER_SIZE)
                                session.fsync(output)
                            }
                        }
                    }
                    commit(session, packageName, userId)
                }
            }.also {
                restoreVerifierSettings()
            }.fold(
                onSuccess = { it.toResultBundle() },
                onFailure = { failureBundle(it) },
            )
        }
    }

    // The verifier is only switched off for the duration of one install.
    @Volatile private var savedVerifierSettings: Map<String, String?>? = null

    private fun readGlobalSetting(key: String): String? = runCatching {
        val process = Runtime.getRuntime().exec(arrayOf("settings", "get", "global", key))
        val value = process.inputStream.bufferedReader().use { it.readText() }.trim()
        process.waitFor()
        value.takeIf { it.isNotEmpty() && it != "null" }
    }.getOrNull()

    private fun restoreVerifierSettings() {
        val saved = savedVerifierSettings ?: return
        savedVerifierSettings = null
        saved.forEach { (key, value) ->
            runCatching {
                val command = if (value == null) {
                    arrayOf("settings", "delete", "global", key)
                } else {
                    arrayOf("settings", "put", "global", key, value)
                }
                Runtime.getRuntime().exec(command).waitFor()
            }
        }
    }

    override fun uninstallPackage(packageName: String, userId: Int): Bundle {
        return runBlocking {
            runCatching {
                var result: Intent? = null
                val timeoutResult = withTimeoutOrNull(30_000L) {
                    suspendCancellableCoroutine { cont ->
                        val adapter = IntentSenderHelper.IIntentSenderAdaptor { intent ->
                            result = intent
                            cont.resume(Unit)
                        }
                        packageInstaller(userId).uninstall(packageName, IntentSenderHelper.newIntentSender(adapter))
                    }
                }
                if (timeoutResult == null) {
                    val uninstalled = runCatching {
                        getApplicationInfoCompat(packageName, userId) == null
                    }.getOrDefault(false)
                    if (uninstalled) {
                        return@runCatching Intent().apply {
                            putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_SUCCESS)
                            putExtra(PackageInstaller.EXTRA_STATUS_MESSAGE, "Uninstallation completed successfully (verified by state recheck)")
                        }
                    }
                    throw IOException("Uninstall timed out (30s). Please check if the system Package Installer or Play Protect is disabled.")
                }
                result ?: throw IOException("Intent is null")
            }.fold(
                onSuccess = { it.toResultBundle() },
                onFailure = { failureBundle(it) },
            )
        }
    }

    override fun performDexOptMode(packageName: String, userId: Int): Boolean {
        val checkProfiles = SystemProperties.getBoolean("dalvik.vm.usejitprofiles", false)
        return runCatching {
            val method = iPackageManager.javaClass.methods.firstOrNull {
                it.name == "performDexOptMode" && it.parameterTypes.contentEquals(
                    arrayOf(
                        String::class.java,
                        Boolean::class.javaPrimitiveType,
                        String::class.java,
                        Boolean::class.javaPrimitiveType,
                    )
                )
            }
            if (method != null) {
                method.invoke(iPackageManager, packageName, checkProfiles, "verify", true) as Boolean
            } else {
                iPackageManager.javaClass.getMethod(
                    "performDexOptMode",
                    String::class.java,
                    Boolean::class.javaPrimitiveType,
                    String::class.java,
                    Boolean::class.javaPrimitiveType,
                    Boolean::class.javaPrimitiveType,
                    String::class.java,
                ).invoke(iPackageManager, packageName, checkProfiles, "verify", true, true, null) as Boolean
            }
        }.getOrDefault(false)
    }

    override fun destroy() {
        exitProcess(0)
    }

    override fun startManagerService(packageName: String) {
        runCatching {
            Runtime.getRuntime().exec(
                arrayOf("am", "start-service", "-n", "$packageName/top.nkbe.npatch.manager.ModuleService")
            ).waitFor()
        }
    }

    override fun dumpLogcat(packageName: String, maxLines: Int): String? {
        return runCatching {
            val limit = if (maxLines in 1..20000) maxLines else 5000
            val sinceMillis = System.currentTimeMillis() - LOGCAT_WINDOW_MS
            val since = "${sinceMillis / 1000}.${"%03d".format(sinceMillis % 1000)}"
            val process = Runtime.getRuntime().exec(
                arrayOf("logcat", "-d", "-v", "threadtime", "-T", since)
            )
            // Keep the newest matching lines once the cap is reached.
            val lines = ArrayDeque<String>()
            process.inputStream.bufferedReader(java.nio.charset.StandardCharsets.UTF_8).use { reader ->
                var line = reader.readLine()
                while (line != null) {
                    if (packageName.isBlank() ||
                        line.contains(packageName) ||
                        line.contains("NPatch") ||
                        line.contains("AndroidRuntime") ||
                        line.contains("DEBUG")
                    ) {
                        if (lines.size == limit) lines.removeFirst()
                        lines.addLast(line)
                    }
                    line = reader.readLine()
                }
            }
            process.waitFor()
            if (lines.isEmpty()) null else lines.joinToString("\n")
        }.getOrNull()
    }

    private fun packageInstaller(userId: Int): PackageInstaller {
        return if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
            Refine.unsafeCast(PackageInstallerHidden(iPackageInstaller, "com.android.shell", null, userId))
        } else {
            Refine.unsafeCast(PackageInstallerHidden(iPackageInstaller, "com.android.shell", userId))
        }
    }

    private fun createSession(
        params: PackageInstaller.SessionParams,
        userId: Int,
    ): PackageInstaller.Session {
        val installer = packageInstaller(userId)
        val sessionId = installer.createSession(params)
        val iSession = iPackageInstaller.openSession(sessionId)
        return Refine.unsafeCast(PackageInstallerHidden.SessionHidden(iSession))
    }

    // API 33 起 flags 改為 long，舊系統只有 int 版本
    private fun getApplicationInfoCompat(packageName: String, userId: Int): Any? =
        try {
            iPackageManager.getApplicationInfo(packageName, 0L, userId)
        } catch (_: NoSuchMethodError) {
            iPackageManager.javaClass.getMethod(
                "getApplicationInfo", String::class.java, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType
            ).invoke(iPackageManager, packageName, 0, userId)
        }

    private suspend fun commit(session: PackageInstaller.Session, packageName: String, userId: Int): Intent {
        var result: Intent? = null
        val timeoutResult = withTimeoutOrNull(30_000L) {
            suspendCancellableCoroutine { cont ->
                val adapter = IntentSenderHelper.IIntentSenderAdaptor { intent ->
                    result = intent
                    cont.resume(Unit)
                }
                session.commit(IntentSenderHelper.newIntentSender(adapter))
            }
        }
        if (timeoutResult == null) {
            runCatching {
                Runtime.getRuntime().exec(
                    arrayOf("sh", "-c", "settings put global verifier_verify_adb_installs 0; settings put global package_verifier_enable 0")
                ).waitFor()
            }
            val installed = runCatching {
                getApplicationInfoCompat(packageName, userId) != null
            }.getOrDefault(false)
            if (installed) {
                return Intent().apply {
                    putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_SUCCESS)
                    putExtra(PackageInstaller.EXTRA_STATUS_MESSAGE, "Installation completed successfully (verified by state recheck)")
                }
            }
            throw IOException("Installation timed out (30s). ADB package verification has been automatically disabled. Please retry installation.")
        }
        return result ?: throw IOException("Intent is null")
    }

    private fun Intent.toResultBundle(): Bundle {
        return Bundle().apply {
            putInt(KEY_STATUS, getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE))
            putString(KEY_MESSAGE, getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE))
        }
    }

    companion object {
        private const val COPY_BUFFER_SIZE = 4096 * 4096
        private const val LOGCAT_WINDOW_MS = 10 * 60 * 1000L
        private val VERIFIER_SETTINGS = listOf("verifier_verify_adb_installs", "package_verifier_enable")
        const val KEY_STATUS = "status"
        const val KEY_MESSAGE = "message"

        fun computeInstallFlags(installAllUsers: Boolean): Int {
            var flags = PackageManagerHidden.INSTALL_ALLOW_TEST or
                PackageManagerHidden.INSTALL_REPLACE_EXISTING or
                0x00000080 or // INSTALL_ALLOW_DOWNGRADE
                0x00080000 or // INSTALL_SKIP_VERIFICATION
                0x01000000    // INSTALL_BYPASS_LOW_TARGET_SDK_BLOCK
            if (installAllUsers) {
                flags = flags or 0x00000040 // INSTALL_ALL_USERS
            }
            return flags
        }

        fun failureBundle(throwable: Throwable): Bundle {
            return Bundle().apply {
                putInt(KEY_STATUS, PackageInstaller.STATUS_FAILURE)
                putString(KEY_MESSAGE, throwable.message + "\n" + throwable.stackTraceToString())
            }
        }
    }
}
