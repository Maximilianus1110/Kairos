plugins { kotlin("multiplatform") version "2.0.21" }

group = "de.kairos"
version = "0.1.0"

kotlin {
    jvm()
    sourceSets {
        commonMain.dependencies { implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.8.0") }
        commonTest.dependencies { implementation(kotlin("test")) }
        jvmMain.dependencies {
            implementation("com.google.code.gson:gson:2.10.1")
            implementation("org.jsoup:jsoup:1.19.1")
            api("com.squareup.okhttp3:okhttp:4.12.0")
        }
    }
}
