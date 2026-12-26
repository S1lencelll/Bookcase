import java.net.URI
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

// These optional client settings are visible in the compiled app. Never put private keys here.
val clientDefaults = Properties().apply {
    val file = rootProject.file("starreader.local.properties")
    if (file.isFile) file.inputStream().use { load(it) }
}
val circleUrl = clientDefaults.getProperty("circleBaseUrl", "").trim().trimEnd('/')
val circleHost = circleUrl.takeIf { it.isNotEmpty() }?.let { value ->
    val uri = runCatching { URI(value) }.getOrNull()
    require(uri != null && uri.scheme == "https" && uri.host != null &&
        uri.userInfo == null && uri.query == null && uri.fragment == null) {
        "circleBaseUrl 应为不含账号、查询参数或片段的 HTTPS 服务地址"
    }
    uri.host
}
val edgeClientId = clientDefaults.getProperty("edgeClientId", "").trim()
require(edgeClientId.matches(Regex("[a-zA-Z0-9_-]*"))) { "edgeClientId 格式错误" }

// Keep the configured domain's cleartext restriction without checking a deployment address into Git.
val networkRes = layout.buildDirectory.dir("generated/starreader/networkRes")
val generateNetworkPolicy by tasks.registering(Copy::class) {
    inputs.property("circleHost", circleHost.orEmpty())
    from("src/main/network/network_security_config.xml")
    into(networkRes.map { it.dir("xml") })
    filter { line: String ->
        if ("<!-- CIRCLE_HOST -->" in line)
            circleHost?.let { "        <domain includeSubdomains=\"false\">$it</domain>" }.orEmpty()
        else line
    }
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

// Xcode reads exactly the same two settings. Do not duplicate version numbers in either project.
val mobileVersion = Properties().apply {
    rootProject.file("mobile-version.xcconfig").reader(Charsets.UTF_8).use { load(it) }
}

android {
    namespace = "com.starreader.app"
    compileSdk = 35
    sourceSets.getByName("main").res.srcDir(networkRes)
    sourceSets.getByName("main").res.srcDir(rootProject.file("shared/media/res"))
    sourceSets.getByName("main").java.srcDir(rootProject.file("shared/src/commonMain/kotlin"))

    defaultConfig {
        buildConfigField("String", "CIRCLE_BASE_URL", "\"$circleUrl\"")
        buildConfigField("String", "EDGE_CLIENT_ID", "\"$edgeClientId\"")
        applicationId = "com.starreader.app"
        minSdk = 26
        targetSdk = 35
        versionCode = mobileVersion.getProperty("CURRENT_PROJECT_VERSION").toInt()
        versionName = mobileVersion.getProperty("MARKETING_VERSION").also {
            require(it.matches(Regex("""\d+\.\d+(\.\d+)?"""))) { "请检查 mobile-version.xcconfig" }
        }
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
            if (hasReleaseKeystore) signingConfig = signingConfigs.getByName("release")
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

tasks.named("preBuild") { dependsOn(generateNetworkPolicy) }

// Keep debug builds available on development machines, but never substitute a debug key for release.
tasks.configureEach {
    if (name == "preReleaseBuild") doFirst {
        check(hasReleaseKeystore) { "缺少正式签名文件，已停止构建。请恢复 keystore.properties 和原签名密钥。" }
    }
}

dependencies {
    implementation("org.commonmark:commonmark:0.24.0")
    implementation("com.github.liuyueyi:quick-transfer-core:0.2.18")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-process:2.8.7")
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

    // 动漫播放
    implementation("androidx.media3:media3-exoplayer:1.5.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.5.1")
    implementation("androidx.media3:media3-datasource-okhttp:1.5.1")
    implementation("androidx.media3:media3-ui:1.5.1")

    // 听书 MediaSession + 锁屏媒体通知
    implementation("androidx.media:media:1.7.0")

    // Tts.kt is bundled, the matching arm64 runtime is installed on demand.
    implementation(fileTree("libs") { include("*.aar"); exclude("sherpa-onnx-*.aar") })

    // 离线语音模型包（.tar.bz2 / .zip）流式解压支持
    implementation("org.apache.commons:commons-compress:1.27.1")
}
