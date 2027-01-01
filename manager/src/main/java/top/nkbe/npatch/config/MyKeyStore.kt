package top.nkbe.npatch.config

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.nkbe.npatch.lspApp
import top.nkbe.npatch.patch.util.BuiltinKeystore
import java.io.File

enum class KeystorePreset(
    val prefValue: String,
    val builtin: BuiltinKeystore? = null,
) {
    NPATCH("npatch", BuiltinKeystore.NPATCH),
    FPA("fpa", BuiltinKeystore.FPA),
    LSPATCH("lspatch", BuiltinKeystore.LSPATCH),
    CUSTOM("custom", null);

    companion object {
        fun fromPrefValue(value: String?, fallback: KeystorePreset): KeystorePreset {
            return entries.firstOrNull { it.prefValue == value } ?: fallback
        }
    }
}

object MyKeyStore {

    val file = File("${lspApp.filesDir}/keystore.bks")
    val tmpFile = File("${lspApp.filesDir}/keystore.bks.tmp")

    fun isCustomConfigured(): Boolean = Configs.customKeystoreConfigured && file.isFile

    fun selectBuiltin(preset: KeystorePreset) {
        require(preset.builtin != null) { "Not a built-in keystore preset: $preset" }
        Configs.keyStorePreset = preset
    }

    fun selectExistingCustom(): Boolean {
        if (!isCustomConfigured()) {
            return false
        }
        Configs.keyStorePreset = KeystorePreset.CUSTOM
        return true
    }

    suspend fun reset() {
        selectBuiltin(KeystorePreset.NPATCH)
    }

    suspend fun setCustom(
        password: String,
        alias: String,
        aliasPassword: String,
        selectGlobally: Boolean = true,
    ) {
        withContext(Dispatchers.IO) {
            file.parentFile?.mkdirs()
            tmpFile.copyTo(file, overwrite = true)
            tmpFile.delete()
            Configs.keyStorePassword = password
            Configs.keyStoreAlias = alias
            Configs.keyStoreAliasPassword = aliasPassword
            Configs.customKeystoreConfigured = true
            if (selectGlobally) {
                Configs.keyStorePreset = KeystorePreset.CUSTOM
            }
        }
    }
}
