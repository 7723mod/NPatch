package top.nkbe.npatch.patch.util

import top.nkbe.nza.sign.GenericSignatureKey
import top.nkbe.nza.sign.SignatureKey
import java.io.IOException
import java.util.Arrays
import java.util.Base64
import java.util.Locale

enum class BuiltinKeystore(
    val id: String,
    val displayName: String,
    val resourcePath: String,
    private val storePasswordToken: String,
    private val aliasToken: String,
    private val keyPasswordToken: String = storePasswordToken,
) {
    NPATCH(
        id = "npatch",
        displayName = "NPatch",
        resourcePath = "npatch/keystores/npatch.key",
        storePasswordToken = "a2hpbm9s",
        aliasToken = "MT8jag==",
    ),
    FPA(
        id = "fpa",
        displayName = "FPA",
        resourcePath = "npatch/keystores/fpa_app.key",
        storePasswordToken = "a2hpbm9sbWI=",
        aliasToken = "Oyoq",
    ),
    LSPATCH(
        id = "lspatch",
        displayName = "LSPatch",
        resourcePath = "npatch/keystores/lspatch.key",
        storePasswordToken = "a2hpbm9s",
        aliasToken = "MT8jag==",
    );

    @Throws(IOException::class)
    fun loadPrivateKey(): KeyStoreHelper.LoadedKey {
        val stream = BuiltinKeystore::class.java.classLoader.getResourceAsStream(resourcePath)
            ?: throw IOException("Built-in keystore not found: $resourcePath")
        val bytes = stream.use { it.readBytes() }
        val storePassword = decodeSecretChars(storePasswordToken)
        val keyPassword = decodeSecretChars(keyPasswordToken)
        try {
            val alias = decodeSecretString(aliasToken)
            return KeyStoreHelper.loadPrivateKey(bytes, storePassword, alias, keyPassword)
        } finally {
            Arrays.fill(storePassword, '\u0000')
            Arrays.fill(keyPassword, '\u0000')
        }
    }

    @Throws(IOException::class)
    fun loadSignatureKey(): SignatureKey {
        val loaded = loadPrivateKey()
        return GenericSignatureKey(loaded.privateKey, loaded.certificateChain)
    }

    companion object {
        private const val SECRET_XOR_KEY = 0x5a
        val DEFAULT: BuiltinKeystore = NPATCH

        fun fromId(value: String?): BuiltinKeystore? {
            val normalized = value?.trim()?.lowercase(Locale.ROOT) ?: return null
            if (normalized.isEmpty()) return null
            return entries.firstOrNull { it.id == normalized }
        }

        fun supportedIds(): String = entries.joinToString(", ") { it.id }

        private fun decodeSecretChars(token: String): CharArray {
            val encoded = Base64.getDecoder().decode(token)
            val decoded = CharArray(encoded.size)
            for (i in encoded.indices) {
                decoded[i] = (encoded[i].toInt() xor SECRET_XOR_KEY).toChar()
            }
            return decoded
        }

        private fun decodeSecretString(token: String): String {
            val decoded = decodeSecretChars(token)
            try {
                return String(decoded)
            } finally {
                Arrays.fill(decoded, '\u0000')
            }
        }
    }
}
