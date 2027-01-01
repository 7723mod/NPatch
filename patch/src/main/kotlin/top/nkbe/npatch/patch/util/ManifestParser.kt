package top.nkbe.npatch.patch.util

import com.wind.meditor.utils.Utils
import pxb.android.axml.AxmlParser
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipException
import java.util.zip.ZipFile

/**
 * Created by Wind
 */
object ManifestParser {

    @JvmStatic
    @Throws(IOException::class)
    fun parseManifestFile(input: InputStream): Pair? {
        val parser = AxmlParser(Utils.getBytesFromInputStream(input))
        var packageName: String? = null
        var splitName: String? = null
        var appComponentFactory: String? = null
        var minSdkVersion = 0
        var versionCode = 0
        var versionCodeMajor = 0
        var hasVersionCode = false
        val permissions = ArrayList<String>()
        val usePermissions = ArrayList<String>()
        val authorities = ArrayList<String>()
        val isolatedOrMultiProcessComponents = ArrayList<String>()
        try {
            while (true) {
                val type = parser.next()
                if (type == AxmlParser.END_FILE) {
                    break
                }
                if (type == AxmlParser.START_TAG) {
                    val name = parser.name
                    val attrCount = parser.attrCount
                    for (i in 0 until attrCount) {
                        val attrName = parser.getAttrName(i)
                        val attrNameRes = parser.getAttrResId(i)

                        if ("manifest" == name) {
                            if ("package" == attrName) {
                                packageName = parser.getAttrValue(i)!!.toString()
                            }
                            if ("split" == attrName || attrNameRes == 0x01010549) {
                                splitName = parser.getAttrValue(i)!!.toString()
                            }
                            if ("versionCode" == attrName || attrNameRes == 0x0101021b) {
                                val parsed = parseIntAttr(parser.getAttrValue(i))
                                if (parsed != null) {
                                    versionCode = parsed
                                    hasVersionCode = true
                                }
                            }
                            if ("versionCodeMajor" == attrName || attrNameRes == 0x01010576) {
                                val parsed = parseIntAttr(parser.getAttrValue(i))
                                if (parsed != null) {
                                    versionCodeMajor = parsed
                                    hasVersionCode = true
                                }
                            }
                        }

                        if ("uses-sdk" == name) {
                            if ("minSdkVersion" == attrName) {
                                minSdkVersion = parser.getAttrValue(i)!!.toString().toInt()
                            }
                        }

                        if ("permission" == name) {
                            if ("name" == attrName) {
                                val permissionName = parser.getAttrValue(i)!!.toString()
                                if (!permissionName.startsWith("android")) {
                                    permissions.add(permissionName)
                                }
                            }
                        }

                        if ("uses-permission" == name) {
                            if ("name" == attrName) {
                                val permissionName = parser.getAttrValue(i)!!.toString()
                                if (!permissionName.startsWith("android")) {
                                    usePermissions.add(permissionName)
                                }
                            }
                        }

                        if ("provider" == name) {
                            if ("authorities" == attrName) {
                                val authority = parser.getAttrValue(i)!!.toString()
                                authorities.add(authority)
                            }
                        }

                        if ("appComponentFactory" == attrName || attrNameRes == 0x0101057a) {
                            appComponentFactory = parser.getAttrValue(i)!!.toString()
                        }
                    }

                    if ("service" == name || "activity" == name || "activity-alias" == name ||
                        "provider" == name || "receiver" == name
                    ) {
                        var compName: String? = null
                        var processName: String? = null
                        var isolated = false

                        for (i in 0 until attrCount) {
                            val attrName = parser.getAttrName(i)
                            val attrNameRes = parser.getAttrResId(i)
                            val attrVal = parser.getAttrValue(i)
                            val valStr = attrVal?.toString() ?: ""

                            if ("name" == attrName || attrNameRes == 0x01010003) {
                                compName = valStr
                            } else if ("process" == attrName || attrNameRes == 0x01010011) {
                                processName = valStr
                            } else if ("isolatedProcess" == attrName || attrNameRes == 0x01010376) {
                                isolated = "true".equals(valStr, ignoreCase = true)
                            }
                        }

                        if (isolated || (processName != null && processName.startsWith(":"))) {
                            val desc = (compName ?: name) +
                                (if (processName != null) " [process=$processName]" else "") +
                                (if (isolated) " [isolated=true]" else "")
                            isolatedOrMultiProcessComponents.add(desc)
                        }
                    }
                }
            }
        } catch (_: Exception) {
            return null
        }

        val originalVersionCode = if (hasVersionCode) {
            combineVersionCode(versionCode, versionCodeMajor)
        } else {
            0L
        }

        return Pair(packageName, splitName, appComponentFactory, minSdkVersion).apply {
            this.originalVersionCode = originalVersionCode
            this.permissions = permissions
            this.use_permissions = usePermissions
            this.authorities = authorities
            this.isolatedOrMultiProcessComponents = isolatedOrMultiProcessComponents
        }
    }

    internal fun combineVersionCode(versionCode: Int, versionCodeMajor: Int): Long {
        return ((versionCodeMajor.toLong() and 0xFFFFFFFFL) shl 32) or (versionCode.toLong() and 0xFFFFFFFFL)
    }

    private fun parseIntAttr(value: Any?): Int? {
        return when (value) {
            is Number -> value.toInt()
            else -> value?.toString()?.toIntOrNull()
        }
    }

    /**
     * Get the package name and the main application name from the manifest file or APK
     */
    @JvmStatic
    @Throws(IOException::class)
    fun parseManifestFile(filePath: String): Pair? {
        val file = File(filePath)
        if (!file.exists()) {
            return null
        }
        try {
            ZipFile(file).use { zipFile ->
                val manifestEntry = zipFile.getEntry("AndroidManifest.xml")
                if (manifestEntry != null) {
                    zipFile.getInputStream(manifestEntry).use { input ->
                        return parseManifestFile(input)
                    }
                }
            }
        } catch (_: ZipException) {
            // Not a zip/apk file, fallback to treating as standalone binary XML
        }
        FileInputStream(file).use { input ->
            return parseManifestFile(input)
        }
    }

    class Pair(
        val packageName: String?,
        val splitName: String?,
        val appComponentFactory: String?,
        val minSdkVersion: Int,
    ) {
        var originalVersionCode: Long = 0L
        var permissions: List<String>? = null
        var use_permissions: List<String>? = null
        var authorities: List<String>? = null
        var isolatedOrMultiProcessComponents: List<String> = ArrayList()
            set(value) {
                field = value
            }

        constructor(
            packageName: String?,
            appComponentFactory: String?,
            minSdkVersion: Int,
        ) : this(packageName, null, appComponentFactory, minSdkVersion)

        fun hasIsolatedOrMultiProcessComponents(): Boolean {
            return isolatedOrMultiProcessComponents.isNotEmpty()
        }

        fun getIsolatedOrMultiProcessCount(): Int {
            return isolatedOrMultiProcessComponents.size
        }
    }
}
