package top.nkbe.npatch.patch;

import org.junit.Test;
import top.nkbe.npatch.patch.util.JavaLogger;

import java.lang.reflect.Field;
import java.util.List;

import static org.junit.Assert.*;

public class CliParameterTest {

    @SuppressWarnings("unchecked")
    private static Object getFieldValue(Object target, String fieldName) throws Exception {
        Field field = target.getClass().getDeclaredField(fieldName);
        field.setAccessible(true);
        return field.get(target);
    }

    @Test
    public void testOutputLogDefaultIsTrue() throws Exception {
        NPatch npatch = new NPatch(new JavaLogger(), "app.apk");
        boolean outputLog = (boolean) getFieldValue(npatch, "outputLog");
        List<String> apkPaths = (List<String>) getFieldValue(npatch, "apkPaths");

        assertTrue("outputLog should default to true", outputLog);
        assertEquals(1, apkPaths.size());
        assertEquals("app.apk", apkPaths.get(0));
    }

    @Test
    public void testOutputLogExplicitFalse() throws Exception {
        NPatch npatch = new NPatch(new JavaLogger(), "app.apk", "--outputLog", "false");
        boolean outputLog = (boolean) getFieldValue(npatch, "outputLog");
        List<String> apkPaths = (List<String>) getFieldValue(npatch, "apkPaths");

        assertFalse("outputLog should be false when explicitly passed as false", outputLog);
        assertEquals("apkPaths should only contain app.apk and not 'false'", 1, apkPaths.size());
        assertEquals("app.apk", apkPaths.get(0));
    }

    @Test
    public void testOutputLogExplicitTrue() throws Exception {
        NPatch npatch = new NPatch(new JavaLogger(), "app.apk", "--outputLog", "true");
        boolean outputLog = (boolean) getFieldValue(npatch, "outputLog");
        List<String> apkPaths = (List<String>) getFieldValue(npatch, "apkPaths");

        assertTrue("outputLog should be true when explicitly passed as true", outputLog);
        assertEquals(1, apkPaths.size());
        assertEquals("app.apk", apkPaths.get(0));
    }

    @Test
    public void testAddPermissionRepeatable() throws Exception {
        NPatch npatch = new NPatch(new JavaLogger(),
                "--add-permission", "android.permission.MANAGE_EXTERNAL_STORAGE",
                "--add-permission", "android.permission.SYSTEM_ALERT_WINDOW",
                "app.apk");
        List<String> addPermissions = (List<String>) getFieldValue(npatch, "addPermissions");
        List<String> apkPaths = (List<String>) getFieldValue(npatch, "apkPaths");

        assertNotNull(addPermissions);
        assertEquals(2, addPermissions.size());
        assertEquals("android.permission.MANAGE_EXTERNAL_STORAGE", addPermissions.get(0));
        assertEquals("android.permission.SYSTEM_ALERT_WINDOW", addPermissions.get(1));
        assertEquals(1, apkPaths.size());
        assertEquals("app.apk", apkPaths.get(0));
    }
}
