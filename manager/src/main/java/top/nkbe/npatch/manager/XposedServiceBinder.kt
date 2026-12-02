package top.nkbe.npatch.manager

import android.content.pm.PackageManager
import android.os.Binder
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.os.RemoteException
import android.util.Log
import nkbe.util.ModuleMetadataReader
import io.github.libxposed.service.HookedProcess
import io.github.libxposed.service.IHotReloadCallback
import io.github.libxposed.service.IXposedScopeCallback
import io.github.libxposed.service.IXposedService
import kotlinx.coroutines.runBlocking
import top.nkbe.npatch.BuildConfig
import top.nkbe.npatch.config.ConfigManager
import top.nkbe.npatch.lspApp
import top.nkbe.npatch.util.NPatchRemoteStore

class XposedServiceBinder(
    private val packageName: String,
    private val allowedUid: Int? = null,
) : IXposedService.Stub() {

    private companion object {
        const val TAG = "XposedServiceBinder"
        const val KEY_REPORT_WRITE_FAILURE = "reportWriteFailure"
    }

    private val remoteStore by lazy { NPatchRemoteStore.get(lspApp, packageName) }

    override fun getApiVersion(): Int {
        enforceCaller()
        return IXposedService.LIB_API
    }

    override fun getFrameworkName(): String {
        enforceCaller()
        return "NPatch"
    }

    override fun getFrameworkVersion(): String {
        enforceCaller()
        val ver = BuildConfig.VERSION_NAME
        return if (ver.startsWith("v")) ver else "v$ver"
    }

    override fun getFrameworkVersionCode(): Long {
        enforceCaller()
        return BuildConfig.VERSION_CODE.toLong()
    }

    override fun getFrameworkProperties(): Long {
        enforceCaller()
        return NPatchRemoteStore.CAP_REMOTE
    }

    override fun getScope(): List<String> {
        enforceCaller()
        return runBlocking { ConfigManager.getAppsForModule(packageName) }
    }

    override fun requestScope(packages: List<String>, callback: IXposedScopeCallback) {
        enforceCaller()
        val requested = packages.distinct().sorted()
        if (requested.isEmpty()) {
            callback.onScopeRequestApproved(emptyList())
            return
        }
        // No user is asked here, so only grant what the module's own manifest declares. Anything
        // else has to be enabled by the user in the manager UI.
        val declared = declaredScope()
        val approved = requested.filter { it in declared }
        if (approved.size != requested.size) {
            Log.w(TAG, "$packageName requested undeclared scope: ${requested - approved.toSet()}")
        }
        if (approved.isEmpty()) {
            callback.onScopeRequestFailed("Requested packages are not in the module's declared scope")
            return
        }
        runBlocking {
            approved.forEach { appPkg ->
                ConfigManager.activateModule(
                    appPkg,
                    top.nkbe.npatch.database.entity.LoadedModule(packageName, ""),
                )
            }
            callback.onScopeRequestApproved(approved)
        }
    }

    private fun declaredScope(): Set<String> {
        return runCatching {
            val pm = lspApp.packageManager
            val info = pm.getPackageInfo(packageName, PackageManager.GET_META_DATA)
            ModuleMetadataReader.read(info, pm)?.scopes.orEmpty().toSet()
        }.getOrDefault(emptySet())
    }

    override fun removeScope(packages: List<String>) {
        enforceCaller()
        val requested = packages.distinct()
        if (requested.isEmpty()) return
        runBlocking {
            requested.forEach { appPkg ->
                ConfigManager.deactivateModule(
                    appPkg,
                    top.nkbe.npatch.database.entity.LoadedModule(packageName, ""),
                )
            }
        }
    }

    override fun getRunningTargets(): List<HookedProcess> {
        enforceCaller()
        return HotReloadRegistry.getRunningTargets(packageName)
    }

    override fun hotReloadModule(
        targetId: Long,
        data: Bundle?,
        callback: IHotReloadCallback?,
    ) {
        enforceCaller()
        HotReloadRegistry.hotReload(packageName, targetId, data, callback)
    }

    override fun requestRemotePreferences(group: String): Bundle {
        enforceCaller()
        return remoteStore.requestPreferences(group, null)
    }

    override fun updateRemotePreferences(group: String, diff: Bundle) =
        writeRemotePreferences(diff) { remoteStore.updatePreferences(group, diff) }

    override fun deleteRemotePreferences(group: String) =
        writeRemotePreferences(null) { remoteStore.deletePreferences(group) }

    private inline fun writeRemotePreferences(diff: Bundle?, write: () -> Unit) {
        enforceCaller()
        try {
            write()
        } catch (failure: RemoteException) {
            val reportFailure = runCatching { diff?.getBoolean(KEY_REPORT_WRITE_FAILURE) == true }.getOrDefault(false)
            Log.w(TAG, "Failed to write remote preferences (reportWriteFailure=$reportFailure)", failure)
            if (reportFailure) throw IllegalStateException("Failed to write remote preferences")
            throw failure
        }
    }

    override fun listRemoteFiles(): Array<String> {
        enforceCaller()
        return remoteStore.listFiles()
    }

    override fun openRemoteFile(name: String): ParcelFileDescriptor {
        enforceCaller()
        return remoteStore.openFile(name, true)
    }

    override fun deleteRemoteFile(name: String): Boolean {
        enforceCaller()
        return remoteStore.deleteFile(name)
    }

    private fun enforceCaller() {
        val expectedUid = allowedUid ?: return
        if (Binder.getCallingUid() != expectedUid) {
            throw SecurityException("Xposed service binder was passed to another UID")
        }
    }
}
