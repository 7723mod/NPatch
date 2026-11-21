package top.nkbe.npatch.config

import android.content.Context
import android.os.Build
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.map

val Context.dataStore by preferencesDataStore(name = "theme_settings")

enum class ThemeMode(val value: Int) {
    SYSTEM(0),
    LIGHT(1),
    DARK(2);

    companion object {
        fun fromValue(value: Int): ThemeMode = entries.firstOrNull { it.value == value } ?: SYSTEM
    }
}

enum class BottomBarStyle(val value: Int) {
    CLASSIC(0),
    COUI_FLOATING(1),
    LIQUID_GLASS(2);

    val isFloating: Boolean
        get() = this == COUI_FLOATING || this == LIQUID_GLASS

    companion object {
        fun fromValue(value: Int): BottomBarStyle = entries.firstOrNull { it.value == value } ?: COUI_FLOATING
    }
}

data class ThemeSettings(
    val backgroundImageUri: String,
    val backgroundBlurRadiusDp: Int,
    val backgroundDimAlphaPercent: Int,
    val useMonet: Boolean,
    val customColor: Int,
    val themeMode: ThemeMode,
    val bottomBarStyle: BottomBarStyle,
    val useFloatingGlassBottomBarBlur: Boolean,
    val useCouiMaterialEffect: Boolean,
    val useTopBarBlur: Boolean,
    val useProgressiveBlur: Boolean,
    val cardBackgroundAlphaPercent: Int,
    val paletteStyle: String,
    val useColorSpec2025: Boolean,
)

const val DEFAULT_CUSTOM_COLOR = 0xFFF27297.toInt()
const val CARD_BACKGROUND_ALPHA_MIN = 10
const val CARD_BACKGROUND_ALPHA_MAX = 91
const val DEFAULT_CARD_BACKGROUND_ALPHA_PERCENT = 60
const val BG_BLUR_RADIUS_MIN = 0
const val BG_BLUR_RADIUS_MAX = 30
const val DEFAULT_BG_BLUR_RADIUS_DP = 20
const val BG_DIM_ALPHA_MIN = 0
const val BG_DIM_ALPHA_MAX = 70
const val DEFAULT_BG_DIM_ALPHA_PERCENT = 35
const val DEFAULT_PALETTE_STYLE = "TonalSpot"

object ThemeConfig {
    val BG_IMAGE_URI = stringPreferencesKey("bg_image_uri")
    val BG_BLUR_RADIUS_DP = intPreferencesKey("bg_blur_radius_dp")
    val BG_DIM_ALPHA_PERCENT = intPreferencesKey("bg_dim_alpha_percent")
    val USE_MONET = booleanPreferencesKey("use_monet")
    val CUSTOM_COLOR = intPreferencesKey("custom_color")
    val THEME_MODE = intPreferencesKey("theme_mode")
    val BOTTOM_BAR_STYLE = intPreferencesKey("bottom_bar_style")
    val USE_FLOATING_GLASS_BOTTOM_BAR_BLUR = booleanPreferencesKey("use_floating_glass_bottom_bar_blur")
    val USE_COUI_MATERIAL_EFFECT = booleanPreferencesKey("use_coui_material_effect")
    val USE_TOP_BAR_BLUR = booleanPreferencesKey("use_top_bar_blur")
    val USE_PROGRESSIVE_BLUR = booleanPreferencesKey("use_progressive_blur")
    val CARD_BACKGROUND_ALPHA_PERCENT = intPreferencesKey("card_background_alpha_percent")
    val PALETTE_STYLE = stringPreferencesKey("palette_style")
    val USE_COLOR_SPEC_2025 = booleanPreferencesKey("use_color_spec_2025")

    fun isRuntimeShaderBlurSupported(): Boolean {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    }

    fun isFloatingGlassBottomBarBlurSupported(): Boolean = isRuntimeShaderBlurSupported()

    fun defaultSettings(): ThemeSettings {
        val supportsRuntimeShader = isRuntimeShaderBlurSupported()
        return ThemeSettings(
            backgroundImageUri = "",
            backgroundBlurRadiusDp = DEFAULT_BG_BLUR_RADIUS_DP,
            backgroundDimAlphaPercent = DEFAULT_BG_DIM_ALPHA_PERCENT,
            useMonet = false,
            customColor = DEFAULT_CUSTOM_COLOR,
            themeMode = ThemeMode.SYSTEM,
            bottomBarStyle = BottomBarStyle.COUI_FLOATING,
            useFloatingGlassBottomBarBlur = supportsRuntimeShader,
            useCouiMaterialEffect = supportsRuntimeShader,
            useTopBarBlur = true,
            useProgressiveBlur = false,
            cardBackgroundAlphaPercent = DEFAULT_CARD_BACKGROUND_ALPHA_PERCENT,
            paletteStyle = DEFAULT_PALETTE_STYLE,
            useColorSpec2025 = true,
        )
    }

    fun getThemeFlow(context: Context) = context.dataStore.data.map { prefs ->
        val supportsRuntimeShader = isRuntimeShaderBlurSupported()
        ThemeSettings(
            backgroundImageUri = prefs[BG_IMAGE_URI] ?: "",
            backgroundBlurRadiusDp = (prefs[BG_BLUR_RADIUS_DP] ?: DEFAULT_BG_BLUR_RADIUS_DP)
                .coerceIn(BG_BLUR_RADIUS_MIN, BG_BLUR_RADIUS_MAX),
            backgroundDimAlphaPercent = (prefs[BG_DIM_ALPHA_PERCENT] ?: DEFAULT_BG_DIM_ALPHA_PERCENT)
                .coerceIn(BG_DIM_ALPHA_MIN, BG_DIM_ALPHA_MAX),
            useMonet = prefs[USE_MONET] ?: false,
            customColor = prefs[CUSTOM_COLOR] ?: DEFAULT_CUSTOM_COLOR,
            themeMode = ThemeMode.fromValue(prefs[THEME_MODE] ?: ThemeMode.SYSTEM.value),
            bottomBarStyle = BottomBarStyle.fromValue(prefs[BOTTOM_BAR_STYLE] ?: BottomBarStyle.COUI_FLOATING.value),
            useFloatingGlassBottomBarBlur = prefs[USE_FLOATING_GLASS_BOTTOM_BAR_BLUR] ?: supportsRuntimeShader,
            useCouiMaterialEffect = prefs[USE_COUI_MATERIAL_EFFECT] ?: supportsRuntimeShader,
            useTopBarBlur = prefs[USE_TOP_BAR_BLUR] ?: true,
            useProgressiveBlur = prefs[USE_PROGRESSIVE_BLUR] ?: false,
            cardBackgroundAlphaPercent = (prefs[CARD_BACKGROUND_ALPHA_PERCENT] ?: DEFAULT_CARD_BACKGROUND_ALPHA_PERCENT)
                .coerceIn(CARD_BACKGROUND_ALPHA_MIN, CARD_BACKGROUND_ALPHA_MAX),
            paletteStyle = prefs[PALETTE_STYLE] ?: DEFAULT_PALETTE_STYLE,
            useColorSpec2025 = prefs[USE_COLOR_SPEC_2025] ?: true,
        )
    }
}
