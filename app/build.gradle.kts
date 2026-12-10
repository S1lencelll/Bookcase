import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

// 正式签名配置：keystore.properties 存在时才启用，缺失时不影响 debug 构建。
// 生成一次 jks 后，以后每次发版都用同一份，才能覆盖安装且不丢书架数据。
val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties().apply {
    if (keystorePropertiesFile.exists()) {
        keystorePropertiesFile.inputStream().use { load(it) }
    }
}
val hasReleaseKeystore = keystorePropertiesFile.exists() &&
    keystoreProperties.getProperty("storeFile")?.let { rootProject.file(it).exists() } == true

android {
    namespace = "com.starreader.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.starreader.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 24
        versionName = "2.1.12"
        vectorDrawables { useSupportLibrary = true }
        ndk {
            // 仅保留主流 arm64-v8a，显著控制 Sherpa-ONNX 原生库体积（若需兼容老旧 32 位设备可追加 "armeabi-v7a"）
            abiFilters += listOf("arm64-v8a")
        }
    }

    signingConfigs {
        create("release") {
            if (hasReleaseKeystore) {
                storeFile = rootProject.file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // 有签名配置就用正式签名；没有则回落到 debug 签名，保证 assembleRelease 仍可跑通
            signingConfig = if (hasReleaseKeystore) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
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
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }

    applicationVariants.all {
        val variant = this
        outputs.all {
            val output = this as? com.android.build.gradle.internal.api.BaseVariantOutputImpl
            if (output != null) {
                val suffix = if (variant.buildType.name == "release") "" else "-${variant.buildType.name}"
                output.outputFileName = "StarReader-v${variant.versionName}$suffix.apk"
            }
        }
    }
}

// 构建时提示当前签名状态，避免误发 debug 签名的包
tasks.configureEach {
    if (name.startsWith("assembleRelease")) {
        doFirst {
            if (!hasReleaseKeystore) {
                logger.warn("[StarReader] 未找到 keystore.properties 或 jks，release 包将使用 debug 签名，无法覆盖正式版安装。")
            }
        }
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.navigation:navigation-compose:2.8.5")

    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")

    implementation("androidx.datastore:datastore-preferences:1.1.1")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    // Edge-TTS WebSocket 直连
    implementation("com.squareup.okhttp3:okhttp:4.12.0")

    // 网页小说解析
    implementation("org.jsoup:jsoup:1.18.1")

    // EPUB 插画 / 封面渲染
    implementation("io.coil-kt:coil-compose:2.7.0")

    // 听书 MediaSession + 锁屏媒体通知
    implementation("androidx.media:media:1.7.0")

    // Sherpa-ONNX 端侧神经网络离线 TTS（官方 Android AAR 置于 app/libs/sherpa-onnx-*.aar）
    // 备选网络接入：maven("https://jitpack.io") + implementation("com.github.k2-fsa:sherpa-onnx:v2.0.4")
    implementation(fileTree(mapOf("dir" to "libs", "include" to listOf("*.aar"))))

    // 离线语音模型包（.tar.bz2 / .zip）流式解压支持
    implementation("org.apache.commons:commons-compress:1.27.1")
}
