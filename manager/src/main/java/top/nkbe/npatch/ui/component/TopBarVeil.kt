package top.nkbe.npatch.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import io.github.suqi8.coui.kmp.blur.Backdrop
import io.github.suqi8.coui.kmp.blur.ProgressiveBlur
import io.github.suqi8.coui.kmp.shader.isRuntimeShaderSupported
import top.nkbe.npatch.ui.util.LocalBackgroundImagePath
import top.nkbe.npatch.ui.util.LocalCardBackgroundAlpha
import top.nkbe.npatch.ui.util.LocalEnableProgressiveBlur
import top.nkbe.npatch.ui.util.LocalTopBarBlurEnabled
import top.nkbe.npatch.ui.util.OpaqueBarTintAlpha
import top.nkbe.npatch.ui.util.rememberProgressiveBarBlurModifier

/**
 * The backdrop treatment behind a transparent top bar.
 *
 * With [LocalEnableProgressiveBlur] on, the bar draws a progressive blur band that is strongest
 * at the screen edge when [blurBackdrop] is supplied. The COUI shell top bar already draws the
 * band inside [top.nkbe.npatch.ui.util.BlurredBar], so passing null leaves the box transparent.
 *
 * Otherwise this is a soft scrim while a custom background is active. It keeps the bar and its
 * icons readable without hiding the background image.
 */
@Composable
fun TopBarVeil(
    color: Color,
    blurBackdrop: Backdrop? = null,
    content: @Composable () -> Unit,
) {
    val hasCustomBackground = LocalBackgroundImagePath.current.isNotEmpty()
    val progressiveBlur = LocalTopBarBlurEnabled.current &&
        LocalEnableProgressiveBlur.current &&
        isRuntimeShaderSupported()
    val modifier = when {
        progressiveBlur && blurBackdrop != null -> rememberProgressiveBarBlurModifier(
            backdrop = blurBackdrop,
            gradient = ProgressiveBlur.Top,
            tint = color,
            tintAlpha = if (hasCustomBackground) {
                LocalCardBackgroundAlpha.current
            } else {
                OpaqueBarTintAlpha
            },
        )

        progressiveBlur -> Modifier

        hasCustomBackground -> Modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    0f to color.copy(alpha = 0.28f),
                    0.65f to color.copy(alpha = 0.12f),
                    1f to color.copy(alpha = 0f),
                )
            )

        else -> Modifier
    }
    Box(modifier = modifier) {
        content()
    }
}
