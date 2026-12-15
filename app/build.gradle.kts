import java.util.Properties
import java.util.zip.ZipFile

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

android {
    namespace = "com.uoai.captions"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.uoai.captions"
        minSdk = 29
        targetSdk = 36
        versionCode = 3
        versionName = "1.1.2"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    val releaseKeystoreProps = Properties().apply {
        val propsFile = listOf(
            rootProject.file("keystore/keystore.properties"),
            rootProject.file("keystore.properties"),
        ).firstOrNull { it.isFile }
        if (propsFile != null) {
            propsFile.inputStream().use { load(it) }
        }
    }
    val customStoreFilePath = releaseKeystoreProps.getProperty("storeFile")
        ?: System.getenv("UOAI_KEYSTORE_PATH")
    val customStoreFile = customStoreFilePath?.let { rootProject.file(it) }?.takeIf { it.isFile }

    signingConfigs {
        if (customStoreFile != null) {
            create("releaseUpload") {
                storeFile = customStoreFile
                storePassword = releaseKeystoreProps.getProperty("storePassword")
                    ?: System.getenv("UOAI_KEYSTORE_PASS")
                    ?: ""
                keyAlias = releaseKeystoreProps.getProperty("keyAlias")
                    ?: System.getenv("UOAI_KEY_ALIAS")
                    ?: "upload"
                keyPassword = releaseKeystoreProps.getProperty("keyPassword")
                    ?: System.getenv("UOAI_KEY_PASS")
                    ?: storePassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            isCrunchPngs = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            signingConfig = signingConfigs.findByName("releaseUpload")
                ?: signingConfigs.getByName("debug")
            vcsInfo {
                include = false
            }
            ndk {
                debugSymbolLevel = "SYMBOL_TABLE"
            }
        }
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
    }

    bundle {
        language {
            enableSplit = true
        }
        density {
            enableSplit = true
        }
        abi {
            enableSplit = true
        }
    }

    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            excludes += "/META-INF/LICENSE*"
            excludes += "/META-INF/NOTICE*"
            excludes += "/META-INF/*.version"
            excludes += "/META-INF/INDEX.LIST"
            excludes += "/META-INF/DEPENDENCIES"
            excludes += "DebugProbesKt.bin"
            excludes += "kotlin-tooling-metadata.json"
        }
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

composeCompiler {
    stabilityConfigurationFiles.add(rootProject.layout.projectDirectory.file("compose_stability.conf"))
}

dependencies {
    implementation(project(":uoai-sdk"))
    implementation(project(":core:model"))
    implementation(project(":core:uoai"))
    implementation(project(":core:media"))
    implementation(project(":core:caption"))
    implementation(project(":core:database"))
    implementation(project(":core:designsystem"))
    implementation(project(":feature:home"))
    implementation(project(":feature:preflight"))
    implementation(project(":feature:processing"))
    implementation(project(":feature:editor"))
    implementation(project(":feature:export"))
    implementation(project(":feature:diagnostics"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.service)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.hilt.android)
    implementation(libs.hilt.navigation.compose)
    ksp(libs.hilt.compiler)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
}

/**
 * Automated Privacy & Zero-Bundled-Models Verification Gate (System Design §10.1 / BRD §23).
 * Verifies the assembled APK contains:
 *  - zero AI model weights (.task, .litertlm, .bin, .onnx, .gguf, .tflite)
 *  - zero standalone native inference runtimes (.so for whisper/llama/litert/onnx)
 *  - loopback-only network security config (no global usesCleartextTraffic="true")
 */
tasks.register("verifyApkPrivacyAndNoModels") {
    group = "verification"
    description = "Audits built APKs for zero bundled AI models, zero native AI runtimes, and loopback-only network policy."
    mustRunAfter("assembleDebug", "assembleRelease")
    doLast {
        val manifestText = file("src/main/AndroidManifest.xml").readText()
        check(!manifestText.contains("usesCleartextTraffic=\"true\"")) {
            "PRIVACY VIOLATION: usesCleartextTraffic=\"true\" is forbidden."
        }
        val nscText = file("src/main/res/xml/network_security_config.xml").readText()
        check(nscText.contains("cleartextTrafficPermitted=\"false\"")) {
            "PRIVACY VIOLATION: base-config must forbid cleartext traffic."
        }
        val domains = Regex("<domain[^>]*>([^<]+)</domain>").findAll(nscText).map { it.groupValues[1].trim() }.toList()
        val nonLoopback = domains.filterNot { it == "127.0.0.1" || it == "localhost" }
        check(nonLoopback.isEmpty()) {
            "PRIVACY VIOLATION: Non-loopback cleartext domains found: $nonLoopback"
        }

        val apkFiles = fileTree("build/outputs/apk") { include("**/*.apk") }.files
        check(apkFiles.isNotEmpty()) { "No APK found under app/build/outputs/apk. Run assembleDebug or assembleRelease first." }

        val forbiddenExt = listOf(".task", ".litertlm", ".bin", ".onnx", ".gguf", ".tflite", ".pt", ".safetensors")
        val forbiddenNative = listOf("whisper", "llama", "litert", "onnx", "sherpa", "cactus", "ggml")

        apkFiles.forEach { apk ->
            ZipFile(apk).use { zip ->
                val violations = mutableListOf<String>()
                zip.entries().asSequence().forEach { entry ->
                    val name = entry.name.lowercase()
                    if (forbiddenExt.any { name.endsWith(it) }) {
                        violations += "Forbidden model weight in APK: ${entry.name}"
                    }
                    if (name.endsWith(".so") && forbiddenNative.any { name.contains(it) }) {
                        violations += "Forbidden native AI runtime in APK: ${entry.name}"
                    }
                }
                check(violations.isEmpty()) {
                    "APK PRIVACY/ZERO-MODEL AUDIT FAILED for ${apk.name}:\n${violations.joinToString("\n")}"
                }
                val sizeMb = apk.length() / (1024.0 * 1024.0)
                println("PASS: ${apk.name} (${String.format("%.2f", sizeMb)} MB) — 0 bundled models, 0 native AI runtimes, loopback-only cleartext.")
            }
        }
    }
}

/**
 * Automated Privacy & Zero-Bundled-Models Verification Gate for Android App Bundles (.aab).
 */
tasks.register("verifyBundlePrivacyAndNoModels") {
    group = "verification"
    description = "Audits built release AAB for zero bundled AI models, zero native AI runtimes, stripped metadata, and loopback-only network policy."
    mustRunAfter("bundleRelease")
    doLast {
        val manifestText = file("src/main/AndroidManifest.xml").readText()
        check(!manifestText.contains("usesCleartextTraffic=\"true\"")) {
            "PRIVACY VIOLATION: usesCleartextTraffic=\"true\" is forbidden."
        }
        val nscText = file("src/main/res/xml/network_security_config.xml").readText()
        check(nscText.contains("cleartextTrafficPermitted=\"false\"")) {
            "PRIVACY VIOLATION: base-config must forbid cleartext traffic."
        }
        val domains = Regex("<domain[^>]*>([^<]+)</domain>").findAll(nscText).map { it.groupValues[1].trim() }.toList()
        val nonLoopback = domains.filterNot { it == "127.0.0.1" || it == "localhost" }
        check(nonLoopback.isEmpty()) {
            "PRIVACY VIOLATION: Non-loopback cleartext domains found: $nonLoopback"
        }

        val aabFiles = fileTree("build/outputs/bundle/release") { include("**/*.aab") }.files
        check(aabFiles.isNotEmpty()) { "No AAB found under app/build/outputs/bundle/release. Run bundleRelease first." }

        val forbiddenExt = listOf(".task", ".litertlm", ".bin", ".onnx", ".gguf", ".tflite", ".pt", ".safetensors")
        val forbiddenNative = listOf("whisper", "llama", "litert", "onnx", "sherpa", "cactus", "ggml")

        aabFiles.forEach { aab ->
            ZipFile(aab).use { zip ->
                val violations = mutableListOf<String>()
                var dexCount = 0
                zip.entries().asSequence().forEach { entry ->
                    val name = entry.name.lowercase()
                    if (forbiddenExt.any { name.endsWith(it) }) {
                        violations += "Forbidden model weight in AAB: ${entry.name}"
                    }
                    if (name.endsWith(".so") && forbiddenNative.any { name.contains(it) }) {
                        violations += "Forbidden native AI runtime in AAB: ${entry.name}"
                    }
                    if (name.endsWith("version-control-info.textproto")) {
                        violations += "VCS metadata leaked into AAB: ${entry.name}"
                    }
                    if (name.endsWith(".dex")) dexCount++
                }
                check(violations.isEmpty()) {
                    "AAB PRIVACY/OPTIMIZATION AUDIT FAILED for ${aab.name}:\n${violations.joinToString("\n")}"
                }
                val sizeMb = aab.length() / (1024.0 * 1024.0)
                println("PASS: ${aab.name} (${String.format("%.2f", sizeMb)} MB, $dexCount dex file(s)) — 0 bundled models, 0 native AI runtimes, 0 VCS metadata, loopback-only cleartext.")
            }
        }
    }
}

/**
 * Packages clean ABI-rooted native-debug-symbols.zip from merged release JNI libs
 * (without macOS metadata or outer wrapper folders) for manual Play Console upload if desired.
 */
tasks.register<Zip>("packageReleaseNativeDebugSymbols") {
    group = "build"
    description = "Packages ABI-rooted native-debug-symbols.zip for Play Console crash symbol upload."
    dependsOn("mergeReleaseNativeLibs")
    from(layout.buildDirectory.dir("intermediates/merged_native_libs/release/mergeReleaseNativeLibs/out/lib"))
    archiveFileName.set("native-debug-symbols.zip")
    destinationDirectory.set(layout.buildDirectory.dir("outputs/native-debug-symbols/release"))
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true
}

tasks.matching { it.name == "bundleRelease" }.configureEach {
    finalizedBy("packageReleaseNativeDebugSymbols")
}
