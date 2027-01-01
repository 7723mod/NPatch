import com.android.build.api.dsl.ApplicationDefaultConfig
import com.android.build.api.dsl.ApplicationExtension
import com.android.build.api.dsl.CommonExtension
import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import java.io.ByteArrayOutputStream
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinAndroidProjectExtension

plugins {
    alias(libs.plugins.agp.lib) apply false
    alias(libs.plugins.agp.app) apply false
    alias(npatch.plugins.kotlin.android) apply false
    alias(npatch.plugins.compose.compiler) apply false
    alias(npatch.plugins.kotlin.jvm) apply false
}

abstract class GitCommitCountValueSource : ValueSource<Int, GitCommitCountValueSource.Parameters> {
    interface Parameters : ValueSourceParameters {
        val workingDirectory: Property<String>
        val candidateRefs: ListProperty<String>
        val fallback: Property<Int>
    }

    @get:Inject abstract val execOperations: ExecOperations

    override fun obtain(): Int = parameters.candidateRefs.get().firstNotNullOfOrNull { ref ->
        val output = ByteArrayOutputStream()
        val result = execOperations.exec {
            commandLine("git", "-C", parameters.workingDirectory.get(), "rev-list", "--count", ref)
            standardOutput = output
            errorOutput = ByteArrayOutputStream()
            isIgnoreExitValue = true
        }
        if (result.exitValue == 0) output.toString().trim().toIntOrNull() else null
    } ?: parameters.fallback.get()
}

fun gitCommitCount(dir: File, vararg refs: String, fallback: Int): Int =
    providers.of(GitCommitCountValueSource::class) {
        parameters.workingDirectory = dir.absolutePath
        parameters.candidateRefs = refs.toList()
        parameters.fallback = fallback
    }.get()

val verCode = gitCommitCount(rootDir, "refs/remotes/origin/dev", "refs/heads/dev", "HEAD", fallback = 1).coerceAtLeast(1)
val verName = "1.1.0"
val apiCode = 102
val androidMinSdkVersion = 28
val androidTargetSdkVersion = 37
val androidCompileSdkVersion = 37
val androidCompileNdkVersion = "30.0.16248370"
val androidBuildToolsVersion = "37.0.0"
val androidSourceCompatibility = JavaVersion.VERSION_21
val androidTargetCompatibility = JavaVersion.VERSION_21

mapOf(
    "defaultManagerPackageName" to "top.nkbe.npatch",
    "apiCode" to apiCode,
    "verCode" to verCode,
    "verName" to verName,
    "coreVerCode" to gitCommitCount(rootDir.resolve("core"), "HEAD", fallback = 3111),
    "coreVerName" to "v2.2-core",
    "androidMinSdkVersion" to androidMinSdkVersion,
    "androidTargetSdkVersion" to androidTargetSdkVersion,
    "androidCompileSdkVersion" to androidCompileSdkVersion,
    "androidCompileNdkVersion" to androidCompileNdkVersion,
    "androidBuildToolsVersion" to androidBuildToolsVersion,
    "androidSourceCompatibility" to androidSourceCompatibility,
    "androidTargetCompatibility" to androidTargetCompatibility,
).forEach { (k, v) -> extra[k] = v }

tasks.register<Delete>("clean") {
    delete(layout.buildDirectory)
}

listOf("Debug", "Release").forEach { variant ->
    tasks.register("build$variant") {
        description = "Build NPatch with $variant"
        dependsOn(":jar:build$variant", ":manager:build$variant")
    }
}

tasks.register("buildAll") {
    dependsOn("buildDebug", "buildRelease")
}

abstract class OptimizeAapt2ResTask : DefaultTask() {
    @get:InputFile abstract val aapt2Executable: RegularFileProperty
    @get:Internal abstract val archiveFile: RegularFileProperty
    @get:Inject abstract val execOperations: ExecOperations

    @TaskAction
    fun optimize() {
        val archive = archiveFile.get().asFile
        if (!archive.isFile) return
        val optimized = File(archive.parentFile, "${archive.name}.opt").apply { delete() }
        val output = ByteArrayOutputStream()

        val result = execOperations.exec {
            commandLine(
                aapt2Executable.get().asFile.absolutePath,
                "optimize",
                "--collapse-resource-names",
                "--enable-sparse-encoding",
                "-o", optimized.absolutePath,
                archive.absolutePath,
            )
            standardOutput = output
            errorOutput = output
            isIgnoreExitValue = true
        }
        check(result.exitValue == 0) { "aapt2 optimize failed for ${archive.name}:$output" }
        check(archive.delete() && optimized.renameTo(archive)) {
            "Could not replace ${archive.name} with its optimized copy"
        }
    }
}

fun Project.envOrProp(env: String, prop: String): String? =
    providers.environmentVariable(env).orElse(providers.gradleProperty(prop)).orNull?.takeIf { it.isNotBlank() }

fun Project.configureBaseExtension() {
    extensions.findByType(CommonExtension::class.java)?.apply {
        compileSdk = androidCompileSdkVersion
        ndkVersion = androidCompileNdkVersion
        buildToolsVersion = androidBuildToolsVersion

        val buildDirFile = layout.buildDirectory.get().asFile

        externalNativeBuild.cmake {
            version = "3.31.6+"
            buildStagingDirectory = buildDirFile
        }

        defaultConfig.apply {
            minSdk = androidMinSdkVersion
            if (this is ApplicationDefaultConfig) {
                targetSdk = androidTargetSdkVersion
            }

            externalNativeBuild.cmake {
                val coreDir = rootDir.resolve("core")
                abiFilters.addAll(listOf("arm64-v8a", "armeabi-v7a", "x86_64"))
                val commonFlags = listOf(
                    "-Wall",
                    "-Qunused-arguments",
                    "-Wno-gnu-string-literal-operator-template",
                    "-fno-rtti",
                    "-fvisibility=hidden",
                    "-fvisibility-inlines-hidden",
                    "-fno-exceptions",
                    "-fno-stack-protector",
                    "-fomit-frame-pointer",
                    "-Wno-builtin-macro-redefined",
                    "-Wno-unused-value",
                    "-D__FILE__=__FILE_NAME__",
                )
                cppFlags.addAll(listOf("-std=c++23") + commonFlags)
                cFlags.addAll(listOf("-std=c18") + commonFlags)
                arguments.addAll(
                    listOf(
                        "-DVECTOR_ROOT=$coreDir",
                        "-DEXTERNAL_ROOT=${coreDir.resolve("external")}",
                        "-DCORE_ROOT=${coreDir.resolve("native")}",
                        "-DCMAKE_EXPORT_COMPILE_COMMANDS=ON",
                        "-DVERSION_CODE=$verCode",
                        "-DVERSION_NAME=$verName",
                    )
                )
            }
        }

        compileOptions.apply {
            sourceCompatibility = androidSourceCompatibility
            targetCompatibility = androidTargetCompatibility
        }

        buildTypes.getByName("debug").apply {
            externalNativeBuild.cmake.arguments.addAll(
                listOf("-DCMAKE_CXX_FLAGS_DEBUG=-Og", "-DCMAKE_C_FLAGS_DEBUG=-Og")
            )
        }
        buildTypes.getByName("release").apply {
            externalNativeBuild.cmake {
                val releaseFlags = listOf(
                    "-Wl,--exclude-libs,ALL",
                    "-ffunction-sections",
                    "-fdata-sections",
                    "-Wl,--gc-sections",
                    "-fno-unwind-tables",
                    "-fno-asynchronous-unwind-tables",
                    "-flto=thin",
                    "-Wl,--thinlto-cache-policy,cache_size_bytes=300m",
                    "-Wl,--thinlto-cache-dir=${buildDirFile.resolve(".lto-cache").absolutePath}",
                )
                cppFlags.addAll(releaseFlags)
                cFlags.addAll(releaseFlags)

                val optFlags = "-Oz -DNDEBUG"
                arguments.addAll(
                    listOf("CXX", "C").flatMap { lang ->
                        listOf("RELEASE", "RELWITHDEBINFO").map { config ->
                            "-DCMAKE_${lang}_FLAGS_$config=$optFlags"
                        }
                    } + "-DDEBUG_SYMBOLS_PATH=${buildDirFile.resolve("symbols").absolutePath}"
                )
            }
        }
    }
}

fun Project.configureApplicationExtension() {
    extensions.configure<ApplicationExtension> {
        defaultConfig {
            versionCode = verCode
            versionName = verName
        }

        val storePath = envOrProp("ANDROID_STORE_FILE", "androidStoreFile")
        val storePwd = envOrProp("ANDROID_STORE_PASSWORD", "androidStorePassword")
        val keyAliasStr = envOrProp("ANDROID_KEY_ALIAS", "androidKeyAlias")
        val keyPwd = envOrProp("ANDROID_KEY_PASSWORD", "androidKeyPassword")
        val resolvedStoreFile = storePath?.let(rootProject::file)?.takeIf { it.exists() }

        val customSigning = if (resolvedStoreFile != null && storePwd != null && keyAliasStr != null && keyPwd != null) {
            signingConfigs.create("config") {
                storeFile = resolvedStoreFile
                storePassword = storePwd
                keyAlias = keyAliasStr
                keyPassword = keyPwd
                enableV2Signing = true
                enableV3Signing = true
            }
        } else {
            if (storePath != null) {
                logger.warn(
                    "WARNING: Custom signingConfig path ($storePath) specified but keystore file was not found " +
                        "or credentials incomplete. Falling back to debug signing config."
                )
            }
            null
        }
        buildTypes.configureEach {
            signingConfig = customSigning ?: signingConfigs.getByName("debug")
        }

        lint {
            abortOnError = true
            checkReleaseBuilds = false
        }
    }

    extensions.findByType(ApplicationAndroidComponentsExtension::class.java)?.let { androidComponents ->
        val aapt2Name = if (providers.systemProperty("os.name").get().lowercase().contains("windows")) "aapt2.exe" else "aapt2"
        val optimizeReleaseRes = tasks.register<OptimizeAapt2ResTask>("optimizeReleaseRes") {
            aapt2Executable = androidComponents.sdkComponents.sdkDirectory.map {
                it.file("build-tools/$androidBuildToolsVersion/$aapt2Name")
            }
            archiveFile = layout.buildDirectory.file(
                "intermediates/optimized_processed_res/release/optimizeReleaseResources/resources-release-optimize.ap_"
            )
        }
        tasks.named { it == "optimizeReleaseResources" }.configureEach {
            finalizedBy(optimizeReleaseRes)
        }
    }
}

subprojects {
    plugins.withId("com.android.application") {
        configureBaseExtension()
        configureApplicationExtension()
    }
    plugins.withId("com.android.library") {
        configureBaseExtension()
    }
    plugins.withId("org.jetbrains.kotlin.android") {
        extensions.configure<KotlinAndroidProjectExtension> {
            compilerOptions.jvmTarget = JvmTarget.fromTarget(androidTargetCompatibility.toString())
        }
    }
}
