package top.nkbe.npatch.ui.util

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.CardColors
import io.github.suqi8.coui.kmp.basic.CardDefaults
import io.github.suqi8.coui.kmp.basic.SnackbarHostState
import io.github.suqi8.coui.kmp.blur.Backdrop
import io.github.suqi8.coui.kmp.blur.MaterialBlendMode
import io.github.suqi8.coui.kmp.blur.MaterialBlurDefaults
import io.github.suqi8.coui.kmp.blur.MaterialBlurStyle
import io.github.suqi8.coui.kmp.blur.ViewBlurStyle
import io.github.suqi8.coui.kmp.blur.couiMaterialBlur
import io.github.suqi8.coui.kmp.blur.couiViewBlur
import io.github.suqi8.coui.kmp.blur.isRuntimeShaderSupported
import io.github.suqi8.coui.kmp.effect.LocalCOUIMaterialEffectEnabled
import io.github.suqi8.coui.kmp.effect.LocalPopupMaterialBlur
import io.github.suqi8.coui.kmp.effect.MaterialBackdropProvider
import io.github.suqi8.coui.kmp.effect.MaterialBlurBlendMode
import io.github.suqi8.coui.kmp.effect.MaterialBlurProvider
import io.github.suqi8.coui.kmp.effect.MaterialBlurSpec
import io.github.suqi8.coui.kmp.theme.COUITheme
import top.nkbe.npatch.config.BottomBarStyle

const val BG_SURFACE_ALPHA = 0.6f

val LocalSnackbarHost = compositionLocalOf<SnackbarHostState> {
    error("CompositionLocal LocalSnackbarController not present")
}

val LocalBackgroundImagePath = compositionLocalOf { "" }

/**
 * Captures the app background (custom image + scrim, or the plain theme background) exactly as
 * drawn at the activity root, behind the navigation host. A page's own [io.github.suqi8.coui.kmp.blur.layerBackdrop]
 * only records that page's own content, never a sibling drawn earlier in z-order, so anything that
 * blurs "what's behind it" (a bar's progressive edge blur or floating material backdrop) must
 * combine this backdrop underneath its own to actually sample the real background instead of a
 * flat theme-colored fallback.
 */
val LocalAppBackgroundBackdrop = compositionLocalOf<Backdrop?> { null }

/**
 * Page-level backdrop used by [rememberDialogPanelBlur] and [ProvidePageMaterialBlur] for dialogs
 * and popups rendered in the scaffold popup host.
 */
val LocalPageBackdrop = staticCompositionLocalOf<Backdrop?> { null }

val LocalCardBackgroundAlpha = compositionLocalOf { BG_SURFACE_ALPHA }

val LocalBottomBarStyle = compositionLocalOf { BottomBarStyle.COUI_FLOATING }

val LocalFloatingGlassBottomBarBlur = compositionLocalOf { true }

val LocalTopBarBlurEnabled = compositionLocalOf { true }

/** Opt-in: a bar's edge blur samples the real page/background content instead of a flat tint. */
val LocalEnableProgressiveBlur = compositionLocalOf { false }

val LocalFloatingBottomBarPadding = compositionLocalOf { 0.dp }

@Immutable
class DialogPanelBlur(
    val backgroundModifier: Modifier,
    val backgroundColor: Color,
)

@Composable
fun rememberDialogPanelBlur(): DialogPanelBlur? {
    val backdrop = LocalPageBackdrop.current
    val enabled = LocalCOUIMaterialEffectEnabled.current
    if (!enabled || backdrop == null || !isRuntimeShaderSupported()) return null
    val isDark = COUITheme.colorScheme.isDark
    return remember(backdrop, isDark) {
        DialogPanelBlur(
            backgroundModifier = Modifier.couiMaterialBlur(
                backdrop = backdrop,
                style = MaterialBlurDefaults.dialog(isDark),
            ),
            backgroundColor = Color.Transparent,
        )
    }
}

@Composable
fun rememberMaterialBackdropProvider(backdrop: Backdrop?): MaterialBackdropProvider? {
    val active = LocalCOUIMaterialEffectEnabled.current && backdrop != null && isRuntimeShaderSupported()
    return remember(backdrop, active) {
        if (active) {
            MaterialBackdropProvider { spec, shape ->
                Modifier.couiViewBlur(
                    backdrop = backdrop,
                    style = ViewBlurStyle(
                        blurRadiusPx = spec.blurRadiusPx,
                        layer1 = spec.layer1,
                        mode1 = spec.mode1,
                        layer2 = spec.layer2,
                        mode2 = spec.mode2,
                    ),
                    shape = shape,
                )
            }
        } else {
            null
        }
    }
}

@Composable
fun rememberPopupMaterialBlur(backdrop: Backdrop?): MaterialBlurProvider? {
    val active = LocalCOUIMaterialEffectEnabled.current && backdrop != null && isRuntimeShaderSupported()
    return remember(backdrop, active) {
        if (active) {
            MaterialBlurProvider { spec, shape ->
                Modifier.couiMaterialBlur(
                    backdrop = backdrop,
                    style = spec.toMaterialBlurStyle(),
                    shape = shape,
                )
            }
        } else {
            null
        }
    }
}

/**
 * Provides [LocalPageBackdrop] and [LocalPopupMaterialBlur] for secondary screens so COUI
 * dialogs and dropdown menus blur the page content (and custom wallpaper if active).
 */
@Composable
fun ProvidePageMaterialBlur(
    backdrop: Backdrop?,
    content: @Composable () -> Unit,
) {
    val effectiveBackdrop = rememberBackdropWithAppBackground(backdrop)
    val popupMaterialBlur = rememberPopupMaterialBlur(effectiveBackdrop)
    CompositionLocalProvider(
        LocalPageBackdrop provides effectiveBackdrop,
        LocalPopupMaterialBlur provides popupMaterialBlur,
        content = content,
    )
}

private fun MaterialBlurSpec.toMaterialBlurStyle(): MaterialBlurStyle = MaterialBlurStyle(
    blurRadiusPx = blurRadiusPx,
    mixColor = mixColor,
    blendColor = blendColor,
    blendMode = when (blendMode) {
        MaterialBlurBlendMode.Overlay -> MaterialBlendMode.Overlay
        MaterialBlurBlendMode.ColorDodge -> MaterialBlendMode.ColorDodge
        MaterialBlurBlendMode.GlowOverlay -> MaterialBlendMode.GlowOverlay
        MaterialBlurBlendMode.GlowColorDodge -> MaterialBlendMode.GlowColorDodge
    },
)

@Composable
fun backgroundAwareCardColors(
    color: Color = COUITheme.colorScheme.cardBackground,
    contentColor: Color = COUITheme.colorScheme.labelPrimary,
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
