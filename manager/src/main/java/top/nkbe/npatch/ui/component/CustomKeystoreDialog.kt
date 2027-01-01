package top.nkbe.npatch.ui.component

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.basic.TextField
import io.github.suqi8.coui.kmp.basic.TextFieldMode
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.utils.overScrollVertical
import io.github.suqi8.coui.kmp.utils.scrollEndHaptic
import top.nkbe.npatch.R
import top.nkbe.npatch.config.KeystorePreset
import top.nkbe.npatch.config.MyKeyStore
import top.nkbe.npatch.patch.util.KeyStoreHelper

@Composable
fun KeystorePreset.localizedLabel(): String {
    return builtin?.displayName ?: stringResource(R.string.settings_keystore_custom)
}

@Composable
fun CustomKeystoreDialog(
    show: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (password: String, alias: String, aliasPassword: String) -> Unit,
) {
    if (!show) return

    val context = LocalContext.current
    var wrongKeystore by rememberSaveable { mutableStateOf(false) }
    var wrongPassword by rememberSaveable { mutableStateOf(false) }
    var wrongAliasName by rememberSaveable { mutableStateOf(false) }
    var wrongAliasPassword by rememberSaveable { mutableStateOf(false) }

    var path by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var alias by rememberSaveable { mutableStateOf("") }
    var aliasPassword by rememberSaveable { mutableStateOf("") }

    LaunchedEffect(show) {
        wrongKeystore = false
        wrongPassword = false
        wrongAliasName = false
        wrongAliasPassword = false
    }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val copied = runCatching {
            val input = context.contentResolver.openInputStream(uri) ?: return@runCatching false
            input.use { src ->
                MyKeyStore.tmpFile.parentFile?.mkdirs()
                MyKeyStore.tmpFile.outputStream().use { dst ->
                    src.copyTo(dst)
                }
            }
            true
        }.getOrDefault(false)
        if (copied) {
            path = uri.path ?: ""
            wrongKeystore = false
        } else {
            wrongKeystore = true
        }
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
        show = show,
        onDismissRequest = onDismiss,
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
                    onClick = onDismiss
                ),
                positive = DialogButtonBarAction(
                    text = stringResource(android.R.string.ok),
                    onClick = {
                        wrongKeystore = false
                        wrongPassword = false
                        wrongAliasName = false
                        wrongAliasPassword = false

                        if (path.isEmpty() || !MyKeyStore.tmpFile.isFile) {
                            wrongKeystore = true
                            return@DialogButtonBarAction
                        }
                        try {
                            KeyStoreHelper.loadPrivateKey(
                                MyKeyStore.tmpFile,
                                password.toCharArray(),
                                alias,
                                aliasPassword.toCharArray(),
                            )
                        } catch (e: KeyStoreHelper.KeyStoreLoadException) {
                            when (e.kind) {
                                KeyStoreHelper.ErrorKind.INVALID_KEYSTORE -> wrongKeystore = true
                                KeyStoreHelper.ErrorKind.WRONG_PASSWORD -> wrongPassword = true
                                KeyStoreHelper.ErrorKind.WRONG_ALIAS -> wrongAliasName = true
                                KeyStoreHelper.ErrorKind.WRONG_ALIAS_PASSWORD -> wrongAliasPassword = true
                            }
                            return@DialogButtonBarAction
                        }

                        onConfirm(password, alias, aliasPassword)
                    }
                )
            )
        }
    }
}
