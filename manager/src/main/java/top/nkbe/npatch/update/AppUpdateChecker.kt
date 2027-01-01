package top.nkbe.npatch.update

import android.content.Context
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import top.nkbe.npatch.BuildConfig
import top.nkbe.npatch.network.NetworkDns
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.TimeUnit

data class AppUpdateInfo(
    val tagName: String,
    val releaseName: String,
    val versionName: String,
    val versionCode: Int?,
    val releaseNotes: String,
    val htmlUrl: String,
    val apkAssetName: String?,
    val apkDownloadUrl: String?,
    val apkSizeBytes: Long,
    val apkSha256: String?,
)

object AppUpdateChecker {
    const val LATEST_RELEASE_API_URL = "https://api.github.com/repos/7723mod/NPatch/releases/latest"
    const val RELEASES_PAGE_URL = "https://github.com/7723mod/NPatch/releases/latest"

    private val ASSET_VERSION_CODE_REGEX = Regex(
        pattern = """-v[0-9]+(?:\.[0-9]+)*-([0-9]+)-.*\.apk$""",
        option = RegexOption.IGNORE_CASE,
    )
    private val VERSION_SPLIT_REGEX = Regex("""^([0-9]+(?:\.[0-9]+)*)(?:[-+].*)?$""")
    private val HEX_64_REGEX = Regex("""^[0-9a-f]{64}$""")
    private val DOCS_FOOTER_REGEX = Regex(
        pattern = """(?m)(?:\r?\n---\s*)?\r?\n###\s+Documentation\s*&\s*Guides[\s\S]*$""",
    )
    private val ENGLISH_HEADING_REGEX = Regex("""(?m)^##\s+English\s*$""")
    private val CHINESE_HEADING_REGEX = Regex("""(?m)^##\s+中文\s*$""")

    fun parseReleaseJson(jsonBody: String): AppUpdateInfo? {
        val root = JsonParser.parseString(jsonBody).takeIf { it.isJsonObject }?.asJsonObject
            ?: return null
        if (root.booleanOrFalse("draft") || root.booleanOrFalse("prerelease")) {
            return null
        }
        val tagName = root.stringOrNull("tag_name")?.trim().orEmpty()
        if (tagName.isEmpty()) return null

        val versionName = normalizeVersionName(tagName)
        val releaseName = root.stringOrNull("name")?.trim().takeUnless { it.isNullOrEmpty() } ?: tagName
        val releaseNotes = root.stringOrNull("body").orEmpty()
        val htmlUrl = root.stringOrNull("html_url")?.trim().takeUnless { it.isNullOrEmpty() }
            ?: RELEASES_PAGE_URL

        val selectedAsset = selectApkAsset(root)
        val apkName = selectedAsset?.stringOrNull("name")?.trim().takeUnless { it.isNullOrEmpty() }
        val apkUrl = selectedAsset?.stringOrNull("browser_download_url")?.trim()
            .takeUnless { it.isNullOrEmpty() }
        val apkSize = selectedAsset?.longOrZero("size") ?: 0L
        val apkSha256 = parseSha256Digest(selectedAsset?.stringOrNull("digest"))
        val versionCode = parseVersionCodeFromAssetName(apkName)

        return AppUpdateInfo(
            tagName = tagName,
            releaseName = releaseName,
            versionName = versionName,
            versionCode = versionCode,
            releaseNotes = releaseNotes,
            htmlUrl = htmlUrl,
            apkAssetName = apkName,
            apkDownloadUrl = apkUrl,
            apkSizeBytes = apkSize,
            apkSha256 = apkSha256,
        )
    }

    private fun selectApkAsset(root: JsonObject): JsonObject? {
        val assets = root.get("assets")?.takeIf { it.isJsonArray }?.asJsonArray ?: return null
        var managerApk: JsonObject? = null
        var npatchApk: JsonObject? = null
        var anyApk: JsonObject? = null
        for (element in assets) {
            if (!element.isJsonObject) continue
            val obj = element.asJsonObject
            val name = obj.stringOrNull("name")?.lowercase(Locale.ROOT) ?: continue
            val url = obj.stringOrNull("browser_download_url") ?: continue
            if (!name.endsWith(".apk") || url.isBlank()) continue
            when {
                name.startsWith("manager-") && managerApk == null -> managerApk = obj
                name.startsWith("npatch-") && npatchApk == null -> npatchApk = obj
                anyApk == null -> anyApk = obj
            }
        }
        return managerApk ?: npatchApk ?: anyApk
    }

    fun parseVersionCodeFromAssetName(name: String?): Int? {
        if (name.isNullOrBlank()) return null
        return ASSET_VERSION_CODE_REGEX.find(name)?.groupValues?.getOrNull(1)?.toIntOrNull()
    }

    fun parseSha256Digest(digest: String?): String? {
        if (digest.isNullOrBlank()) return null
        val trimmed = digest.trim()
        if (!trimmed.startsWith("sha256:", ignoreCase = true)) return null
        val hex = trimmed.substring(7).trim().lowercase(Locale.ROOT)
        return hex.takeIf { HEX_64_REGEX.matches(it) }
    }

    fun normalizeVersionName(raw: String): String =
        raw.trim().removePrefix("v").removePrefix("V")

    fun isNewerVersion(
        remoteVersionName: String,
        remoteVersionCode: Int?,
        currentVersionName: String,
        currentVersionCode: Int,
    ): Boolean {
        val remoteNorm = normalizeVersionName(remoteVersionName)
        val currentNorm = normalizeVersionName(currentVersionName)

        val remoteMatch = VERSION_SPLIT_REGEX.matchEntire(remoteNorm)
        val currentMatch = VERSION_SPLIT_REGEX.matchEntire(currentNorm)
        if (remoteMatch == null || currentMatch == null) {
            return remoteVersionCode != null && remoteVersionCode > currentVersionCode
        }

        val remoteParts = remoteMatch.groupValues[1].split('.').map { it.toIntOrNull() ?: 0 }
        val currentParts = currentMatch.groupValues[1].split('.').map { it.toIntOrNull() ?: 0 }
        val maxLen = maxOf(remoteParts.size, currentParts.size)
        for (i in 0 until maxLen) {
            val r = remoteParts.getOrElse(i) { 0 }
            val c = currentParts.getOrElse(i) { 0 }
            if (r != c) return r > c
        }

        val remoteHasPrerelease = remoteNorm.contains('-')
        val currentHasPrerelease = currentNorm.contains('-')
        if (currentHasPrerelease && !remoteHasPrerelease) return true
        if (remoteHasPrerelease && !currentHasPrerelease) return false

        return remoteVersionCode != null && remoteVersionCode > currentVersionCode
    }

    fun extractLocalizedNotes(rawBody: String, isChinese: Boolean): String {
        val withoutFooter = DOCS_FOOTER_REGEX.replace(rawBody, "").trim()
        if (withoutFooter.isEmpty()) return ""

        val enMatch = ENGLISH_HEADING_REGEX.find(withoutFooter)
        val zhMatch = CHINESE_HEADING_REGEX.find(withoutFooter)
        if (enMatch == null || zhMatch == null) {
            return withoutFooter
        }

        val rawSection = if (isChinese) {
            if (zhMatch.range.first > enMatch.range.first) {
                withoutFooter.substring(zhMatch.range.last + 1)
            } else {
                withoutFooter.substring(zhMatch.range.last + 1, enMatch.range.first)
            }
        } else {
            if (enMatch.range.first < zhMatch.range.first) {
                withoutFooter.substring(enMatch.range.last + 1, zhMatch.range.first)
            } else {
                withoutFooter.substring(enMatch.range.last + 1)
            }
        }

        return rawSection.trim().removeSuffix("---").trim()
    }

    suspend fun fetchLatestRelease(client: OkHttpClient = NetworkDns.client()): AppUpdateInfo? =
        withContext(Dispatchers.IO) {
            val requestClient = client.newBuilder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(20, TimeUnit.SECONDS)
                .build()
            val request = Request.Builder()
                .url(LATEST_RELEASE_API_URL)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "NPatch/${BuildConfig.VERSION_NAME}")
                .build()
            requestClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("HTTP ${response.code}")
                }
                val body = response.body.string()
                parseReleaseJson(body)
            }
        }

    suspend fun downloadApk(
        context: Context,
        info: AppUpdateInfo,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit,
        onCallCreated: (Call?) -> Unit = {},
    ): File = withContext(Dispatchers.IO) {
        val downloadUrl = info.apkDownloadUrl
            ?: throw IOException("Release does not contain an APK asset")

        val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
        val sanitizedName = sanitizeApkFileName(info.apkAssetName, info.versionName)
        val targetFile = File(updatesDir, sanitizedName)

        if (isValidCachedApk(targetFile, info)) {
            onProgress(targetFile.length(), targetFile.length())
            return@withContext targetFile
        }

        updatesDir.listFiles().orEmpty().forEach { existing ->
            if (existing.isFile) existing.delete()
        }

        val tmpFile = File(updatesDir, "$sanitizedName.tmp")
        val downloadClient = NetworkDns.client().newBuilder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
        val request = Request.Builder()
            .url(downloadUrl)
            .header("User-Agent", "NPatch/${BuildConfig.VERSION_NAME}")
            .build()

        val call = downloadClient.newCall(request)
        onCallCreated(call)
        try {
            call.execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("HTTP ${response.code}")
                }
                val body = response.body
                val headerLength = body.contentLength()
                val totalBytes = when {
                    headerLength > 0L -> headerLength
                    info.apkSizeBytes > 0L -> info.apkSizeBytes
                    else -> -1L
                }
                val digest = MessageDigest.getInstance("SHA-256")
                var downloaded = 0L
                var lastReportMs = 0L

                body.byteStream().use { input ->
                    FileOutputStream(tmpFile).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                            digest.update(buffer, 0, read)
                            downloaded += read
                            val now = System.currentTimeMillis()
                            if (now - lastReportMs >= 80L || (totalBytes > 0L && downloaded >= totalBytes)) {
                                lastReportMs = now
                                onProgress(downloaded, totalBytes)
                            }
                        }
                        output.flush()
                    }
                }

                if (downloaded <= 0L) {
                    throw IOException("Downloaded APK is empty")
                }
                if (headerLength > 0L && downloaded != headerLength) {
                    throw IOException("Incomplete download ($downloaded / $headerLength bytes)")
                }
                val actualSha256 = digest.digest().toHexLower()
                val expectedSha256 = info.apkSha256
                if (expectedSha256 != null && actualSha256 != expectedSha256) {
                    throw IOException("SHA-256 verification failed")
                }

                if (targetFile.exists()) targetFile.delete()
                if (!tmpFile.renameTo(targetFile)) {
                    throw IOException("Failed to finalize downloaded APK")
                }
                onProgress(downloaded, downloaded)
                targetFile
            }
        } catch (t: Throwable) {
            tmpFile.delete()
            throw t
        } finally {
            onCallCreated(null)
        }
    }

    private fun isValidCachedApk(file: File, info: AppUpdateInfo): Boolean {
        if (!file.isFile || file.length() <= 0L) return false
        if (info.apkSizeBytes > 0L && file.length() != info.apkSizeBytes) return false
        val expectedSha256 = info.apkSha256 ?: return false
        return runCatching { sha256Hex(file) == expectedSha256 }.getOrDefault(false)
    }

    private fun sanitizeApkFileName(rawName: String?, versionName: String): String {
        val base = rawName?.substringAfterLast('/')?.substringAfterLast('\\')
            ?.replace(Regex("[^A-Za-z0-9._-]"), "_")
            ?.takeIf { it.isNotBlank() && it.endsWith(".apk", ignoreCase = true) }
        return base ?: "NPatch-${versionName.replace(Regex("[^A-Za-z0-9._-]"), "_")}.apk"
    }

    fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(16 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().toHexLower()
    }

    private fun ByteArray.toHexLower(): String {
        val chars = CharArray(size * 2)
        val digits = "0123456789abcdef"
        for (i in indices) {
            val v = this[i].toInt() and 0xFF
            chars[i * 2] = digits[v ushr 4]
            chars[i * 2 + 1] = digits[v and 0x0F]
        }
        return String(chars)
    }

    private fun JsonObject.stringOrNull(key: String): String? =
        get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString

    private fun JsonObject.booleanOrFalse(key: String): Boolean =
        get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isBoolean }?.asBoolean ?: false

    private fun JsonObject.longOrZero(key: String): Long =
        get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asLong ?: 0L
}
