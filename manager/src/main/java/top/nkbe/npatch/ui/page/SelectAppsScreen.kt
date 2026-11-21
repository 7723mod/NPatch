package top.nkbe.npatch.ui.page

import android.content.pm.ApplicationInfo
import android.os.Parcelable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Done
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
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
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.text.toLowerCase
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import io.github.suqi8.coui.kmp.basic.COUIScrollBehavior
import io.github.suqi8.coui.kmp.basic.Checkbox
import io.github.suqi8.coui.kmp.basic.FloatingActionButton
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.IconButton
import io.github.suqi8.coui.kmp.basic.ScrollBehavior
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.basic.TopAppBarSearchBar
import io.github.suqi8.coui.kmp.basic.rememberPullToRefreshState
import io.github.suqi8.coui.kmp.basic.rememberTopAppBarSearchState
import io.github.suqi8.coui.kmp.blur.LayerBackdrop
import io.github.suqi8.coui.kmp.blur.layerBackdrop
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Back
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.utils.overScrollVertical
import io.github.suqi8.coui.kmp.utils.scrollEndHaptic
import kotlinx.parcelize.Parcelize
import nkbe.util.NeoPackageManager
import nkbe.util.NeoPackageManager.AppInfo
import top.nkbe.npatch.R
import top.nkbe.npatch.ui.component.AppItem
import top.nkbe.npatch.ui.component.NPatchPullToRefresh
import top.nkbe.npatch.ui.component.NPatchScaffold
import top.nkbe.npatch.ui.component.NPatchTopAppBar
import top.nkbe.npatch.ui.util.rememberBlurBackdrop
import top.nkbe.npatch.ui.viewmodel.SelectAppsViewModel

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

    var searching by rememberSaveable { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    val searchState = rememberTopAppBarSearchState(active = searching)

    val filter: (AppInfo) -> Boolean = remember(multiSelect, searchQuery) {
        {
            val packageLowerCase = searchQuery.toLowerCase(Locale.current)
            val contains = it.label.toLowerCase(Locale.current).contains(packageLowerCase) || it.app.packageName.contains(packageLowerCase)
            if (multiSelect) contains && it.isXposedModule
            else contains && it.app.flags and ApplicationInfo.FLAG_SYSTEM == 0
        }
    }

    val title = if (multiSelect) stringResource(R.string.screen_select_modules) else stringResource(R.string.screen_select_apps)
    val cancelLabel = stringResource(android.R.string.cancel)
    val backdrop = rememberBlurBackdrop(enableBlur = true)
    val scrollBehavior = COUIScrollBehavior()

    val searchBackEventState = rememberNavigationEventState(NavigationEventInfo.None)
    NavigationBackHandler(
        state = searchBackEventState,
        isBackEnabled = searching,
        onBackCompleted = {
            searching = false
            searchQuery = ""
        },
    )

    LaunchedEffect(multiSelect, initialSelected) {
        viewModel.multiSelected.clear()
        viewModel.filterAppList(false, filter)
        initialSelected?.let {
            val tmp = initialSelected.toSet()
            viewModel.multiSelected.addAll(NeoPackageManager.appList.filter { tmp.contains(it.app.packageName) })
        }
    }

    LaunchedEffect(searchQuery) {
        viewModel.filterAppList(false, filter)
    }

    NPatchScaffold(
        topBar = {
            NPatchTopAppBar(
                title = title,
                scrollBehavior = scrollBehavior,
                searchState = searchState,
                backdrop = backdrop,
                blurVisible = if (searching) true else null,
                navigationIcon = {
                    IconButton(
                        onClick = { navigator.pop() }
                    ) {
                        val layoutDirection = LocalLayoutDirection.current
                        Icon(
                            modifier = Modifier.graphicsLayer {
                                if (layoutDirection == LayoutDirection.Rtl) scaleX = -1f
                            },
                            imageVector = COUIIcons.Back,
                            contentDescription = null,
                            tint = COUITheme.colorScheme.labelPrimary
                        )
                    }
                },
                bottomContent = {
                    TopAppBarSearchBar(
                        query = searchQuery,
                        onQueryChange = { searchQuery = it },
                        expanded = searching,
                        onExpandedChange = {
                            searching = it
                            if (!it) searchQuery = ""
                        },
                        cancelText = cancelLabel,
                        label = title,
                    )
                },
            )
        },
        floatingActionButton = {
            if (multiSelect) MultiSelectFab {
                navigator.setResultAndBack(SelectAppsResult.MultipleApps(viewModel.multiSelected.toList()))
            }
        },
    ) { innerPadding ->
        val contentPadding = PaddingValues(
            top = innerPadding.calculateTopPadding() + 8.dp,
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
            tint = COUITheme.colorScheme.onPrimary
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
        topAppBarScrollBehavior = scrollBehavior,
        modifier = Modifier.fillMaxSize()
    ) {
        Box(modifier = if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier) {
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
                            val iconBitmap = NeoPackageManager.rememberAppIcon(appInfo)
                            if (iconBitmap != null) {
                                Image(
                                    bitmap = iconBitmap,
                                    contentDescription = null,
                                    modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(14.dp))
                                )
                            }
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
                                    fontWeight = FontWeight(500),
                                    color = COUITheme.colorScheme.primary
                                )
                            }
                        } else null
                    )
                }
            }
        }
    }
}
