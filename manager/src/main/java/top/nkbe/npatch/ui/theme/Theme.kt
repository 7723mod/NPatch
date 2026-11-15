package top.nkbe.npatch.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import top.nkbe.npatch.config.DEFAULT_CUSTOM_COLOR
import top.nkbe.npatch.config.DEFAULT_PALETTE_STYLE
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeColorSpec
import top.yukonga.miuix.kmp.theme.ThemeController
import top.yukonga.miuix.kmp.theme.ThemePaletteStyle

/** Falls back to the default style rather than crashing on a value from an older/newer app version. */
private fun resolvePaletteStyle(name: String): ThemePaletteStyle =
    runCatching { ThemePaletteStyle.valueOf(name) }.getOrDefault(ThemePaletteStyle.TonalSpot)

@Composable
fun LSPTheme(
    isDarkTheme: Boolean = isSystemInDarkTheme(),
    useMonet: Boolean = false,
    customColor: Int = DEFAULT_CUSTOM_COLOR,
    paletteStyle: String = DEFAULT_PALETTE_STYLE,
    useColorSpec2025: Boolean = true,
    content: @Composable () -> Unit
) {
    val controller = remember(isDarkTheme, useMonet, customColor, paletteStyle, useColorSpec2025) {
        val resolvedStyle = resolvePaletteStyle(paletteStyle)
        val resolvedSpec = if (useColorSpec2025) ThemeColorSpec.Spec2025 else ThemeColorSpec.Spec2021
        if (useMonet) {
            ThemeController(
                ColorSchemeMode.MonetSystem,
                paletteStyle = resolvedStyle,
                colorSpec = resolvedSpec,
            )
        } else {
            ThemeController(
                if (isDarkTheme) ColorSchemeMode.MonetDark else ColorSchemeMode.MonetLight,
                keyColor = Color(customColor),
                paletteStyle = resolvedStyle,
                colorSpec = resolvedSpec,
            )
        }
    }
    MiuixTheme(
        controller = controller,
        content = content
    )
}
