package top.nkbe.npatch.ui.component

import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import io.github.suqi8.coui.kmp.basic.ScrollBehavior
import io.github.suqi8.coui.kmp.basic.TopAppBar
import io.github.suqi8.coui.kmp.basic.TopAppBarSearchState
import io.github.suqi8.coui.kmp.blur.LayerBackdrop
import io.github.suqi8.coui.kmp.theme.COUITheme
import top.nkbe.npatch.ui.util.BlurredBar

@Composable
fun NPatchTopAppBar(
    title: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Transparent,
    titleColor: Color = COUITheme.colorScheme.labelPrimary,
    largeTitle: String = title,
    largeTitleColor: Color = COUITheme.colorScheme.labelPrimary,
    subtitle: String = "",
    subtitleColor: Color = COUITheme.colorScheme.labelSecondaryVariant,
    navigationIcon: @Composable () -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
    scrollBehavior: ScrollBehavior? = null,
    defaultWindowInsetsPadding: Boolean = true,
    showDivider: Boolean = false,
    titlePadding: Dp = Dp.Unspecified,
    navigationIconPadding: Dp = Dp.Unspecified,
    actionIconPadding: Dp = Dp.Unspecified,
    searchState: TopAppBarSearchState? = null,
    bottomContent: @Composable () -> Unit = {},
    backdrop: LayerBackdrop? = null,
    blurVisible: Boolean? = null,
) {
    if (backdrop != null) {
        BlurredBar(
            backdrop = backdrop,
            modifier = modifier,
            scrollBehavior = scrollBehavior,
            blurActive = blurVisible,
        ) {
            TopAppBar(
                title = title,
                modifier = Modifier,
                color = color,
                titleColor = titleColor,
                largeTitle = largeTitle,
                largeTitleColor = largeTitleColor,
                subtitle = subtitle,
                subtitleColor = subtitleColor,
                navigationIcon = navigationIcon,
                actions = actions,
                scrollBehavior = scrollBehavior,
                defaultWindowInsetsPadding = defaultWindowInsetsPadding,
                showDivider = showDivider,
                titlePadding = titlePadding,
                navigationIconPadding = navigationIconPadding,
                actionIconPadding = actionIconPadding,
                searchState = searchState,
                bottomContent = bottomContent,
            )
        }
    } else {
        TopAppBar(
            title = title,
            modifier = modifier,
            color = color,
            titleColor = titleColor,
            largeTitle = largeTitle,
            largeTitleColor = largeTitleColor,
            subtitle = subtitle,
            subtitleColor = subtitleColor,
            navigationIcon = navigationIcon,
            actions = actions,
            scrollBehavior = scrollBehavior,
            defaultWindowInsetsPadding = defaultWindowInsetsPadding,
            showDivider = showDivider,
            titlePadding = titlePadding,
            navigationIconPadding = navigationIconPadding,
            actionIconPadding = actionIconPadding,
            searchState = searchState,
            bottomContent = bottomContent,
        )
    }
}
