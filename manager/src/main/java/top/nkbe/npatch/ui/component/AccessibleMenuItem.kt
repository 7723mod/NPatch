package top.nkbe.npatch.ui.component

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.DropdownDefaults
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.ListPopupDefaults
import io.github.suqi8.coui.kmp.basic.PopupPositionProvider
import io.github.suqi8.coui.kmp.basic.PreciseClickState
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Ok
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.window.WindowListPopup

/**
 * Window 層級選單彈窗：
 * - 使用真實 Android Dialog 視窗承載，確保 TalkBack 焦點完全鎖定於選單內且系統返回鍵正常關閉。
 * - 支援 [preciseClickState] 跟隨手指點擊位置彈出，無障礙點擊時自動回退至元件錨點。
 * - 內部使用獨立垂直捲動容器而非會攔截非內部註冊項目的 `ListPopupColumn`，避免點擊偶發吞沒並保留正確的 `Role.Button` 語意。
 */
@Composable
fun NPatchActionPopup(
    show: Boolean,
    onDismissRequest: () -> Unit,
    alignment: PopupPositionProvider.Align = PopupPositionProvider.Align.End,
    preciseClickState: PreciseClickState? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    WindowListPopup(
        show = show,
        alignment = alignment,
        preciseClickState = preciseClickState,
        onDismissRequest = onDismissRequest,
    ) {
        Column(
            modifier = Modifier
                .width(IntrinsicSize.Max)
                .widthIn(
                    min = ListPopupDefaults.MinWidth,
                    max = ListPopupDefaults.MaxWidth,
                )
                .verticalScroll(rememberScrollState())
                .padding(vertical = 8.dp),
            content = content,
        )
    }
}

@Composable
fun AccessibleMenuItem(
    text: String,
    modifier: Modifier = Modifier,
    summary: String? = null,
    selected: Boolean? = null,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val dropdownColors = DropdownDefaults.dropdownColors()
    val titleColor = when {
        !enabled -> dropdownColors.disabledContentColor
        selected == true -> dropdownColors.selectedContentColor
        else -> dropdownColors.contentColor
    }
    val summaryColor = if (selected == true) {
        dropdownColors.selectedSummaryColor
    } else {
        dropdownColors.summaryColor
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .padding(horizontal = 6.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .semantics(mergeDescendants = true) {
                if (selected != null) {
                    role = Role.RadioButton
                    this.selected = selected
                } else {
                    role = Role.Button
                }
            }
            .padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = text,
                style = COUITheme.textStyles.bodyL,
                color = titleColor
            )
            if (!summary.isNullOrEmpty()) {
                Text(
                    text = summary,
                    style = COUITheme.textStyles.bodyS,
                    color = summaryColor
                )
            }
        }

        if (selected == true) {
            Icon(
                imageVector = COUIIcons.Ok,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = dropdownColors.selectedIndicatorColor
            )
        }
    }
}
