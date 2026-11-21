import java.util.Locale

plugins {
    alias(libs.plugins.agp.app)
}

extensions.configure<com.android.build.api.dsl.ApplicationExtension> {
    defaultConfig {
        multiDexEnabled = false
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    namespace = "top.nkbe.npatch.metaloader"
}

androidComponents.onVariants { variant ->
    val variantCapped = variant.name.replaceFirstChar { it.uppercase() }
    val variantLowered = variant.name.lowercase()
    val buildDirProvider = layout.buildDirectory
    val dexDirProvider = if (variant.buildType == "release") {
        buildDirProvider.dir("intermediates/dex/$variantLowered/minify${variantCapped}WithR8")
    } else {
        buildDirProvider.dir("intermediates/dex/$variantLowered/mergeDex$variantCapped")
    }
    val copyDestination = rootProject.layout.projectDirectory.dir("out/assets/${variant.name}/npatch")
    val outDirLabel = rootProject.layout.projectDirectory.dir("out").asFile.path

    val copyDexTask = tasks.register<Copy>("copyDex$variantCapped") {
        dependsOn("assemble$variantCapped")
        doFirst {
            File(copyDestination.asFile, "metaloader.dex").delete()
            File(copyDestination.asFile, "metaloader.bin").delete()
        }
        from(dexDirProvider)
        rename("classes.dex", "metaloader.bin")
        into(copyDestination)
    }

    tasks.register("copy$variantCapped") {
        dependsOn(copyDexTask)
        doLast {
            println("Loader dex has been copied to $outDirLabel")
        }
    }
}

dependencies {
    compileOnly("vector:stubs")
    implementation(projects.share.java)
    implementation(npatch.hiddenapibypass)
}
