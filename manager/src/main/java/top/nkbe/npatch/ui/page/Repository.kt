package org.lsposed.manager.ui.compose.repository

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.COUIScrollBehavior
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.blur.layerBackdrop
import io.github.suqi8.coui.kmp.theme.COUITheme
import top.nkbe.npatch.R
import top.nkbe.npatch.ui.component.NPatchScaffold
import top.nkbe.npatch.ui.component.NPatchTopAppBar
import top.nkbe.npatch.ui.page.Navigator
import top.nkbe.npatch.ui.util.rememberBlurBackdrop

/**
 * 倉庫頁面（佔位實現）
 */
@Composable
fun RepositoryScreen(
    navigator: Navigator,
) {
    val scrollBehavior = COUIScrollBehavior()
    val backdrop = rememberBlurBackdrop(enableBlur = true)

    NPatchScaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            NPatchTopAppBar(
                title = stringResource(R.string.module_repo),
                backdrop = backdrop,
                scrollBehavior = scrollBehavior,
            )
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .let { if (backdrop != null) it.layerBackdrop(backdrop) else it }
                .padding(innerPadding),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier.padding(24.dp),
            ) {
                Text(
                    text = stringResource(R.string.list_empty),
                    style = COUITheme.textStyles.bodyM,
                    color = COUITheme.colorScheme.labelSecondaryVariant,
                )
            }
        }
    }
}
