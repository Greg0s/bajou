plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.roborazzi)
}

android {
    namespace = "fr.bajou.app"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig {
        // Final once the app is on the Play Store: an update must keep the same id.
        applicationId = "fr.bajou.mesure"
        minSdk = 31
        targetSdk = 36
        versionCode = 17
        versionName = "0.3.13"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // mozjpeg is built for these. No phone with Android 12 needs another one.
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") }
    }
    signingConfigs {
        // Worthless test key, shared so that each new build installs over the previous one.
        // The Play Store key must never be here.
        getByName("debug") {
            storeFile = rootProject.file("trial/trial.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }
    buildTypes {
        release {
            // What the app never uses is left out. The module `shrunk` tries the result on an emulator.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    // The test APK is downloaded by hand on a phone: compressed code halves it. The Play Store does its own packaging.
    packaging { dex { useLegacyPackaging = true } }
    buildFeatures { compose = true }
    // The page "Licences" shows these files as they are.
    sourceSets.getByName("main") { assets.directories += "../third_party/licenses" }
    testOptions {
        // A second process pays for its start; more of them do not on the 4 cores of GitHub's machines.
        unitTests.all { it.maxParallelForks = 2 }
        unitTests.isIncludeAndroidResources = true
        managedDevices.localDevices {
            create("pixel") {
                device = "Pixel 6"
                apiLevel = 34
                systemImageSource = "aosp"
                testedAbi = "x86_64"
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

roborazzi { outputDir.set(file("src/test/screenshots")) }

dependencies {
    implementation(project(":core"))
    implementation(project(":data"))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.activity.compose)
    implementation(libs.haze)
    implementation(libs.haze.blur)
    implementation(libs.lifecycle.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.viewmodel.navigation3)
    implementation(libs.media3.exoplayer)
    implementation(libs.navigation3.runtime)
    implementation(libs.navigation3.ui)
    implementation(libs.serialization.core)
    testImplementation(testFixtures(project(":core")))
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.test)
    testImplementation(libs.coroutines.test)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(libs.test.junit)
    androidTestImplementation(testFixtures(project(":core")))
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.test)
    androidTestImplementation(libs.test.junit)
    androidTestImplementation(libs.test.rules)
    androidTestImplementation(libs.test.runner)
    androidTestImplementation(libs.test.uiautomator)
    debugImplementation(libs.compose.test.manifest)
}
