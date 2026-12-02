plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.multiplatform")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("org.jetbrains.compose")
}

kotlin {
    androidTarget {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        }
    }

    // iOS yalnız macOS-da yığılır (CI: .github/workflows/ios.yml); Windows-da `-Palfapos.ios=true` verilmir
    val ios = findProperty("alfapos.ios") == "true"
    if (ios) {
        listOf(iosArm64(), iosSimulatorArm64()).forEach { target ->
            target.binaries.framework {
                // Hər iki iOS tətbiqi (Ofisiant, Sahib) eyni çərçivəni bağlayır: WaiterViewController / OwnerViewController
                baseName = "AlfaShared"
                isStatic = true
            }
        }
    }

    sourceSets {
        commonMain.dependencies {
            implementation(compose.runtime)
            implementation(compose.foundation)
            implementation(compose.material3)
            implementation(compose.materialIconsExtended)
            implementation("io.ktor:ktor-client-core:3.0.3")
            implementation("io.ktor:ktor-client-content-negotiation:3.0.3")
            implementation("io.ktor:ktor-serialization-kotlinx-json:3.0.3")
            implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
            implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")
            implementation("io.coil-kt.coil3:coil-compose:3.0.4")
            implementation("io.coil-kt.coil3:coil-network-ktor3:3.0.4")
        }
        androidMain.dependencies {
            implementation("io.ktor:ktor-client-okhttp:3.0.3")
            implementation("androidx.core:core:1.15.0")
            // Sahib tətbiqinin sessiya cookie-ləri şifrələnmiş saxlanır (Android Keystore)
            implementation("androidx.security:security-crypto:1.0.0")
        }
        if (ios) {
            iosMain.dependencies {
                implementation("io.ktor:ktor-client-darwin:3.0.3")
                // Printerə xam TCP (9100): Android-də java.net.Socket, iOS-da Ktor socket
                implementation("io.ktor:ktor-network:3.0.3")
            }
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation("io.ktor:ktor-client-mock:3.0.3")
            implementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
        }
        // Çapın şəkli (android.graphics) və TCP testləri: Robolectric, waiter modulu ilə eyni versiya
        val androidUnitTest by getting {
            dependencies {
                implementation("junit:junit:4.13.2")
                implementation("org.robolectric:robolectric:4.14.1")
            }
        }
    }
}

android {
    namespace = "app.alfapos.shared"
    compileSdk = 35
    defaultConfig {
        minSdk = 24
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}
