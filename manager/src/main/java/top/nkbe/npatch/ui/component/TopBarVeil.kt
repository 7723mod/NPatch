// Ported from SukiSU-Ultra's ui/component/TopBarVeil.kt (Miuix shell path only; its progressive
// blur variant pulls in a Backdrop the top bar doesn't have here, so this pass keeps the plain
// scrim and leaves that for later if the blurred variant is wanted too).
package top.nkbe.npatch.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import top.nkbe.npatch.ui.util.LocalBackgroundImagePath

/**
 * The backdrop treatment behind a transparent top bar.
 *
 * A custom background image is drawn once at the activity root, well behind the top bar's own
 * composition; the bar cannot cheaply re-sample it pixel-for-pixel, so this instead keeps the
 * bar's title/icons readable with a soft top-to-bottom scrim while the image stays visible
 * underneath. A no-op when no custom background is active -- the bar already has its own
 * themed/opaque backing from Miuix then.
 */
@Composable
fun TopBarVeil(
    color: Color,
    content: @Composable () -> Unit,
) {
    val hasCustomBackground = LocalBackgroundImagePath.current.isNotEmpty()
    val modifier = if (hasCustomBackground) {
        Modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    0f to color.copy(alpha = 0.28f),
                    0.65f to color.copy(alpha = 0.12f),
                    1f to color.copy(alpha = 0f),
                )
            )
    } else {
        Modifier
    }
    Box(modifier = modifier) {
        content()
    }
}
