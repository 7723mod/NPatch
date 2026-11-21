package top.nkbe.npatch.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.theme.ColorSchemeMode
import io.github.suqi8.coui.kmp.theme.ThemeColorSpec
import io.github.suqi8.coui.kmp.theme.ThemeController
import io.github.suqi8.coui.kmp.theme.ThemePaletteStyle
import top.nkbe.npatch.config.DEFAULT_CUSTOM_COLOR
import top.nkbe.npatch.config.DEFAULT_PALETTE_STYLE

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
                colorSchemeMode = ColorSchemeMode.MonetSystem,
                paletteStyle = resolvedStyle,
                colorSpec = resolvedSpec,
                isDark = isDarkTheme,
            )
        } else {
            ThemeController(
                colorSchemeMode = if (isDarkTheme) ColorSchemeMode.MonetDark else ColorSchemeMode.MonetLight,
                keyColor = Color(customColor),
                paletteStyle = resolvedStyle,
                colorSpec = resolvedSpec,
            )
        }
    }
    COUITheme(
        controller = controller,
        content = content,
    )
}
