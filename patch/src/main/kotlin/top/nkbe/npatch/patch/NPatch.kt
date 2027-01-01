package top.nkbe.npatch.patch

import com.beust.jcommander.JCommander
import com.beust.jcommander.Parameter
import com.beust.jcommander.ParameterException
import com.google.gson.Gson
import com.wind.meditor.core.ManifestEditor
import com.wind.meditor.property.AttributeItem
import com.wind.meditor.property.ModificationProperty
import com.wind.meditor.utils.NodeValue
import org.apache.commons.io.FilenameUtils
import org.apache.commons.io.IOUtils
import top.nkbe.npatch.patch.util.ApkSignatureHelper
import top.nkbe.npatch.patch.util.JavaLogger
import top.nkbe.npatch.patch.util.KeyStoreHelper
import top.nkbe.npatch.patch.util.Logger
import top.nkbe.npatch.patch.util.ManifestParser
import top.nkbe.npatch.share.Constants
import top.nkbe.npatch.share.Constants.CONFIG_ASSET_PATH
import top.nkbe.npatch.share.Constants.EMBEDDED_MODULES_ASSET_PATH
import top.nkbe.npatch.share.Constants.LOADER_DEX_ASSET_PATH
import top.nkbe.npatch.share.Constants.ORIGINAL_APK_ASSET_PATH
import top.nkbe.npatch.share.Constants.PROXY_APP_COMPONENT_FACTORY
import top.nkbe.npatch.share.LSPConfig
import top.nkbe.npatch.share.PatchConfig
import top.nkbe.nza.dex.DexShimBuilder
import top.nkbe.nza.sign.GenericSignatureKey
import top.nkbe.nza.sign.SignatureKey
import top.nkbe.nza.sign.V2V3SchemeSigner
import top.nkbe.nza.zip.ZipConstant
import top.nkbe.nza.zip.ZipEntry
import top.nkbe.nza.zip.ZipFile
import top.nkbe.nza.zip.ZipMaker
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.security.Provider
import java.security.Security
import java.security.cert.X509Certificate
import java.util.Arrays
import java.util.Base64
import java.util.Locale
import java.util.regex.Pattern
import kotlin.system.exitProcess

class NPatch(
    private val logger: Logger,
    vararg args: String,
) {
    internal class PatchError : Error {
        constructor(message: String, cause: Throwable?) : super(message, cause)
        constructor(message: String) : super(message)
    }

    @field:Parameter(description = "apks")
    private var apkPaths: MutableList<String> = ArrayList()

    @field:Parameter(names = ["-h", "--help"], help = true, order = 0, description = "Print this message")
    private var help = false

    @field:Parameter(names = ["-o", "--output"], description = "Output directory")
    private var outputPath = "."

    @field:Parameter(names = ["-f", "--force"], description = "Force overwrite exists output file")
    private var forceOverwrite = false

    @field:Parameter(names = ["-p", "--newpackage"], description = "Patch with new package")
    private var newPackageName = ""

    @field:Parameter(names = ["-d", "--debuggable"], description = "Set app to be debuggable")
    private var debuggableFlag = false

    @field:Parameter(
        names = ["-l", "--sigbypasslv"],
        description = "Signature bypass mode. 0: None, 1: Basic, 2: High, 3: Extreme, 4: Seccomp. default 1"
    )
    private var sigbypassLevel = 1

    @field:Parameter(names = ["--provider"], description = "Inject Provider to manager data files")
    private var isInjectProvider = false

    @field:Parameter(names = ["--installerSource"], description = "Original app installer source")
    private var installerSource = ""

    @field:Parameter(names = ["--useMicroG"], description = "Redirect GMS calls to community MicroG")
    private var useMicroG = false

    @field:Parameter(names = ["--outputLog"], arity = 1, description = "Output Log to Media")
    private var outputLog = true

    @field:Parameter(
        names = ["--hidelibs"],
        description = "Exempt basic environment checks by sanitizing ART and sensitive system library visibility"
    )
    private var hideLibs = false

    @field:Parameter(
        names = ["--cleartext", "--usesCleartextTraffic"],
        description = "Force android:usesCleartextTraffic=\"true\" in manifest to allow plain HTTP traffic"
    )
    private var usesCleartextTraffic = false

    @field:Parameter(names = ["--name"], description = "Override the patched app's launcher label")
    private var labelOverride: String? = null

    @field:Parameter(
        names = ["--extract-libs"],
        description = "Force android:extractNativeLibs=\"true\" in the manifest so the installer unpacks the app's native libraries"
    )
    private var extractNativeLibs = false

    @field:Parameter(
        names = ["--add-permission"],
        description = "Add <uses-permission> to manifest. Repeat flag for multiple permissions."
    )
    private var addPermissions: MutableList<String> = ArrayList()

    @field:Parameter(
        names = ["-k", "--keystore"],
        arity = 4,
        description = "Set custom signature keystore. Followed by 4 arguments: keystore path, keystore password, keystore alias, keystore alias password"
    )
    private var keystoreArgs: MutableList<String>? = null

    @field:Parameter(names = ["-npa", "--npatch-keystore"], description = "Use built-in NPatch keystore")
    private var useNpatchKeystore = false

    @field:Parameter(names = ["-fpa", "--fpa-keystore"], description = "Use built-in FPA keystore")
    private var useFpaKeystore = false

    @field:Parameter(names = ["--manager"], description = "Use manager (Cannot work with embedding modules)")
    private var useManager = false

    @field:Parameter(
        names = ["--injectdex"],
        description = "[Advanced/Opt-in] Physically inject the loader DEX into the main DEX sequence for isolated process and sub-process loading. Only enable this workaround if your modules explicitly need to hook sub-processes."
    )
    private var injectDex = false

    @field:Parameter(
        names = ["-r", "--allowdown"],
        description = "Allow downgrade installation by overriding versionCode to 1 (In most cases, the app can still get the correct versionCode)"
    )
    private var overrideVersionCode = false

    @field:Parameter(names = ["--versioncode"], description = "Custom versionCode used when --allowdown is enabled. default 1")
    private var overrideVersionCodeValue = 1

    @field:Parameter(names = ["--override-target-sdk"], description = "Override patched app's target SDK version")
    private var overrideTargetSdk = false

    @field:Parameter(names = ["--target-sdk"], description = "Custom target SDK version value")
    private var overrideTargetSdkValue = 28

    @field:Parameter(names = ["-v", "--verbose"], description = "Verbose output")
    private var verbose = false

    @field:Parameter(names = ["-m", "--embed"], description = "Embed provided modules to apk")
    private var modules: MutableList<String> = ArrayList()

    private var packageName: String? = null
    private val jCommander: JCommander = JCommander.newBuilder().addObject(this).build()
    private var usageError = false

    init {
        try {
            jCommander.parse(*args)
        } catch (e: ParameterException) {
            logger.e(e.message + "\n")
            help = true
            usageError = true
        }
        if (apkPaths.isEmpty()) {
            logger.e("No apk specified\n")
            help = true
            usageError = true
        }
        if (modules.isNotEmpty() && useManager) {
            logger.e("Should not use --embed and --manager at the same time\n")
            help = true
            usageError = true
        }
        if (keystoreArgs != null && (useNpatchKeystore || useFpaKeystore)) {
            logger.e("Cannot use -k with -npa or -fpa\n")
            help = true
            usageError = true
        }
        if (useNpatchKeystore && useFpaKeystore) {
            logger.e("Cannot use -npa and -fpa at the same time\n")
            help = true
            usageError = true
        }
        if (sigbypassLevel < Constants.SIGBYPASS_NONE ||
            sigbypassLevel > Constants.SIGBYPASS_SECCOMP
        ) {
            logger.e("Signature bypass level must be between 0 and 4\n")
            help = true
            usageError = true
        }
        logger.verbose = verbose
    }

    @Throws(PatchError::class, IOException::class)
    fun doCommandLine() {
        for (apk in apkPaths) {
            val srcApkFile = File(apk).absoluteFile
            val apkFileName = srcApkFile.name

            val outputDir = File(outputPath)
            outputDir.mkdirs()

            val outputFile = File(
                outputDir,
                String.format(
                    Locale.US, "%s-%d-npatched.apk",
                    FilenameUtils.getBaseName(apkFileName),
                    LSPConfig.instance.VERSION_CODE
                )
            ).absoluteFile

            if (outputFile.exists() && !forceOverwrite) {
                throw PatchError(outputFile.absolutePath + " exists. Use --force to overwrite")
            }
            logger.i("Processing $srcApkFile -> $outputFile")

            patch(srcApkFile, outputFile)
        }
    }

    @Throws(PatchError::class, IOException::class)
    fun patch(srcApkFile: File, outputFile: File) {
        if (!srcApkFile.exists()) {
            throw PatchError("The source apk file does not exit. Please provide a correct path.")
        }

        outputFile.delete()

        logger.d("apk path: $srcApkFile")
        logger.i("Parsing original apk...")

        val pair: ManifestParser.Pair?
        ZipFile(srcApkFile).use { tempSrc ->
            val manifestEntry = tempSrc.getEntry(ANDROID_MANIFEST_XML)
                ?: throw PatchError("Provided file is not a valid apk")
            tempSrc.getInputStream(manifestEntry).use { input ->
                pair = ManifestParser.parseManifestFile(input)
            }
        }
        if (pair == null) {
            throw PatchError("Failed to parse AndroidManifest.xml")
        }

        val appComponentFactory = pair.appComponentFactory
        val minSdkVersion = pair.minSdkVersion
        val effectiveMinSdk = maxOf(minSdkVersion, 28)
        packageName = pair.packageName

        val originPackage = pair.packageName
        val newPackage = if (newPackageName.isEmpty()) originPackage else newPackageName

        val isSplit = apkPaths.size > 1 && !pair.splitName.isNullOrEmpty()
        val embedOriginal = shouldEmbedOriginal(isSplit, sigbypassLevel)
        val keepOriginalOuterDex = shouldKeepOriginalOuterDex(injectDex, embedOriginal)

        // Entry-hook mode: the host already declares its own appComponentFactory. Instead of
        // overwriting the manifest to name our stub (a foreign-class IOC visible to any static
        // scan), keep the host's declared name and inject a tiny shim class of that name whose
        // superclass is our stub, so the platform's instantiation of it triggers our bootstrap.
        // This relies on the original dex files being omitted from the outer APK. Both --injectdex
        // and SIGBYPASS_NONE (Lv0, where origin.apk is not embedded) keep original dexes in the
        // outer APK, so the host's own factory would shadow the shim and bootstrap would never run;
        // name the stub explicitly in those cases.
        // Package-relative names (leading '.' or unqualified names without '.') are left to the
        // default path: resolving them correctly under package rename is ambiguous, and the
        // fallback (naming the stub) never regresses.
        val entryHookMode = shouldUseEntryHookMode(keepOriginalOuterDex, appComponentFactory)

        logger.d("original appComponentFactory class: $appComponentFactory")
        logger.d("original split name: ${pair.splitName}")
        logger.d("original minSdkVersion: $minSdkVersion")
        logger.d("original versionCode: ${pair.originalVersionCode}")

        logger.i("permissions size: ${pair.permissions?.size ?: 0}")
        logger.i("use-permissions size: ${pair.use_permissions?.size ?: 0}")
        logger.i("authorities size: ${pair.authorities?.size ?: 0}")

        if (pair.hasIsolatedOrMultiProcessComponents()) {
            logger.i("--------------------------------------------------")
            logger.i("[Analysis Hint] Detected ${pair.getIsolatedOrMultiProcessCount()} isolated/multi-process component(s):")
            for (comp in pair.isolatedOrMultiProcessComponents) {
                logger.i("  - $comp")
            }
            if (!keepOriginalOuterDex) {
                logger.i("If your modules need to hook these sub-processes (e.g. sandbox/isolated), you can enable --injectdex.")
                logger.i("(Default: disabled. Most UI and business modules only hook the main process)")
            } else {
                logger.i("Original DEX files kept in outer APK: Loader DEX will be injected into the main DEX sequence for sub-process support.")
            }
            logger.i("--------------------------------------------------")
        }

        val signatureKey: SignatureKey = try {
            val customKeystoreArgs = keystoreArgs
            if (useNpatchKeystore || (!useFpaKeystore && customKeystoreArgs == null)) {
                logger.i("Signing apk with built-in NPatch keystore (V2+V3, minSdk $effectiveMinSdk)...")
                loadBuiltinKey("assets/npatch.key", NPATCH_KEYSTORE_PASSWORD_ENC, NPATCH_KEY_ALIAS_ENC)
            } else if (useFpaKeystore) {
                logger.i("Signing apk with built-in FPA keystore (V2+V3, minSdk $effectiveMinSdk)...")
                loadBuiltinKey("assets/fpa_app.key", FPA_KEYSTORE_PASSWORD_ENC, FPA_KEY_ALIAS_ENC)
            } else {
                logger.i("Signing apk with custom keystore (V2+V3, minSdk $effectiveMinSdk)...")
                loadCustomKey(customKeystoreArgs!!)
            }
        } catch (e: Exception) {
            throw PatchError("Failed to load signing key", e)
        }

        try {
            ZipFile(srcApkFile).use { srcZip ->
                ZipMaker(outputFile).use { zipMaker ->
                    val addedEntries = HashSet<String>()
                    val manifestEntry = srcZip.getEntry(ANDROID_MANIFEST_XML)
                        ?: throw PatchError("Provided file is not a valid apk")

                    if (isSplit) {
                        val splitDisplayName = if (!pair.splitName.isNullOrEmpty()) {
                            pair.splitName
                        } else {
                            srcApkFile.name
                        }
                        logger.i("Packing split apk: $splitDisplayName...")
                        val needModifyManifest = newPackage != originPackage || overrideVersionCode || overrideTargetSdk || extractNativeLibs
                        val manifestBytes: ByteArray = if (needModifyManifest) {
                            val splitProperty = ModificationProperty()
                            if (overrideVersionCode) {
                                splitProperty.addManifestAttribute(AttributeItem(NodeValue.Manifest.VERSION_CODE, overrideVersionCodeValue))
                            }
                            if (overrideTargetSdk) {
                                splitProperty.addUsesSdkAttribute(AttributeItem(NodeValue.UsesSDK.TARGET_SDK_VERSION, overrideTargetSdkValue))
                            }
                            if (extractNativeLibs) {
                                splitProperty.addApplicationAttribute(AttributeItem(NodeValue.Application.EXTRACTNATIVELIBS, java.lang.Boolean.TRUE))
                            }
                            if (newPackage != originPackage && newPackage != null) {
                                splitProperty.addManifestAttribute(AttributeItem(NodeValue.Manifest.PACKAGE, newPackage).setNamespace(null))
                            }
                            try {
                                srcZip.getInputStream(manifestEntry).use { xmlIs ->
                                    ByteArrayOutputStream().use { os ->
                                        ManifestEditor(xmlIs, os, splitProperty).processManifest()
                                        os.toByteArray()
                                    }
                                }
                            } catch (e: Throwable) {
                                logger.e("Failed to modify split manifest: ${e.message}, falling back to copy")
                                srcZip.getInputStream(manifestEntry).use { xmlIs ->
                                    IOUtils.toByteArray(xmlIs)
                                }
                            }
                        } else {
                            srcZip.getInputStream(manifestEntry).use { xmlIs ->
                                IOUtils.toByteArray(xmlIs)
                            }
                        }

                        zipMaker.putNextEntry(ANDROID_MANIFEST_XML)
                        zipMaker.write(manifestBytes)
                        zipMaker.closeEntry()
                        addedEntries.add(ANDROID_MANIFEST_XML)

                        for (entry in srcZip.getEntries()) {
                            val name = entry.name
                            if (addedEntries.contains(name)) continue
                            if (name == ANDROID_MANIFEST_XML) continue

                            try {
                                copyEntry(srcZip, zipMaker, entry)
                            } catch (e: Throwable) {
                                throw PatchError("Error when copying split entry: $name", e)
                            }
                            addedEntries.add(name)
                        }
                    } else {
                        logger.i("Patching apk...")
                        var originalSignature: String? = null
                        if (sigbypassLevel > Constants.SIGBYPASS_NONE) {
                            originalSignature = ApkSignatureHelper.getApkSignInfo(srcApkFile.absolutePath)
                            if (originalSignature.isNullOrEmpty()) {
                                throw PatchError("get original signature failed")
                            }
                            logger.d("Original signature\n$originalSignature")
                        }

                        // modify manifest
                        val recordedOriginalVersionCode = if (overrideVersionCode) pair.originalVersionCode else 0L
                        if (overrideVersionCode && recordedOriginalVersionCode > 0L) {
                            logger.i("Preserving original versionCode $recordedOriginalVersionCode for runtime restoration")
                        }
                        val config = PatchConfig(
                            useManager,
                            debuggableFlag,
                            overrideVersionCode,
                            overrideVersionCodeValue,
                            sigbypassLevel,
                            originalSignature,
                            appComponentFactory,
                            isInjectProvider,
                            outputLog,
                            newPackage,
                            useMicroG,
                            hideLibs && sigbypassLevel > Constants.SIGBYPASS_NONE,
                            usesCleartextTraffic,
                            overrideTargetSdk,
                            overrideTargetSdkValue,
                            recordedOriginalVersionCode
                        )
                        val configBytes = Gson().toJson(config).toByteArray(StandardCharsets.UTF_8)
                        val metadata = Base64.getEncoder().encodeToString(configBytes)

                        val modifiedManifestBytes: ByteArray = try {
                            srcZip.getInputStream(manifestEntry).use { xmlIs ->
                                modifyManifestFile(xmlIs, metadata, minSdkVersion, originPackage, newPackage, originalSignature, entryHookMode)
                            }
                        } catch (e: Throwable) {
                            throw PatchError("Error when modifying manifest", e)
                        }

                        zipMaker.putNextEntry(ANDROID_MANIFEST_XML)
                        zipMaker.write(modifiedManifestBytes)
                        zipMaker.closeEntry()
                        addedEntries.add(ANDROID_MANIFEST_XML)

                        logger.i("Adding config...")
                        zipMaker.putNextEntry(CONFIG_ASSET_PATH)
                        zipMaker.write(configBytes)
                        zipMaker.closeEntry()
                        addedEntries.add(CONFIG_ASSET_PATH)

                        injectLoader(srcZip, zipMaker, addedEntries, keepOriginalOuterDex)

                        if (entryHookMode && appComponentFactory != null) {
                            injectFactoryShim(zipMaker, addedEntries, appComponentFactory)
                        }

                        if (isInjectProvider) {
                            injectProviderDex(srcZip, zipMaker, addedEntries)
                        }

                        logger.i("Adding loader dex...")
                        try {
                            val loaderStream = javaClass.classLoader.getResourceAsStream(LOADER_DEX_ASSET_PATH)
                                ?: throw PatchError("Fatal: Could not find $LOADER_DEX_ASSET_PATH in the patcher resources!")
                            loaderStream.use { input ->
                                zipMaker.putNextEntry(LOADER_DEX_ASSET_PATH)
                                zipMaker.writeFully(input)
                                zipMaker.closeEntry()
                                addedEntries.add(LOADER_DEX_ASSET_PATH)
                            }
                        } catch (e: PatchError) {
                            throw e
                        } catch (e: Throwable) {
                            throw PatchError("Error when adding loader.bin", e)
                        }

                        logger.i("Adding native lib...")
                        val detectedLibAbis = collectTargetLibAbis(srcApkFile, srcZip, originPackage)
                        val targetArches = resolveTargetNativeArches(detectedLibAbis)
                        if (detectedLibAbis.isEmpty()) {
                            logger.i("No native libs detected in target APK; packing all supported ABIs: ${targetArches.joinToString()}")
                        } else if (targetArches == ARCHES && detectedLibAbis.none { normalizeLibAbi(it) in ARCHES }) {
                            logger.i("Target APK ABIs (${detectedLibAbis.joinToString()}) do not match supported NPatch ABIs; falling back to all: ${targetArches.joinToString()}")
                        } else {
                            logger.i("Target APK ABIs (${detectedLibAbis.joinToString()}) -> packing NPatch native libs: ${targetArches.joinToString()}")
                        }
                        var addedAny = false
                        for (arch in targetArches) {
                            val targetEntryName = "assets/npatch/so/$arch/libnpatch.so"
                            val binResName = "assets/npatch/so/$arch/libnpatch.bin"
                            val rawInput = javaClass.classLoader.getResourceAsStream(binResName)
                                ?: javaClass.classLoader.getResourceAsStream(targetEntryName)
                            if (rawInput != null) {
                                try {
                                    rawInput.use { input ->
                                        zipMaker.method = ZipMaker.METHOD_STORED
                                        zipMaker.putNextEntry(targetEntryName)
                                        zipMaker.writeFully(input)
                                        zipMaker.closeEntry()
                                        zipMaker.method = ZipMaker.METHOD_DEFLATED
                                        addedEntries.add(targetEntryName)
                                        logger.d("added $targetEntryName")
                                        addedAny = true
                                    }
                                } catch (e: Throwable) {
                                    throw PatchError("Error when adding native lib $arch", e)
                                }
                            }
                        }
                        if (!addedAny) {
                            val rawInput = javaClass.classLoader.getResourceAsStream("assets/npatch/libnpatch.bin")
                                ?: javaClass.classLoader.getResourceAsStream(NATIVE_LIB_ASSET_PATH)
                            if (rawInput != null) {
                                try {
                                    rawInput.use { input ->
                                        zipMaker.method = ZipMaker.METHOD_STORED
                                        zipMaker.putNextEntry(NATIVE_LIB_ASSET_PATH)
                                        zipMaker.writeFully(input)
                                        zipMaker.closeEntry()
                                        zipMaker.method = ZipMaker.METHOD_DEFLATED
                                        addedEntries.add(NATIVE_LIB_ASSET_PATH)
                                        logger.d("added $NATIVE_LIB_ASSET_PATH")
                                        addedAny = true
                                    }
                                } catch (e: Throwable) {
                                    throw PatchError("Error when adding native lib fallback", e)
                                }
                            }
                        }
                        if (!addedAny) {
                            throw PatchError("Fatal: Could not find any native lib in the patcher resources!")
                        }

                        if (!useManager) {
                            embedModules(zipMaker, addedEntries)
                        }

                        var hostEntryHolder: ZipMaker.HostEntryHolder? = null
                        if (embedOriginal) {
                            logger.d("Creating nested apk link...")
                            hostEntryHolder = zipMaker.putNextHostEntry(ORIGINAL_APK_ASSET_PATH, srcZip)
                            addedEntries.add(ORIGINAL_APK_ASSET_PATH)
                        }

                        for (entry in srcZip.getEntries()) {
                            val name = entry.name
                            if (addedEntries.contains(name)) continue
                            if (!keepOriginalOuterDex && isDexEntry(name)) continue
                            if (name == ANDROID_MANIFEST_XML) continue

                            var linked = false
                            if (hostEntryHolder != null) {
                                try {
                                    hostEntryHolder.putNextVirtualEntry(name)
                                    linked = true
                                } catch (_: IOException) {
                                    logger.e("Failed to link entry: $name, falling back to copy.")
                                }
                            }

                            if (!linked) {
                                try {
                                    copyEntry(srcZip, zipMaker, entry)
                                } catch (e: Throwable) {
                                    throw PatchError("Error when copying entry: $name", e)
                                }
                            }
                            addedEntries.add(name)
                        }
                    }
                }
            }
        } catch (e: PatchError) {
            outputFile.delete()
            throw e
        } catch (e: Throwable) {
            outputFile.delete()
            throw PatchError("Error when building apk", e)
        }

        logger.i("Signing output APK with V2 + V3...")
        try {
            V2V3SchemeSigner.sign(outputFile, signatureKey, true, true)
        } catch (e: Exception) {
            outputFile.delete()
            throw PatchError("Failed to sign output apk", e)
        }

        logger.i("Done. Output APK: ${outputFile.absolutePath}")
    }

    @Throws(IOException::class)
    private fun injectLoader(
        srcZip: ZipFile,
        zipMaker: ZipMaker,
        addedEntries: MutableSet<String>,
        keepOriginalOuterDex: Boolean,
    ) {
        logger.i("Adding metaloader dex...")
        val rawInput = javaClass.classLoader.getResourceAsStream(Constants.META_LOADER_DEX_ASSET_PATH)
            ?: javaClass.classLoader.getResourceAsStream("assets/npatch/metaloader.dex")
            ?: throw PatchError("The metaloader dex is missing from this build")
        try {
            rawInput.use { input ->
                val metaDexName = resolveMetaloaderDexName(srcZip, keepOriginalOuterDex)
                zipMaker.putNextEntry(metaDexName)
                zipMaker.writeFully(input)
                zipMaker.closeEntry()
                addedEntries.add(metaDexName)
                logger.i("Metaloader dex injected as $metaDexName")
            }
        } catch (e: PatchError) {
            throw e
        } catch (e: Throwable) {
            throw PatchError("Error when adding metaloader dex", e)
        }
    }

    /**
     * Injects the entry-hook shim: a minimal dex declaring {@code hostFactory} with our stub as its
     * superclass. It must sit at the next contiguous {@code classesN.dex} index after the metaloader
     * dex (which [injectLoader] has just added), so the framework's sequential multidex
     * enumeration actually loads it -- a gap would leave the shim unloaded and the host-named
     * factory unresolvable at startup.
     */
    private fun injectFactoryShim(
        zipMaker: ZipMaker,
        addedEntries: MutableSet<String>,
        hostFactory: String,
    ) {
        var maxDexIndex = 0
        for (name in addedEntries) {
            maxDexIndex = maxOf(maxDexIndex, getDexIndex(name))
        }
        val shimName = "classes${maxDexIndex + 1}.dex"
        try {
            val shim = DexShimBuilder.buildFactoryShim(hostFactory, PROXY_APP_COMPONENT_FACTORY)
            zipMaker.putNextEntry(shimName)
            zipMaker.write(shim)
            zipMaker.closeEntry()
            addedEntries.add(shimName)
            logger.i("Entry-hook: kept host appComponentFactory '$hostFactory', shim injected as $shimName")
        } catch (e: Throwable) {
            throw PatchError("Error when adding factory shim dex", e)
        }
    }

    /**
     * Injects MT Manager DocumentsProvider dex as a contiguous classesN.dex in the APK's
     * main dex sequence. This enables native MultiDex loading across all Android versions
     * and avoids fragile runtime reflection into Dalvik/ART ClassLoader internals.
     */
    internal fun injectProviderDex(
        srcZip: ZipFile,
        zipMaker: ZipMaker,
        addedEntries: MutableSet<String>,
    ) {
        var maxDexIndex = 0
        val keepOriginalOuterDex = shouldKeepOriginalOuterDex(
            injectDex,
            sigbypassLevel >= Constants.SIGBYPASS_BASIC
        )
        if (keepOriginalOuterDex) {
            for (entry in srcZip.getEntries()) {
                maxDexIndex = maxOf(maxDexIndex, getDexIndex(entry.name))
            }
        }
        for (name in addedEntries) {
            maxDexIndex = maxOf(maxDexIndex, getDexIndex(name))
        }
        val providerDexName = "classes${maxOf(1, maxDexIndex) + 1}.dex"
        logger.i("Adding provider dex as $providerDexName...")
        try {
            val providerStream = javaClass.classLoader.getResourceAsStream("assets/mtprovider.dex")
                ?: throw PatchError("Fatal: Could not find assets/mtprovider.dex in patcher resources!")
            providerStream.use { input ->
                val dexBytes = input.readBytes()
                zipMaker.putNextEntry(providerDexName)
                zipMaker.writeFully(ByteArrayInputStream(dexBytes))
                zipMaker.closeEntry()
                addedEntries.add(providerDexName)
                logger.i("Provider dex injected as $providerDexName")

                zipMaker.putNextEntry(Constants.PROVIDER_DEX_ASSET_PATH)
                zipMaker.writeFully(ByteArrayInputStream(dexBytes))
                zipMaker.closeEntry()
                addedEntries.add(Constants.PROVIDER_DEX_ASSET_PATH)
                logger.i("Provider dex asset injected as ${Constants.PROVIDER_DEX_ASSET_PATH}")
            }
        } catch (e: PatchError) {
            throw e
        } catch (e: Throwable) {
            throw PatchError("Error when adding provider dex", e)
        }
    }

    private fun embedModules(zipMaker: ZipMaker, addedEntries: MutableSet<String>) {
        if (modules.isEmpty()) return
        logger.i("Embedding modules...")
        val embedded = LinkedHashSet<String>()
        for (loadedModule in modules) {
            val file = File(loadedModule)
            try {
                ZipFile(file).use { apk ->
                    FileInputStream(file).use { fileIs ->
                        val manifestEntry = apk.getEntry(ANDROID_MANIFEST_XML)
                            ?: throw IOException("Manifest not found in LoadedModule")

                        apk.getInputStream(manifestEntry).use { xmlIs ->
                            val manifest = ManifestParser.parseManifestFile(xmlIs)!!
                            val pkgName = manifest.packageName!!
                            if (!embedded.add(pkgName)) {
                                logger.e("  - $pkgName given more than once, keeping the first")
                                return@use
                            }
                            logger.i("  - $pkgName")
                            val entryName = "$EMBEDDED_MODULES_ASSET_PATH$pkgName.apk"
                            zipMaker.putNextEntry(entryName)
                            zipMaker.writeFully(fileIs)
                            zipMaker.closeEntry()
                            addedEntries.add(entryName)
                        }
                    }
                }
            } catch (e: Exception) {
                throw PatchError("$loadedModule does not exist or is not a valid apk file", e)
            }
        }
    }

    @Throws(Exception::class)
    private fun loadBuiltinKey(
        keystoreResource: String,
        passwordToken: String,
        aliasToken: String,
    ): SignatureKey {
        val keyStore = KeyStore.getInstance("BKS")
        val password = decodeSecretChars(passwordToken)
        try {
            val resourceStream = javaClass.classLoader.getResourceAsStream(keystoreResource)
                ?: throw IOException("Built-in keystore not found: $keystoreResource")
            resourceStream.use { input ->
                keyStore.load(input, password)
            }

            val alias = decodeSecretString(aliasToken)
            val entry = keyStore.getEntry(alias, KeyStore.PasswordProtection(password)) as KeyStore.PrivateKeyEntry
            @Suppress("UNCHECKED_CAST")
            return GenericSignatureKey(entry.privateKey, entry.certificateChain as Array<X509Certificate>)
        } finally {
            Arrays.fill(password, '\u0000')
        }
    }

    @Throws(Exception::class)
    private fun loadCustomKey(args: List<String>): SignatureKey {
        val storePassword = args[1].toCharArray()
        val keyPassword = args[3].toCharArray()
        try {
            val loaded = KeyStoreHelper.loadPrivateKey(File(args[0]), storePassword, args[2], keyPassword)
            logger.d("Loaded custom keystore (${loaded.format}) for alias '${args[2]}'")
            return GenericSignatureKey(loaded.privateKey, loaded.certificateChain)
        } finally {
            Arrays.fill(storePassword, '\u0000')
            Arrays.fill(keyPassword, '\u0000')
        }
    }

    @Throws(IOException::class)
    private fun modifyManifestFile(
        inputStream: InputStream,
        metadata: String,
        minSdkVersion: Int,
        originPackage: String?,
        newPackage: String?,
        originalSignature: String?,
        entryHookMode: Boolean,
    ): ByteArray {
        val property = ModificationProperty()
        val targetPackage = if (!newPackage.isNullOrEmpty()) newPackage else originPackage

        if (overrideVersionCode) {
            property.addManifestAttribute(AttributeItem(NodeValue.Manifest.VERSION_CODE, overrideVersionCodeValue))
        }

        if (overrideTargetSdk) {
            property.addUsesSdkAttribute(AttributeItem(NodeValue.UsesSDK.TARGET_SDK_VERSION, overrideTargetSdkValue))
        }

        if (minSdkVersion < 28) {
            property.addUsesSdkAttribute(AttributeItem(NodeValue.UsesSDK.MIN_SDK_VERSION, 28))
        }
        property.addApplicationAttribute(AttributeItem(NodeValue.Application.DEBUGGABLE, debuggableFlag))
        if (!entryHookMode) {
            property.addApplicationAttribute(AttributeItem("appComponentFactory", PROXY_APP_COMPONENT_FACTORY))
        }
        if (usesCleartextTraffic) {
            property.addApplicationAttribute(AttributeItem("usesCleartextTraffic", java.lang.Boolean.TRUE))
        }

        val trimmedLabel = labelOverride?.trim()
        if (!trimmedLabel.isNullOrEmpty()) {
            logger.i("Override label: $trimmedLabel")
            property.addApplicationAttribute(AttributeItem(NodeValue.Application.LABEL, trimmedLabel))
        }

        if (extractNativeLibs) {
            logger.i("Override extractNativeLibs: true")
            property.addApplicationAttribute(AttributeItem(NodeValue.Application.EXTRACTNATIVELIBS, java.lang.Boolean.TRUE))
        }
        if (addPermissions.isNotEmpty()) {
            for (p in addPermissions) {
                property.addUsesPermission(p)
            }
        }

        if (targetPackage != null && targetPackage != originPackage) {
            property.addManifestAttribute(AttributeItem(NodeValue.Manifest.PACKAGE, targetPackage).setNamespace(null))
            property.setAuthorityMapper { authority -> remapAuthority(authority, originPackage, targetPackage) }
        }

        if (modules.isNotEmpty()) {
            addOrReplaceMetaData(property, "xposedmodule", "true")
            addOrReplaceMetaData(property, "xposeddescription", "NPatch Embed LoadedModule")
            addOrReplaceMetaData(property, "xposedminversion", "93")
        }

        addOrReplaceMetaData(property, "npatch", metadata)

        // 注入 MicroG 偽裝簽名與權限
        if (useMicroG && !originalSignature.isNullOrEmpty()) {
            try {
                addOrReplaceMetaData(property, "fake-signature", originalSignature)
                property.addUsesPermission("android.permission.FAKE_PACKAGE_SIGNATURE")
                logger.d("Added fake-signature metadata for MicroG compatibility")
            } catch (e: Exception) {
                logger.e("Failed to add fake-signature: ${e.message}")
            }
        }

        // TODO: replace query_all with queries -> manager
        if (useManager) {
            property.addUsesPermission("android.permission.QUERY_ALL_PACKAGES")
        }

        // 處理注入 Provider 的邏輯
        if (isInjectProvider) {
            val injectedAuthority = "$targetPackage.MTDataFilesProvider"
            val providerAttrs = listOf(
                AttributeItem("name", "bin.mt.file.content.MTDataFilesProvider"),
                AttributeItem("permission", "android.permission.MANAGE_DOCUMENTS"),
                AttributeItem("exported", java.lang.Boolean.TRUE),
                AttributeItem("authorities", injectedAuthority),
                AttributeItem("grantUriPermissions", java.lang.Boolean.TRUE)
            )

            property.addDeleteProviderAuthorities(injectedAuthority)
            property.addProvider(providerAttrs, "android.content.action.DOCUMENTS_PROVIDER")
        }

        return inputStream.use { input ->
            ByteArrayOutputStream().use { os ->
                ManifestEditor(input, os, property).processManifest()
                os.toByteArray()
            }
        }
    }

    internal fun collectTargetLibAbis(
        srcApkFile: File,
        srcZip: ZipFile,
        originPackage: String?,
    ): Set<String> {
        val abis = LinkedHashSet<String>(extractApkLibAbis(srcZip))
        if (apkPaths.size > 1 && !originPackage.isNullOrEmpty()) {
            for (otherPath in apkPaths) {
                val otherFile = File(otherPath).absoluteFile
                if (otherFile == srcApkFile.absoluteFile || !otherFile.isFile) continue
                try {
                    ZipFile(otherFile).use { otherZip ->
                        val otherManifest = otherZip.getEntry(ANDROID_MANIFEST_XML) ?: return@use
                        val otherPair = otherZip.getInputStream(otherManifest).use { input ->
                            ManifestParser.parseManifestFile(input)
                        }
                        if (otherPair?.packageName == originPackage && !otherPair.splitName.isNullOrEmpty()) {
                            abis.addAll(extractApkLibAbis(otherZip))
                        }
                    }
                } catch (_: Throwable) {
                }
            }
        }
        return abis
    }

    companion object {
        init {
            try {
                val bcClass = Class.forName("org.bouncycastle.jce.provider.BouncyCastleProvider")
                Security.addProvider(bcClass.getConstructor().newInstance() as Provider)
            } catch (_: Throwable) {
                // On Android, BouncyCastle is already built into the platform.
            }
        }

        private const val NPATCH_KEYSTORE_PASSWORD_ENC = "a2hpbm9s"
        private const val NPATCH_KEY_ALIAS_ENC = "MT8jag=="
        private const val FPA_KEYSTORE_PASSWORD_ENC = "a2hpbm9sbWI="
        private const val FPA_KEY_ALIAS_ENC = "Oyoq"
        private const val SECRET_XOR_KEY = 0x5a

        private const val ANDROID_MANIFEST_XML = "AndroidManifest.xml"
        private val DEX_NAME_PATTERN = Pattern.compile("^classes(\\d*)\\.dex$")
        private val ARCHES = listOf("arm64-v8a", "armeabi-v7a", "x86_64")
        private const val NATIVE_LIB_ASSET_PATH = "assets/npatch/libnpatch.so"

        @JvmStatic
        internal fun normalizeLibAbi(abi: String): String = when (abi) {
            "armeabi" -> "armeabi-v7a"
            else -> abi
        }

        @JvmStatic
        internal fun extractApkLibAbis(zip: ZipFile): Set<String> {
            val abis = LinkedHashSet<String>()
            for (entry in zip.getEntries()) {
                val name = entry.name
                if (!name.startsWith("lib/") || !name.endsWith(".so")) continue
                val rest = name.removePrefix("lib/")
                val slashIndex = rest.indexOf('/')
                if (slashIndex > 0) {
                    abis.add(rest.substring(0, slashIndex))
                }
            }
            return abis
        }

        @JvmStatic
        internal fun resolveTargetNativeArches(
            detectedLibAbis: Set<String>,
            supportedArches: List<String> = ARCHES,
        ): List<String> {
            if (detectedLibAbis.isEmpty()) {
                return supportedArches
            }
            val normalized = detectedLibAbis.mapTo(HashSet(), ::normalizeLibAbi)
            val matched = supportedArches.filter { it in normalized }
            return if (matched.isNotEmpty()) matched else supportedArches
        }

        @JvmStatic
        @Throws(IOException::class)
        fun main(args: Array<String>) {
            val npatch = NPatch(JavaLogger(), *args)
            if (npatch.help) {
                npatch.jCommander.usage()
                if (npatch.usageError) {
                    exitProcess(1)
                }
                return
            }
            try {
                npatch.doCommandLine()
            } catch (e: PatchError) {
                e.printStackTrace(System.err)
                exitProcess(1)
            }
        }

        /** Copies an entry, re-storing native libs and resources.arsc uncompressed so they stay mmap-able. */
        @Throws(IOException::class)
        private fun copyEntry(srcZip: ZipFile, zipMaker: ZipMaker, entry: ZipEntry) {
            val name = entry.name
            val mustBeStored = name.endsWith(".so") || name == "resources.arsc"
            if (!mustBeStored || entry.method == ZipConstant.METHOD_STORED) {
                zipMaker.copyZipEntry(entry, srcZip)
                return
            }
            zipMaker.method = ZipMaker.METHOD_STORED
            try {
                srcZip.getInputStream(entry).use { input ->
                    zipMaker.putNextEntry(name)
                    zipMaker.writeFully(input)
                    zipMaker.closeEntry()
                }
            } finally {
                zipMaker.method = ZipMaker.METHOD_DEFLATED
            }
        }

        @JvmStatic
        internal fun shouldEmbedOriginal(isSplit: Boolean, sigbypassLevel: Int): Boolean {
            return !isSplit && sigbypassLevel >= Constants.SIGBYPASS_BASIC
        }

        @JvmStatic
        internal fun shouldKeepOriginalOuterDex(injectDex: Boolean, embedOriginal: Boolean): Boolean {
            return injectDex || !embedOriginal
        }

        @JvmStatic
        internal fun shouldUseEntryHookMode(keepOriginalOuterDex: Boolean, appComponentFactory: String?): Boolean {
            return !keepOriginalOuterDex &&
                !appComponentFactory.isNullOrEmpty() &&
                appComponentFactory.contains(".") &&
                !appComponentFactory.startsWith(".") &&
                !appComponentFactory.endsWith(".") &&
                appComponentFactory != PROXY_APP_COMPONENT_FACTORY
        }

        @JvmStatic
        internal fun resolveMetaloaderDexName(srcZip: ZipFile, keepOriginalOuterDex: Boolean): String {
            if (!keepOriginalOuterDex) {
                return "classes.dex"
            }
            var maxDexIndex = 0
            for (entry in srcZip.getEntries()) {
                val idx = getDexIndex(entry.name)
                if (idx > maxDexIndex) {
                    maxDexIndex = idx
                }
            }
            val nextIdx = maxOf(1, maxDexIndex) + 1
            return "classes$nextIdx.dex"
        }

        private fun isDexEntry(name: String?): Boolean {
            return name != null && name.startsWith("classes") && name.endsWith(".dex")
        }

        private fun getDexIndex(name: String?): Int {
            if (name == null) {
                return 0
            }
            val matcher = DEX_NAME_PATTERN.matcher(name)
            if (!matcher.matches()) {
                return 0
            }
            val group = matcher.group(1)
            if (group.isNullOrEmpty()) {
                return 1
            }
            return try {
                group.toInt()
            } catch (_: NumberFormatException) {
                0
            }
        }

        private fun decodeSecretChars(token: String): CharArray {
            val encoded = Base64.getDecoder().decode(token)
            val decoded = CharArray(encoded.size)
            for (i in encoded.indices) {
                decoded[i] = (encoded[i].toInt() xor SECRET_XOR_KEY).toChar()
            }
            return decoded
        }

        private fun decodeSecretString(token: String): String {
            val decoded = decodeSecretChars(token)
            try {
                return String(decoded)
            } finally {
                Arrays.fill(decoded, '\u0000')
            }
        }

        private fun addOrReplaceMetaData(property: ModificationProperty, name: String, value: String) {
            property.addDeleteMetaData(name)
            property.addMetaData(ModificationProperty.MetaData(name, value))
        }

        private fun remapAuthority(authority: String?, originPackage: String?, targetPackage: String?): String? {
            if (authority == null || originPackage == null || targetPackage == null || originPackage == targetPackage) {
                return authority
            }
            if (authority == originPackage) {
                return targetPackage
            }
            if (authority.startsWith("$originPackage.")) {
                return targetPackage + authority.substring(originPackage.length)
            }
            return authority
        }
    }
}
