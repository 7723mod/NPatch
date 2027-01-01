package top.nkbe.npatch.patch

import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import top.nkbe.npatch.patch.util.BuiltinKeystore
import top.nkbe.npatch.patch.util.JavaLogger
import top.nkbe.npatch.patch.util.ManifestParser
import top.nkbe.npatch.share.PatchConfig

class CliParameterTest {

    @Suppress("UNCHECKED_CAST")
    private fun getFieldValue(target: Any, fieldName: String): Any? {
        val field = target.javaClass.getDeclaredField(fieldName)
        field.isAccessible = true
        return field.get(target)
    }

    @Test
    fun testOutputLogDefaultIsTrue() {
        val npatch = NPatch(JavaLogger(), "app.apk")
        val outputLog = getFieldValue(npatch, "outputLog") as Boolean
        @Suppress("UNCHECKED_CAST")
        val apkPaths = getFieldValue(npatch, "apkPaths") as List<String>

        assertTrue("outputLog should default to true", outputLog)
        assertEquals(1, apkPaths.size)
        assertEquals("app.apk", apkPaths[0])
    }

    @Test
    fun testOutputLogExplicitFalse() {
        val npatch = NPatch(JavaLogger(), "app.apk", "--outputLog", "false")
        val outputLog = getFieldValue(npatch, "outputLog") as Boolean
        @Suppress("UNCHECKED_CAST")
        val apkPaths = getFieldValue(npatch, "apkPaths") as List<String>

        assertFalse("outputLog should be false when explicitly passed as false", outputLog)
        assertEquals("apkPaths should only contain app.apk and not 'false'", 1, apkPaths.size)
        assertEquals("app.apk", apkPaths[0])
    }

    @Test
    fun testOutputLogExplicitTrue() {
        val npatch = NPatch(JavaLogger(), "app.apk", "--outputLog", "true")
        val outputLog = getFieldValue(npatch, "outputLog") as Boolean
        @Suppress("UNCHECKED_CAST")
        val apkPaths = getFieldValue(npatch, "apkPaths") as List<String>

        assertTrue("outputLog should be true when explicitly passed as true", outputLog)
        assertEquals(1, apkPaths.size)
        assertEquals("app.apk", apkPaths[0])
    }

    @Test
    fun testAddPermissionRepeatable() {
        val npatch = NPatch(
            JavaLogger(),
            "--add-permission", "android.permission.MANAGE_EXTERNAL_STORAGE",
            "--add-permission", "android.permission.SYSTEM_ALERT_WINDOW",
            "app.apk"
        )
        @Suppress("UNCHECKED_CAST")
        val addPermissions = getFieldValue(npatch, "addPermissions") as List<String>
        @Suppress("UNCHECKED_CAST")
        val apkPaths = getFieldValue(npatch, "apkPaths") as List<String>

        assertNotNull(addPermissions)
        assertEquals(2, addPermissions.size)
        assertEquals("android.permission.MANAGE_EXTERNAL_STORAGE", addPermissions[0])
        assertEquals("android.permission.SYSTEM_ALERT_WINDOW", addPermissions[1])
        assertEquals(1, apkPaths.size)
        assertEquals("app.apk", apkPaths[0])
    }

    @Test
    fun testSeccompLevelAcceptedInIntegratedAndManagerModes() {
        val integrated = NPatch(JavaLogger(), "-l", "4", "-m", "mod.apk", "app.apk")
        assertFalse("Lv4 Seccomp should be valid in integrated mode", getFieldValue(integrated, "usageError") as Boolean)
        assertEquals(4, getFieldValue(integrated, "sigbypassLevel") as Int)

        val managed = NPatch(JavaLogger(), "-l", "4", "--manager", "app.apk")
        assertFalse("Lv4 Seccomp should be valid in manager mode", getFieldValue(managed, "usageError") as Boolean)
        assertEquals(4, getFieldValue(managed, "sigbypassLevel") as Int)

        val invalid = NPatch(JavaLogger(), "-l", "5", "--manager", "app.apk")
        assertTrue("Levels above Lv4 should be rejected", getFieldValue(invalid, "usageError") as Boolean)
    }

    @Test
    fun testCombineVersionCodeAndPatchConfigDefaults() {
        assertEquals(20260401L, ManifestParser.combineVersionCode(20260401, 0))
        assertEquals((3L shl 32) or 42L, ManifestParser.combineVersionCode(42, 3))

        val legacyJson = """{"overrideVersionCode":true,"overrideVersionCodeValue":1}"""
        val decoded = Gson().fromJson(legacyJson, PatchConfig::class.java)
        assertTrue(decoded.overrideVersionCode)
        assertEquals(1, decoded.overrideVersionCodeValue)
        assertEquals(0L, decoded.originalVersionCode)
    }

    @Test
    fun testKeystorePresetSelectionAndFlags() {
        val defaultCase = NPatch(JavaLogger(), "app.apk")
        assertFalse(getFieldValue(defaultCase, "usageError") as Boolean)
        assertEquals(BuiltinKeystore.NPATCH, getFieldValue(defaultCase, "selectedBuiltinKeystore"))

        val presetNpatch = NPatch(JavaLogger(), "--keystore-preset", "npatch", "app.apk")
        assertFalse(getFieldValue(presetNpatch, "usageError") as Boolean)
        assertEquals(BuiltinKeystore.NPATCH, getFieldValue(presetNpatch, "selectedBuiltinKeystore"))

        val presetFpa = NPatch(JavaLogger(), "--keystore-preset", "fpa", "app.apk")
        assertFalse(getFieldValue(presetFpa, "usageError") as Boolean)
        assertEquals(BuiltinKeystore.FPA, getFieldValue(presetFpa, "selectedBuiltinKeystore"))

        val presetLspatch = NPatch(JavaLogger(), "--keystore-preset", "lspatch", "app.apk")
        assertFalse(getFieldValue(presetLspatch, "usageError") as Boolean)
        assertEquals(BuiltinKeystore.LSPATCH, getFieldValue(presetLspatch, "selectedBuiltinKeystore"))

        val shortNpa = NPatch(JavaLogger(), "-npa", "app.apk")
        assertFalse(getFieldValue(shortNpa, "usageError") as Boolean)
        assertEquals(BuiltinKeystore.NPATCH, getFieldValue(shortNpa, "selectedBuiltinKeystore"))

        val shortFpa = NPatch(JavaLogger(), "-fpa", "app.apk")
        assertFalse(getFieldValue(shortFpa, "usageError") as Boolean)
        assertEquals(BuiltinKeystore.FPA, getFieldValue(shortFpa, "selectedBuiltinKeystore"))

        val shortLsp = NPatch(JavaLogger(), "-lsp", "app.apk")
        assertFalse(getFieldValue(shortLsp, "usageError") as Boolean)
        assertEquals(BuiltinKeystore.LSPATCH, getFieldValue(shortLsp, "selectedBuiltinKeystore"))

        val longLsp = NPatch(JavaLogger(), "--lspatch-keystore", "app.apk")
        assertFalse(getFieldValue(longLsp, "usageError") as Boolean)
        assertEquals(BuiltinKeystore.LSPATCH, getFieldValue(longLsp, "selectedBuiltinKeystore"))

        val invalidPreset = NPatch(JavaLogger(), "--keystore-preset", "nope", "app.apk")
        assertTrue(getFieldValue(invalidPreset, "usageError") as Boolean)

        val conflictBuiltin = NPatch(JavaLogger(), "-npa", "-lsp", "app.apk")
        assertTrue(getFieldValue(conflictBuiltin, "usageError") as Boolean)

        val conflictPresetAndFlag = NPatch(JavaLogger(), "--keystore-preset", "lspatch", "-fpa", "app.apk")
        assertTrue(getFieldValue(conflictPresetAndFlag, "usageError") as Boolean)

        val conflictCustomAndPreset = NPatch(JavaLogger(), "-k", "a.jks", "p", "a", "p", "--keystore-preset", "lspatch", "app.apk")
        assertTrue(getFieldValue(conflictCustomAndPreset, "usageError") as Boolean)
    }
}
