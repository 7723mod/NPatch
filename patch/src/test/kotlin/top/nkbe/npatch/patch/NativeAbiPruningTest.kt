package top.nkbe.npatch.patch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import top.nkbe.nza.zip.ZipFile
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class NativeAbiPruningTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun createApkWithEntries(name: String, vararg entries: String): File {
        val file = tempFolder.newFile(name)
        ZipOutputStream(FileOutputStream(file)).use { zos ->
            for (entry in entries) {
                zos.putNextEntry(ZipEntry(entry))
                zos.write(entry.toByteArray(StandardCharsets.UTF_8))
                zos.closeEntry()
            }
        }
        return file
    }

    @Test
    fun testExtractApkLibAbisPureJavaApk() {
        val apk = createApkWithEntries("pure.apk", "AndroidManifest.xml", "classes.dex")
        ZipFile(apk).use { zip ->
            assertTrue(NPatch.extractApkLibAbis(zip).isEmpty())
        }
    }

    @Test
    fun testExtractApkLibAbisSingleAndLegacyAbis() {
        val arm64Apk = createApkWithEntries("arm64.apk", "AndroidManifest.xml", "lib/arm64-v8a/libapp.so")
        ZipFile(arm64Apk).use { zip ->
            assertEquals(setOf("arm64-v8a"), NPatch.extractApkLibAbis(zip))
        }

        val v7aApk = createApkWithEntries("v7a.apk", "AndroidManifest.xml", "lib/armeabi-v7a/libapp.so")
        ZipFile(v7aApk).use { zip ->
            assertEquals(setOf("armeabi-v7a"), NPatch.extractApkLibAbis(zip))
        }

        val legacyArmApk = createApkWithEntries("arm.apk", "AndroidManifest.xml", "lib/armeabi/libapp.so")
        ZipFile(legacyArmApk).use { zip ->
            assertEquals(setOf("armeabi"), NPatch.extractApkLibAbis(zip))
        }
    }

    @Test
    fun testExtractApkLibAbisMultiAndIgnoresInvalidEntries() {
        val apk = createApkWithEntries(
            "multi.apk",
            "AndroidManifest.xml",
            "lib/arm64-v8a/liba.so",
            "lib/armeabi-v7a/liba.so",
            "lib/arm64-v8a/readme.txt",
            "lib/root.so",
        )
        ZipFile(apk).use { zip ->
            assertEquals(setOf("arm64-v8a", "armeabi-v7a"), NPatch.extractApkLibAbis(zip))
        }
    }

    @Test
    fun testResolveTargetNativeArches() {
        assertEquals(
            listOf("arm64-v8a"),
            NPatch.resolveTargetNativeArches(setOf("arm64-v8a")),
        )
        assertEquals(
            listOf("armeabi-v7a"),
            NPatch.resolveTargetNativeArches(setOf("armeabi-v7a")),
        )
        assertEquals(
            listOf("armeabi-v7a"),
            NPatch.resolveTargetNativeArches(setOf("armeabi")),
        )
        assertEquals(
            listOf("arm64-v8a", "armeabi-v7a"),
            NPatch.resolveTargetNativeArches(setOf("arm64-v8a", "armeabi-v7a")),
        )
        assertEquals(
            listOf("arm64-v8a", "x86_64"),
            NPatch.resolveTargetNativeArches(setOf("arm64-v8a", "x86_64")),
        )
        assertEquals(
            listOf("arm64-v8a", "armeabi-v7a", "x86_64"),
            NPatch.resolveTargetNativeArches(emptySet()),
        )
        assertEquals(
            listOf("arm64-v8a", "armeabi-v7a", "x86_64"),
            NPatch.resolveTargetNativeArches(setOf("x86")),
        )
    }
}
