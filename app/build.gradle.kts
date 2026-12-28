import java.io.FileInputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.legacy.kapt)
}

android {
    namespace = "com.dimadesu.lifestreamer"

    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "com.dimadesu.lifestreamer.v2"

        minSdk = 24
        targetSdk = 37

        versionCode = 49
        versionName = "2.26.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        ndk {
            abiFilters += setOf("arm64-v8a", "armeabi-v7a", "x86_64")
        }
    }

    signingConfigs {
        create("release") {
            // Read from keystore.properties file
            val keystorePropertiesFile = rootProject.file("keystore.properties")
            if (keystorePropertiesFile.exists()) {
                val keystoreProperties = Properties()
                keystoreProperties.load(FileInputStream(keystorePropertiesFile))
                
                storeFile = file(keystoreProperties["storeFile"].toString())
                storePassword = keystoreProperties["storePassword"].toString()
                keyAlias = keystoreProperties["keyAlias"].toString()
                keyPassword = keystoreProperties["keyPassword"].toString()
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            signingConfig = signingConfigs.getByName("release")
        }
    }
    
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        viewBinding = true
        // Kept for ObservableViewModel / @Bindable in PreviewViewModel
        dataBinding = true
        compose = true
    }
    packaging {
        jniLibs {
            pickFirsts += setOf("**/*.so")
        }
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

}

androidComponents {
    onVariants { variant ->
        variant.packaging.jniLibs.apply {
            useLegacyPackaging.set(true)
            useLegacyPackagingFromBundle.set(false)
        }
    }
}

dependencies {
    // Compose
    val composeBom = platform(libs.androidx.compose.bom)
    implementation(composeBom)
    androidTestImplementation(composeBom)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.core)
    implementation(libs.androidx.compose.runtime.livedata)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.material)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.constraintlayout)
    implementation(libs.androidx.databinding.common)
    implementation(libs.androidx.lifecycle.extensions)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    implementation(libs.androidx.preference.ktx)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.datastore)

    implementation(libs.streampack.core)
    implementation(libs.streampack.ui)
    implementation(libs.streampack.services)
    implementation(libs.streampack.rtmp)
    implementation(libs.streampack.srt)

    implementation(libs.uvc.android)
    @Suppress("UseTomlInstead")
    implementation("com.dimadesu.bondbunny:srtla-lib")
    implementation(files("libs/mediamtx.aar"))
    implementation(libs.gson)

    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.ui)
    implementation(libs.androidx.media3.datasource.rtmp) {
        exclude(group = "io.antmedia", module = "rtmp-client")
    }
    // Use JitPack build from fork with NDK r28c for proper 16KB page alignment
    implementation(libs.librtmp.client)

    testImplementation(libs.junit)

    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}

// Automatically build app/libs/mediamtx.aar from mediamtx-wrapper/ + pinned upstream MediaMTX archive
// before preBuild, with Gradle input/output tracking so subsequent builds are UP-TO-DATE (0ms).
val buildMediaMtxAar = tasks.register<Exec>("buildMediaMtxAar") {
    group = "build"
    description = "Compile embedded MediaMTX (RTMP + SRT) Go wrapper into app/libs/mediamtx.aar"
    workingDir = rootProject.projectDir
    commandLine("bash", "${rootProject.projectDir}/scripts/build_mediamtx_aar.sh")

    doFirst {
        val isWindows = System.getProperty("os.name").lowercase().contains("win")
        if (isWindows) {
            val pathEntries = (System.getenv("PATH") ?: "").split(File.pathSeparator)
            val hasBash = pathEntries.any { dir ->
                File(dir, "bash.exe").isFile || File(dir, "bash").isFile
            }
            if (!hasBash) {
                throw GradleException(
                    "Building mediamtx.aar requires 'bash' on PATH. " +
                        "On Windows, install Git for Windows (Git Bash) and add its bin directory to PATH, " +
                        "or build from WSL."
                )
            }
        }
    }

    inputs.file(rootProject.file("mediamtx-wrapper/mtxmobile.go"))
    inputs.file(rootProject.file("mediamtx-wrapper/toolchain.env"))
    inputs.file(rootProject.file("scripts/mediamtx_common.sh"))
    inputs.file(rootProject.file("scripts/build_mediamtx_aar.sh"))
    outputs.file(file("libs/mediamtx.aar"))
    // Exec tasks aren't cacheable by default. Opting in lets CI restore the built AAR
    // from Gradle's build cache (persisted across runs by gradle/actions/setup-gradle)
    // instead of re-running the ~2-3 minute Go cross-compile when inputs are unchanged.
    outputs.cacheIf { true }
}

tasks.named("preBuild").configure {
    dependsOn(buildMediaMtxAar)
}

// Custom APK and AAB output names - create copy so Android Studio can still locate original
afterEvaluate {
    val versionName = android.defaultConfig.versionName
    val injectedDir = providers.gradleProperty("android.injected.apk.location").orNull
    val appProjectDir = layout.projectDirectory.asFile
    val buildDirProvider = layout.buildDirectory

    val apkCandidates = listOfNotNull(
        injectedDir?.let { File(it, "release/app-release.apk") },
        injectedDir?.let { File(it, "app-release.apk") },
        File(appProjectDir, "release/app-release.apk"),
    )
    tasks.named("assembleRelease").configure {
        val buildApkProvider = buildDirProvider.file("outputs/apk/release/app-release.apk")
        val newName = "LifeStreamer-v${versionName}-release.apk"
        doLast {
            (apkCandidates + buildApkProvider.get().asFile).distinct().forEach { originalApk ->
                if (originalApk.exists()) {
                    val newFile = File(originalApk.parentFile, newName)
                    Files.copy(originalApk.toPath(), newFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
                }
            }
        }
    }

    val bundleCandidates = listOfNotNull(
        injectedDir?.let { File(it, "release/app-release.aab") },
        injectedDir?.let { File(it, "app-release.aab") },
        File(appProjectDir, "release/app-release.aab"),
    )
    tasks.named("bundleRelease").configure {
        val buildBundleProvider = buildDirProvider.file("outputs/bundle/release/app-release.aab")
        val newName = "LifeStreamer-v${versionName}-release.aab"
        doLast {
            (bundleCandidates + buildBundleProvider.get().asFile).distinct().forEach { originalBundle ->
                if (originalBundle.exists()) {
                    val newFile = File(originalBundle.parentFile, newName)
                    Files.copy(originalBundle.toPath(), newFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
                }
            }
        }
    }
}
