pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
        google()
    }
}

dependencyResolutionManagement {
    repositories {
        mavenCentral()
        google()
        // KCEF pulls JCEF/JOGL artefacts from here.
        maven("https://jogamp.org/deployment/maven")
    }
}

rootProject.name = "tradewright-desktop"
