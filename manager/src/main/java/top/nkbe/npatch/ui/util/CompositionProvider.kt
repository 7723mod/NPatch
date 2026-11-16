package top.nkbe.npatch.ui.util

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.HazeColorEffect
import top.yukonga.miuix.kmp.basic.CardColors
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.SnackbarHostState
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.theme.MiuixTheme

const val BG_SURFACE_ALPHA = 0.6f
private const val BG_OVERLAY_ALPHA = 0.35f
private const val HAZE_TINT_ALPHA = 0.8f

val LocalSnackbarHost = compositionLocalOf<SnackbarHostState> {
    error("CompositionLocal LocalSnackbarController not present")
}

val LocalBackgroundImagePath = compositionLocalOf { "" }

/**
 * Captures the app background (custom image + scrim, or the plain theme background) exactly as
 * drawn at the activity root, behind the navigation host. A page's own [top.yukonga.miuix.kmp.blur.layerBackdrop]
 * only records that page's own content, never a sibling drawn earlier in z-order, so anything that
 * blurs "what's behind it" (a bar's progressive edge blur) must combine this backdrop underneath
 * its own to actually sample the real background instead of a flat theme-colored fallback.
 */
val LocalAppBackgroundBackdrop = compositionLocalOf<Backdrop?> { null }

/**
 * Page-level capture supplied by [top.nkbe.npatch.ui.component.NPatchScaffold] for top bars to sample.
 */
val LocalPageBackdrop = compositionLocalOf<LayerBackdrop?> { null }

val LocalCardBackgroundAlpha = compositionLocalOf { BG_SURFACE_ALPHA }

val LocalFloatingGlassBottomBar = compositionLocalOf { false }

val LocalFloatingGlassBottomBarBlur = compositionLocalOf { true }

/** Opt-in: a bar's edge blur samples the real page/background content instead of a flat tint. */
val LocalEnableProgressiveBlur = compositionLocalOf { false }

val LocalFloatingBottomBarPadding = compositionLocalOf { 0.dp }

@Composable
fun backgroundAwareCardColors(
    color: Color = MiuixTheme.colorScheme.surfaceContainer,
    contentColor: Color = MiuixTheme.colorScheme.onSurfaceContainer,
    backgroundAlpha: Float = LocalCardBackgroundAlpha.current,
): CardColors {
    val adjusted = if (LocalBackgroundImagePath.current.isNotEmpty()) {
        color.copy(alpha = backgroundAlpha)
    } else {
        color
    }
    return CardDefaults.defaultColors(
        color = adjusted,
        contentColor = contentColor,
    )
}

@Composable
fun backgroundAwareColor(
    color: Color,
    backgroundAlpha: Float = BG_SURFACE_ALPHA,
): Color {
    return if (LocalBackgroundImagePath.current.isNotEmpty()) {
        color.copy(alpha = backgroundAlpha)
    } else {
        color
    }
}

@Composable
fun backgroundAwareHazeStyle(
    surfaceColor: Color = MiuixTheme.colorScheme.surface,
    backgroundAlpha: Float = BG_SURFACE_ALPHA,
    tintAlpha: Float = HAZE_TINT_ALPHA,
): HazeBlurStyle {
    val hasBackground = LocalBackgroundImagePath.current.isNotEmpty()
    return HazeBlurStyle(
        backgroundColor = if (hasBackground) Color.Transparent else surfaceColor,
        colorEffect = HazeColorEffect.tint(
            surfaceColor.copy(alpha = if (hasBackground) backgroundAlpha else tintAlpha)
        )
    )
}
