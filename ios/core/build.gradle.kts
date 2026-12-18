// Separate tooling lets Android keep its pinned AGP/Kotlin combination.
plugins { kotlin("multiplatform") version "2.2.21" }
kotlin {
    jvm()
    if (System.getProperty("os.name").startsWith("Mac")) {
        listOf(iosArm64(), iosSimulatorArm64(), iosX64()).forEach {
            it.binaries.framework {
                baseName = "KairosCore"
                isStatic = true
            }
        }
    }
    sourceSets {
        commonMain {
            kotlin.srcDirs("../../shared/src/commonMain/kotlin", "../../engine/src/commonMain/kotlin")
            dependencies { implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2") }
        }
        commonTest {
            kotlin.srcDirs("../../shared/src/commonTest/kotlin", "../../engine/src/commonTest/kotlin")
            dependencies {
                implementation(kotlin("test"))
                implementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
            }
        }
    }
}
