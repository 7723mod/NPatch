package top.nkbe.npatch.patch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import top.nkbe.npatch.share.Constants
import top.nkbe.nza.zip.ZipFile
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class EntryHookModeTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun testShouldEmbedOriginalDependsOnSplitAndSigBypassLevel() {
        assertFalse(NPatch.shouldEmbedOriginal(false, Constants.SIGBYPASS_NONE))
        assertTrue(NPatch.shouldEmbedOriginal(false, Constants.SIGBYPASS_BASIC))
        assertFalse(NPatch.shouldEmbedOriginal(true, Constants.SIGBYPASS_BASIC))
    }

    @Test
    fun testShouldKeepOriginalOuterDex() {
        // Lv0 does not embed origin.apk, so original dexes remain in the outer APK
        assertTrue(NPatch.shouldKeepOriginalOuterDex(false, false))
        // Lv1+ default omits original dexes from the outer APK
        assertFalse(NPatch.shouldKeepOriginalOuterDex(false, true))
        // Lv1+ with --injectdex keeps original dexes in the outer APK
        assertTrue(NPatch.shouldKeepOriginalOuterDex(true, true))
    }

    @Test
    fun testQualifiedFactoryWithoutKeptOuterDexEnablesEntryHook() {
        assertTrue(NPatch.shouldUseEntryHookMode(false, "androidx.core.app.CoreComponentFactory"))
    }

    @Test
    fun testKeptOuterDexDisablesEntryHook() {
        assertFalse(NPatch.shouldUseEntryHookMode(true, "androidx.core.app.CoreComponentFactory"))
    }

    @Test
    fun testInvalidOrRelativeFactoryNamesDisableEntryHook() {
        assertFalse(NPatch.shouldUseEntryHookMode(false, null))
        assertFalse(NPatch.shouldUseEntryHookMode(false, ""))
        assertFalse(NPatch.shouldUseEntryHookMode(false, ".MyFactory"))
        assertFalse(NPatch.shouldUseEntryHookMode(false, "MyFactory"))
        assertFalse(NPatch.shouldUseEntryHookMode(false, "com.example."))
        assertFalse(NPatch.shouldUseEntryHookMode(false, Constants.PROXY_APP_COMPONENT_FACTORY))
    }

    @Test
    fun testResolveMetaloaderDexName() {
        val zipFile = tempFolder.newFile("app.apk")
        ZipOutputStream(FileOutputStream(zipFile)).use { zos ->
            for (name in arrayOf("AndroidManifest.xml", "classes.dex", "classes2.dex", "classes3.dex")) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(name.toByteArray(StandardCharsets.UTF_8))
                zos.closeEntry()
            }
        }

        ZipFile(zipFile).use { srcZip ->
            assertEquals("classes.dex", NPatch.resolveMetaloaderDexName(srcZip, false))
            assertEquals("classes4.dex", NPatch.resolveMetaloaderDexName(srcZip, true))
        }
    }
}
