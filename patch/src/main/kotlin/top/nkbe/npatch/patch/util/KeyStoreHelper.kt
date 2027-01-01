package top.nkbe.npatch.patch.util

import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.security.GeneralSecurityException
import java.security.KeyFactory
import java.security.KeyStore
import java.security.KeyStoreException
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.Provider
import java.security.Security
import java.security.UnrecoverableKeyException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Arrays
import java.util.Locale
import javax.crypto.BadPaddingException

/**
 * Loads signing private keys and X.509 certificate chains from JKS, PKCS12, and BKS keystores.
 *
 * Android's runtime does not ship a JKS [KeyStore] provider, so authentic JKS v1/v2 files
 * (magic `0xFEEDFEED`) are parsed directly in pure Kotlin following the OpenJDK JavaKeyStore
 * and KeyProtector specification. PKCS12 (including modern `.jks` files written in PKCS12 format)
 * and BKS files are loaded through the platform [KeyStore] providers.
 */
object KeyStoreHelper {

    init {
        if (Security.getProvider("BC") == null) {
            try {
                val bcClass = Class.forName("org.bouncycastle.jce.provider.BouncyCastleProvider")
                Security.addProvider(bcClass.getConstructor().newInstance() as Provider)
            } catch (_: Throwable) {
                // On Android, BouncyCastle is already provided by the platform.
            }
        }
    }

    private const val JKS_MAGIC = 0xFEEDFEED.toInt()
    private const val JKS_TAG_PRIVATE_KEY = 1
    private const val JKS_TAG_TRUSTED_CERT = 2
    private const val SHA1_LEN = 20
    private val JKS_WHITENER = "Mighty Aphrodite".toByteArray(StandardCharsets.UTF_8)

    // 1.3.6.1.4.1.42.2.17.1.1 (JavaKeyStore proprietary KeyProtector)
    private val OID_JKS_KEY_PROTECTOR = byteArrayOf(
        0x2B, 0x06, 0x01, 0x04, 0x01, 0x2A, 0x02, 0x11, 0x01, 0x01
    )
    // 1.2.840.113549.1.1.1 (rsaEncryption)
    private val OID_RSA = byteArrayOf(
        0x2A, 0x86.toByte(), 0x48, 0x86.toByte(), 0xF7.toByte(), 0x0D, 0x01, 0x01, 0x01
    )
    // 1.2.840.10045.2.1 (id-ecPublicKey)
    private val OID_EC = byteArrayOf(
        0x2A, 0x86.toByte(), 0x48, 0xCE.toByte(), 0x3D, 0x02, 0x01
    )
    // 1.2.840.10040.4.1 (id-dsa)
    private val OID_DSA = byteArrayOf(
        0x2A, 0x86.toByte(), 0x48, 0xCE.toByte(), 0x38, 0x04, 0x01
    )
    // 1.3.101.112 (id-Ed25519)
    private val OID_ED25519 = byteArrayOf(0x2B, 0x65, 0x70)

    data class LoadedKey(
        val privateKey: PrivateKey,
        val certificateChain: Array<X509Certificate>,
        val format: String,
    )

    enum class ErrorKind {
        INVALID_KEYSTORE,
        WRONG_PASSWORD,
        WRONG_ALIAS,
        WRONG_ALIAS_PASSWORD,
    }

    class KeyStoreLoadException(
        val kind: ErrorKind,
        message: String,
        cause: Throwable? = null,
    ) : IOException(message, cause)

    @Throws(KeyStoreLoadException::class)
    fun loadPrivateKey(
        file: File,
        storePassword: CharArray,
        alias: String,
        keyPassword: CharArray,
    ): LoadedKey {
        if (!file.isFile) {
            throw KeyStoreLoadException(ErrorKind.INVALID_KEYSTORE, "Keystore file not found: ${file.path}")
        }
        val bytes = try {
            file.readBytes()
        } catch (e: IOException) {
            throw KeyStoreLoadException(ErrorKind.INVALID_KEYSTORE, "Failed to read keystore file", e)
        }
        return loadPrivateKey(bytes, storePassword, alias, keyPassword)
    }

    @Throws(KeyStoreLoadException::class)
    fun loadPrivateKey(
        bytes: ByteArray,
        storePassword: CharArray,
        alias: String,
        keyPassword: CharArray,
    ): LoadedKey {
        if (bytes.size < 4) {
            throw KeyStoreLoadException(ErrorKind.INVALID_KEYSTORE, "Keystore file is empty or truncated")
        }

        val magic = readIntBE(bytes, 0)
        if (magic == JKS_MAGIC) {
            return loadJksPrivateKey(bytes, storePassword, alias, keyPassword)
        }

        // ASN.1 SEQUENCE (0x30) indicates PKCS12 (including modern JDK keytool .jks files).
        val candidates = if (bytes[0] == 0x30.toByte()) {
            listOf("PKCS12", "BKS", "JKS")
        } else {
            listOf("BKS", "PKCS12", "JKS")
        }

        var passwordFailure: Throwable? = null
        var lastFailure: Throwable? = null

        for (type in candidates) {
            val ks = try {
                KeyStore.getInstance(type)
            } catch (_: KeyStoreException) {
                continue
            }

            val loaded = try {
                ks.load(ByteArrayInputStream(bytes), storePassword)
                true
            } catch (e: Throwable) {
                if (isPasswordFailure(e)) {
                    passwordFailure = e
                } else {
                    lastFailure = e
                }
                false
            }
            if (!loaded) continue

            val resolvedAlias = resolveAlias(ks, alias)
                ?: throw KeyStoreLoadException(ErrorKind.WRONG_ALIAS, "Alias '$alias' not found in $type keystore")

            if (!ks.isKeyEntry(resolvedAlias)) {
                throw KeyStoreLoadException(ErrorKind.WRONG_ALIAS, "Alias '$alias' is not a private key entry")
            }

            val privateKey = try {
                ks.getKey(resolvedAlias, keyPassword) as? PrivateKey
                    ?: throw KeyStoreLoadException(ErrorKind.WRONG_ALIAS, "Alias '$alias' does not hold a private key")
            } catch (e: KeyStoreLoadException) {
                throw e
            } catch (e: GeneralSecurityException) {
                throw KeyStoreLoadException(ErrorKind.WRONG_ALIAS_PASSWORD, "Wrong alias password for '$alias'", e)
            }

            val certs = extractX509Chain(ks, resolvedAlias)
            return LoadedKey(privateKey, certs, type)
        }

        if (passwordFailure != null) {
            throw KeyStoreLoadException(ErrorKind.WRONG_PASSWORD, "KeyStore integrity check failed.", passwordFailure)
        }
        throw KeyStoreLoadException(
            ErrorKind.INVALID_KEYSTORE,
            "Unsupported or corrupted keystore (expected JKS, PKCS12, or BKS)",
            lastFailure
        )
    }

    private fun resolveAlias(ks: KeyStore, alias: String): String? {
        if (ks.containsAlias(alias)) return alias
        val aliases = ks.aliases()
        while (aliases.hasMoreElements()) {
            val candidate = aliases.nextElement()
            if (candidate.equals(alias, ignoreCase = true)) {
                return candidate
            }
        }
        return null
    }

    private fun extractX509Chain(ks: KeyStore, alias: String): Array<X509Certificate> {
        val rawChain = ks.getCertificateChain(alias)
        val x509List = if (!rawChain.isNullOrEmpty()) {
            rawChain.mapNotNull { it as? X509Certificate }
        } else {
            listOfNotNull(ks.getCertificate(alias) as? X509Certificate)
        }
        if (x509List.isEmpty()) {
            throw KeyStoreLoadException(ErrorKind.INVALID_KEYSTORE, "No X.509 certificate chain found for alias '$alias'")
        }
        return x509List.toTypedArray()
    }

    private fun isPasswordFailure(error: Throwable): Boolean {
        var current: Throwable? = error
        while (current != null) {
            if (current is UnrecoverableKeyException || current is BadPaddingException) {
                return true
            }
            val msg = current.message?.lowercase(Locale.ROOT)
            if (msg != null && (
                    msg.contains("integrity check failed") ||
                        msg.contains("password was incorrect") ||
                        msg.contains("wrong password") ||
                        msg.contains("mac check") ||
                        msg.contains("mac invalid")
                    )
            ) {
                return true
            }
            current = current.cause
        }
        return false
    }

    private class JksPrivateKeyRecord(
        val protectedKey: ByteArray,
        val certBytesList: List<ByteArray>,
    )

    internal fun loadJksPrivateKey(
        bytes: ByteArray,
        storePassword: CharArray,
        alias: String,
        keyPassword: CharArray,
    ): LoadedKey {
        if (bytes.size < 12 + SHA1_LEN) {
            throw KeyStoreLoadException(ErrorKind.INVALID_KEYSTORE, "Truncated JKS keystore")
        }

        val dataEnd = bytes.size - SHA1_LEN
        val storedDigest = bytes.copyOfRange(dataEnd, bytes.size)
        val computedDigest = computeJksStoreDigest(storePassword, bytes, dataEnd)
        if (!MessageDigest.isEqual(computedDigest, storedDigest)) {
            throw KeyStoreLoadException(ErrorKind.WRONG_PASSWORD, "KeyStore integrity check failed.")
        }

        val privateKeys = HashMap<String, JksPrivateKeyRecord>()
        try {
            val dis = DataInputStream(ByteArrayInputStream(bytes, 0, dataEnd))
            val magic = dis.readInt()
            val version = dis.readInt()
            if (magic != JKS_MAGIC || (version != 1 && version != 2)) {
                throw KeyStoreLoadException(ErrorKind.INVALID_KEYSTORE, "Invalid JKS header (version=$version)")
            }

            val count = dis.readInt()
            if (count < 0) {
                throw KeyStoreLoadException(ErrorKind.INVALID_KEYSTORE, "Invalid JKS entry count: $count")
            }

            for (i in 0 until count) {
                when (val tag = dis.readInt()) {
                    JKS_TAG_PRIVATE_KEY -> {
                        val entryAlias = dis.readUTF().lowercase(Locale.ROOT)
                        dis.readLong() // creation timestamp
                        val keyLen = dis.readInt()
                        if (keyLen <= 0 || keyLen > dis.available()) {
                            throw KeyStoreLoadException(ErrorKind.INVALID_KEYSTORE, "Invalid JKS protected key length")
                        }
                        val protectedKey = ByteArray(keyLen)
                        dis.readFully(protectedKey)

                        val certCount = dis.readInt()
                        if (certCount < 0 || certCount > 1024) {
                            throw KeyStoreLoadException(ErrorKind.INVALID_KEYSTORE, "Invalid JKS certificate count")
                        }
                        val certs = ArrayList<ByteArray>(certCount)
                        for (c in 0 until certCount) {
                            if (version == 2) {
                                dis.readUTF() // certificate type, e.g. "X.509"
                            }
                            val certLen = dis.readInt()
                            if (certLen <= 0 || certLen > dis.available()) {
                                throw KeyStoreLoadException(ErrorKind.INVALID_KEYSTORE, "Invalid JKS certificate length")
                            }
                            val certBytes = ByteArray(certLen)
                            dis.readFully(certBytes)
                            certs.add(certBytes)
                        }
                        privateKeys[entryAlias] = JksPrivateKeyRecord(protectedKey, certs)
                    }

                    JKS_TAG_TRUSTED_CERT -> {
                        dis.readUTF() // alias
                        dis.readLong() // timestamp
                        if (version == 2) {
                            dis.readUTF() // cert type
                        }
                        val certLen = dis.readInt()
                        if (certLen < 0 || certLen > dis.available()) {
                            throw KeyStoreLoadException(ErrorKind.INVALID_KEYSTORE, "Invalid JKS trusted cert length")
                        }
                        val skipBuf = ByteArray(certLen)
                        dis.readFully(skipBuf)
                    }

                    else -> throw KeyStoreLoadException(ErrorKind.INVALID_KEYSTORE, "Unknown JKS entry tag: $tag")
                }
            }
        } catch (e: KeyStoreLoadException) {
            throw e
        } catch (e: EOFException) {
            throw KeyStoreLoadException(ErrorKind.INVALID_KEYSTORE, "Unexpected EOF while reading JKS keystore", e)
        } catch (e: IOException) {
            throw KeyStoreLoadException(ErrorKind.INVALID_KEYSTORE, "Failed to parse JKS keystore", e)
        }

        val record = privateKeys[alias.lowercase(Locale.ROOT)]
            ?: throw KeyStoreLoadException(ErrorKind.WRONG_ALIAS, "Alias '$alias' not found in JKS keystore")

        val privateKey = recoverJksPrivateKey(record.protectedKey, keyPassword, alias)
        val certFactory = try {
            CertificateFactory.getInstance("X.509")
        } catch (e: GeneralSecurityException) {
            throw KeyStoreLoadException(ErrorKind.INVALID_KEYSTORE, "X.509 CertificateFactory unavailable", e)
        }

        val certs = record.certBytesList.map { certBytes ->
            try {
                certFactory.generateCertificate(ByteArrayInputStream(certBytes)) as? X509Certificate
                    ?: throw KeyStoreLoadException(ErrorKind.INVALID_KEYSTORE, "Non-X.509 certificate in JKS chain")
            } catch (e: KeyStoreLoadException) {
                throw e
            } catch (e: GeneralSecurityException) {
                throw KeyStoreLoadException(ErrorKind.INVALID_KEYSTORE, "Failed to decode X.509 certificate in JKS", e)
            }
        }
        if (certs.isEmpty()) {
            throw KeyStoreLoadException(ErrorKind.INVALID_KEYSTORE, "JKS private key entry '$alias' has no certificate chain")
        }

        return LoadedKey(privateKey, certs.toTypedArray(), "JKS")
    }

    private fun computeJksStoreDigest(password: CharArray, data: ByteArray, dataLength: Int): ByteArray {
        val md = MessageDigest.getInstance("SHA-1")
        val pwdBytes = charsToUtf16BE(password)
        try {
            md.update(pwdBytes)
            md.update(JKS_WHITENER)
            md.update(data, 0, dataLength)
            return md.digest()
        } finally {
            Arrays.fill(pwdBytes, 0)
        }
    }

    private fun recoverJksPrivateKey(
        protectedKeyDer: ByteArray,
        keyPassword: CharArray,
        alias: String,
    ): PrivateKey {
        val encryptedData = parseJksEncryptedPrivateKeyInfo(protectedKeyDer)
        if (encryptedData.size < SHA1_LEN * 2) {
            throw KeyStoreLoadException(ErrorKind.INVALID_KEYSTORE, "JKS encrypted key payload too short")
        }

        val salt = encryptedData.copyOfRange(0, SHA1_LEN)
        val encrKeyLen = encryptedData.size - SHA1_LEN * 2
        val storedCheck = encryptedData.copyOfRange(SHA1_LEN + encrKeyLen, encryptedData.size)

        val pwdBytes = charsToUtf16BE(keyPassword)
        val xorKey = ByteArray(encrKeyLen)
        val plainKey = ByteArray(encrKeyLen)
        try {
            val md = MessageDigest.getInstance("SHA-1")
            val numRounds = (encrKeyLen + SHA1_LEN - 1) / SHA1_LEN
            var digest = salt
            var xorOffset = 0
            for (round in 0 until numRounds) {
                md.reset()
                md.update(pwdBytes)
                md.update(digest)
                digest = md.digest()
                val copyLen = minOf(SHA1_LEN, encrKeyLen - xorOffset)
                System.arraycopy(digest, 0, xorKey, xorOffset, copyLen)
                xorOffset += copyLen
            }
            for (i in 0 until encrKeyLen) {
                plainKey[i] = (encryptedData[SHA1_LEN + i].toInt() xor xorKey[i].toInt()).toByte()
            }

            md.reset()
            md.update(pwdBytes)
            md.update(plainKey)
            val computedCheck = md.digest()
            if (!MessageDigest.isEqual(computedCheck, storedCheck)) {
                throw KeyStoreLoadException(ErrorKind.WRONG_ALIAS_PASSWORD, "Wrong alias password for '$alias'")
            }

            return decodePkcs8PrivateKey(plainKey)
        } finally {
            Arrays.fill(pwdBytes, 0)
            Arrays.fill(xorKey, 0)
            Arrays.fill(plainKey, 0)
        }
    }

    /**
     * Parses DER EncryptedPrivateKeyInfo and returns the encryptedData OCTET STRING bytes.
     */
    private fun parseJksEncryptedPrivateKeyInfo(der: ByteArray): ByteArray {
        val outer = DerSlice(der, 0, der.size).readTlv(0x30)
            ?: throw KeyStoreLoadException(ErrorKind.INVALID_KEYSTORE, "Invalid EncryptedPrivateKeyInfo SEQUENCE")
        val algId = outer.readTlv(0x30)
            ?: throw KeyStoreLoadException(ErrorKind.INVALID_KEYSTORE, "Missing AlgorithmIdentifier in JKS key")
        val oid = algId.readTlv(0x06)
            ?: throw KeyStoreLoadException(ErrorKind.INVALID_KEYSTORE, "Missing OID in JKS AlgorithmIdentifier")
        if (!oid.contentEquals(OID_JKS_KEY_PROTECTOR)) {
            throw KeyStoreLoadException(ErrorKind.INVALID_KEYSTORE, "Unsupported JKS key protection algorithm OID")
        }
        val encryptedOctets = outer.readTlv(0x04)
            ?: throw KeyStoreLoadException(ErrorKind.INVALID_KEYSTORE, "Missing encryptedData OCTET STRING in JKS key")
        return encryptedOctets.toByteArray()
    }

    private fun decodePkcs8PrivateKey(pkcs8: ByteArray): PrivateKey {
        val spec = PKCS8EncodedKeySpec(pkcs8)
        val detectedAlg = detectPkcs8Algorithm(pkcs8)
        val algorithms = buildList {
            if (detectedAlg != null) add(detectedAlg)
            for (fallback in listOf("RSA", "EC", "DSA", "Ed25519")) {
                if (fallback != detectedAlg) add(fallback)
            }
        }
        var lastError: Throwable? = null
        for (alg in algorithms) {
            try {
                return KeyFactory.getInstance(alg).generatePrivate(spec)
            } catch (e: GeneralSecurityException) {
                lastError = e
            }
        }
        throw KeyStoreLoadException(ErrorKind.INVALID_KEYSTORE, "Unsupported private key algorithm in JKS", lastError)
    }

    private fun detectPkcs8Algorithm(pkcs8: ByteArray): String? {
        val outer = DerSlice(pkcs8, 0, pkcs8.size).readTlv(0x30) ?: return null
        outer.readTlv(0x02) ?: return null // version INTEGER
        val algId = outer.readTlv(0x30) ?: return null
        val oid = algId.readTlv(0x06) ?: return null
        return when {
            oid.contentEquals(OID_RSA) -> "RSA"
            oid.contentEquals(OID_EC) -> "EC"
            oid.contentEquals(OID_DSA) -> "DSA"
            oid.contentEquals(OID_ED25519) -> "Ed25519"
            else -> null
        }
    }

    private fun charsToUtf16BE(chars: CharArray): ByteArray {
        val out = ByteArray(chars.size * 2)
        for (i in chars.indices) {
            val c = chars[i].code
            out[i * 2] = (c ushr 8).toByte()
            out[i * 2 + 1] = c.toByte()
        }
        return out
    }

    private fun readIntBE(data: ByteArray, offset: Int): Int {
        return ((data[offset].toInt() and 0xFF) shl 24) or
            ((data[offset + 1].toInt() and 0xFF) shl 16) or
            ((data[offset + 2].toInt() and 0xFF) shl 8) or
            (data[offset + 3].toInt() and 0xFF)
    }

    private class DerSlice(
        private val buf: ByteArray,
        private var pos: Int,
        private val end: Int,
    ) {
        fun readTlv(expectedTag: Int): DerSlice? {
            if (pos >= end) return null
            val tag = buf[pos].toInt() and 0xFF
            if (tag != expectedTag) return null
            pos++
            if (pos >= end) return null
            val firstLen = buf[pos++].toInt() and 0xFF
            val len = if ((firstLen and 0x80) == 0) {
                firstLen
            } else {
                val numBytes = firstLen and 0x7F
                if (numBytes == 0 || numBytes > 4 || pos + numBytes > end) return null
                var value = 0
                for (i in 0 until numBytes) {
                    value = (value shl 8) or (buf[pos++].toInt() and 0xFF)
                }
                value
            }
            if (len < 0 || pos + len > end) return null
            val slice = DerSlice(buf, pos, pos + len)
            pos += len
            return slice
        }

        fun contentEquals(other: ByteArray): Boolean {
            if (end - pos != other.size) return false
            for (i in other.indices) {
                if (buf[pos + i] != other[i]) return false
            }
            return true
        }

        fun toByteArray(): ByteArray = buf.copyOfRange(pos, end)
    }
}
