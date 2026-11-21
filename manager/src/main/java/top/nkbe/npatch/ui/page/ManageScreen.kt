package top.nkbe.npatch.ui.page

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import io.github.suqi8.coui.kmp.basic.COUIScrollBehavior
import io.github.suqi8.coui.kmp.basic.SegmentButton
import io.github.suqi8.coui.kmp.basic.TopAppBarSearchBar
import io.github.suqi8.coui.kmp.basic.rememberTopAppBarSearchState
import io.github.suqi8.coui.kmp.effect.LocalCOUIMaterialEffectEnabled
import io.github.suqi8.coui.kmp.effect.LocalMaterialBackdrop
import nkbe.util.ShizukuApi
import top.nkbe.npatch.R
import top.nkbe.npatch.ui.component.NPatchScaffold
import top.nkbe.npatch.ui.component.NPatchTopAppBar
import top.nkbe.npatch.ui.page.manage.AppManageBody
import top.nkbe.npatch.ui.page.manage.AppManageFab
import top.nkbe.npatch.ui.page.manage.ModuleManageBody
import top.nkbe.npatch.ui.util.LocalBottomBarStyle
import top.nkbe.npatch.ui.util.LocalFloatingBottomBarPadding
import top.nkbe.npatch.ui.util.rememberBackdropWithAppBackground
import top.nkbe.npatch.ui.util.rememberBlurBackdrop
import top.nkbe.npatch.ui.util.rememberMaterialBackdropProvider
import top.nkbe.npatch.ui.viewmodel.manage.ModuleManageViewModel

@Composable
fun ManageScreen(
    navigator: Navigator,
    selectedPage: Int = 0,
    onSelectedPageChange: (Int) -> Unit = {},
) {
    val tabTitles = listOf(stringResource(R.string.apps), stringResource(R.string.modules))
    val isFloatingBottomBar = LocalBottomBarStyle.current.isFloating
    val couiMaterialEnabled = LocalCOUIMaterialEffectEnabled.current

    val safeSelectedPage = selectedPage.coerceIn(0, tabTitles.lastIndex)
    val appListState = rememberLazyListState()
    val moduleListState = rememberLazyListState()
    val scrollBehavior = COUIScrollBehavior()

    var searching by rememberSaveable { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    val searchState = rememberTopAppBarSearchState(active = searching)

    val manageSearchLabel = stringResource(R.string.manage_search)
    val cancelLabel = stringResource(android.R.string.cancel)
    val moduleManageViewModel = viewModel<ModuleManageViewModel>()
    val backdrop = rememberBlurBackdrop(enableBlur = true, allowMaterialCapture = true)
    val effectiveBackdrop = rememberBackdropWithAppBackground(backdrop)
    val manageMaterialBackdrop = rememberMaterialBackdropProvider(effectiveBackdrop)
    val floatingBottomBarPadding = LocalFloatingBottomBarPadding.current

    val isMainRoot = navigator.current() is Route.Main && navigator.backStackSize() == 1
    val searchBackEventState = rememberNavigationEventState(NavigationEventInfo.None)
    NavigationBackHandler(
        state = searchBackEventState,
        isBackEnabled = isMainRoot && searching,
        onBackCompleted = {
            searching = false
            searchQuery = ""
        },
    )

    val tabBackEventState = rememberNavigationEventState(NavigationEventInfo.None)
    NavigationBackHandler(
        state = tabBackEventState,
        isBackEnabled = isMainRoot && !searching && safeSelectedPage != 0,
        onBackCompleted = {
            onSelectedPageChange(0)
        },
    )

    LaunchedEffect(
        safeSelectedPage,
        ShizukuApi.isReady,
        moduleManageViewModel.enabledActivationPackagesKey
    ) {
        if (safeSelectedPage == 1) {
            moduleManageViewModel.refreshScopedActivationState()
            if (ShizukuApi.isReady) {
                moduleManageViewModel.refreshEnabledActivations()
            }
        }
    }

    NPatchScaffold(
        topBar = {
            CompositionLocalProvider(LocalMaterialBackdrop provides manageMaterialBackdrop) {
                NPatchTopAppBar(
                    title = stringResource(R.string.screen_manage),
                    scrollBehavior = scrollBehavior,
                    searchState = searchState,
                    backdrop = backdrop,
                    blurVisible = if (searching) true else null,
                    bottomContent = {
                        Column(modifier = Modifier.padding(bottom = 8.dp)) {
                            TopAppBarSearchBar(
                                query = searchQuery,
                                onQueryChange = { searchQuery = it },
                                expanded = searching,
                                onExpandedChange = {
                                    searching = it
                                    if (!it) searchQuery = ""
                                },
                                cancelText = cancelLabel,
                                label = manageSearchLabel,
                            )
                            SegmentButton(
                                items = tabTitles,
                                selectedIndex = safeSelectedPage,
                                onSelectedIndexChange = onSelectedPageChange,
                                materialEffect = couiMaterialEnabled,
                                responsiveWidthEnabled = false,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp)
                                    .padding(top = 6.dp),
                            )
                        }
                    },
                )
            }
        },
        floatingActionButton = {
            if (safeSelectedPage == 0 && !searching) {
                CompositionLocalProvider(LocalMaterialBackdrop provides manageMaterialBackdrop) {
                    AppManageFab(
                        navigator = navigator,
                        modifier = if (isFloatingBottomBar) {
                            Modifier.padding(bottom = floatingBottomBarPadding)
                        } else {
                            Modifier
                        }
                    )
                }
            }
        },
    ) { innerPadding ->
        val contentPadding = PaddingValues(
            top = innerPadding.calculateTopPadding() + 8.dp,
            bottom = innerPadding.calculateBottomPadding() + floatingBottomBarPadding
        )
        AnimatedContent(
            targetState = safeSelectedPage,
            transitionSpec = {
                val forward = targetState > initialState
                val slideOffset: (Int) -> Int = { fullWidth -> (fullWidth * 0.08f).toInt() }
                (slideInHorizontally(tween(180)) { if (forward) slideOffset(it) else -slideOffset(it) } +
                    fadeIn(tween(180)))
                    .togetherWith(
                        slideOutHorizontally(tween(150)) { if (forward) -slideOffset(it) else slideOffset(it) } +
                            fadeOut(tween(150))
                    )
            },
            modifier = Modifier.fillMaxSize(),
            label = "ManageTabContent"
        ) { page ->
            when (page) {
                0 -> AppManageBody(
                    navigator = navigator,
                    searchQuery = searchQuery,
                    contentPadding = contentPadding,
                    scrollBehavior = scrollBehavior,
                    backdrop = backdrop,
                    listState = appListState,
                )
                else -> ModuleManageBody(
                    searchQuery = searchQuery,
                    contentPadding = contentPadding,
                    scrollBehavior = scrollBehavior,
                    backdrop = backdrop,
                    viewModel = moduleManageViewModel,
                    listState = moduleListState,
                )
            }
        }
    }
}
