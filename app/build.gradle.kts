import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

val keystorePropsFile = rootProject.file("keystore.properties")
val keystoreProps = Properties().apply {
    if (keystorePropsFile.exists()) {
        keystorePropsFile.inputStream().use { load(it) }
    }
}
val hasReleaseKeystore = keystorePropsFile.exists() &&
    !keystoreProps.getProperty("storeFile").isNullOrBlank() &&
    !keystoreProps.getProperty("storePassword").isNullOrBlank() &&
    !keystoreProps.getProperty("keyAlias").isNullOrBlank() &&
    !keystoreProps.getProperty("keyPassword").isNullOrBlank()

android {
    namespace = "com.gmy.exploremanager"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.gmy.exploremanager"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"

        vectorDrawables {
            useSupportLibrary = true
        }
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }
        buildConfigField("String", "FILE_PROVIDER_AUTHORITY", "\"com.gmy.exploremanager.fileprovider\"")
    }

    signingConfigs {
        if (hasReleaseKeystore) {
            create("release") {
                storeFile = file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            isShrinkResources = false
            signingConfig = if (hasReleaseKeystore) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            // 姝ｅ紡绾噣鍖呭悕锛屼笉鍔?.debug 鍚庣紑
        }
    }

    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
            pickFirsts += listOf(
                "**/libc++_shared.so",
                "**/libjniPdfium.so",
                "**/libmodft2.so",
                "**/libmodpdfium.so",
                "**/libmodpng.so",
                "**/libodr_jni.so"
            )
        }
        resources {
            excludes += setOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "/META-INF/DEPENDENCIES",
                "/META-INF/LICENSE*",
                "/META-INF/NOTICE*",
                "/META-INF/*.kotlin_module",
                "/DebugProbesKt.bin"
            )
        }
    }
}

// 鍏ㄥ眬鎺掗櫎鏃х増 bcprov-jdk15on / jdk18on 閲嶅绫伙紝寮哄埗缁熶竴鍒?jdk15to18
configurations.all {
    exclude(group = "org.bouncycastle", module = "bcprov-jdk15on")
    exclude(group = "org.bouncycastle", module = "bcprov-jdk18on")
    exclude(group = "org.bouncycastle", module = "bcpkix-jdk18on")
}

dependencies {
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.2")

    // 1. Jetpack Compose BOM & Material 3
    val composeBom = platform("androidx.compose:compose-bom:2024.10.01")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.documentfile:documentfile:1.0.1")
    implementation("androidx.webkit:webkit:1.12.1")

    // 2. Kotlin Coroutines & JSON Serialization
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")

    // 3. LocalSend Protocol v2 Engine (OkHttp + NanoHTTPD + Gson + BouncyCastle jdk15to18 + ZXing QR)
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.nanohttpd:nanohttpd:2.3.1")
    implementation("com.google.code.gson:gson:2.11.0")
    implementation("org.bouncycastle:bcprov-jdk15to18:1.78.1")
    implementation("org.bouncycastle:bcpkix-jdk15to18:1.78.1")
    implementation("com.google.zxing:core:3.5.4")

    // 4. Media3 ExoPlayer Audio/Video Engine (NextPlayer core)
    val media3Version = "1.4.1"
    implementation("androidx.media3:media3-exoplayer:$media3Version")
    implementation("androidx.media3:media3-ui:$media3Version")
    implementation("androidx.media3:media3-session:$media3Version")

    // 5. ZoomImage Subsampling Viewer & PhotoEditor Markup Engine
    implementation("io.github.panpf.zoomimage:zoomimage-compose-coil3:1.1.0")
    implementation("io.coil-kt.coil3:coil-compose:3.0.0")
    implementation("androidx.palette:palette-ktx:1.0.0")
    implementation("com.burhanrashid52:photoeditor:3.0.2")

    // 6. Archive & Shizuku / Root FileSystem Support (7-Zip-JBinding-4Android + MaterialFiles foundation)
    implementation(files("libs/7-Zip-JBinding-4Android-Release-16.02-2.03.aar"))
    implementation("org.apache.commons:commons-compress:1.27.1")
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
    implementation("com.google.guava:guava:33.3.1-android")
    implementation("com.google.guava:listenablefuture:9999.0-empty-to-avoid-conflict-with-guava")
    implementation("net.java.dev.jna:jna:5.15.0@aar")

    // 7. MJ PDF Native Vector Rendering Engine (AndroidPdfViewer + PdfiumAndroid)
    implementation(project(":PdfiumAndroid"))
    implementation(project(":AndroidPdfViewer:android-pdf-viewer"))

    // 8. OpenDocument.droid Native Office & ODF Rendering / Editing Engine (odr-core-android)
    implementation("app.opendocument:odr-core-android:7.16.1")
}

// 当本机未安装 Android NDK 时，AGP 的 strip*DebugSymbols 会跳过裁剪（导致 libodr_jni.so 携带 150MB+ 调试符号）。
// 此处自动回退调用本机 llvm-strip --strip-unneeded，保留全部 JNI 动态导出符号并将 libodr_jni.so 从 154MB 精简至 ~12MB。
tasks.matching { it.name == "stripReleaseDebugSymbols" || it.name == "stripDebugDebugSymbols" }.configureEach {
    doLast {
        val candidates = listOf(
            file("C:/Program Files/LLVM/bin/llvm-strip.exe"),
            file("/usr/bin/llvm-strip"),
            file("/usr/local/bin/llvm-strip")
        )
        val llvmStrip = candidates.firstOrNull { it.isFile && it.canExecute() }
            ?: run {
                val exe = if (System.getProperty("os.name").lowercase().contains("win")) "llvm-strip.exe" else "llvm-strip"
                System.getenv("PATH")?.split(File.pathSeparator)
                    ?.map { File(it, exe) }
                    ?.firstOrNull { it.isFile && it.canExecute() }
            }
        if (llvmStrip == null) {
            logger.warn("llvm-strip not found; skipping fallback native symbol stripping.")
            return@doLast
        }
        outputs.files.files.forEach { outRoot ->
            if (!outRoot.exists()) return@forEach
            outRoot.walkTopDown()
                .filter { it.isFile && it.extension == "so" }
                .forEach { soFile ->
                    val before = soFile.length()
                    val proc = ProcessBuilder(llvmStrip.absolutePath, "--strip-unneeded", soFile.absolutePath)
                        .redirectErrorStream(true)
                        .start()
                    val output = proc.inputStream.bufferedReader().readText()
                    val exitCode = proc.waitFor()
                    if (exitCode == 0) {
                        val after = soFile.length()
                        if (before - after > 100_000) {
                            logger.lifecycle("Stripped ${soFile.parentFile.name}/${soFile.name}: ${before / 1024}KB -> ${after / 1024}KB")
                        }
                    } else {
                        logger.warn("llvm-strip failed for ${soFile.name} (exit=$exitCode): $output")
                    }
                }
        }
    }
}

