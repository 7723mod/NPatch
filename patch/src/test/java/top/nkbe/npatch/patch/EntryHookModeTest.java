package top.nkbe.npatch.patch;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import top.nkbe.npatch.share.Constants;
import top.nkbe.nza.zip.ZipFile;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class EntryHookModeTest {

    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    @Test
    public void testShouldEmbedOriginalDependsOnSplitAndSigBypassLevel() {
        assertFalse(NPatch.shouldEmbedOriginal(false, Constants.SIGBYPASS_NONE));
        assertTrue(NPatch.shouldEmbedOriginal(false, Constants.SIGBYPASS_BASIC));
        assertFalse(NPatch.shouldEmbedOriginal(true, Constants.SIGBYPASS_BASIC));
    }

    @Test
    public void testShouldKeepOriginalOuterDex() {
        // Lv0 does not embed origin.apk, so original dexes remain in the outer APK
        assertTrue(NPatch.shouldKeepOriginalOuterDex(false, false));
        // Lv1+ default omits original dexes from the outer APK
        assertFalse(NPatch.shouldKeepOriginalOuterDex(false, true));
        // Lv1+ with --injectdex keeps original dexes in the outer APK
        assertTrue(NPatch.shouldKeepOriginalOuterDex(true, true));
    }

    @Test
    public void testQualifiedFactoryWithoutKeptOuterDexEnablesEntryHook() {
        assertTrue(NPatch.shouldUseEntryHookMode(false, "androidx.core.app.CoreComponentFactory"));
    }

    @Test
    public void testKeptOuterDexDisablesEntryHook() {
        assertFalse(NPatch.shouldUseEntryHookMode(true, "androidx.core.app.CoreComponentFactory"));
    }

    @Test
    public void testInvalidOrRelativeFactoryNamesDisableEntryHook() {
        assertFalse(NPatch.shouldUseEntryHookMode(false, null));
        assertFalse(NPatch.shouldUseEntryHookMode(false, ""));
        assertFalse(NPatch.shouldUseEntryHookMode(false, ".MyFactory"));
        assertFalse(NPatch.shouldUseEntryHookMode(false, "MyFactory"));
        assertFalse(NPatch.shouldUseEntryHookMode(false, "com.example."));
        assertFalse(NPatch.shouldUseEntryHookMode(false, Constants.PROXY_APP_COMPONENT_FACTORY));
    }

    @Test
    public void testResolveMetaloaderDexName() throws Exception {
        File zipFile = tempFolder.newFile("app.apk");
        try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(zipFile))) {
            for (String name : new String[]{"AndroidManifest.xml", "classes.dex", "classes2.dex", "classes3.dex"}) {
                zos.putNextEntry(new ZipEntry(name));
                zos.write(name.getBytes(StandardCharsets.UTF_8));
                zos.closeEntry();
            }
        }

        try (ZipFile srcZip = new ZipFile(zipFile)) {
            assertEquals("classes.dex", NPatch.resolveMetaloaderDexName(srcZip, false));
            assertEquals("classes4.dex", NPatch.resolveMetaloaderDexName(srcZip, true));
        }
    }
}
