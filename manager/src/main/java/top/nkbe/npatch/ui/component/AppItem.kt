package top.nkbe.npatch.ui.component

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardColors
import io.github.suqi8.coui.kmp.basic.Icon
import top.nkbe.npatch.ui.util.backgroundAwareCardColors
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.utils.PressFeedbackType

@Composable
fun AppItem(
    modifier: Modifier = Modifier,
    icon: @Composable () -> Unit,
    label: String,
    packageName: String,
    labelTrailingContent: (@Composable RowScope.() -> Unit)? = null,
    summaryRow: (@Composable RowScope.() -> Unit)? = null,
    topRightContent: (@Composable () -> Unit)? = null,
    trailingContent: (@Composable () -> Unit)? = null,
    description: String = "",
    descriptionExpanded: Boolean = false,
    warningText: String? = null,
    isEnabled: Boolean = true,
    stateDescriptionText: String? = null,
    customAccessibilityActions: List<CustomAccessibilityAction> = emptyList(),
    cardColors: CardColors = backgroundAwareCardColors(),
    onClick: () -> Unit = {},
    onLongPress: () -> Unit = {}
) {
    val colorScheme = COUITheme.colorScheme

    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .padding(bottom = 8.dp)
            .semantics(mergeDescendants = true) {
                if (!stateDescriptionText.isNullOrEmpty()) {
                    stateDescription = stateDescriptionText
                }
                if (customAccessibilityActions.isNotEmpty()) {
                    customActions = customAccessibilityActions
                }
            },
        colors = cardColors,
        insideMargin = PaddingValues(12.dp),
        showIndication = true,
        pressFeedbackType = PressFeedbackType.Sink,
        onClick = onClick,
        onLongPress = onLongPress
    ) {
        Column {
            Row(
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .alpha(if (isEnabled) 1f else 0.4f),
                    contentAlignment = Alignment.Center
                ) {
                    icon()
                }

                Spacer(modifier = Modifier.width(12.dp))

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .alpha(if (isEnabled) 1f else 0.45f)
                        .align(Alignment.CenterVertically)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = label,
                            modifier = Modifier.weight(1f, fill = false),
                            fontSize = 16.sp,
                            fontWeight = FontWeight(600),
                            color = colorScheme.labelPrimary,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                        labelTrailingContent?.invoke(this)
                    }

                    Spacer(modifier = Modifier.height(2.dp))

                    Text(
                        text = packageName,
                        fontSize = 13.sp,
                        fontWeight = FontWeight(500),
                        color = colorScheme.labelSecondaryVariant,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )

                    if (summaryRow != null) {
                        Spacer(modifier = Modifier.height(2.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            content = summaryRow
                        )
                    }
                }

                if (trailingContent != null) {
                    Spacer(modifier = Modifier.width(12.dp))
                    Box(modifier = Modifier.align(Alignment.CenterVertically)) {
                        trailingContent()
                    }
                }

                if (topRightContent != null) {
                    Spacer(modifier = Modifier.width(8.dp))
                    Box(modifier = Modifier.align(Alignment.Top)) {
                        topRightContent()
                    }
                }
            }

            // 底部描述与警告区域
            if (description.isNotEmpty() || warningText != null) {
                Spacer(modifier = Modifier.height(4.dp))

                if (description.isNotEmpty()) {
                    Text(
                        text = description,
                        fontSize = 13.sp,
                        fontWeight = FontWeight(500),
                        color = colorScheme.labelSecondaryVariant,
                        maxLines = if (descriptionExpanded) Int.MAX_VALUE else 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                if (warningText != null) {
                    if (description.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(8.dp))
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Outlined.Warning,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                            tint = colorScheme.error
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = warningText,
                            fontSize = 12.sp,
                            fontWeight = FontWeight(550),
                            color = colorScheme.error
                        )
                    }
                }
            }
        }
    }
}
