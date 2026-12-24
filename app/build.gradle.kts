plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.google.devtools.ksp)
}

val generatedNdkJniLibsDir = layout.buildDirectory.dir("generated/ndkJniLibs")
val abiSplitsEnabled = project.findProperty("enableAbiSplits") == "true"

val prepareNdkLibCppShared by tasks.registering {
    description = "Copies libc++_shared.so from Android NDK into generated jniLibs to fix ffmpeg:0.18.1 dynamic linking (Issue #369)"
    outputs.dir(generatedNdkJniLibsDir)

    doLast {
        val outDir = generatedNdkJniLibsDir.get().asFile
        val sdkCandidates = listOfNotNull(
            System.getenv("ANDROID_NDK_HOME"),
            System.getenv("ANDROID_NDK_ROOT"),
            System.getenv("ANDROID_NDK_LATEST_HOME")
        ).map { file(it) }.toMutableList()

        val sdkHome = System.getenv("ANDROID_HOME") ?: System.getenv("ANDROID_SDK_ROOT")
        if (!sdkHome.isNullOrBlank()) {
            val ndkParent = file("$sdkHome/ndk")
            if (ndkParent.isDirectory) {
                ndkParent.listFiles()
                    ?.filter { it.isDirectory }
                    ?.sortedByDescending { it.name }
                    ?.let { sdkCandidates.addAll(it) }
            }
            val legacyNdk = file("$sdkHome/ndk-bundle")
            if (legacyNdk.isDirectory) sdkCandidates.add(legacyNdk)
        }

        val ndkDir = sdkCandidates.firstOrNull { dir ->
            file("${dir.absolutePath}/toolchains/llvm/prebuilt").isDirectory
        }

        if (ndkDir == null) {
            logger.warn("prepareNdkLibCppShared: Android NDK not found; skipping libc++_shared.so bundling.")
            return@doLast
        }

        val prebuiltHostDir = file("${ndkDir.absolutePath}/toolchains/llvm/prebuilt")
            .listFiles()
            ?.firstOrNull { it.isDirectory }
            ?: return@doLast

        val sysrootLibDir = file("${prebuiltHostDir.absolutePath}/sysroot/usr/lib")
        val abiToTriple = mapOf(
            "arm64-v8a" to "aarch64-linux-android",
            "armeabi-v7a" to "arm-linux-androideabi",
            "x86_64" to "x86_64-linux-android",
            "x86" to "i686-linux-android"
        )

        var copiedCount = 0
        abiToTriple.forEach { (abi, triple) ->
            val src = file("${sysrootLibDir.absolutePath}/$triple/libc++_shared.so")
            if (src.isFile) {
                val destDir = file("${outDir.absolutePath}/$abi")
                destDir.mkdirs()
                src.copyTo(file("${destDir.absolutePath}/libc++_shared.so"), overwrite = true)
                copiedCount++
            }
        }
        logger.lifecycle("prepareNdkLibCppShared: Copied libc++_shared.so for $copiedCount ABIs from ${ndkDir.absolutePath}")
    }
}

android {
    namespace = "com.videosaver.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.videosaver.downloader"
        minSdk = 24
        targetSdk = 35
        versionCode = 6
        versionName = "1.5.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        if (!abiSplitsEnabled) {
            ndk {
                abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86")
            }
        }
    }

    sourceSets {
        getByName("main") {
            jniLibs.srcDir(generatedNdkJniLibsDir)
        }
    }

    signingConfigs {
        create("release") {
            val keystorePath = System.getenv("KEYSTORE_PATH")
            if (!keystorePath.isNullOrBlank() && file(keystorePath).isFile) {
                storeFile = file(keystorePath)
                storePassword = System.getenv("STORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
            }
            enableV1Signing = true
            enableV2Signing = true
            enableV3Signing = true
        }
    }

    buildTypes {
        release {
            isDebuggable = false
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            val releaseKey = signingConfigs.getByName("release")
            signingConfig = if (releaseKey.storeFile?.isFile == true) {
                releaseKey
            } else {
                signingConfigs.getByName("debug")
            }
        }
    }

    splits {
        abi {
            isEnable = abiSplitsEnabled
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64", "x86")
            isUniversalApk = true
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

tasks.matching { it.name.startsWith("merge") && it.name.endsWith("JniLibFolders") }.configureEach {
    dependsOn(prepareNdkLibCppShared)
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.coil.compose)

    // Embedded yt-dlp + FFmpeg engine for Android
    implementation(libs.youtubedl.library)
    implementation(libs.youtubedl.ffmpeg)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
