package top.nkbe.npatch.patch

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import top.nkbe.npatch.patch.util.KeyStoreHelper
import java.io.File
import java.io.FileInputStream
import java.security.KeyStore
import java.security.PrivateKey
import java.security.cert.X509Certificate

class KeyStoreHelperTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun keytoolExecutable(): String {
        val javaHome = System.getProperty("java.home")
        val exe = if (System.getProperty("os.name").lowercase().contains("win")) "keytool.exe" else "keytool"
        val candidate = File(File(javaHome, "bin"), exe)
        assertTrue("keytool not found at ${candidate.absolutePath}", candidate.isFile)
        return candidate.absolutePath
    }

    private fun generateKeystore(
        file: File,
        storeType: String,
        keyAlg: String,
        alias: String,
        storePass: String,
        keyPass: String,
    ) {
        val cmd = listOf(
            keytoolExecutable(),
            "-genkeypair",
            "-keystore", file.absolutePath,
            "-storetype", storeType,
            "-alias", alias,
            "-keyalg", keyAlg,
            "-keysize", if (keyAlg == "EC") "256" else "2048",
            "-validity", "365",
            "-dname", "CN=NPatch Test, O=NPatch, C=US",
            "-storepass", storePass,
            "-keypass", keyPass,
        )
        val process = ProcessBuilder(cmd).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        val exitCode = process.waitFor()
        assertEquals("keytool failed:\n$output", 0, exitCode)
    }

    private fun assertErrorKind(expected: KeyStoreHelper.ErrorKind, block: () -> Unit) {
        try {
            block()
            fail("Expected KeyStoreLoadException($expected) but succeeded")
        } catch (e: KeyStoreHelper.KeyStoreLoadException) {
            assertEquals("Unexpected ErrorKind: ${e.message}", expected, e.kind)
        }
    }

    @Test
    fun testLoadRealJksRsaMatchesJdkByteForByte() {
        val jksFile = File(tempFolder.root, "rsa_test.jks")
        generateKeystore(
            file = jksFile,
            storeType = "JKS",
            keyAlg = "RSA",
            alias = "ReleaseKey",
            storePass = "storePass!123",
            keyPass = "keyPass#456",
        )

        // Confirm the file actually uses authentic JKS magic 0xFEEDFEED.
        val raw = jksFile.readBytes()
        assertEquals(0xFE.toByte(), raw[0])
        assertEquals(0xED.toByte(), raw[1])
        assertEquals(0xFE.toByte(), raw[2])
        assertEquals(0xED.toByte(), raw[3])

        // Reference load via JDK JKS provider
        val jdkKs = KeyStore.getInstance("JKS")
        FileInputStream(jksFile).use { jdkKs.load(it, "storePass!123".toCharArray()) }
        val expectedKey = jdkKs.getKey("ReleaseKey", "keyPass#456".toCharArray()) as PrivateKey
        val expectedCert = jdkKs.getCertificateChain("ReleaseKey")[0] as X509Certificate

        // Load via pure-Kotlin JKS parser (also verifying case-insensitive alias lookup)
        val loaded = KeyStoreHelper.loadPrivateKey(
            file = jksFile,
            storePassword = "storePass!123".toCharArray(),
            alias = "RELEASEKEY",
            keyPassword = "keyPass#456".toCharArray(),
        )
        assertEquals("JKS", loaded.format)
        assertEquals("RSA", loaded.privateKey.algorithm)
        assertArrayEquals(expectedKey.encoded, loaded.privateKey.encoded)
        assertEquals(1, loaded.certificateChain.size)
        assertArrayEquals(expectedCert.encoded, loaded.certificateChain[0].encoded)

        // Error classifications
        assertErrorKind(KeyStoreHelper.ErrorKind.WRONG_PASSWORD) {
            KeyStoreHelper.loadPrivateKey(jksFile, "wrongStore".toCharArray(), "ReleaseKey", "keyPass#456".toCharArray())
        }
        assertErrorKind(KeyStoreHelper.ErrorKind.WRONG_ALIAS) {
            KeyStoreHelper.loadPrivateKey(jksFile, "storePass!123".toCharArray(), "noSuchAlias", "keyPass#456".toCharArray())
        }
        assertErrorKind(KeyStoreHelper.ErrorKind.WRONG_ALIAS_PASSWORD) {
            KeyStoreHelper.loadPrivateKey(jksFile, "storePass!123".toCharArray(), "ReleaseKey", "wrongKeyPass".toCharArray())
        }
    }

    @Test
    fun testLoadRealJksEcMatchesJdkByteForByte() {
        val jksFile = File(tempFolder.root, "ec_test.jks")
        generateKeystore(
            file = jksFile,
            storeType = "JKS",
            keyAlg = "EC",
            alias = "ecKey",
            storePass = "ecStore999",
            keyPass = "ecKey888",
        )

        val jdkKs = KeyStore.getInstance("JKS")
        FileInputStream(jksFile).use { jdkKs.load(it, "ecStore999".toCharArray()) }
        val expectedKey = jdkKs.getKey("ecKey", "ecKey888".toCharArray()) as PrivateKey
        val expectedCert = jdkKs.getCertificateChain("ecKey")[0] as X509Certificate

        val loaded = KeyStoreHelper.loadPrivateKey(
            file = jksFile,
            storePassword = "ecStore999".toCharArray(),
            alias = "ecKey",
            keyPassword = "ecKey888".toCharArray(),
        )
        assertEquals("JKS", loaded.format)
        assertEquals("EC", loaded.privateKey.algorithm)
        assertArrayEquals(expectedKey.encoded, loaded.privateKey.encoded)
        assertArrayEquals(expectedCert.encoded, loaded.certificateChain[0].encoded)
    }

    @Test
    fun testLoadPkcs12AndErrorClassification() {
        // Modern JDK keytool often creates PKCS12 files with a .jks extension.
        val p12File = File(tempFolder.root, "modern_pkcs12.jks")
        generateKeystore(
            file = p12File,
            storeType = "PKCS12",
            keyAlg = "RSA",
            alias = "myAlias",
            storePass = "p12Pass123",
            keyPass = "p12Pass123",
        )

        val loaded = KeyStoreHelper.loadPrivateKey(
            file = p12File,
            storePassword = "p12Pass123".toCharArray(),
            alias = "MYALIAS",
            keyPassword = "p12Pass123".toCharArray(),
        )
        assertEquals("PKCS12", loaded.format)
        assertEquals("RSA", loaded.privateKey.algorithm)
        assertEquals(1, loaded.certificateChain.size)

        assertErrorKind(KeyStoreHelper.ErrorKind.WRONG_PASSWORD) {
            KeyStoreHelper.loadPrivateKey(p12File, "badPass".toCharArray(), "myAlias", "p12Pass123".toCharArray())
        }
        assertErrorKind(KeyStoreHelper.ErrorKind.WRONG_ALIAS) {
            KeyStoreHelper.loadPrivateKey(p12File, "p12Pass123".toCharArray(), "missing", "p12Pass123".toCharArray())
        }
    }

    @Test
    fun testInvalidOrMissingKeystoreFiles() {
        val missing = File(tempFolder.root, "does_not_exist.jks")
        assertErrorKind(KeyStoreHelper.ErrorKind.INVALID_KEYSTORE) {
            KeyStoreHelper.loadPrivateKey(missing, "123456".toCharArray(), "key0", "123456".toCharArray())
        }

        val corrupt = File(tempFolder.root, "corrupt.jks").apply {
            writeBytes(byteArrayOf(0x01, 0x02, 0x03, 0x04, 0x05, 0x06))
        }
        assertErrorKind(KeyStoreHelper.ErrorKind.INVALID_KEYSTORE) {
            KeyStoreHelper.loadPrivateKey(corrupt, "123456".toCharArray(), "key0", "123456".toCharArray())
        }
    }
}
