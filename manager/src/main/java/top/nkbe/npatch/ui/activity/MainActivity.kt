package top.nkbe.npatch.ui.activity

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import io.github.suqi8.coui.kmp.basic.SnackbarHostState
import io.github.suqi8.coui.kmp.blur.layerBackdrop
import io.github.suqi8.coui.kmp.blur.rememberLayerBackdrop
import io.github.suqi8.coui.kmp.effect.LocalCOUIMaterialEffectEnabled
import io.github.suqi8.coui.kmp.nav.core.NavDisplay
import io.github.suqi8.coui.kmp.nav.core.NavDisplayEffects
import io.github.suqi8.coui.kmp.nav.core.NavKey
import io.github.suqi8.coui.kmp.nav.core.rememberNavSystemCornerRadius
import io.github.suqi8.coui.kmp.nav.transition.NavSwipeDirection
import io.github.suqi8.coui.kmp.nav.transition.NavTransitions
import io.github.suqi8.coui.kmp.shader.isRenderEffectSupported
import io.github.suqi8.coui.kmp.shader.isRuntimeShaderSupported
import io.github.suqi8.coui.kmp.theme.COUITheme
import nkbe.util.NeoPackageManager
import nkbe.util.ShizukuApi
import top.nkbe.npatch.LSPApplication
import top.nkbe.npatch.R
import top.nkbe.npatch.config.BottomBarStyle
import top.nkbe.npatch.config.Configs
import top.nkbe.npatch.config.ThemeConfig
import top.nkbe.npatch.config.ThemeMode
import top.nkbe.npatch.ui.component.AppUpdateDialog
import top.nkbe.npatch.ui.component.DialogButtonBar
import top.nkbe.npatch.ui.component.DialogButtonBarAction
import top.nkbe.npatch.ui.component.NPatchDialog
import top.nkbe.npatch.ui.page.AboutScreen
import top.nkbe.npatch.ui.page.LocalNavigator
import top.nkbe.npatch.ui.page.MainScreen
import top.nkbe.npatch.ui.page.MainTab
import top.nkbe.npatch.ui.page.Navigator
import top.nkbe.npatch.ui.page.NewPatchScreen
import top.nkbe.npatch.ui.page.Route
import top.nkbe.npatch.ui.page.SelectAppsScreen
import top.nkbe.npatch.ui.page.ThemeSettingsScreen
import top.nkbe.npatch.ui.page.WelcomeScreen
import top.nkbe.npatch.ui.page.manage.AppDetailScreen
import top.nkbe.npatch.ui.theme.LSPTheme
import top.nkbe.npatch.ui.util.BackgroundNavTransition
import top.nkbe.npatch.ui.util.LocalAppBackgroundBackdrop
import top.nkbe.npatch.ui.util.LocalBackgroundImagePath
import top.nkbe.npatch.ui.util.LocalBottomBarStyle
import top.nkbe.npatch.ui.util.LocalCardBackgroundAlpha
import top.nkbe.npatch.ui.util.LocalEnableProgressiveBlur
import top.nkbe.npatch.ui.util.LocalFloatingGlassBottomBarBlur
import top.nkbe.npatch.ui.util.LocalSnackbarHost
import top.nkbe.npatch.ui.util.LocalTopBarBlurEnabled
import kotlin.system.exitProcess

class MainActivity : ComponentActivity() {

    override fun attachBaseContext(newBase: Context) {
        val prefs = newBase.getSharedPreferences("settings", Context.MODE_PRIVATE)
        val language = LSPApplication.normalizeLanguageTag(prefs.getString("language", "") ?: "")
        super.attachBaseContext(LSPApplication.applyLocale(newBase, language))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT
            ) { false },
            navigationBarStyle = SystemBarStyle.auto(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT
            ) { false }
        )

        setContent {
            val systemIsDark = isSystemInDarkTheme()
            val context = LocalContext.current
            val supportsRuntimeShader = ThemeConfig.isRuntimeShaderBlurSupported()

            val themeState by ThemeConfig.getThemeFlow(context).collectAsState(
                initial = ThemeConfig.defaultSettings()
            )
            val isDark = when (themeState.themeMode) {
                ThemeMode.SYSTEM -> systemIsDark
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }

            DisposableEffect(isDark) {
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.auto(
                        android.graphics.Color.TRANSPARENT,
                        android.graphics.Color.TRANSPARENT
                    ) { isDark },
                    navigationBarStyle = SystemBarStyle.auto(
                        android.graphics.Color.TRANSPARENT,
                        android.graphics.Color.TRANSPARENT
                    ) { isDark }
                )
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    window.isNavigationBarContrastEnforced = false
                }
                onDispose {}
            }

            LSPTheme(
                isDarkTheme = isDark,
                useMonet = themeState.useMonet,
                customColor = themeState.customColor,
                paletteStyle = themeState.paletteStyle,
                useColorSpec2025 = themeState.useColorSpec2025,
            ) {
                // Over a custom background, bars and floating surfaces need the wallpaper capture
                // underneath their page capture; without one, the page layer is already opaque so
                // capturing the app background is skipped.
                val needsRuntimeShaderCapture = isRuntimeShaderSupported() && (
                    themeState.useCouiMaterialEffect ||
                        (themeState.bottomBarStyle == BottomBarStyle.LIQUID_GLASS && themeState.useFloatingGlassBottomBarBlur) ||
                        (themeState.useTopBarBlur && themeState.useProgressiveBlur)
                    )
                val needsRenderEffectCapture = isRenderEffectSupported() && themeState.useTopBarBlur
                val captureAppBackground = themeState.backgroundImageUri.isNotEmpty() &&
                    (needsRuntimeShaderCapture || needsRenderEffectCapture)
                val appBackgroundBackdrop = if (captureAppBackground) rememberLayerBackdrop() else null

                CompositionLocalProvider(
                    LocalBackgroundImagePath provides themeState.backgroundImageUri,
                    LocalCardBackgroundAlpha provides (themeState.cardBackgroundAlphaPercent / 100f),
                    LocalBottomBarStyle provides themeState.bottomBarStyle,
                    LocalFloatingGlassBottomBarBlur provides (
                        themeState.useFloatingGlassBottomBarBlur && supportsRuntimeShader
                    ),
                    LocalCOUIMaterialEffectEnabled provides (
                        themeState.useCouiMaterialEffect && supportsRuntimeShader
                    ),
                    LocalTopBarBlurEnabled provides themeState.useTopBarBlur,
                    LocalEnableProgressiveBlur provides themeState.useProgressiveBlur,
                    LocalAppBackgroundBackdrop provides appBackgroundBackdrop,
                ) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .then(
                                    if (appBackgroundBackdrop != null) {
                                        Modifier.layerBackdrop(appBackgroundBackdrop)
                                    } else {
                                        Modifier
                                    }
                                )
                        ) {
                            Crossfade(targetState = themeState.backgroundImageUri, label = "global_background") { path ->
                                if (path.isNotEmpty()) {
                                    AsyncImage(
                                        model = path,
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .then(
                                                if (themeState.backgroundBlurRadiusDp > 0) {
                                                    Modifier.blur(themeState.backgroundBlurRadiusDp.dp)
                                                } else {
                                                    Modifier
                                                }
                                            )
                                    )
                                    if (themeState.backgroundDimAlphaPercent > 0) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .background(Color.Black.copy(alpha = themeState.backgroundDimAlphaPercent / 100f))
                                        )
                                    }
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .background(COUITheme.colorScheme.backgroundWithCard)
                                    )
                                }
                            }
                        }

                        var appListGranted by remember {
                            mutableStateOf(NeoPackageManager.hasRealAppListAccess(context))
                        }

                        DisposableEffect(context) {
                            val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
                                if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                                    appListGranted = NeoPackageManager.hasRealAppListAccess(context)
                                }
                            }
                            val lifecycle = (context as? androidx.lifecycle.LifecycleOwner)?.lifecycle
                            lifecycle?.addObserver(observer)
                            onDispose {
                                lifecycle?.removeObserver(observer)
                            }
                        }

                        val snackbarHostState = remember { SnackbarHostState() }
                        val startRoute = remember {
                            if (Configs.welcomeSeen && (NeoPackageManager.hasRealAppListAccess(context) || ShizukuApi.isReady)) {
                                Route.Main()
                            } else {
                                Route.Welcome()
                            }
                        }
                        val backStack = remember { mutableStateListOf<NavKey>(startRoute) }
                        val navigator = remember { Navigator(backStack) }
                        val startMainRoute = startRoute as? Route.Main
                        var selectedMainTab by rememberSaveable {
                            mutableIntStateOf(startMainRoute?.initialTab ?: MainTab.Home.ordinal)
                        }
                        var selectedManageTab by rememberSaveable {
                            mutableIntStateOf(startMainRoute?.initialManageTab ?: 0)
                        }
                        // 側滑返回手勢（RTL 鏡像方向）。Main/Welcome 是根頁面，不給手勢。
                        val swipeBackDirection = if (LocalLayoutDirection.current == LayoutDirection.Rtl) {
                            NavSwipeDirection.RightToLeft
                        } else {
                            NavSwipeDirection.LeftToRight
                        }

                        val backgroundActive = themeState.backgroundImageUri.isNotEmpty()
                        CompositionLocalProvider(
                            LocalSnackbarHost provides snackbarHostState,
                            LocalNavigator provides navigator
                        ) {
                            NavDisplay(
                                backStack = backStack,
                                onBack = { navigator.pop() },
                                transition = if (backgroundActive) {
                                    BackgroundNavTransition
                                } else {
                                    NavTransitions.COUIDefault
                                },
                                effects = NavDisplayEffects(
                                    enableCornerClip = true,
                                    cornerClipRadius = rememberNavSystemCornerRadius(),
                                    // The dim scrim sits under the top destination even when idle; an
                                    // opaque page hid it, but a transparent one would stay darkened.
                                    dimAmount = if (backgroundActive) 0f else 0.5f,
                                ),
                            ) {
                                entry<Route.Main> {
                                    MainScreen(
                                        navigator = navigator,
                                        selectedTab = selectedMainTab,
                                        selectedManageTab = selectedManageTab,
                                        onSelectedTabChange = { selectedMainTab = it },
                                        onSelectedManageTabChange = { selectedManageTab = it }
                                    )
                                }

                                entry<Route.About>(swipeDismiss = swipeBackDirection) {
                                    AboutScreen(onBack = { navigator.pop() })
                                }

                                entry<Route.ThemeSettings>(swipeDismiss = swipeBackDirection) {
                                    ThemeSettingsScreen(onBack = { navigator.pop() })
                                }

                                entry<Route.Welcome>(swipeDismiss = swipeBackDirection) { route ->
                                    WelcomeScreen(
                                        reviewMode = route.reviewMode,
                                        onFinish = {
                                            backStack.clear()
                                            backStack.add(Route.Main())
                                        },
                                        onReturn = { navigator.pop() }
                                    )
                                }

                                entry<Route.NewPatch>(swipeDismiss = swipeBackDirection) { route ->
                                    NewPatchScreen(id = route.id, data = route.data)
                                }

                                entry<Route.SelectApps>(swipeDismiss = swipeBackDirection) { route ->
                                    SelectAppsScreen(
                                        multiSelect = route.multiSelect,
                                        initialSelected = route.initialSelected
                                    )
                                }

                                entry<Route.AppDetail>(swipeDismiss = swipeBackDirection) { route ->
                                    AppDetailScreen(
                                        packageName = route.packageName,
                                        navigator = navigator,
                                        onBack = { navigator.pop() }
                                    )
                                }
                            }
                        }

                        if (Configs.welcomeSeen && !appListGranted && !ShizukuApi.isReady) {
                            NPatchDialog(
                                title = stringResource(R.string.permission_applist_required_title),
                                summary = stringResource(R.string.permission_applist_required_summary),
                                show = true,
                                onDismissRequest = {},
                            ) {
                                DialogButtonBar(
                                    negative = DialogButtonBarAction(
                                        text = stringResource(R.string.dialog_exit_app),
                                        onClick = {
                                            finishAffinity()
                                            Process.killProcess(Process.myPid())
                                            exitProcess(0)
                                        },
                                    ),
                                    positive = DialogButtonBarAction(
                                        text = stringResource(R.string.dialog_open_settings),
                                        onClick = {
                                            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                                data = Uri.parse("package:$packageName")
                                            }
                                            startActivity(intent)
                                        },
                                    ),
                                )
                            }
                        }

                        AppUpdateDialog()
                    }
                }
            }
        }
    }
}
