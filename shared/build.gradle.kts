plugins {
    kotlin("multiplatform") version "2.2.21"
    kotlin("plugin.serialization") version "2.2.21"
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.21"
    id("org.jetbrains.compose") version "1.9.3"
}

// Isolate the Apple toolchain from the Android app's AGP, Kotlin and Room/KSP versions.
// The Android app also compiles src/commonMain/kotlin directly, including its UI.
val quickIos = providers.gradleProperty("starreaderQuickIos").orNull == "true"
// The Windows installer is opt-in. Apple builds and the portable UI fixtures do not
// require a Windows SDK, a PDF runtime, or the bundled desktop media.
val windowsApp = providers.gradleProperty("starreaderWindows").orNull == "true"

kotlin {
    jvm("desktop")
    jvmToolchain(21)
    listOf(iosArm64(), iosSimulatorArm64(), iosX64()).forEach { target ->
        target.binaries.framework {
            baseName = "StarReaderKit"
            isStatic = true
            binaryOption("bundleId", "com.starreader.app.kit")
            // Only the standalone iPhone test package opts out of whole-program optimization.
            // Keep the Release configuration and do not enable debug or simulator-only code.
            if (quickIos && target.name == "iosArm64" && buildType.name == "RELEASE") {
                optimized = false
                check(!debuggable)
            }
        }
    }

    sourceSets {
        commonMain {
            kotlin.srcDir("src/portableMain/kotlin")
            dependencies {
                implementation(compose.runtime)
                implementation(compose.components.resources)
                implementation(compose.foundation)
                implementation(compose.ui)
                implementation("org.jetbrains.compose.ui:ui-backhandler:1.9.3")
                implementation("org.jetbrains.compose.material3:material3:1.9.0")
                implementation("org.jetbrains.compose.material:material-icons-extended:1.7.3")
                implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
                implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.8.1")
                implementation("org.jetbrains.kotlinx:kotlinx-datetime:0.7.1")
                implementation("com.squareup.okio:okio:3.14.0")
                implementation("com.fleeksoft.ksoup:ksoup:0.2.5")
            }
        }
        commonTest.dependencies { implementation(kotlin("test")) }
        val desktopMain by getting {
            if (windowsApp) kotlin.srcDir("../windows/src/main/kotlin")
            dependencies {
                implementation(compose.desktop.currentOs)
                implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.10.2")
                if (windowsApp) {
                    implementation(files("../build/windows/deps/pdfbox-app-3.0.6.jar"))
                }
            }
        }
        val desktopTest by getting {
            if (windowsApp) kotlin.srcDir("../windows/src/test/kotlin")
        }
    }
}

if (windowsApp) {
    tasks.register<Sync>("windowsRuntime") {
        dependsOn("desktopJar")
        from(tasks.named("desktopJar"))
        from(configurations.named("desktopRuntimeClasspath"))
        into(layout.projectDirectory.dir("../build/windows/input"))
        duplicatesStrategy = DuplicatesStrategy.FAIL
    }
}

tasks.withType<Test>().configureEach {
    // Gradle must restore the library file as well when desktopTest is served from cache.
    if (name == "desktopTest") {
        if (windowsApp) {
            inputs.dir("../build/windows/media")
            outputs.dir("../build/windows/screens")
        }
        inputs.dir("media/sprites")
        inputs.property("reviewModes", providers.environmentVariable("STAR_READER_REVIEW").orElse(""))
        inputs.property("reviewPanels", providers.environmentVariable("STAR_READER_PANELS").orElse(""))
        if (providers.environmentVariable("STAR_READER_REVIEW").orNull?.isNotBlank() == true) {
            outputs.dir(layout.buildDirectory.dir("reports/ui-review"))
        }
        outputs.file(layout.buildDirectory.file("mobile-fixtures/demo-screens.json"))
    }
    inputs.property("hiResScreens", providers.environmentVariable("STAR_READER_HIRES").orElse("0"))
    systemProperty("java.awt.headless", "true")
}
