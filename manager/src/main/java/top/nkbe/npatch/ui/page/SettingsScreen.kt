package top.nkbe.npatch.ui.page

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Person
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.COUIScrollBehavior
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.SmallTitle
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.basic.TextField
import io.github.suqi8.coui.kmp.basic.TextFieldMode
import io.github.suqi8.coui.kmp.blur.layerBackdrop
import io.github.suqi8.coui.kmp.preference.ArrowPreference
import io.github.suqi8.coui.kmp.preference.WindowDropdownPreference
import io.github.suqi8.coui.kmp.preference.SwitchPreference
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.utils.overScrollVertical
import io.github.suqi8.coui.kmp.utils.scrollEndHaptic
import kotlinx.coroutines.launch
import top.nkbe.npatch.LSPApplication
import top.nkbe.npatch.R
import top.nkbe.npatch.config.Configs
import top.nkbe.npatch.config.KeystorePreset
import top.nkbe.npatch.config.MyKeyStore
import top.nkbe.npatch.install.InstallNotificationHelper
import top.nkbe.npatch.install.ThirdPartyPackageInstaller
import top.nkbe.npatch.manager.ManagerCacheCleaner
import top.nkbe.npatch.manager.ManagerLogger
import top.nkbe.npatch.network.DnsProvider
import top.nkbe.npatch.network.NetworkDns
import top.nkbe.npatch.service.KeepAliveService
import top.nkbe.npatch.ui.activity.MainActivity
import top.nkbe.npatch.ui.component.DialogButtonBar
import top.nkbe.npatch.ui.component.DialogButtonBarAction
import top.nkbe.npatch.ui.component.NPatchDialog
import top.nkbe.npatch.ui.component.NPatchScaffold
import top.nkbe.npatch.ui.component.NPatchTopAppBar
import top.nkbe.npatch.ui.util.LocalFloatingBottomBarPadding
import top.nkbe.npatch.ui.util.LocalSnackbarHost
import top.nkbe.npatch.ui.util.backgroundAwareCardColors
import top.nkbe.npatch.ui.util.rememberBlurBackdrop
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore

private const val TAG = "SettingsScreen"

@Composable
fun SettingsScreen() {
    val navigator = LocalNavigator.current
    val scrollBehavior = COUIScrollBehavior()
    val backdrop = rememberBlurBackdrop(enableBlur = true)
    val floatingBottomBarPadding = LocalFloatingBottomBarPadding.current
    val bottomContentPadding = 24.dp + floatingBottomBarPadding
    NPatchScaffold(
        topBar = {
            NPatchTopAppBar(
                title = stringResource(R.string.screen_settings),
                scrollBehavior = scrollBehavior,
                backdrop = backdrop,
            )
        }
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
                    bottom = innerPadding.calculateBottomPadding() + bottomContentPadding,
                    start = 12.dp,
                    end = 12.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                overscrollEffect = null,
            ) {
                item(key = "appearance") {
                    Column {
                        SmallTitle(text = stringResource(R.string.settings_appearance_theme))
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = backgroundAwareCardColors(),
                        ) {
                            ArrowPreference(
                                title = stringResource(R.string.settings_appearance_theme),
                                summary = stringResource(R.string.settings_appearance_theme_summary),
                                startAction = { SettingsStartIcon(Icons.Outlined.Palette) },
                                onClick = { navigator.push(Route.ThemeSettings) },
                            )
                        }
                    }
                }

                item(key = "installation") {
                    Column {
                        SmallTitle(text = stringResource(R.string.settings_installation_category))
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = backgroundAwareCardColors(),
                        ) {
                            InstallationSettings()
                        }
                    }
                }

                item(key = "network") {
                    Column {
                        SmallTitle(text = stringResource(R.string.settings_network))
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = backgroundAwareCardColors(),
                        ) {
                            DnsPreference()
                        }
                    }
                }

                item(key = "other") {
                    Column {
                        SmallTitle(text = stringResource(R.string.settings_other_settings))
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = backgroundAwareCardColors(),
                        ) {
                            LanguagePreference()
                            KeyStore()
                            KeepAlivePreference()
                            DetailPatchLogs()
                            OutputFullLog()
                            WelcomeGuide()
                            StorageDirectory()
                            ClearManagerCache()
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DnsPreference() {
    val providers = DnsProvider.entries
    val labels = listOf(
        stringResource(R.string.settings_dns_tencent),
        stringResource(R.string.settings_dns_google),
        stringResource(R.string.settings_dns_cloudflare),
        stringResource(R.string.settings_dns_system),
        stringResource(R.string.settings_dns_custom),
    )
    var selectedProvider by remember { mutableStateOf(NetworkDns.selectedProvider()) }
    var showCustomDialog by remember { mutableStateOf(false) }

    WindowDropdownPreference(
        title = stringResource(R.string.settings_dns),
        summary = stringResource(R.string.settings_dns_summary),
        items = labels,
        selectedIndex = providers.indexOf(selectedProvider),
        startAction = { SettingsStartIcon(Icons.Outlined.Language) },
        onSelectedIndexChange = { index ->
            val provider = providers[index]
            if (provider == DnsProvider.CUSTOM) {
                showCustomDialog = true
            } else {
                NetworkDns.setProvider(provider)
                selectedProvider = provider
            }
        }
    )

    var customUrl by rememberSaveable { mutableStateOf(NetworkDns.customUrl()) }
    var invalidUrl by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(showCustomDialog) {
        if (showCustomDialog) {
            customUrl = NetworkDns.customUrl()
            invalidUrl = false
        }
    }

    NPatchDialog(
        title = stringResource(R.string.settings_dns_custom),
        show = showCustomDialog,
        onDismissRequest = { showCustomDialog = false },
    ) {
        Text(
            text = stringResource(
                if (invalidUrl) R.string.settings_dns_custom_invalid
                else R.string.settings_dns_custom_summary
            ),
            color = if (invalidUrl) COUITheme.colorScheme.error
            else COUITheme.colorScheme.labelSecondaryVariant,
            style = COUITheme.textStyles.bodyM,
            modifier = Modifier.padding(bottom = 12.dp),
        )
        TextField(
            value = customUrl,
            onValueChange = {
                customUrl = it
                invalidUrl = false
            },
            label = stringResource(R.string.settings_dns_custom_url),
            backgroundMode = TextFieldMode.Rectangle,
            isError = invalidUrl,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(16.dp))
        DialogButtonBar(
            negative = DialogButtonBarAction(
                text = stringResource(android.R.string.cancel),
                onClick = { showCustomDialog = false }
            ),
            positive = DialogButtonBarAction(
                text = stringResource(android.R.string.ok),
                onClick = {
                    if (NetworkDns.setCustomUrl(customUrl)) {
                        selectedProvider = DnsProvider.CUSTOM
                        showCustomDialog = false
                    } else {
                        invalidUrl = true
                    }
                }
            )
        )
    }
}

@Composable
fun InstallationSettings() {
    val context = LocalContext.current
    var installNotificationEnabled by remember { mutableStateOf(Configs.installNotificationEnabled) }
    var installAllUsers by remember { mutableStateOf(Configs.installAllUsers) }
    var thirdPartyInstallerPackage by remember { mutableStateOf(Configs.thirdPartyInstallerPackage) }
    var showInstallerDialog by remember { mutableStateOf(false) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        Configs.installNotificationEnabled = isGranted
        installNotificationEnabled = isGranted
    }

    SwitchPreference(
        title = stringResource(R.string.settings_install_notification),
        summary = stringResource(R.string.settings_install_notification_summary),
        checked = installNotificationEnabled,
        onCheckedChange = { enable ->
            if (enable && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !InstallNotificationHelper.hasNotificationPermission(context)) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                Configs.installNotificationEnabled = enable
                installNotificationEnabled = enable
            }
        },
        startAction = { SettingsStartIcon(Icons.Outlined.ArrowUpward) },
    )

    SwitchPreference(
        title = stringResource(R.string.settings_install_all_users),
        summary = stringResource(R.string.settings_install_all_users_summary),
        checked = installAllUsers,
        onCheckedChange = {
            Configs.installAllUsers = it
            installAllUsers = it
        },
        startAction = { SettingsStartIcon(Icons.Outlined.Person) },
    )

    val currentInstallerSummary = remember(thirdPartyInstallerPackage) {
        if (thirdPartyInstallerPackage.isBlank()) {
            context.getString(R.string.settings_third_party_installer_system_default)
        } else {
            runCatching {
                val appInfo = context.packageManager.getApplicationInfo(thirdPartyInstallerPackage, 0)
                "${context.packageManager.getApplicationLabel(appInfo)} ($thirdPartyInstallerPackage)"
            }.getOrDefault(thirdPartyInstallerPackage)
        }
    }

    ArrowPreference(
        title = stringResource(R.string.settings_third_party_installer),
        summary = currentInstallerSummary,
        startAction = { SettingsStartIcon(Icons.Outlined.Android) },
        onClick = { showInstallerDialog = true },
    )

    val discoveredInstallers = remember {
        ThirdPartyPackageInstaller.getDiscoveredInstallers(context)
    }
    var customPkgText by rememberSaveable {
        mutableStateOf(
            if (thirdPartyInstallerPackage.isNotBlank() && discoveredInstallers.none { it.packageName == thirdPartyInstallerPackage }) {
                thirdPartyInstallerPackage
            } else {
                ""
            }
        )
    }
    var isCustomError by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(showInstallerDialog) {
        if (showInstallerDialog) {
            customPkgText = if (thirdPartyInstallerPackage.isNotBlank() && discoveredInstallers.none { it.packageName == thirdPartyInstallerPackage }) {
                thirdPartyInstallerPackage
            } else {
                ""
            }
            isCustomError = false
        }
    }

    NPatchDialog(
        title = stringResource(R.string.settings_third_party_installer_dialog_title),
        show = showInstallerDialog,
        onDismissRequest = { showInstallerDialog = false },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
        ) {
            val isDefaultSelected = thirdPartyInstallerPackage.isBlank()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable {
                        Configs.thirdPartyInstallerPackage = ""
                        thirdPartyInstallerPackage = ""
                        showInstallerDialog = false
                    }
                    .padding(vertical = 12.dp, horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.settings_third_party_installer_system_default),
                        style = COUITheme.textStyles.bodyXL,
                    )
                }
                if (isDefaultSelected) {
                    Icon(
                        imageVector = Icons.Outlined.Check,
                        contentDescription = "Selected",
                        tint = COUITheme.colorScheme.primary,
                    )
                }
            }

            discoveredInstallers.forEach { installer ->
                val isSelected = thirdPartyInstallerPackage == installer.packageName
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            Configs.thirdPartyInstallerPackage = installer.packageName
                            thirdPartyInstallerPackage = installer.packageName
                            showInstallerDialog = false
                        }
                        .padding(vertical = 12.dp, horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = installer.label,
                            style = COUITheme.textStyles.bodyXL,
                        )
                        Text(
                            text = installer.packageName,
                            style = COUITheme.textStyles.bodyS,
                            color = COUITheme.colorScheme.labelSecondaryVariant,
                        )
                    }
                    if (isSelected) {
                        Icon(
                            imageVector = Icons.Outlined.Check,
                            contentDescription = "Selected",
                            tint = COUITheme.colorScheme.primary,
                        )
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            Text(
                text = stringResource(R.string.settings_third_party_installer_custom),
                style = COUITheme.textStyles.bodyM,
                color = COUITheme.colorScheme.labelSecondaryVariant,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            )
            TextField(
                value = customPkgText,
                onValueChange = {
                    customPkgText = it.trim()
                    isCustomError = false
                },
                label = stringResource(R.string.settings_third_party_installer_custom_hint),
                backgroundMode = TextFieldMode.Rectangle,
                isError = isCustomError,
                modifier = Modifier.fillMaxWidth(),
            )
            if (isCustomError) {
                Text(
                    text = stringResource(R.string.settings_third_party_installer_invalid_pkg),
                    color = COUITheme.colorScheme.error,
                    style = COUITheme.textStyles.bodyS,
                    modifier = Modifier.padding(top = 4.dp, start = 8.dp),
                )
            }

            Spacer(Modifier.height(16.dp))

            DialogButtonBar(
                negative = DialogButtonBarAction(
                    text = stringResource(android.R.string.cancel),
                    onClick = { showInstallerDialog = false },
                ),
                positive = DialogButtonBarAction(
                    text = stringResource(android.R.string.ok),
                    onClick = {
                        if (customPkgText.isBlank()) {
                            Configs.thirdPartyInstallerPackage = ""
                            thirdPartyInstallerPackage = ""
                            showInstallerDialog = false
                        } else if (ThirdPartyPackageInstaller.isInstallerValid(context, customPkgText)) {
                            Configs.thirdPartyInstallerPackage = customPkgText
                            thirdPartyInstallerPackage = customPkgText
                            showInstallerDialog = false
                        } else {
                            isCustomError = true
                        }
                    },
                ),
            )
        }
    }
}

@Composable
private fun SettingsStartIcon(imageVector: ImageVector) {
    Box(
        modifier = Modifier.size(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = imageVector,
            contentDescription = null,
            modifier = Modifier.fillMaxSize(),
            tint = COUITheme.colorScheme.labelPrimary
        )
    }
}

private val LANGUAGE_ENTRIES = listOf(
    "" to "settings_language_system",
    "en" to "English",
    "zh-CN" to "中文 (简体)",
    "zh-MO" to "中文 (喵喵)",
    "zh-TW" to "中文 (繁體)",
    "zh-HK" to "中文 (香港)",
    "ja" to "日本語",
    "ko" to "한국어",
    "fr" to "Français",
    "de" to "Deutsch",
    "es" to "Español",
    "it" to "Italiano",
    "pt" to "Português",
    "pt-BR" to "Português (Brasil)",
    "ru" to "Русский",
    "ar" to "العربية",
    "tr" to "Türkçe",
    "nl" to "Nederlands",
    "pl" to "Polski",
    "uk" to "Українська",
    "vi" to "Tiếng Việt",
    "th" to "ภาษาไทย",
    "hi" to "हिन्दी",
    "af" to "Afrikaans",
    "bg" to "Български",
    "bn" to "বাংলা",
    "ca" to "Català",
    "cs" to "Čeština",
    "da" to "Dansk",
    "el" to "Ελληνικά",
    "et" to "Eesti",
    "fa" to "فارسی",
    "fi" to "Suomi",
    "hr" to "Hrvatski",
    "hu" to "Magyar",
    "in" to "Bahasa Indonesia",
    "iw" to "עברית",
    "ku" to "Kurdî",
    "lt" to "Lietuvių",
    "no" to "Norsk",
    "ro" to "Română",
    "si" to "සිංහල",
    "sk" to "Slovenčina",
    "sv" to "Svenska",
    "ur" to "اردو",
)

@Composable
fun LanguagePreference() {
    val context = LocalContext.current
    val systemLabel = stringResource(R.string.settings_language_system)
    val languageLabels = remember(systemLabel) {
        LANGUAGE_ENTRIES.map { (_, label) -> if (label == "settings_language_system") systemLabel else label }
    }
    var selectedIndex by remember {
        mutableStateOf(
            LANGUAGE_ENTRIES.indexOfFirst {
                LSPApplication.normalizeLanguageTag(it.first) ==
                    LSPApplication.normalizeLanguageTag(Configs.language)
            }.takeIf { it >= 0 } ?: 0
        )
    }
    WindowDropdownPreference(
        title = stringResource(R.string.settings_language),
        items = languageLabels,
        selectedIndex = selectedIndex,
        startAction = {
            SettingsStartIcon(Icons.Outlined.Language)
        },
        onSelectedIndexChange = { index ->
            selectedIndex = index
            val tag = LSPApplication.normalizeLanguageTag(LANGUAGE_ENTRIES[index].first)
            Configs.language = tag
            val intent = Intent(context, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            (context as? Activity)?.finish()
        }
    )
}

@Composable
private fun KeyStore() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val showDialog = remember { mutableStateOf(false) }
    val currentPreset = Configs.keyStorePreset

    val keyStoreItems = listOf(
        "NPatch",
        "FPA",
        stringResource(R.string.settings_keystore_custom)
    )
    var selectedIndex by remember { mutableStateOf(keyStorePresetIndex(currentPreset)) }
    LaunchedEffect(currentPreset) {
        selectedIndex = keyStorePresetIndex(currentPreset)
    }

    WindowDropdownPreference(
        title = stringResource(R.string.settings_keystore),
        items = keyStoreItems,
        selectedIndex = selectedIndex,
        startAction = {
            SettingsStartIcon(Icons.Outlined.Key)
        },
        onSelectedIndexChange = { index ->
            selectedIndex = index
            if (index == 0) {
                scope.launch { MyKeyStore.reset() }
            } else if (index == 1) {
                scope.launch { MyKeyStore.setBuiltinFpa() }
            } else {
                showDialog.value = true
            }
        }
    )

    if (showDialog.value) {
        var wrongKeystore by rememberSaveable { mutableStateOf(false) }
        var wrongPassword by rememberSaveable { mutableStateOf(false) }
        var wrongAliasName by rememberSaveable { mutableStateOf(false) }
        var wrongAliasPassword by rememberSaveable { mutableStateOf(false) }

        var path by rememberSaveable { mutableStateOf("") }
        var password by rememberSaveable { mutableStateOf("") }
        var alias by rememberSaveable { mutableStateOf("") }
        var aliasPassword by rememberSaveable { mutableStateOf("") }

        val dismissDialog = {
            showDialog.value = false
            selectedIndex = keyStorePresetIndex(Configs.keyStorePreset)
        }

        val launcher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            if (uri == null) return@rememberLauncherForActivityResult
            context.contentResolver.openInputStream(uri).use { input ->
                MyKeyStore.tmpFile.outputStream().use { output ->
                    input?.copyTo(output)
                }
            }
            path = uri.path ?: ""
        }

        val interactionSource = remember { MutableInteractionSource() }
        LaunchedEffect(interactionSource) {
            interactionSource.interactions.collect { interaction ->
                if (interaction is PressInteraction.Release) {
                    launcher.launch("*/*")
                }
            }
        }

        NPatchDialog(
            title = stringResource(R.string.settings_keystore_dialog_title),
            show = showDialog.value,
            onDismissRequest = {
                dismissDialog()
            },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .scrollEndHaptic()
                    .overScrollVertical()
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val wrongText = when {
                    wrongAliasPassword -> stringResource(R.string.settings_keystore_wrong_alias_password)
                    wrongAliasName -> stringResource(R.string.settings_keystore_wrong_alias)
                    wrongPassword -> stringResource(R.string.settings_keystore_wrong_password)
                    wrongKeystore -> stringResource(R.string.settings_keystore_wrong_keystore)
                    else -> null
                }

                Text(
                    modifier = Modifier.padding(bottom = 8.dp),
                    text = wrongText ?: stringResource(R.string.settings_keystore_desc),
                    color = if (wrongText != null) COUITheme.colorScheme.error else COUITheme.colorScheme.labelSecondaryVariant,
                    style = COUITheme.textStyles.bodyM,
                    textAlign = TextAlign.Center
                )

                TextField(
                    value = path,
                    onValueChange = {},
                    label = stringResource(R.string.settings_keystore_file),
                    backgroundMode = TextFieldMode.Rectangle,
                    isError = wrongKeystore,
                    modifier = Modifier.fillMaxWidth(),
                    readOnly = true,
                    interactionSource = interactionSource
                )
                TextField(
                    value = password,
                    onValueChange = { password = it },
                    label = stringResource(R.string.settings_keystore_password),
                    backgroundMode = TextFieldMode.Rectangle,
                    isError = wrongPassword,
                    modifier = Modifier.fillMaxWidth()
                )
                TextField(
                    value = alias,
                    onValueChange = { alias = it },
                    label = stringResource(R.string.settings_keystore_alias),
                    backgroundMode = TextFieldMode.Rectangle,
                    isError = wrongAliasName,
                    modifier = Modifier.fillMaxWidth()
                )
                TextField(
                    value = aliasPassword,
                    onValueChange = { aliasPassword = it },
                    label = stringResource(R.string.settings_keystore_alias_password),
                    backgroundMode = TextFieldMode.Rectangle,
                    isError = wrongAliasPassword,
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(Modifier.height(8.dp))

                DialogButtonBar(
                    negative = DialogButtonBarAction(
                        text = stringResource(android.R.string.cancel),
                        onClick = dismissDialog
                    ),
                    positive = DialogButtonBarAction(
                        text = stringResource(android.R.string.ok),
                        onClick = {
                            wrongKeystore = false
                            wrongPassword = false
                            wrongAliasName = false
                            wrongAliasPassword = false

                            if (path.isEmpty()) {
                                wrongKeystore = true
                                return@DialogButtonBarAction
                            }
                            val keyStore = KeyStore.getInstance("BKS")
                            try {
                                MyKeyStore.tmpFile.inputStream().use { input ->
                                    keyStore.load(input, password.toCharArray())
                                }
                            } catch (e: IOException) {
                                wrongKeystore = true
                                if (e.message == "KeyStore integrity check failed.") {
                                    wrongPassword = true
                                }
                                return@DialogButtonBarAction
                            }
                            if (!keyStore.containsAlias(alias)) {
                                wrongAliasName = true
                                return@DialogButtonBarAction
                            }
                            try {
                                keyStore.getKey(alias, aliasPassword.toCharArray())
                            } catch (e: GeneralSecurityException) {
                                wrongAliasPassword = true
                                return@DialogButtonBarAction
                            }

                            scope.launch { MyKeyStore.setCustom(password, alias, aliasPassword) }
                            showDialog.value = false
                        }
                    )
                )
            }
        }
    }
}

private fun keyStorePresetIndex(preset: KeystorePreset): Int {
    return when (preset) {
        KeystorePreset.NPATCH -> 0
        KeystorePreset.FPA -> 1
        KeystorePreset.CUSTOM -> 2
    }
}

@Composable
private fun KeepAlivePreference() {
    val context = LocalContext.current
    var keepAlive by remember { mutableStateOf(Configs.keepAlive) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) {
            Configs.keepAlive = true
            keepAlive = true
            KeepAliveService.start(context)
        } else {
            Configs.keepAlive = false
            keepAlive = false
            KeepAliveService.stop(context)
        }
    }

    SwitchPreference(
        title = stringResource(R.string.settings_keep_alive),
        summary = stringResource(R.string.settings_keep_alive_summary),
        checked = keepAlive,
        startAction = {
            SettingsStartIcon(Icons.Outlined.NotificationsActive)
        },
        onCheckedChange = { enable ->
            if (enable) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    !InstallNotificationHelper.hasNotificationPermission(context)
                ) {
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    Configs.keepAlive = true
                    keepAlive = true
                    KeepAliveService.start(context)
                }
            } else {
                Configs.keepAlive = false
                keepAlive = false
                KeepAliveService.stop(context)
            }
        }
    )
}

@Composable
private fun DetailPatchLogs() {
    SwitchPreference(
        title = stringResource(R.string.settings_detail_patch_logs),
        startAction = {
            SettingsStartIcon(Icons.Outlined.BugReport)
        },
        checked = Configs.detailPatchLogs,
        onCheckedChange = { Configs.detailPatchLogs = it }
    )
}

@Composable
private fun OutputFullLog() {
    SwitchPreference(
        title = stringResource(R.string.settings_output_full_log),
        summary = stringResource(R.string.settings_output_full_log_summary),
        checked = Configs.outputFullLog,
        startAction = {
            SettingsStartIcon(Icons.Outlined.Description)
        },
        onCheckedChange = {
            Configs.outputFullLog = it
            ManagerLogger.setEnabled(it)
        }
    )
}

@Composable
private fun WelcomeGuide() {
    val navigator = LocalNavigator.current
    ArrowPreference(
        title = stringResource(R.string.settings_view_welcome),
        summary = stringResource(R.string.settings_view_welcome_summary),
        startAction = {
            SettingsStartIcon(Icons.Outlined.Info)
        },
        onClick = { navigator.push(Route.Welcome(reviewMode = true)) }
    )
}

@Composable
fun StorageDirectory() {
    val context = LocalContext.current
    val snackbarHost = LocalSnackbarHost.current
    val scope = rememberCoroutineScope()
    val errorText = stringResource(R.string.patch_select_dir_error)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        try {
            if (it.resultCode == Activity.RESULT_CANCELED) return@rememberLauncherForActivityResult
            val uri = it.data?.data ?: throw IOException("No data")
            val takeFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            context.contentResolver.takePersistableUriPermission(uri, takeFlags)
            Configs.storageDirectory = uri.toString()
            Log.i(TAG, "Storage directory: ${uri.path}")
        } catch (e: Exception) {
            Log.e(TAG, "Error when requesting saving directory", e)
            scope.launch { snackbarHost.showSnackbar(errorText) }
        }
    }
    ArrowPreference(
        title = stringResource(R.string.settings_storage_directory),
        summary = Configs.storageDirectory ?: "no path set",
        startAction = {
            SettingsStartIcon(Icons.Outlined.Folder)
        },
        onClick = { launcher.launch(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)) }
    )
}

@Composable
fun ClearManagerCache() {
    val scope = rememberCoroutineScope()
    val snackbarHost = LocalSnackbarHost.current
    val clearText = stringResource(R.string.settings_manager_cache)
    val summaryText = stringResource(R.string.settings_manager_cache_summary)
    val dialogText = stringResource(R.string.settings_manager_cache_dialog_text)
    val successText = stringResource(R.string.settings_manager_cache_success)
    val failedText = stringResource(R.string.settings_manager_cache_failed)
    val showDialog = remember { mutableStateOf(false) }

    ArrowPreference(
        title = clearText,
        summary = summaryText,
        startAction = {
            SettingsStartIcon(Icons.Outlined.DeleteSweep)
        },
        onClick = { showDialog.value = true }
    )

    NPatchDialog(
        title = clearText,
        summary = dialogText,
        show = showDialog.value,
        onDismissRequest = { showDialog.value = false },
    ) {
        DialogButtonBar(
            negative = DialogButtonBarAction(
                text = stringResource(android.R.string.cancel),
                onClick = { showDialog.value = false }
            ),
            positive = DialogButtonBarAction(
                text = stringResource(android.R.string.ok),
                onClick = {
                    showDialog.value = false
                    scope.launch {
                        runCatching {
                            ManagerCacheCleaner.clear()
                        }.onSuccess {
                            snackbarHost.showSnackbar(successText)
                        }.onFailure {
                            Log.e(TAG, "Failed to clear manager cache", it)
                            snackbarHost.showSnackbar(failedText)
                        }
                    }
                }
            )
        )
    }
}
