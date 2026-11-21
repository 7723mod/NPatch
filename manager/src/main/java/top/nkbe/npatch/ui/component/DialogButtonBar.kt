package top.nkbe.npatch.ui.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.ButtonDefaults
import io.github.suqi8.coui.kmp.basic.CircularProgressIndicator
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.basic.TextButton
import io.github.suqi8.coui.kmp.window.WindowDialog
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.layout.DialogDefaults
import top.nkbe.npatch.ui.util.rememberDialogPanelBlur

private val DialogActionButtonInsideMargin = PaddingValues(horizontal = 8.dp, vertical = 13.dp)
private val DialogActionButtonTextAlign = TextAlign.Center

class DialogButtonBarAction(
    val text: String,
    val onClick: () -> Unit,
)

/**
 * 統一的 NPatch COUI 對話框封裝（Window 層級，確保 TalkBack 焦點隔離與系統返回鍵體驗）：
 * - 自動補齊 COUI 2.x 刻意移除的內容區域 24dp 水平與底部內邊距，使內容與標題對齊。
 * - 在支援且啟用 COUI 材質特效時自動套用彈窗毛玻璃與邊緣光暈。
 */
@Composable
fun NPatchDialog(
    show: Boolean,
    modifier: Modifier = Modifier,
    title: String? = null,
    summary: String? = null,
    onDismissRequest: (() -> Unit)? = null,
    @Suppress("UNUSED_PARAMETER") renderInRootScaffold: Boolean = true,
    contentPadding: PaddingValues = PaddingValues(start = 24.dp, end = 24.dp, bottom = 24.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val panelBlur = rememberDialogPanelBlur()
    WindowDialog(
        show = show,
        modifier = modifier,
        title = title,
        summary = summary,
        backgroundModifier = panelBlur?.backgroundModifier ?: Modifier,
        backgroundColor = panelBlur?.backgroundColor ?: DialogDefaults.backgroundColor(),
        materialStroke = panelBlur != null,
        onDismissRequest = onDismissRequest,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(contentPadding),
            content = content,
        )
    }
}

/** 對話框底部按鈕列：neutral 在上方整行，negative / positive 並排。 */
@Composable
fun DialogButtonBar(
    positive: DialogButtonBarAction,
    modifier: Modifier = Modifier,
    negative: DialogButtonBarAction? = null,
    neutral: DialogButtonBarAction? = null,
) {
    val actionTextStyle = COUITheme.textStyles.buttonL.copy(textAlign = DialogActionButtonTextAlign)
    Column(modifier = modifier.fillMaxWidth()) {
        if (neutral != null) {
            TextButton(
                text = neutral.text,
                onClick = neutral.onClick,
                modifier = Modifier.fillMaxWidth(),
                insideMargin = DialogActionButtonInsideMargin,
                textStyle = actionTextStyle,
            )
            Spacer(Modifier.height(8.dp))
        }
        Row(
            modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Max),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (negative != null) {
                TextButton(
                    text = negative.text,
                    onClick = negative.onClick,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    insideMargin = DialogActionButtonInsideMargin,
                    textStyle = actionTextStyle,
                )
            }
            TextButton(
                text = positive.text,
                onClick = positive.onClick,
                modifier = Modifier.weight(1f).fillMaxHeight(),
                colors = ButtonDefaults.textButtonColorsPrimary(),
                insideMargin = DialogActionButtonInsideMargin,
                textStyle = actionTextStyle,
            )
        }
    }
}

@Composable
fun OverlayLoadingDialog(
    text: String,
    show: Boolean,
    onDismissRequest: () -> Unit,
    renderInRootScaffold: Boolean = true,
) {
    NPatchDialog(
        show = show,
        onDismissRequest = onDismissRequest,
        renderInRootScaffold = renderInRootScaffold,
        contentPadding = PaddingValues(24.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CircularProgressIndicator()
            Spacer(Modifier.width(16.dp))
            Text(text = text, color = COUITheme.colorScheme.labelPrimary)
        }
    }
}
