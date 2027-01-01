package top.nkbe.npatch.ui.component

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import io.github.suqi8.coui.kmp.basic.CircularProgressIndicator
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.theme.COUITheme
import top.nkbe.npatch.BuildConfig
import top.nkbe.npatch.R
import top.nkbe.npatch.update.AppUpdateChecker
import top.nkbe.npatch.update.AppUpdateManager
import top.nkbe.npatch.update.UpdateDownloadState
import java.util.Locale

@Composable
fun AppUpdateDialog() {
    val info = AppUpdateManager.dialogInfo ?: return
    val state = AppUpdateManager.downloadState
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isChinese = remember { Locale.getDefault().language.equals("zh", ignoreCase = true) }
    val localizedNotes = remember(info.releaseNotes, isChinese) {
        AppUpdateChecker.extractLocalizedNotes(info.releaseNotes, isChinese)
    }
    val versionHeader = remember(info.tagName, info.versionCode) {
        if (info.versionCode != null) "${info.tagName} (${info.versionCode})" else info.tagName
    }
    val currentVersionText = stringResource(
        R.string.update_current_version,
        "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
    )

    NPatchDialog(
        show = true,
        title = stringResource(R.string.update_available_title),
        summary = "$versionHeader\n$currentVersionText",
        onDismissRequest = {
            if (state !is UpdateDownloadState.Installing) {
                AppUpdateManager.dismissDialog()
            }
        },
    ) {
        if (localizedNotes.isNotEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 260.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                Text(
                    text = localizedNotes,
                    style = COUITheme.textStyles.bodyM,
                    color = COUITheme.colorScheme.labelSecondaryVariant,
                )
            }
            Spacer(Modifier.height(16.dp))
        }

        when (state) {
            is UpdateDownloadState.Downloading -> {
                val progressText = if (state.totalBytes > 0L) {
                    val percent = ((state.downloadedBytes * 100L) / state.totalBytes).coerceIn(0L, 100L)
                    stringResource(
                        R.string.update_downloading,
                        formatBytes(state.downloadedBytes),
                        formatBytes(state.totalBytes),
                        percent.toInt(),
                    )
                } else {
                    stringResource(
                        R.string.update_downloading_unknown,
                        formatBytes(state.downloadedBytes),
                    )
                }
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (state.totalBytes > 0L) {
                        LinearProgressIndicator(
                            progress = {
                                (state.downloadedBytes.toFloat() / state.totalBytes.toFloat()).coerceIn(0f, 1f)
                            },
                            modifier = Modifier.fillMaxWidth(),
                            color = COUITheme.colorScheme.primary,
                            trackColor = COUITheme.colorScheme.containerTheme,
                        )
                    } else {
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth(),
                            color = COUITheme.colorScheme.primary,
                            trackColor = COUITheme.colorScheme.containerTheme,
                        )
                    }
                    Text(
                        text = progressText,
                        style = COUITheme.textStyles.bodyS,
                        color = COUITheme.colorScheme.labelSecondaryVariant,
                    )
                }
                Spacer(Modifier.height(16.dp))
                DialogButtonBar(
                    positive = DialogButtonBarAction(
                        text = stringResource(android.R.string.cancel),
                        onClick = { AppUpdateManager.cancelDownload() },
                    ),
                )
            }

            is UpdateDownloadState.Installing -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = stringResource(R.string.update_installing),
                        style = COUITheme.textStyles.bodyM,
                        color = COUITheme.colorScheme.labelPrimary,
                    )
                }
            }

            is UpdateDownloadState.PermissionRequired -> {
                Text(
                    text = stringResource(R.string.update_install_permission_required),
                    style = COUITheme.textStyles.bodyM,
                    color = COUITheme.colorScheme.labelPrimary,
                )
                Spacer(Modifier.height(16.dp))
                DialogButtonBar(
                    negative = DialogButtonBarAction(
                        text = stringResource(R.string.update_open_github),
                        onClick = { context.openUrl(info.htmlUrl) },
                    ),
                    positive = DialogButtonBarAction(
                        text = stringResource(R.string.update_retry),
                        onClick = { AppUpdateManager.startDownloadAndInstall(context, scope) },
                    ),
                )
            }

            is UpdateDownloadState.Error -> {
                Text(
                    text = state.message,
                    style = COUITheme.textStyles.bodyM,
                    color = COUITheme.colorScheme.error,
                )
                Spacer(Modifier.height(16.dp))
                DialogButtonBar(
                    negative = DialogButtonBarAction(
                        text = stringResource(R.string.update_open_github),
                        onClick = { context.openUrl(info.htmlUrl) },
                    ),
                    positive = DialogButtonBarAction(
                        text = stringResource(R.string.update_retry),
                        onClick = { AppUpdateManager.startDownloadAndInstall(context, scope) },
                    ),
                )
            }

            is UpdateDownloadState.Idle -> {
                DialogButtonBar(
                    neutral = DialogButtonBarAction(
                        text = stringResource(R.string.update_ignore_version),
                        onClick = { AppUpdateManager.ignoreCurrentUpdate() },
                    ),
                    negative = DialogButtonBarAction(
                        text = stringResource(R.string.update_open_github),
                        onClick = { context.openUrl(info.htmlUrl) },
                    ),
                    positive = DialogButtonBarAction(
                        text = stringResource(R.string.update_download_install),
                        onClick = {
                            if (info.apkDownloadUrl != null) {
                                AppUpdateManager.startDownloadAndInstall(context, scope)
                            } else {
                                context.openUrl(info.htmlUrl)
                            }
                        },
                    ),
                )
            }
        }
    }
}

private fun formatBytes(bytes: Long): String {
    val mb = bytes.toDouble() / (1024.0 * 1024.0)
    return if (mb >= 1.0) {
        String.format(Locale.US, "%.1f MB", mb)
    } else {
        val kb = bytes.toDouble() / 1024.0
        String.format(Locale.US, "%.0f KB", kb.coerceAtLeast(1.0))
    }
}

private fun Context.openUrl(url: String) {
    startActivity(Intent(Intent.ACTION_VIEW, url.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}
