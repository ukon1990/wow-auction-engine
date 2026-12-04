import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    kotlin("jvm") version "2.4.21"
    kotlin("plugin.compose") version "2.4.21"
    kotlin("plugin.serialization") version "2.4.21"
    id("org.jetbrains.compose") version "1.12.2"
}

group = "net.jonasmf.tradewright"

// CI passes -Pversion=<x.y.z> from the desktop-v<x.y.z> tag.
version = findProperty("version")?.toString()?.takeUnless { it == "unspecified" } ?: "0.1.0"

kotlin {
    jvmToolchain(25)
}

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation("dev.datlag:kcef:2025.03.23")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.11.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.11.0")
    testImplementation(kotlin("test"))
    testImplementation("org.junit.jupiter:junit-jupiter:6.0.3")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
    useJUnitPlatform()
}

// The app reads its own version from this resource (self-update compares it with the app manifest).
val generateVersionResource by tasks.registering {
    val output = layout.buildDirectory.dir("generated/version")
    val appVersion = project.version.toString()
    inputs.property("version", appVersion)
    outputs.dir(output)
    doLast {
        output.get().file("tradewright-version.txt").asFile.writeText(appVersion)
    }
}
sourceSets.main {
    resources.srcDir(generateVersionResource)
}

// -PappReleaseKey=<pem> / -PaddonReleaseKey=<pem> replace the embedded manifest signing keys (local tests against
// scratch key pairs).
tasks.processResources {
    mapOf("appReleaseKey" to "app", "addonReleaseKey" to "addons").forEach { (property, feed) ->
        val pem = findProperty(property)?.toString()
        inputs.property(property, pem.orEmpty())
        if (pem != null) {
            val embedded = file("src/main/resources/release-public-key-$feed.pem")
            exclude { it.file == embedded }
            from(pem) { rename { "release-public-key-$feed.pem" } }
        }
    }
}

// CEF reaches into AWT internals for its native window.
val cefJvmArgs =
    listOf(
        "--add-opens=java.desktop/sun.awt=ALL-UNNAMED",
        "--add-opens=java.desktop/java.awt.peer=ALL-UNNAMED",
        "--add-opens=java.desktop/sun.awt.X11=ALL-UNNAMED",
        "--add-opens=java.desktop/sun.lwawt=ALL-UNNAMED",
        "--add-opens=java.desktop/sun.lwawt.macosx=ALL-UNNAMED",
    )

compose.desktop {
    application {
        mainClass = "net.jonasmf.tradewright.desktop.MainKt"
        jvmArgs += cefJvmArgs
        // Development: ./gradlew run -Psite=http://localhost:4310/en/app
        findProperty("site")?.let { args += listOf("--site", it.toString()) }
        nativeDistributions {
            targetFormats(TargetFormat.Msi, TargetFormat.Dmg, TargetFormat.Deb)
            packageName = "Tradewright"
            packageVersion = project.version.toString()
            vendor = "Tradewright"
            modules("java.naming", "java.net.http", "jdk.unsupported")
            windows {
                // Stable id so an msi of a newer version upgrades the installed one.
                upgradeUuid = "5d6f0c1e-9a57-4f3b-8a43-2f7c1b9e4d21"
                menu = true
            }
            linux {
                iconFile.set(project.file("src/main/resources/tradewright-icon.png"))
            }
        }
    }
}
