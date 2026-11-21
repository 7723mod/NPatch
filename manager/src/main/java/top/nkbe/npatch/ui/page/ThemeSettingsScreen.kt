package top.nkbe.npatch.ui.page

import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BlurCircular
import androidx.compose.material.icons.outlined.BlurOn
import androidx.compose.material.icons.outlined.Brightness6
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.SettingsBrightness
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.edit
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.COUIScrollBehavior
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.IconButton
import io.github.suqi8.coui.kmp.basic.Slider
import io.github.suqi8.coui.kmp.basic.SmallTitle
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.blur.layerBackdrop
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Back
import io.github.suqi8.coui.kmp.preference.SwitchPreference
import io.github.suqi8.coui.kmp.preference.WindowDropdownPreference
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.utils.overScrollVertical
import io.github.suqi8.coui.kmp.utils.scrollEndHaptic
import kotlinx.coroutines.launch
import top.nkbe.npatch.R
import top.nkbe.npatch.config.BG_BLUR_RADIUS_MAX
import top.nkbe.npatch.config.BG_BLUR_RADIUS_MIN
import top.nkbe.npatch.config.BG_DIM_ALPHA_MAX
import top.nkbe.npatch.config.BG_DIM_ALPHA_MIN
import top.nkbe.npatch.config.BottomBarStyle
import top.nkbe.npatch.config.CARD_BACKGROUND_ALPHA_MAX
import top.nkbe.npatch.config.CARD_BACKGROUND_ALPHA_MIN
import top.nkbe.npatch.config.DEFAULT_CUSTOM_COLOR
import top.nkbe.npatch.config.ThemeConfig
import top.nkbe.npatch.config.ThemeMode
import top.nkbe.npatch.config.dataStore
import top.nkbe.npatch.ui.component.NPatchScaffold
import top.nkbe.npatch.ui.component.NPatchTopAppBar
import top.nkbe.npatch.ui.util.BackgroundImageStorage
import top.nkbe.npatch.ui.util.LocalSnackbarHost
import top.nkbe.npatch.ui.util.ProvidePageMaterialBlur
import top.nkbe.npatch.ui.util.backgroundAwareCardColors
import top.nkbe.npatch.ui.util.rememberBlurBackdrop
import kotlin.math.roundToInt

private const val TAG = "ThemeSettingsScreen"

@Composable
fun ThemeSettingsScreen(
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scrollBehavior = COUIScrollBehavior()
    val backdrop = rememberBlurBackdrop(enableBlur = true, allowMaterialCapture = true)
    val snackbarHost = LocalSnackbarHost.current
    val unknownErrorText = stringResource(R.string.error_unknown)
    val supportsRuntimeShader = ThemeConfig.isRuntimeShaderBlurSupported()

    val themeState by ThemeConfig.getThemeFlow(context).collectAsState(
        initial = ThemeConfig.defaultSettings()
    )

    val bgImageUri = themeState.backgroundImageUri
    val useMonet = themeState.useMonet
    val customColor = themeState.customColor
    val paletteStyle = themeState.paletteStyle
    val useColorSpec2025 = themeState.useColorSpec2025
    val bottomBarStyle = themeState.bottomBarStyle
    val useFloatingGlassBottomBarBlur = themeState.useFloatingGlassBottomBarBlur
    val useCouiMaterialEffect = themeState.useCouiMaterialEffect
    val useTopBarBlur = themeState.useTopBarBlur
    val useProgressiveBlur = themeState.useProgressiveBlur

    var bgBlurSlider by remember(themeState.backgroundBlurRadiusDp) {
        mutableFloatStateOf(themeState.backgroundBlurRadiusDp.toFloat())
    }
    var bgDimSlider by remember(themeState.backgroundDimAlphaPercent) {
        mutableFloatStateOf(themeState.backgroundDimAlphaPercent.toFloat())
    }
    var cardAlphaSlider by remember(themeState.cardBackgroundAlphaPercent) {
        mutableFloatStateOf(themeState.cardBackgroundAlphaPercent.toFloat())
    }

    val paletteScrollState = rememberScrollState()

    val themeModeItems = listOf(
        stringResource(R.string.settings_theme_mode_system),
        stringResource(R.string.settings_theme_mode_light),
        stringResource(R.string.settings_theme_mode_dark),
    )
    val themeModeIndex = when (themeState.themeMode) {
        ThemeMode.SYSTEM -> 0
        ThemeMode.LIGHT -> 1
        ThemeMode.DARK -> 2
    }

    val paletteStyleOptions = remember {
        listOf(
            "TonalSpot", "Neutral", "Vibrant", "Expressive",
            "Rainbow", "FruitSalad", "Monochrome", "Fidelity", "Content",
        )
    }
    val paletteStyleIndex = paletteStyleOptions.indexOf(paletteStyle).let { if (it < 0) 0 else it }

    val bottomBarStyleItems = listOf(
        stringResource(R.string.settings_bottom_bar_style_classic),
        stringResource(R.string.settings_bottom_bar_style_coui_floating),
        stringResource(R.string.settings_bottom_bar_style_liquid_glass),
    )
    val bottomBarStyleIndex = when (bottomBarStyle) {
        BottomBarStyle.CLASSIC -> 0
        BottomBarStyle.COUI_FLOATING -> 1
        BottomBarStyle.LIQUID_GLASS -> 2
    }

    val imagePickerLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            runCatching {
                BackgroundImageStorage.persistFromUri(context, uri)
            }.onSuccess { storedPath ->
                context.dataStore.edit { prefs -> prefs[ThemeConfig.BG_IMAGE_URI] = storedPath }
            }.onFailure { throwable ->
                Log.e(TAG, "Failed to persist background image", throwable)
                snackbarHost.showSnackbar(unknownErrorText)
            }
        }
    }

    ProvidePageMaterialBlur(backdrop) {
        NPatchScaffold(
            topBar = {
                NPatchTopAppBar(
                    title = stringResource(R.string.settings_appearance_theme),
                    scrollBehavior = scrollBehavior,
                    backdrop = backdrop,
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            val layoutDirection = LocalLayoutDirection.current
                            Icon(
                                modifier = Modifier.graphicsLayer {
                                    if (layoutDirection == LayoutDirection.Rtl) scaleX = -1f
                                },
                                imageVector = COUIIcons.Back,
                                contentDescription = stringResource(R.string.nav_back),
                                tint = COUITheme.colorScheme.labelPrimary,
                            )
                        }
                    },
                )
            },
        ) { innerPadding ->
            Box(modifier = if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .scrollEndHaptic()
                        .overScrollVertical()
                        .nestedScroll(scrollBehavior.nestedScrollConnection),
                    contentPadding = PaddingValues(
                        top = innerPadding.calculateTopPadding() + 12.dp,
                        bottom = innerPadding.calculateBottomPadding() + 24.dp,
                        start = 12.dp,
                        end = 12.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    overscrollEffect = null,
                ) {
                    item(key = "color") {
                        Column {
                            SmallTitle(text = stringResource(R.string.settings_theme_section_color))
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                colors = backgroundAwareCardColors(),
                            ) {
                                WindowDropdownPreference(
                                    title = stringResource(R.string.settings_theme_mode),
                                    items = themeModeItems,
                                    selectedIndex = themeModeIndex,
                                    startAction = { ThemeSettingIcon(Icons.Outlined.SettingsBrightness) },
                                    onSelectedIndexChange = { index ->
                                        val mode = when (index) {
                                            1 -> ThemeMode.LIGHT
                                            2 -> ThemeMode.DARK
                                            else -> ThemeMode.SYSTEM
                                        }
                                        scope.launch {
                                            context.dataStore.edit { it[ThemeConfig.THEME_MODE] = mode.value }
                                        }
                                    },
                                )

                                SwitchPreference(
                                    title = stringResource(R.string.settings_monet_dynamic_color),
                                    summary = stringResource(R.string.settings_monet_dynamic_color_summary),
                                    checked = useMonet,
                                    startAction = { ThemeSettingIcon(Icons.Outlined.Palette) },
                                    onCheckedChange = { isChecked ->
                                        scope.launch { context.dataStore.edit { it[ThemeConfig.USE_MONET] = isChecked } }
                                    },
                                )

                                AnimatedVisibility(visible = !useMonet) {
                                    Column {
                                        Text(
                                            text = stringResource(R.string.settings_builtin_theme_color),
                                            style = COUITheme.textStyles.bodyM,
                                            color = COUITheme.colorScheme.labelSecondaryVariant,
                                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                                        )
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .horizontalScroll(paletteScrollState)
                                                .padding(horizontal = 20.dp, vertical = 12.dp)
                                                .padding(bottom = 8.dp),
                                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                                        ) {
                                            val colorPalettes = listOf(
                                                DEFAULT_CUSTOM_COLOR to stringResource(R.string.settings_color_cherry_blossom),
                                                0xFF007AFF to stringResource(R.string.settings_color_default_blue),
                                                0xFF34C759 to stringResource(R.string.settings_color_fresh_green),
                                                0xFFAF52DE to stringResource(R.string.settings_color_elegant_purple),
                                                0xFFFF9500 to stringResource(R.string.settings_color_vibrant_orange),
                                                0xFF00BCD4 to stringResource(R.string.settings_color_cyan),
                                                0xFF81C784 to stringResource(R.string.settings_color_mint_green),
                                                0xFFF06292 to stringResource(R.string.settings_color_pink),
                                                0xFFD81B60 to stringResource(R.string.settings_color_deep_pink),
                                                0xFF64B5F6 to stringResource(R.string.settings_color_ice_blue),
                                                0xFFE91E63 to stringResource(R.string.settings_color_rose),
                                            )

                                            colorPalettes.forEach { (colorHex, colorName) ->
                                                val isSwatchSelected = customColor == colorHex.toInt()
                                                Column(
                                                    horizontalAlignment = Alignment.CenterHorizontally,
                                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                                    modifier = Modifier
                                                        .width(74.dp)
                                                        .clip(RoundedCornerShape(12.dp))
                                                        .clickable {
                                                            scope.launch {
                                                                context.dataStore.edit {
                                                                    it[ThemeConfig.CUSTOM_COLOR] = colorHex.toInt()
                                                                }
                                                            }
                                                        }
                                                        .semantics(mergeDescendants = true) {
                                                            role = Role.RadioButton
                                                            selected = isSwatchSelected
                                                            contentDescription = colorName
                                                        },
                                                ) {
                                                    Box(
                                                        modifier = Modifier
                                                            .size(46.dp)
                                                            .clip(CircleShape)
                                                            .background(Color(colorHex.toInt())),
                                                        contentAlignment = Alignment.Center,
                                                    ) {
                                                        if (isSwatchSelected) {
                                                            Icon(
                                                                imageVector = Icons.Outlined.Check,
                                                                contentDescription = null,
                                                                tint = Color.White,
                                                                modifier = Modifier.size(24.dp),
                                                            )
                                                        }
                                                    }
                                                    Text(
                                                        text = colorName,
                                                        style = COUITheme.textStyles.bodyS,
                                                        color = COUITheme.colorScheme.labelSecondaryVariant,
                                                        textAlign = TextAlign.Center,
                                                        maxLines = 2,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }

                                WindowDropdownPreference(
                                    title = stringResource(R.string.settings_palette_style),
                                    items = paletteStyleOptions,
                                    selectedIndex = paletteStyleIndex,
                                    startAction = { ThemeSettingIcon(Icons.Outlined.Palette) },
                                    onSelectedIndexChange = { index ->
                                        scope.launch {
                                            context.dataStore.edit { it[ThemeConfig.PALETTE_STYLE] = paletteStyleOptions[index] }
                                        }
                                    },
                                )

                                SwitchPreference(
                                    title = stringResource(R.string.settings_color_spec_2025),
                                    summary = stringResource(R.string.settings_color_spec_2025_summary),
                                    checked = useColorSpec2025,
                                    startAction = { ThemeSettingIcon(Icons.Outlined.Palette) },
                                    onCheckedChange = { isChecked ->
                                        scope.launch { context.dataStore.edit { it[ThemeConfig.USE_COLOR_SPEC_2025] = isChecked } }
                                    },
                                )
                            }
                        }
                    }

                    item(key = "navigation") {
                        Column {
                            SmallTitle(text = stringResource(R.string.settings_theme_section_navigation))
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                colors = backgroundAwareCardColors(),
                            ) {
                                WindowDropdownPreference(
                                    title = stringResource(R.string.settings_bottom_bar_style),
                                    items = bottomBarStyleItems,
                                    selectedIndex = bottomBarStyleIndex,
                                    startAction = { ThemeSettingIcon(Icons.Outlined.Dashboard) },
                                    onSelectedIndexChange = { index ->
                                        val style = when (index) {
                                            1 -> BottomBarStyle.COUI_FLOATING
                                            2 -> BottomBarStyle.LIQUID_GLASS
                                            else -> BottomBarStyle.CLASSIC
                                        }
                                        scope.launch {
                                            context.dataStore.edit { it[ThemeConfig.BOTTOM_BAR_STYLE] = style.value }
                                        }
                                    },
                                )

                                AnimatedVisibility(visible = bottomBarStyle == BottomBarStyle.LIQUID_GLASS) {
                                    SwitchPreference(
                                        title = stringResource(R.string.settings_floating_glass_bottom_bar_blur),
                                        summary = stringResource(R.string.settings_floating_glass_bottom_bar_blur_summary),
                                        checked = useFloatingGlassBottomBarBlur && supportsRuntimeShader,
                                        enabled = supportsRuntimeShader,
                                        startAction = { ThemeSettingIcon(Icons.Outlined.BlurCircular) },
                                        onCheckedChange = { isChecked ->
                                            scope.launch {
                                                context.dataStore.edit {
                                                    it[ThemeConfig.USE_FLOATING_GLASS_BOTTOM_BAR_BLUR] = isChecked
                                                }
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }

                    item(key = "effects") {
                        Column {
                            SmallTitle(text = stringResource(R.string.settings_theme_section_effects))
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                colors = backgroundAwareCardColors(),
                            ) {
                                SwitchPreference(
                                    title = stringResource(R.string.settings_coui_material_effect),
                                    summary = stringResource(R.string.settings_coui_material_effect_summary),
                                    checked = useCouiMaterialEffect && supportsRuntimeShader,
                                    enabled = supportsRuntimeShader,
                                    startAction = { ThemeSettingIcon(Icons.Outlined.AutoAwesome) },
                                    onCheckedChange = { isChecked ->
                                        scope.launch {
                                            context.dataStore.edit { it[ThemeConfig.USE_COUI_MATERIAL_EFFECT] = isChecked }
                                        }
                                    },
                                )

                                SwitchPreference(
                                    title = stringResource(R.string.settings_top_bar_blur),
                                    summary = stringResource(R.string.settings_top_bar_blur_summary),
                                    checked = useTopBarBlur,
                                    startAction = { ThemeSettingIcon(Icons.Outlined.BlurOn) },
                                    onCheckedChange = { isChecked ->
                                        scope.launch {
                                            context.dataStore.edit { it[ThemeConfig.USE_TOP_BAR_BLUR] = isChecked }
                                        }
                                    },
                                )

                                AnimatedVisibility(visible = useTopBarBlur) {
                                    SwitchPreference(
                                        title = stringResource(R.string.settings_progressive_blur),
                                        summary = stringResource(R.string.settings_progressive_blur_summary),
                                        checked = useProgressiveBlur && supportsRuntimeShader,
                                        enabled = supportsRuntimeShader,
                                        startAction = { ThemeSettingIcon(Icons.Outlined.BlurCircular) },
                                        onCheckedChange = { isChecked ->
                                            scope.launch {
                                                context.dataStore.edit { it[ThemeConfig.USE_PROGRESSIVE_BLUR] = isChecked }
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }

                    item(key = "background") {
                        Column {
                            SmallTitle(text = stringResource(R.string.settings_theme_section_background))
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                colors = backgroundAwareCardColors(),
                            ) {
                                BasicComponent(
                                    modifier = Modifier,
                                    title = stringResource(R.string.settings_custom_background_image),
                                    startAction = { ThemeSettingIcon(Icons.Outlined.Image) },
                                    endActions = {
                                        if (bgImageUri.isNotEmpty()) {
                                            Box(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .clickable(role = Role.Button) {
                                                        scope.launch {
                                                            BackgroundImageStorage.clear(context)
                                                            context.dataStore.edit { it[ThemeConfig.BG_IMAGE_URI] = "" }
                                                        }
                                                    }
                                                    .background(COUITheme.colorScheme.error.copy(alpha = 0.1f))
                                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                            ) {
                                                Text(
                                                    text = stringResource(R.string.settings_clear),
                                                    color = COUITheme.colorScheme.error,
                                                    style = COUITheme.textStyles.bodyM,
                                                )
                                            }
                                        }
                                    },
                                    onClick = { imagePickerLauncher.launch(arrayOf("image/*")) },
                                )

                                ThemeSliderItem(
                                    icon = Icons.Outlined.BlurOn,
                                    title = stringResource(R.string.settings_background_blur_radius),
                                    summary = stringResource(R.string.settings_background_blur_radius_summary),
                                    valueLabel = "${bgBlurSlider.roundToInt()}dp",
                                    value = bgBlurSlider,
                                    valueRange = BG_BLUR_RADIUS_MIN.toFloat()..BG_BLUR_RADIUS_MAX.toFloat(),
                                    steps = BG_BLUR_RADIUS_MAX - BG_BLUR_RADIUS_MIN - 1,
                                    onValueChange = { value ->
                                        bgBlurSlider = value.roundToInt()
                                            .coerceIn(BG_BLUR_RADIUS_MIN, BG_BLUR_RADIUS_MAX)
                                            .toFloat()
                                    },
                                    onValueChangeFinished = {
                                        val dpValue = bgBlurSlider.roundToInt()
                                            .coerceIn(BG_BLUR_RADIUS_MIN, BG_BLUR_RADIUS_MAX)
                                        scope.launch {
                                            context.dataStore.edit { it[ThemeConfig.BG_BLUR_RADIUS_DP] = dpValue }
                                        }
                                    },
                                )

                                ThemeSliderItem(
                                    icon = Icons.Outlined.Brightness6,
                                    title = stringResource(R.string.settings_background_dim_alpha),
                                    summary = stringResource(R.string.settings_background_dim_alpha_summary),
                                    valueLabel = "${bgDimSlider.roundToInt()}%",
                                    value = bgDimSlider,
                                    valueRange = BG_DIM_ALPHA_MIN.toFloat()..BG_DIM_ALPHA_MAX.toFloat(),
                                    steps = BG_DIM_ALPHA_MAX - BG_DIM_ALPHA_MIN - 1,
                                    onValueChange = { value ->
                                        bgDimSlider = value.roundToInt()
                                            .coerceIn(BG_DIM_ALPHA_MIN, BG_DIM_ALPHA_MAX)
                                            .toFloat()
                                    },
                                    onValueChangeFinished = {
                                        val percent = bgDimSlider.roundToInt()
                                            .coerceIn(BG_DIM_ALPHA_MIN, BG_DIM_ALPHA_MAX)
                                        scope.launch {
                                            context.dataStore.edit { it[ThemeConfig.BG_DIM_ALPHA_PERCENT] = percent }
                                        }
                                    },
                                )

                                ThemeSliderItem(
                                    icon = Icons.Outlined.Layers,
                                    title = stringResource(R.string.settings_card_background_alpha),
                                    summary = stringResource(R.string.settings_card_background_alpha_summary),
                                    valueLabel = "${cardAlphaSlider.roundToInt()}%",
                                    value = cardAlphaSlider,
                                    valueRange = CARD_BACKGROUND_ALPHA_MIN.toFloat()..CARD_BACKGROUND_ALPHA_MAX.toFloat(),
                                    steps = CARD_BACKGROUND_ALPHA_MAX - CARD_BACKGROUND_ALPHA_MIN - 1,
                                    onValueChange = { value ->
                                        cardAlphaSlider = value.roundToInt()
                                            .coerceIn(CARD_BACKGROUND_ALPHA_MIN, CARD_BACKGROUND_ALPHA_MAX)
                                            .toFloat()
                                    },
                                    onValueChangeFinished = {
                                        val percent = cardAlphaSlider.roundToInt()
                                            .coerceIn(CARD_BACKGROUND_ALPHA_MIN, CARD_BACKGROUND_ALPHA_MAX)
                                        scope.launch {
                                            context.dataStore.edit { it[ThemeConfig.CARD_BACKGROUND_ALPHA_PERCENT] = percent }
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ThemeSliderItem(
    icon: ImageVector,
    title: String,
    summary: String,
    valueLabel: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ThemeSettingIcon(icon)
            Spacer(Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = COUITheme.textStyles.bodyXL,
                    color = COUITheme.colorScheme.labelPrimary,
                )
                Text(
                    text = summary,
                    style = COUITheme.textStyles.bodyM,
                    color = COUITheme.colorScheme.labelSecondaryVariant,
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(
                text = valueLabel,
                style = COUITheme.textStyles.bodyM,
                color = COUITheme.colorScheme.labelSecondaryVariant,
            )
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            steps = steps,
            onValueChangeFinished = onValueChangeFinished,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp),
        )
    }
}

@Composable
private fun ThemeSettingIcon(imageVector: ImageVector) {
    Box(
        modifier = Modifier.size(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = imageVector,
            contentDescription = null,
            modifier = Modifier.fillMaxSize(),
            tint = COUITheme.colorScheme.labelPrimary,
        )
    }
}
