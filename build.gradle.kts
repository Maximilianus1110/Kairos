plugins {
    kotlin("multiplatform") version "2.0.21"
    id("com.android.application") version "8.7.3"
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.21"
}
kotlin {
    androidTarget()
    jvm("desktop")
    sourceSets {
        commonMain.dependencies { implementation("de.kairos:kairos-engine:0.1.0"); implementation("org.jetbrains.compose.foundation:foundation:1.7.1") }
        commonTest.dependencies { implementation(kotlin("test")) }
        androidMain.dependencies {
            implementation("androidx.activity:activity-compose:1.9.3")
            implementation("androidx.compose.foundation:foundation:1.7.5")
            implementation("androidx.media3:media3-exoplayer:1.8.0")
            implementation("androidx.media3:media3-exoplayer-hls:1.8.0")
            implementation("androidx.media3:media3-exoplayer-dash:1.8.0")
            implementation("androidx.media3:media3-ui:1.8.0")
        }
    }
}
android {
    namespace = "de.kairos.tv"
    compileSdk = 35
    defaultConfig { minSdk = 24; targetSdk = 35; versionCode = 6; versionName = "0.2.1" }
    buildFeatures { compose = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
}
