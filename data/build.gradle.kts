plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room3)
}

android {
    namespace = "fr.bajou.data"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig {
        minSdk = 31
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    testOptions {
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
    // Test files and helpers for the emulator, shared with `trial`.
    sourceSets.getByName("androidTest") {
        kotlin.directories += "src/deviceFixtures/kotlin"
        assets.directories += "src/deviceFixtures/assets"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

// The schema of each version is committed: a change without a migration shows up in review.
room3 { schemaDirectory("$projectDir/schemas") }

dependencies {
    api(project(":core"))
    implementation(libs.room3.runtime)
    ksp(libs.room3.compiler)
    implementation(libs.media3.transformer)
    implementation(libs.media3.effect)
    implementation(libs.media3.muxer)
    testImplementation(testFixtures(project(":core")))
    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.test.junit)
    androidTestImplementation(libs.test.runner)
    androidTestImplementation(libs.test.junit)
    androidTestImplementation(libs.test.rules)
    androidTestImplementation(libs.exifinterface)
    androidTestImplementation(libs.coroutines.test)
}
