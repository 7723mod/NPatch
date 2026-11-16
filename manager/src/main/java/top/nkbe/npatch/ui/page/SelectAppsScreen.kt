package top.nkbe.npatch.ui.page

import android.content.pm.ApplicationInfo
import android.os.Parcelable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Done
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.text.toLowerCase
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.parcelize.Parcelize
import nkbe.util.NeoPackageManager
import nkbe.util.NeoPackageManager.AppInfo
import top.nkbe.npatch.R
import top.nkbe.npatch.ui.component.AppItem
import top.nkbe.npatch.ui.component.SearchBar
import top.nkbe.npatch.ui.component.SearchPager
import top.nkbe.npatch.ui.component.SearchStatus
import top.nkbe.npatch.ui.component.TopBarSearchPlaceholder
import top.nkbe.npatch.ui.component.NPatchScaffold
import top.nkbe.npatch.ui.component.NPatchPullToRefresh
import top.nkbe.npatch.ui.component.NPatchTopAppBar
import top.nkbe.npatch.ui.util.BlurredBar
import top.nkbe.npatch.ui.util.rememberBlurBackdrop
import top.nkbe.npatch.ui.viewmodel.SelectAppsViewModel
import androidx.compose.ui.state.ToggleableState
import top.yukonga.miuix.kmp.basic.Checkbox
import top.yukonga.miuix.kmp.basic.FloatingActionButton
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.rememberPullToRefreshState
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Back
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.MiuixPopupUtils.Companion.MiuixPopupHost
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

@Parcelize
sealed class SelectAppsResult : Parcelable {
    data class SingleApp(val selected: AppInfo) : SelectAppsResult()
    data class MultipleApps(val selected: List<AppInfo>) : SelectAppsResult()
}

@Composable
fun SelectAppsScreen(
    multiSelect: Boolean,
    initialSelected: List<String>?,
) {
    val navigator = LocalNavigator.current
    val viewModel = viewModel<SelectAppsViewModel>()

    var searchPackage by remember { mutableStateOf("") }
    val filter: (AppInfo) -> Boolean = remember(multiSelect, searchPackage) {
        {
            val packageLowerCase = searchPackage.toLowerCase(Locale.current)
            val contains = it.label.toLowerCase(Locale.current).contains(packageLowerCase) || it.app.packageName.contains(packageLowerCase)
            if (multiSelect) contains && it.isXposedModule
            else contains && it.app.flags and ApplicationInfo.FLAG_SYSTEM == 0
        }
    }

    val title = if (multiSelect) stringResource(R.string.screen_select_modules) else stringResource(R.string.screen_select_apps)
    val searchStatus = remember(multiSelect, title) { SearchStatus(title) }
    val backdrop = rememberBlurBackdrop(enableBlur = true)

    val scrollBehavior = MiuixScrollBehavior()
    val dynamicTopPadding by remember {
        derivedStateOf { 12.dp * (1f - scrollBehavior.state.collapsedFraction) }
    }
    var expandedHeaderHeight by remember { mutableStateOf(0.dp) }

    LaunchedEffect(multiSelect, initialSelected) {
        viewModel.multiSelected.clear()
        viewModel.filterAppList(false, filter)
        initialSelected?.let {
            val tmp = initialSelected.toSet()
            viewModel.multiSelected.addAll(NeoPackageManager.appList.filter { tmp.contains(it.app.packageName) })
        }
    }

    LaunchedEffect(searchStatus.searchText) {
        searchPackage = searchStatus.searchText
        viewModel.filterAppList(false, filter)
    }

    NPatchScaffold(
        topBar = {
            BlurredBar(
                backdrop = backdrop,
                scrollBehavior = scrollBehavior,
                blurActive = if (searchStatus.isCollapsed()) null else false,
            ) {
                searchStatus.TopAppBarAnim {
                    NPatchTopAppBar(
                        title = title,
                        scrollBehavior = scrollBehavior,
                        navigationIcon = {
                            IconButton(
                                onClick = { navigator.pop() }
                            ) {
                                val layoutDirection = LocalLayoutDirection.current
                                Icon(
                                    modifier = Modifier.graphicsLayer {
                                        if (layoutDirection == LayoutDirection.Rtl) scaleX = -1f
                                    },
                                    imageVector = MiuixIcons.Back,
                                    contentDescription = null,
                                    tint = MiuixTheme.colorScheme.onSurface
                                )
                            }
                        },
                        bottomContent = {
                            searchStatus.TopBarSearchPlaceholder(
                                searchBarTopPadding = dynamicTopPadding,
                                modifier = Modifier.padding(bottom = 6.dp),
                            )
                        },
                    )
                }
            }
        },
        floatingActionButton = {
            if (multiSelect) MultiSelectFab {
                navigator.setResultAndBack(SelectAppsResult.MultipleApps(viewModel.multiSelected.toList()))
            }
        },
        popupHost = {
            searchStatus.SearchPager(
                searchBarTopPadding = dynamicTopPadding,
                onHeaderHeightChange = { expandedHeaderHeight = it },
                expandBar = { status, padding ->
                    SearchBar(status, padding)
                }
            )
            MiuixPopupHost()
        }
    ) { innerPadding ->
        val listTopPadding = if (searchStatus.shouldExpand() && expandedHeaderHeight > 0.dp) {
            expandedHeaderHeight + 8.dp
        } else {
            innerPadding.calculateTopPadding() + 8.dp
        }
        val contentPadding = PaddingValues(
            top = listTopPadding,
            bottom = innerPadding.calculateBottomPadding()
        )
        SelectAppsList(
            multiSelect = multiSelect,
            viewModel = viewModel,
            contentPadding = contentPadding,
            scrollBehavior = scrollBehavior,
            backdrop = backdrop,
            onRefresh = { viewModel.filterAppList(true, filter) },
            onSingleSelect = {
                navigator.setResultAndBack(SelectAppsResult.SingleApp(it))
            }
        )
    }
}

@Composable
private fun MultiSelectFab(onClick: () -> Unit) {
    val addLabel = stringResource(R.string.add)
    FloatingActionButton(
        modifier = Modifier.semantics(mergeDescendants = true) {
            role = Role.Button
            this.contentDescription = addLabel
        },
        onClick = onClick,
    ) {
        Icon(
            imageVector = Icons.Outlined.Done,
            contentDescription = null,
            tint = MiuixTheme.colorScheme.onPrimary
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SelectAppsList(
    multiSelect: Boolean,
    viewModel: SelectAppsViewModel,
    contentPadding: PaddingValues,
    scrollBehavior: ScrollBehavior,
    backdrop: LayerBackdrop?,
    onRefresh: () -> Unit,
    onSingleSelect: (AppInfo) -> Unit
) {
    val pullToRefreshState = rememberPullToRefreshState()
    NPatchPullToRefresh(
        isRefreshing = viewModel.isRefreshing,
        pullToRefreshState = pullToRefreshState,
        onRefresh = onRefresh,
        contentPadding = contentPadding,
        modifier = Modifier.fillMaxSize()
    ) {
        androidx.compose.foundation.layout.Box(
            modifier = if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .scrollEndHaptic()
                    .overScrollVertical()
                    .nestedScroll(scrollBehavior.nestedScrollConnection),
                contentPadding = contentPadding,
                overscrollEffect = null
            ) {
            items(
                items = viewModel.filteredList,
                key = { it.app.packageName }
            ) { appInfo ->
                val checked = if (multiSelect) {
                    viewModel.multiSelected.any { it.app.packageName == appInfo.app.packageName }
                } else {
                    false
                }

                AppItem(
                    modifier = Modifier
                        .animateItem(spring(stiffness = Spring.StiffnessLow))
                        .then(
                            if (multiSelect) {
                                Modifier.semantics(mergeDescendants = true) {
                                    role = Role.Checkbox
                                    this.selected = checked
                                }
                            } else Modifier
                        ),
                    onClick = {
                        if (multiSelect) {
                            if (checked) viewModel.multiSelected.removeAll { it.app.packageName == appInfo.app.packageName }
                            else viewModel.multiSelected.add(appInfo)
                        } else {
                            onSingleSelect(appInfo)
                        }
                    },
                    icon = {
                        Image(
                            bitmap = NeoPackageManager.getIcon(appInfo),
                            contentDescription = null,
                            modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(14.dp))
                        )
                    },
                    label = appInfo.label,
                    packageName = appInfo.app.packageName,
                    trailingContent = if (multiSelect) {
                        {
                            Checkbox(
                                state = if (checked) ToggleableState.On else ToggleableState.Off,
                                onClick = null
                            )
                        }
                    } else if (appInfo.isPatched) {
                        {
                            Text(
                                text = stringResource(R.string.patch_target_already_patched),
                                fontSize = 12.sp,
                                fontWeight = androidx.compose.ui.text.font.FontWeight(500),
                                color = MiuixTheme.colorScheme.primary
                            )
                        }
                    } else null
                )
            }
        }
    }
}
}
