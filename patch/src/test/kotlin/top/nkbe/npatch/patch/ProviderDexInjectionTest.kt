package top.nkbe.npatch.patch

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import top.nkbe.npatch.patch.util.JavaLogger
import top.nkbe.nza.zip.ZipFile
import top.nkbe.nza.zip.ZipMaker
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ProviderDexInjectionTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun createDummyZip(dir: File, vararg entryNames: String): File {
        val zipFile = File(dir, "test.zip")
        ZipOutputStream(FileOutputStream(zipFile)).use { zos ->
            for (name in entryNames) {
                zos.putNextEntry(ZipEntry(name))
                zos.write("content of $name".toByteArray(StandardCharsets.UTF_8))
                zos.closeEntry()
            }
        }
        return zipFile
    }

    @Test
    fun testInjectProviderDexStandardModeWithoutShim() {
        val workDir = tempFolder.newFolder("standard-no-shim")
        val srcZipFile = createDummyZip(workDir, "AndroidManifest.xml", "classes.dex")
        val outApk = File(workDir, "output.apk")

        val npatch = NPatch(JavaLogger(), srcZipFile.absolutePath)

        val addedEntries = HashSet<String>()
        addedEntries.add("classes.dex") // metaloader added

        ZipFile(srcZipFile).use { srcZip ->
            ZipMaker(outApk).use { zipMaker ->
                npatch.injectProviderDex(srcZip, zipMaker, addedEntries)
            }
        }

        assertTrue("classes2.dex should be registered in addedEntries", addedEntries.contains("classes2.dex"))
        java.util.zip.ZipFile(outApk).use { zip ->
            val entry = zip.getEntry("classes2.dex")
            assertNotNull("classes2.dex must exist in generated apk", entry)
            assertTrue("classes2.dex must have content", entry.size > 0)
        }
    }

    @Test
    fun testInjectProviderDexStandardModeWithShim() {
        val workDir = tempFolder.newFolder("standard-with-shim")
        val srcZipFile = createDummyZip(workDir, "AndroidManifest.xml", "classes.dex")
        val outApk = File(workDir, "output.apk")

        val npatch = NPatch(JavaLogger(), srcZipFile.absolutePath)

        val addedEntries = HashSet<String>()
        addedEntries.add("classes.dex")  // metaloader
        addedEntries.add("classes2.dex") // factory shim

        ZipFile(srcZipFile).use { srcZip ->
            ZipMaker(outApk).use { zipMaker ->
                npatch.injectProviderDex(srcZip, zipMaker, addedEntries)
            }
        }

        assertTrue("classes3.dex should be registered in addedEntries", addedEntries.contains("classes3.dex"))
        java.util.zip.ZipFile(outApk).use { zip ->
            val entry = zip.getEntry("classes3.dex")
            assertNotNull("classes3.dex must exist in generated apk", entry)
            assertTrue("classes3.dex must have content", entry.size > 0)
        }
    }

    @Test
    fun testInjectProviderDexWithInjectDexMode() {
        val workDir = tempFolder.newFolder("inject-dex-mode")
        val srcZipFile = createDummyZip(workDir, "AndroidManifest.xml", "classes.dex", "classes2.dex", "classes3.dex")
        val outApk = File(workDir, "output.apk")

        val npatch = NPatch(JavaLogger(), "--injectdex", srcZipFile.absolutePath)

        val addedEntries = HashSet<String>()
        addedEntries.add("classes4.dex") // metaloader in injectdex mode
        addedEntries.add("classes5.dex") // factory shim

        ZipFile(srcZipFile).use { srcZip ->
            ZipMaker(outApk).use { zipMaker ->
                npatch.injectProviderDex(srcZip, zipMaker, addedEntries)
            }
        }

        assertTrue("classes6.dex should be registered in addedEntries", addedEntries.contains("classes6.dex"))
        java.util.zip.ZipFile(outApk).use { zip ->
            val entry = zip.getEntry("classes6.dex")
            assertNotNull("classes6.dex must exist in generated apk", entry)
            assertTrue("classes6.dex must have content", entry.size > 0)
        }
    }

    @Test
    fun testInjectProviderDexSigBypassNoneKeepsOriginalDex() {
        val workDir = tempFolder.newFolder("sigbypass-none-mode")
        val srcZipFile = createDummyZip(workDir, "AndroidManifest.xml", "classes.dex", "classes2.dex", "classes3.dex")
        val outApk = File(workDir, "output.apk")

        val npatch = NPatch(JavaLogger(), "-l", "0", srcZipFile.absolutePath)

        val addedEntries = HashSet<String>()
        addedEntries.add("classes4.dex") // metaloader appended after original dexes in Lv0

        ZipFile(srcZipFile).use { srcZip ->
            ZipMaker(outApk).use { zipMaker ->
                npatch.injectProviderDex(srcZip, zipMaker, addedEntries)
            }
        }

        assertTrue("classes5.dex should be registered in addedEntries", addedEntries.contains("classes5.dex"))
        java.util.zip.ZipFile(outApk).use { zip ->
            val entry = zip.getEntry("classes5.dex")
            assertNotNull("classes5.dex must exist in generated apk", entry)
            assertTrue("classes5.dex must have content", entry.size > 0)
        }
    }
}
