package top.nkbe.npatch.ui.page.manage

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.InfiniteProgressIndicator
import io.github.suqi8.coui.kmp.basic.PopupPositionProvider
import io.github.suqi8.coui.kmp.basic.ScrollBehavior
import io.github.suqi8.coui.kmp.basic.Surface
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.basic.preciseClickAnchor
import io.github.suqi8.coui.kmp.basic.rememberPreciseClickState
import io.github.suqi8.coui.kmp.basic.rememberPullToRefreshState
import io.github.suqi8.coui.kmp.blur.LayerBackdrop
import io.github.suqi8.coui.kmp.blur.layerBackdrop
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.utils.overScrollVertical
import io.github.suqi8.coui.kmp.utils.scrollEndHaptic
import nkbe.util.NeoPackageManager
import top.nkbe.npatch.R
import top.nkbe.npatch.ui.component.AccessibleMenuItem
import top.nkbe.npatch.ui.component.AppItem
import top.nkbe.npatch.ui.component.NPatchActionPopup
import top.nkbe.npatch.ui.component.NPatchPullToRefresh
import top.nkbe.npatch.ui.util.ensureVisibleByMix
import top.nkbe.npatch.ui.util.relativeLuminance
import top.nkbe.npatch.ui.viewmodel.manage.ModuleManageViewModel

private data class ModuleBadgeColors(
    val container: Color,
    val content: Color
)

@Composable
private fun rememberModuleBadgeColors(
    isModern: Boolean,
    isLegacy: Boolean
): ModuleBadgeColors {
    val surfaceArgb = COUITheme.colorScheme.backgroundWithCard.toArgb()
    val surfaceIsDark = relativeLuminance(surfaceArgb) < 0.5
    fun boostedContainer(candidate: Color): Color {
        val mixed = ensureVisibleByMix(
            original = surfaceArgb,
            candidate = candidate.toArgb(),
            minRatio = 2.8,
            mixWithWhiteIfLighter = surfaceIsDark
        )
        return Color(mixed)
    }

    return when {
        isModern -> ModuleBadgeColors(
            container = boostedContainer(COUITheme.colorScheme.containerTheme),
            content = COUITheme.colorScheme.labelOnColor
        )

        isLegacy -> ModuleBadgeColors(
            container = boostedContainer(COUITheme.colorScheme.secondary),
            content = COUITheme.colorScheme.primaryText
        )

        else -> ModuleBadgeColors(
            container = COUITheme.colorScheme.error,
            content = COUITheme.colorScheme.onError
        )
    }
}

@Composable
fun ModuleManageBody(
    searchQuery: String = "",
    contentPadding: PaddingValues = PaddingValues(0.dp),
    scrollBehavior: ScrollBehavior,
    backdrop: LayerBackdrop? = null,
    viewModel: ModuleManageViewModel = viewModel(),
    listState: LazyListState = rememberLazyListState()
) {
    val context = LocalContext.current
    val pullToRefreshState = rememberPullToRefreshState()
    val hapticFeedback = LocalHapticFeedback.current

    val filteredList = remember(viewModel.appList, searchQuery) {
        if (searchQuery.isEmpty()) viewModel.appList
        else viewModel.appList.filter {
            it.appInfo.label.contains(searchQuery, true) ||
                    it.appInfo.app.packageName.contains(searchQuery, true) ||
                    it.metadata.displayName.contains(searchQuery, true)
        }
    }

    val moduleSettingsLabel = stringResource(R.string.manage_module_settings)
    val appInfoLabel = stringResource(R.string.manage_app_info)
    val expandDescLabel = stringResource(R.string.manage_module_expand_description)
    val collapseDescLabel = stringResource(R.string.manage_module_collapse_description)
    val moduleActiveLabel = stringResource(R.string.manage_module_active)

    NPatchPullToRefresh(
        isRefreshing = viewModel.isRefreshing,
        onRefresh = { viewModel.refresh() },
        pullToRefreshState = pullToRefreshState,
        contentPadding = contentPadding,
        topAppBarScrollBehavior = scrollBehavior,
        modifier = Modifier.fillMaxSize()
    ) {
        Box(modifier = if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .nestedScroll(scrollBehavior.nestedScrollConnection)
                    .scrollEndHaptic()
                    .overScrollVertical(),
                contentPadding = contentPadding,
                overscrollEffect = null
            ) {
                if (filteredList.isEmpty()) {
                    item {
                        Box(Modifier.fillParentMaxSize(), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                if (NeoPackageManager.appList.isEmpty()) {
                                    InfiniteProgressIndicator()
                                    Spacer(Modifier.height(16.dp))
                                    Text(
                                        text = stringResource(R.string.manage_loading),
                                        style = COUITheme.textStyles.bodyXL,
                                        color = COUITheme.colorScheme.labelSecondaryVariant
                                    )
                                } else {
                                    Text(
                                        text = if (searchQuery.isNotEmpty()) stringResource(R.string.manage_no_search_results) else stringResource(R.string.manage_no_modules),
                                        style = COUITheme.textStyles.bodyXL,
                                        color = COUITheme.colorScheme.labelSecondaryVariant
                                    )
                                }
                            }
                        }
                    }
                } else {
                    items(
                        items = filteredList,
                        key = { it.appInfo.app.packageName }
                    ) { item ->
                        val pkgName = item.appInfo.app.packageName
                        val showDropdown = remember { mutableStateOf(false) }
                        var descriptionExpanded by rememberSaveable(pkgName) { mutableStateOf(false) }
                        val preciseClickState = rememberPreciseClickState()
                        val settingsIntent = remember(pkgName, item.appInfo.versionCode) {
                            NeoPackageManager.getSettingsIntent(pkgName)
                        }
                        val iconBitmap = NeoPackageManager.rememberAppIcon(item.appInfo)
                        val hasDescription = item.metadata.description.isNotBlank()

                        val apiBadgeColors = rememberModuleBadgeColors(
                            isModern = item.metadata.isModern,
                            isLegacy = item.metadata.isLegacy
                        )
                        val pipelineBadgeColors = rememberModuleBadgeColors(
                            isModern = item.metadata.isModern,
                            isLegacy = item.metadata.isLegacy
                        )

                        val openAppInfo = {
                            val intent = Intent(
                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.fromParts("package", pkgName, null)
                            ).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            context.startActivity(intent)
                        }

                        val customActions = buildList {
                            if (settingsIntent != null) {
                                add(
                                    CustomAccessibilityAction(moduleSettingsLabel) {
                                        context.startActivity(settingsIntent)
                                        true
                                    }
                                )
                            }
                            if (hasDescription) {
                                val toggleLabel = if (descriptionExpanded) collapseDescLabel else expandDescLabel
                                add(
                                    CustomAccessibilityAction(toggleLabel) {
                                        descriptionExpanded = !descriptionExpanded
                                        true
                                    }
                                )
                            }
                            add(
                                CustomAccessibilityAction(appInfoLabel) {
                                    openAppInfo()
                                    true
                                }
                            )
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .preciseClickAnchor(preciseClickState)
                        ) {
                            AppItem(
                                icon = {
                                    if (iconBitmap != null) {
                                        Image(
                                            bitmap = iconBitmap,
                                            contentDescription = null,
                                            modifier = Modifier.size(48.dp).clip(RoundedCornerShape(14.dp))
                                        )
                                    }
                                },
                                label = item.metadata.displayName.ifEmpty { item.appInfo.label },
                                packageName = pkgName,
                                labelTrailingContent = {
                                    if (item.activationEnabled) {
                                        Icon(
                                            imageVector = Icons.Outlined.CheckCircle,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                            tint = COUITheme.colorScheme.primary
                                        )
                                    }
                                },
                                summaryRow = {
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = apiBadgeColors.container
                                    ) {
                                        Text(
                                            text = when {
                                                item.metadata.isModern -> stringResource(R.string.manage_module_api_version, item.metadata.targetApiVersion)
                                                item.metadata.isLegacy -> stringResource(R.string.manage_module_api_version, item.metadata.minApiVersion)
                                                else -> stringResource(R.string.manage_module_api_unsupported, item.metadata.minApiVersion)
                                            },
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            fontFamily = FontFamily.Serif,
                                            color = apiBadgeColors.content,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                    if (item.metadata.version.isNotEmpty()) {
                                        Text(
                                            text = item.metadata.version,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = COUITheme.colorScheme.labelSecondaryVariant
                                        )
                                    }
                                },
                                topRightContent = {
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = pipelineBadgeColors.container
                                    ) {
                                        Text(
                                            text = when {
                                                item.metadata.isModern -> stringResource(R.string.manage_module_pipeline_modern)
                                                item.metadata.isLegacy -> stringResource(R.string.manage_module_pipeline_legacy)
                                                else -> stringResource(R.string.manage_module_pipeline_unsupported)
                                            },
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            fontFamily = FontFamily.Serif,
                                            color = pipelineBadgeColors.content,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                },
                                description = item.metadata.description,
                                descriptionExpanded = descriptionExpanded,
                                warningText = if (item.metadata.isUnsupported) {
                                    stringResource(R.string.manage_module_unsupported_warning, item.metadata.minApiVersion)
                                } else null,
                                stateDescriptionText = if (item.activationEnabled) moduleActiveLabel else null,
                                customAccessibilityActions = customActions,
                                onClick = {
                                    showDropdown.value = true
                                    hapticFeedback.performHapticFeedback(HapticFeedbackType.ContextClick)
                                },
                                onLongPress = {
                                    if (hasDescription) {
                                        descriptionExpanded = !descriptionExpanded
                                    } else {
                                        showDropdown.value = true
                                    }
                                    hapticFeedback.performHapticFeedback(HapticFeedbackType.ContextClick)
                                }
                            )

                            NPatchActionPopup(
                                show = showDropdown.value,
                                alignment = PopupPositionProvider.Align.Start,
                                preciseClickState = preciseClickState,
                                onDismissRequest = { showDropdown.value = false }
                            ) {
                                if (settingsIntent != null) {
                                    AccessibleMenuItem(
                                        text = moduleSettingsLabel,
                                        onClick = {
                                            hapticFeedback.performHapticFeedback(HapticFeedbackType.Confirm)
                                            showDropdown.value = false
                                            context.startActivity(settingsIntent)
                                        }
                                    )
                                }
                                if (hasDescription) {
                                    AccessibleMenuItem(
                                        text = if (descriptionExpanded) collapseDescLabel else expandDescLabel,
                                        onClick = {
                                            hapticFeedback.performHapticFeedback(HapticFeedbackType.Confirm)
                                            showDropdown.value = false
                                            descriptionExpanded = !descriptionExpanded
                                        }
                                    )
                                }
                                AccessibleMenuItem(
                                    text = appInfoLabel,
                                    onClick = {
                                        hapticFeedback.performHapticFeedback(HapticFeedbackType.Confirm)
                                        showDropdown.value = false
                                        openAppInfo()
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
