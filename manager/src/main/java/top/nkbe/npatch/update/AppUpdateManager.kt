package top.nkbe.npatch.update

import android.content.Context
import android.content.pm.PackageInstaller
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Call
import top.nkbe.npatch.BuildConfig
import top.nkbe.npatch.config.Configs
import top.nkbe.npatch.install.ApkInstallSet
import top.nkbe.npatch.install.SystemInstallResult
import top.nkbe.npatch.install.SystemPackageInstaller
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean

sealed interface UpdateDownloadState {
    data object Idle : UpdateDownloadState
    data class Downloading(val downloadedBytes: Long, val totalBytes: Long) : UpdateDownloadState
    data object Installing : UpdateDownloadState
    data object PermissionRequired : UpdateDownloadState
    data class Error(val message: String) : UpdateDownloadState
}

sealed interface ManualCheckResult {
    data class UpdateAvailable(val info: AppUpdateInfo) : ManualCheckResult
    data object UpToDate : ManualCheckResult
    data class Failed(val message: String) : ManualCheckResult
}

object AppUpdateManager {
    private const val TAG = "AppUpdateManager"

    private val startupChecked = AtomicBoolean(false)
    private val checkInFlight = AtomicBoolean(false)

    @Volatile
    private var activeCall: Call? = null
    private var downloadJob: Job? = null

    var isChecking by mutableStateOf(false)
        private set

    var dialogInfo by mutableStateOf<AppUpdateInfo?>(null)
        private set

    var downloadState by mutableStateOf<UpdateDownloadState>(UpdateDownloadState.Idle)
        private set

    suspend fun checkOnStartupIfNeeded() {
        if (!Configs.autoCheckUpdate || !startupChecked.compareAndSet(false, true)) return
        if (!checkInFlight.compareAndSet(false, true)) return
        try {
            val info = AppUpdateChecker.fetchLatestRelease()
            if (
                info != null &&
                AppUpdateChecker.isNewerVersion(
                    remoteVersionName = info.versionName,
                    remoteVersionCode = info.versionCode,
                    currentVersionName = BuildConfig.VERSION_NAME,
                    currentVersionCode = BuildConfig.VERSION_CODE,
                ) &&
                info.tagName != Configs.ignoredUpdateTag
            ) {
                withContext(Dispatchers.Main.immediate) {
                    if (dialogInfo == null) {
                        dialogInfo = info
                        downloadState = UpdateDownloadState.Idle
                    }
                }
            }
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            Log.w(TAG, "Silent startup update check failed", t)
        } finally {
            checkInFlight.set(false)
        }
    }

    suspend fun checkManually(): ManualCheckResult {
        if (!checkInFlight.compareAndSet(false, true)) {
            return dialogInfo?.let { ManualCheckResult.UpdateAvailable(it) }
                ?: ManualCheckResult.UpToDate
        }
        withContext(Dispatchers.Main.immediate) { isChecking = true }
        return try {
            val info = AppUpdateChecker.fetchLatestRelease()
            if (
                info != null &&
                AppUpdateChecker.isNewerVersion(
                    remoteVersionName = info.versionName,
                    remoteVersionCode = info.versionCode,
                    currentVersionName = BuildConfig.VERSION_NAME,
                    currentVersionCode = BuildConfig.VERSION_CODE,
                )
            ) {
                withContext(Dispatchers.Main.immediate) {
                    dialogInfo = info
                    downloadState = UpdateDownloadState.Idle
                }
                ManualCheckResult.UpdateAvailable(info)
            } else {
                ManualCheckResult.UpToDate
            }
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            Log.w(TAG, "Manual update check failed", t)
            ManualCheckResult.Failed(t.message ?: t.javaClass.simpleName)
        } finally {
            withContext(Dispatchers.Main.immediate) { isChecking = false }
            checkInFlight.set(false)
        }
    }

    fun dismissDialog() {
        if (downloadState is UpdateDownloadState.Installing) return
        cancelDownload()
        dialogInfo = null
        downloadState = UpdateDownloadState.Idle
    }

    fun ignoreCurrentUpdate() {
        dialogInfo?.tagName?.let { Configs.ignoredUpdateTag = it }
        dismissDialog()
    }

    fun cancelDownload() {
        activeCall?.cancel()
        activeCall = null
        downloadJob?.cancel()
        downloadJob = null
        if (downloadState is UpdateDownloadState.Downloading) {
            downloadState = UpdateDownloadState.Idle
        }
    }

    fun startDownloadAndInstall(context: Context, scope: CoroutineScope) {
        val info = dialogInfo ?: return
        if (downloadState is UpdateDownloadState.Downloading || downloadState is UpdateDownloadState.Installing) {
            return
        }
        val appContext = context.applicationContext
        downloadJob?.cancel()
        downloadState = UpdateDownloadState.Downloading(0L, info.apkSizeBytes.takeIf { it > 0L } ?: -1L)
        downloadJob = scope.launch {
            try {
                val apkFile = AppUpdateChecker.downloadApk(
                    context = appContext,
                    info = info,
                    onProgress = { downloaded, total ->
                        launch(Dispatchers.Main.immediate) {
                            if (downloadState is UpdateDownloadState.Downloading) {
                                downloadState = UpdateDownloadState.Downloading(downloaded, total)
                            }
                        }
                    },
                    onCallCreated = { call -> activeCall = call },
                )

                withContext(Dispatchers.Main.immediate) {
                    downloadState = UpdateDownloadState.Installing
                }
                val installSet = withContext(Dispatchers.IO) {
                    ApkInstallSet.fromFiles(appContext, listOf(apkFile)).also {
                        if (it.packageName != BuildConfig.APPLICATION_ID) {
                            throw IOException("Package name mismatch: ${it.packageName}")
                        }
                    }
                }
                when (val result = SystemPackageInstaller.install(context, installSet)) {
                    is SystemInstallResult.PermissionRequired -> {
                        withContext(Dispatchers.Main.immediate) {
                            downloadState = UpdateDownloadState.PermissionRequired
                        }
                    }

                    is SystemInstallResult.Completed -> {
                        withContext(Dispatchers.Main.immediate) {
                            if (result.status == PackageInstaller.STATUS_SUCCESS) {
                                dialogInfo = null
                                downloadState = UpdateDownloadState.Idle
                            } else {
                                downloadState = UpdateDownloadState.Error(
                                    result.message ?: "Install failed (status ${result.status})"
                                )
                            }
                        }
                    }
                }
            } catch (_: CancellationException) {
                withContext(Dispatchers.Main.immediate) {
                    if (downloadState is UpdateDownloadState.Downloading) {
                        downloadState = UpdateDownloadState.Idle
                    }
                }
            } catch (t: Throwable) {
                Log.e(TAG, "Update download/install failed", t)
                withContext(Dispatchers.Main.immediate) {
                    downloadState = UpdateDownloadState.Error(t.message ?: t.javaClass.simpleName)
                }
            } finally {
                activeCall = null
            }
        }
    }
}
