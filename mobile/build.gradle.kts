import java.util.Properties

plugins {
    id("com.android.application")
    kotlin("android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Optionales Entwicklungs-Token aus local.properties oder Umgebungsvariable KAIROS_TMDB_TOKEN.
// Bleibt im Repository leer; Nutzer richten ihren Token regulär beim ersten App-Start ein.
val localProps = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) file.inputStream().use(::load)
}
val devTmdbToken: String = (
    localProps.getProperty("KAIROS_TMDB_TOKEN")
        ?: System.getenv("KAIROS_TMDB_TOKEN")
        ?: ""
).trim().replace("\\", "\\\\").replace("\"", "\\\"")

val baseVersionCode = 6
val baseVersionName = "0.2.0"
val resolvedVersionCode = (findProperty("KAIROS_VERSION_CODE") as String?)?.toIntOrNull() ?: baseVersionCode
val resolvedVersionName = (findProperty("KAIROS_VERSION_NAME") as String?)?.takeIf(String::isNotBlank) ?: baseVersionName
val ciKeystoreFile = System.getenv("KAIROS_KEYSTORE_FILE")?.takeIf { it.isNotBlank() && file(it).exists() }

android {
    namespace = "de.kairos.mobile"
    compileSdk = 35

    defaultConfig {
        applicationId = "de.kairos.mobile"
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

    val composeBom = platform("androidx.compose:compose-bom:2024.10.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.navigation:navigation-compose:2.8.4")

    implementation("io.coil-kt:coil-compose:2.7.0")

    implementation("androidx.media3:media3-exoplayer:1.8.0")
    implementation("androidx.media3:media3-exoplayer-hls:1.8.0")
    implementation("androidx.media3:media3-exoplayer-dash:1.8.0")
    implementation("androidx.media3:media3-database:1.8.0")
    implementation("androidx.media3:media3-datasource:1.8.0")
    implementation("androidx.media3:media3-datasource-okhttp:1.8.0")
    implementation("androidx.media3:media3-ui:1.8.0")

    implementation("com.google.android.gms:play-services-cast-framework:21.5.0")
    implementation("androidx.mediarouter:mediarouter:1.7.0")

    debugImplementation("androidx.compose.ui:ui-tooling")
    testImplementation(kotlin("test"))
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.8.0")
}
