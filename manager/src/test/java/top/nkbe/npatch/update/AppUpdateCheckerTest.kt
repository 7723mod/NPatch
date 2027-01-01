package top.nkbe.npatch.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateCheckerTest {

    @Test
    fun testIsNewerVersionSemVerAndBuildCode() {
        assertTrue(AppUpdateChecker.isNewerVersion("1.1.2", 910, "1.1.1", 905))
        assertTrue(AppUpdateChecker.isNewerVersion("v1.2.0", 900, "1.1.9", 999))
        assertTrue(AppUpdateChecker.isNewerVersion("1.1.1", 906, "1.1.1", 905))
        assertTrue(AppUpdateChecker.isNewerVersion("1.1.1", null, "1.1.1-beta", 900))
        assertFalse(AppUpdateChecker.isNewerVersion("1.1.1-beta", 999, "1.1.1", 905))
        assertFalse(AppUpdateChecker.isNewerVersion("1.1.1", 905, "1.1.1", 905))
        assertFalse(AppUpdateChecker.isNewerVersion("1.1.1", 904, "1.1.1", 905))
        assertFalse(AppUpdateChecker.isNewerVersion("1.1.0", 999, "1.1.1", 905))
        assertFalse(AppUpdateChecker.isNewerVersion("1.1.1", null, "1.1.1", 905))
    }

    @Test
    fun testParseReleaseJsonPrefersManagerApkAndParsesDigest() {
        val digestHex = "9475efd1b9553a7d5f00dcb5833c44c6ab3d1d328d1bbb93837fc2771a97175c"
        val json = """
            {
              "tag_name": "v1.1.1",
              "name": "v1.1.1 The Neon Update",
              "draft": false,
              "prerelease": false,
              "html_url": "https://github.com/7723mod/NPatch/releases/tag/v1.1.1",
              "body": "## English\n- Feature A\n\n---\n\n## 中文\n- 功能 A\n\n---\n\n### Documentation & Guides\n- Link",
              "assets": [
                {
                  "name": "jar-v1.1.1-906-release.jar",
                  "browser_download_url": "https://example.com/jar.jar",
                  "size": 1000
                },
                {
                  "name": "NPatch-v1.1.1-906-release.apk",
                  "browser_download_url": "https://example.com/npatch.apk",
                  "size": 4688000,
                  "digest": "sha256:0000000000000000000000000000000000000000000000000000000000000000"
                },
                {
                  "name": "manager-v1.1.1-906-release.apk",
                  "browser_download_url": "https://example.com/manager.apk",
                  "size": 4688631,
                  "digest": "sha256:$digestHex"
                }
              ]
            }
        """.trimIndent()

        val info = AppUpdateChecker.parseReleaseJson(json)
        assertNotNull(info)
        info!!
        assertEquals("v1.1.1", info.tagName)
        assertEquals("1.1.1", info.versionName)
        assertEquals(906, info.versionCode)
        assertEquals("manager-v1.1.1-906-release.apk", info.apkAssetName)
        assertEquals("https://example.com/manager.apk", info.apkDownloadUrl)
        assertEquals(4688631L, info.apkSizeBytes)
        assertEquals(digestHex, info.apkSha256)
    }

    @Test
    fun testParseReleaseJsonIgnoresDraftAndPrerelease() {
        assertNull(AppUpdateChecker.parseReleaseJson("""{"tag_name":"v1.2.0","draft":true,"prerelease":false}"""))
        assertNull(AppUpdateChecker.parseReleaseJson("""{"tag_name":"v1.2.0","draft":false,"prerelease":true}"""))
    }

    @Test
    fun testExtractLocalizedNotes() {
        val body = "## English\n- Added update checker\n\n---\n\n## 中文\n- 新增檢查更新\n\n---\n\n### Documentation & Guides / 官方文档与指南\n- Website"
        assertEquals("- Added update checker", AppUpdateChecker.extractLocalizedNotes(body, isChinese = false))
        assertEquals("- 新增檢查更新", AppUpdateChecker.extractLocalizedNotes(body, isChinese = true))
    }

    @Test
    fun testParseSha256DigestValidation() {
        assertNull(AppUpdateChecker.parseSha256Digest(null))
        assertNull(AppUpdateChecker.parseSha256Digest("md5:abc"))
        assertNull(AppUpdateChecker.parseSha256Digest("sha256:short"))
        val valid = "ABCDEF0123456789ABCDEF0123456789ABCDEF0123456789ABCDEF0123456789"
        assertEquals(valid.lowercase(), AppUpdateChecker.parseSha256Digest("SHA256:$valid"))
    }
}
