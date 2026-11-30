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

    defaultConfig {
        applicationId = "com.dimadesu.lifestreamer.v2"

        minSdk = 24
        targetSdk = 36
        compileSdk = 37

        versionCode = 45
        versionName = "2.20.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        ndk {
            abiFilters += setOf("arm64-v8a", "armeabi-v7a", "x86", "x86_64")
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
        dataBinding = true
        compose = true
    }
    packaging {
        jniLibs {
            pickFirsts += setOf("**/*.so")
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

    implementation("io.github.thibaultbee.streampack:streampack-core:3.0.1-SNAPSHOT")
    implementation("io.github.thibaultbee.streampack:streampack-ui:3.0.1-SNAPSHOT")
    implementation("io.github.thibaultbee.streampack:streampack-services:3.0.1-SNAPSHOT")
    implementation("io.github.thibaultbee.streampack:streampack-rtmp:3.0.1-SNAPSHOT")
    implementation("io.github.thibaultbee.streampack:streampack-srt:3.0.1-SNAPSHOT")

    implementation("com.herohan:UVCAndroid:1.0.11")
    implementation("com.dimadesu.bondbunny:srtla-lib")
    implementation(files("libs/mediamtx.aar"))
    implementation("com.google.code.gson:gson:2.11.0")

    implementation("androidx.media3:media3-exoplayer:1.8.0")
    implementation("androidx.media3:media3-ui:1.8.0")
    implementation("androidx.media3:media3-datasource-rtmp:1.8.0") {
        exclude(group = "io.antmedia", module = "rtmp-client")
    }
    // Use JitPack build from fork with NDK r28c for proper 16KB page alignment
    implementation("com.github.dimadesu:LibRtmp-Client-for-Android:v3.2.0-16kb-ndk-r28c-v2")

    testImplementation(libs.junit)

    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
}

// Automatically build app/libs/mediamtx.aar from mediamtx-wrapper/ + mediamtx submodule
// before preBuild, with Gradle input/output tracking so subsequent builds are UP-TO-DATE (0ms).
val buildMediaMtxAar = tasks.register<Exec>("buildMediaMtxAar") {
    group = "build"
    description = "Compile embedded MediaMTX (RTMP + SRT) Go wrapper into app/libs/mediamtx.aar"
    workingDir = rootProject.projectDir
    commandLine("bash", "${rootProject.projectDir}/scripts/build_mediamtx_aar.sh")

    val mediamtxGoMod = rootProject.file("mediamtx/go.mod")
    doFirst {
        if (!mediamtxGoMod.exists()) {
            throw GradleException(
                "mediamtx git submodule is not initialized (missing ${mediamtxGoMod.path}). " +
                    "Run: git submodule update --init --recursive"
            )
        }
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
    inputs.file(rootProject.file("scripts/build_mediamtx_aar.sh"))
    // Use inputs.files / fileTree (rather than inputs.file / inputs.dir) so doFirst can report
    // a clear error if the mediamtx submodule has not been initialized yet.
    inputs.files(mediamtxGoMod, rootProject.file("mediamtx/go.sum"))
    inputs.files(fileTree(rootProject.file("mediamtx/internal")))
    outputs.file(file("libs/mediamtx.aar"))
}

tasks.named("preBuild").configure {
    dependsOn(buildMediaMtxAar)
}

// Custom APK and AAB output names - create copy so Android Studio can still locate original
afterEvaluate {
    tasks.named("assembleRelease").configure {
        doLast {
            val newName = "LifeStreamer-v${android.defaultConfig.versionName}-release.apk"
            val injectedDir = project.findProperty("android.injected.apk.location")?.toString()
            listOfNotNull(
                injectedDir?.let { file("$it/release/app-release.apk") },
                injectedDir?.let { file("$it/app-release.apk") },
                file("${projectDir}/release/app-release.apk"),
                file("${layout.buildDirectory.get()}/outputs/apk/release/app-release.apk"),
            ).distinct().forEach { originalApk ->
                if (originalApk.exists()) {
                    val newFile = File(originalApk.parent, newName)
                    Files.copy(originalApk.toPath(), newFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
                }
            }
        }
    }
    tasks.named("bundleRelease").configure {
        doLast {
            val newName = "LifeStreamer-v${android.defaultConfig.versionName}-release.aab"
            val injectedDir = project.findProperty("android.injected.apk.location")?.toString()
            listOfNotNull(
                injectedDir?.let { file("$it/release/app-release.aab") },
                injectedDir?.let { file("$it/app-release.aab") },
                file("${projectDir}/release/app-release.aab"),
                file("${layout.buildDirectory.get()}/outputs/bundle/release/app-release.aab"),
            ).distinct().forEach { originalBundle ->
                if (originalBundle.exists()) {
                    val newFile = File(originalBundle.parent, newName)
                    Files.copy(originalBundle.toPath(), newFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
                }
            }
        }
    }
}
