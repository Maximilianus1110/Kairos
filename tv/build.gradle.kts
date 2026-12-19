import java.util.Properties

plugins {
    id("com.android.application")
    kotlin("android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Gemeinsamer Standard für APKs. Ein persönlicher Token hat Vorrang.
val localProps = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) file.inputStream().use(::load)
}
val devTmdbToken: String = (
    localProps.getProperty("KAIROS_TMDB_TOKEN")?.takeIf(String::isNotBlank)
        ?: System.getenv("KAIROS_TMDB_TOKEN")
        ?: ""
).trim().replace("\\", "\\\\").replace("\"", "\\\"")

val baseVersionCode = 13
val baseVersionName = "0.7.0"
val resolvedVersionCode = (findProperty("KAIROS_VERSION_CODE") as String?)?.toIntOrNull() ?: baseVersionCode
val resolvedVersionName = (findProperty("KAIROS_VERSION_NAME") as String?)?.takeIf(String::isNotBlank) ?: baseVersionName
val ciKeystoreFile = System.getenv("KAIROS_KEYSTORE_FILE")?.takeIf { it.isNotBlank() && file(it).exists() }

android {
    namespace = "de.kairos.tv"
    compileSdk = 35
    defaultConfig {
        applicationId = "de.kairos.tv"
        minSdk = 24
        targetSdk = 35
        versionCode = resolvedVersionCode
        versionName = resolvedVersionName
        buildConfigField("String", "DEV_TMDB_TOKEN", "\"$devTmdbToken\"")
    }
    signingConfigs {
        if (ciKeystoreFile != null) {
            create("ciRelease") {
                storeFile = file(ciKeystoreFile)
                storePassword = System.getenv("KAIROS_KEYSTORE_PASSWORD") ?: "android"
                keyAlias = System.getenv("KAIROS_KEY_ALIAS") ?: "androiddebugkey"
                keyPassword = System.getenv("KAIROS_KEY_PASSWORD") ?: "android"
            }
        }
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = if (ciKeystoreFile != null) {
                signingConfigs.getByName("ciRelease")
            } else {
                signingConfigs.getByName("debug")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation(project(":shared"))
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.compose.foundation:foundation:1.7.5")
    implementation("androidx.compose.animation:animation:1.7.5")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("androidx.media3:media3-exoplayer:1.8.0")
    implementation("androidx.media3:media3-exoplayer-hls:1.8.0")
    implementation("androidx.media3:media3-exoplayer-dash:1.8.0")
    implementation("androidx.media3:media3-datasource-okhttp:1.8.0")
    implementation("androidx.media3:media3-ui:1.8.0")
}
