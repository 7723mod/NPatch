package top.nkbe.npatch.ui.page

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.unit.dp
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import io.github.suqi8.coui.kmp.basic.FloatingNavigationBar
import io.github.suqi8.coui.kmp.basic.FloatingNavigationBarItem
import io.github.suqi8.coui.kmp.basic.NavigationBar
import io.github.suqi8.coui.kmp.basic.NavigationBarItem
import io.github.suqi8.coui.kmp.blur.isRuntimeShaderSupported
import io.github.suqi8.coui.kmp.blur.layerBackdrop
import io.github.suqi8.coui.kmp.blur.rememberLayerBackdrop
import io.github.suqi8.coui.kmp.effect.LocalCOUIMaterialEffectEnabled
import io.github.suqi8.coui.kmp.effect.LocalMaterialBackdrop
import io.github.suqi8.coui.kmp.effect.LocalPopupMaterialBlur
import io.github.suqi8.coui.kmp.theme.COUITheme
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import org.lsposed.manager.ui.compose.repository.RepositoryScreen
import top.nkbe.npatch.config.BottomBarStyle
import top.nkbe.npatch.update.AppUpdateManager
import top.nkbe.npatch.ui.component.FloatingBottomBarMode
import top.nkbe.npatch.ui.component.FloatingGlassBottomBar
import top.nkbe.npatch.ui.component.FloatingGlassBottomBarIcon
import top.nkbe.npatch.ui.component.FloatingGlassBottomBarLabel
import top.nkbe.npatch.ui.component.NPatchScaffold
import top.nkbe.npatch.ui.util.LocalBackgroundImagePath
import top.nkbe.npatch.ui.util.LocalBottomBarStyle
import top.nkbe.npatch.ui.util.LocalFloatingBottomBarPadding
import top.nkbe.npatch.ui.util.LocalFloatingGlassBottomBarBlur
import top.nkbe.npatch.ui.util.LocalPageBackdrop
import top.nkbe.npatch.ui.util.backgroundAwareCardColors
import top.nkbe.npatch.ui.util.rememberBackdropWithAppBackground
import top.nkbe.npatch.ui.util.rememberMaterialBackdropProvider
import top.nkbe.npatch.ui.util.rememberPopupMaterialBlur

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MainScreen(
    navigator: Navigator,
    selectedTab: Int = MainTab.Home.ordinal,
    onSelectedTabChange: (Int) -> Unit = {},
    selectedManageTab: Int = 0,
    onSelectedManageTabChange: (Int) -> Unit = {},
) {
    val tabs = MainTab.entries
    val safeSelectedTab = selectedTab.coerceIn(0, tabs.lastIndex)
    val pagerState = rememberPagerState(
        initialPage = safeSelectedTab,
        pageCount = { tabs.size },
    )
    val settledPage by remember(pagerState) {
        derivedStateOf { pagerState.settledPage }
    }
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val bottomBarStyle = LocalBottomBarStyle.current
    val isFloatingBottomBar = bottomBarStyle.isFloating
    val useFloatingGlassBottomBarBlur = LocalFloatingGlassBottomBarBlur.current
    val couiMaterialEnabled = LocalCOUIMaterialEffectEnabled.current
    val hasCustomBackground = LocalBackgroundImagePath.current.isNotEmpty()
    var bottomBarHeightPx by remember { mutableIntStateOf(0) }
    val navBarsBottomPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val dynamicFloatingBottomBarPadding by remember(density, isFloatingBottomBar, bottomBarHeightPx, navBarsBottomPadding) {
        derivedStateOf {
            if (isFloatingBottomBar && bottomBarHeightPx > 0) {
                with(density) { bottomBarHeightPx.toDp() } + 16.dp + 8.dp + navBarsBottomPadding
            } else if (isFloatingBottomBar) {
                64.dp + 16.dp + 8.dp + navBarsBottomPadding
            } else {
                0.dp
            }
        }
    }

    // 僅在 Android 13+ 且確實需要模糊取樣時才錄製 backdrop，避免 Android 9-12 多餘離屏繪製開銷
    val needsBackdrop = isRuntimeShaderSupported() && (
        couiMaterialEnabled ||
            (bottomBarStyle == BottomBarStyle.LIQUID_GLASS && useFloatingGlassBottomBarBlur)
        )
    val surfaceColor = COUITheme.colorScheme.backgroundWithCard
    val rawBackdrop = if (needsBackdrop) {
        rememberLayerBackdrop {
            if (!hasCustomBackground) {
                drawRect(surfaceColor)
            }
            drawContent()
        }
    } else {
        null
    }
    val effectiveBackdrop = rememberBackdropWithAppBackground(rawBackdrop)
    val materialBackdropProvider = rememberMaterialBackdropProvider(effectiveBackdrop)
    val popupMaterialBlur = rememberPopupMaterialBlur(effectiveBackdrop)

    MainScreenBackHandler(
        navigator = navigator,
        pagerState = pagerState,
        homeIndex = MainTab.Home.ordinal,
        onBackToHome = {
            scope.launch { pagerState.animateScrollToPage(MainTab.Home.ordinal) }
        },
    )

    LaunchedEffect(safeSelectedTab) {
        if (!pagerState.isScrollInProgress && pagerState.targetPage != safeSelectedTab) {
            pagerState.animateScrollToPage(safeSelectedTab)
        }
    }

    LaunchedEffect(navigator, pagerState) {
        snapshotFlow { pagerState.settledPage }
            .distinctUntilChanged()
            .collect(onSelectedTabChange)
    }

    LaunchedEffect(Unit) {
        AppUpdateManager.checkOnStartupIfNeeded()
    }

    CompositionLocalProvider(
        LocalFloatingBottomBarPadding provides dynamicFloatingBottomBarPadding,
        LocalPageBackdrop provides effectiveBackdrop,
        LocalPopupMaterialBlur provides popupMaterialBlur,
    ) {
        NPatchScaffold(
            bottomBar = {
                when (bottomBarStyle) {
                    BottomBarStyle.LIQUID_GLASS -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 12.dp + navBarsBottomPadding),
                            contentAlignment = Alignment.BottomCenter,
                        ) {
                            FloatingGlassBottomBar(
                                items = tabs,
                                selectedIndex = { pagerState.currentPage },
                                onSelected = { index ->
                                    onSelectedTabChange(index)
                                    scope.launch { pagerState.animateScrollToPage(index) }
                                },
                                backdrop = effectiveBackdrop,
                                mode = if (useFloatingGlassBottomBarBlur && effectiveBackdrop != null) {
                                    FloatingBottomBarMode.LiquidGlass
                                } else {
                                    FloatingBottomBarMode.None
                                },
                                modifier = Modifier
                                    .onSizeChanged { bottomBarHeightPx = it.height }
                                    .padding(horizontal = 12.dp),
                                iconContent = { tab, index, previewSelected ->
                                    val isSelected = previewSelected || settledPage == index
                                    FloatingGlassBottomBarIcon(
                                        selected = isSelected,
                                        selectedIcon = tab.selectedIcon,
                                        unselectedIcon = tab.unselectedIcon,
                                    )
                                },
                                labelContent = { tab, index ->
                                    val isSelected = settledPage == index
                                    FloatingGlassBottomBarLabel(
                                        label = stringResource(tab.labelRes),
                                        selected = isSelected,
                                    )
                                },
                            )
                        }
                    }

                    BottomBarStyle.COUI_FLOATING -> {
                        CompositionLocalProvider(
                            LocalMaterialBackdrop provides materialBackdropProvider,
                        ) {
                            FloatingNavigationBar(
                                modifier = Modifier.onSizeChanged { bottomBarHeightPx = it.height },
                                materialEffect = couiMaterialEnabled,
                                color = backgroundAwareCardColors().color,
                            ) {
                                tabs.forEachIndexed { index, tab ->
                                    val isSelected = settledPage == index
                                    val tabLabel = stringResource(tab.labelRes)
                                    val selectTab = {
                                        onSelectedTabChange(index)
                                        scope.launch { pagerState.animateScrollToPage(index) }
                                    }
                                    FloatingNavigationBarItem(
                                        modifier = Modifier.clearAndSetSemantics {
                                            contentDescription = tabLabel
                                            role = Role.Tab
                                            selected = isSelected
                                            if (!isSelected) {
                                                onClick {
                                                    selectTab()
                                                    true
                                                }
                                            }
                                        },
                                        selected = isSelected,
                                        onClick = { selectTab() },
                                        icon = if (isSelected) tab.selectedIcon else tab.unselectedIcon,
                                        label = tabLabel,
                                    )
                                }
                            }
                        }
                    }

                    BottomBarStyle.CLASSIC -> {
                        NavigationBar(color = backgroundAwareCardColors().color) {
                            tabs.forEachIndexed { index, tab ->
                                val isSelected = settledPage == index
                                NavigationBarItem(
                                    selected = isSelected,
                                    onClick = {
                                        onSelectedTabChange(index)
                                        scope.launch { pagerState.animateScrollToPage(index) }
                                    },
                                    icon = if (isSelected) tab.selectedIcon else tab.unselectedIcon,
                                    label = stringResource(tab.labelRes),
                                )
                            }
                        }
                    }
                }
            },
        ) { padding ->
            HorizontalPager(
                state = pagerState,
                modifier = Modifier
                    .then(
                        if (rawBackdrop != null) {
                            Modifier.layerBackdrop(rawBackdrop)
                        } else {
                            Modifier
                        },
                    )
                    // Floating bars must sample page content behind themselves. Applying Scaffold's
                    // bottom padding here clips the recorded backdrop above the navigation bar.
                    .then(if (isFloatingBottomBar) Modifier else Modifier.padding(padding))
                    .fillMaxSize(),
            ) { page ->
                when (tabs[page]) {
                    MainTab.Home -> HomeScreen(
                        navigator = navigator,
                        onManageShortcut = { managePage ->
                            onSelectedManageTabChange(managePage)
                            onSelectedTabChange(MainTab.Manage.ordinal)
                        },
                    )

                    MainTab.Manage -> ManageScreen(
                        navigator = navigator,
                        selectedPage = selectedManageTab,
                        onSelectedPageChange = onSelectedManageTabChange,
                    )

                    MainTab.Repo -> RepositoryScreen(navigator)
                    MainTab.Settings -> SettingsScreen()
                }
            }
        }
    }
}

@Composable
private fun MainScreenBackHandler(
    navigator: Navigator,
    pagerState: PagerState,
    homeIndex: Int,
    onBackToHome: () -> Unit,
) {
    val isPagerBackHandlerEnabled by remember(homeIndex) {
        derivedStateOf {
            navigator.current() is Route.Main &&
                navigator.backStackSize() == 1 &&
                pagerState.currentPage != homeIndex
        }
    }
    val navEventState = rememberNavigationEventState(NavigationEventInfo.None)
    NavigationBackHandler(
        state = navEventState,
        isBackEnabled = isPagerBackHandlerEnabled,
        onBackCompleted = onBackToHome,
    )
}
