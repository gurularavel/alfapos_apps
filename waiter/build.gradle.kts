import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("io.github.takahirom.roborazzi")
}

// İmzalama məlumatı repoda deyil: keystore.properties (kassa ilə eyni açar)
val keystoreFile = rootProject.file("keystore.properties")
val keystore = Properties().apply {
    if (keystoreFile.exists()) {
        keystoreFile.inputStream().use { load(it) }
    }
}

android {
    namespace = "app.alfapos.waiter"
    compileSdk = 35

    defaultConfig {
        applicationId = "app.alfapos.waiter"
        minSdk = 24
        targetSdk = 35
        versionCode = 4
        versionName = "1.0.3"
    }

    signingConfigs {
        if (keystoreFile.exists()) {
            create("release") {
                storeFile = rootProject.file(keystore.getProperty("storeFile"))
                storePassword = keystore.getProperty("storePassword")
                keyAlias = keystore.getProperty("keyAlias")
                keyPassword = keystore.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            if (keystoreFile.exists()) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

// Ekran şəkilləri waiter/src/test/screenshots qovluğundadır: yalnız `-Proborazzi.test.record=true` ilə yenidən yazılır,
// əks halda testlər onları yoxlayır (dəyişiklik varsa test uğursuz olur).
val recordScreenshots = providers.gradleProperty("roborazzi.test.record").orNull == "true"
tasks.withType<Test>().configureEach {
    systemProperty("roborazzi.test.record", recordScreenshots.toString())
    systemProperty("roborazzi.test.verify", (!recordScreenshots).toString())
}

// İmzasız release APK yığılmasın: keystore.properties yoxdursa release paketlənməsi xəta ilə dayanır (debug-a təsir etmir)
val requireReleaseKeystore = tasks.register("requireReleaseKeystore") {
    val missing = !keystoreFile.exists()
    doFirst {
        if (missing) {
            throw GradleException("keystore.properties tapılmadı: release APK imzasız yığılmır. Faylı repo kökünə qoyun (storeFile, storePassword, keyAlias, keyPassword).")
        }
    }
}
tasks.matching { it.name == "packageRelease" || it.name == "packageReleaseBundle" || it.name == "signReleaseBundle" }.configureEach {
    dependsOn(requireReleaseKeystore)
}

// Release unit testləri lazım deyil (ui-test-manifest yalnız debug-dadır): `gradle test` debug testlərini işlədir
androidComponents {
    beforeVariants(selector().withBuildType("release")) { it.enableUnitTest = false }
}

dependencies {
    implementation(project(":shared"))
    implementation("io.ktor:ktor-client-core:3.0.3")
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("io.github.takahirom.roborazzi:roborazzi:1.32.2")
    testImplementation("io.github.takahirom.roborazzi:roborazzi-compose:1.32.2")
    testImplementation("io.github.takahirom.roborazzi:roborazzi-junit-rule:1.32.2")
    testImplementation(platform("androidx.compose:compose-bom:2024.12.01"))
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("io.ktor:ktor-client-mock:3.0.3")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
