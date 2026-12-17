pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "Kairos"

includeBuild("engine") {
    name = "kairos-engine"
}

include(":shared", ":tv", ":mobile")
