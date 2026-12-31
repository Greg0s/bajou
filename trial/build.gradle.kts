plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "fr.magicwand.essai"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig {
        applicationId = "fr.magicwand.essai"
        minSdk = 31
        targetSdk = 36
        versionCode = 11
        versionName = "0.10-essai"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    signingConfigs {
        // Worthless test key, shared so that each new trial build installs over the previous one.
        // The Play Store key must never be here.
        getByName("debug") {
            storeFile = file("trial.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }
    buildTypes {
        release {
            // Used to measure durations, which a debug build distorts. The code is not shrunk:
            // it stays identical to the one checked on the emulator.
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    sourceSets.getByName("androidTest") {
        kotlin.directories += "../data/src/deviceFixtures/kotlin"
        assets.directories += "../data/src/deviceFixtures/assets"
    }
    testOptions.managedDevices.localDevices {
        create("pixel") {
            device = "Pixel 6"
            apiLevel = 34
            systemImageSource = "aosp"
            testedAbi = "x86_64"
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(project(":core"))
    implementation(project(":data"))
    implementation(libs.activity.compose)
    androidTestImplementation(libs.test.runner)
    androidTestImplementation(libs.test.junit)
    androidTestImplementation(libs.test.rules)
}
