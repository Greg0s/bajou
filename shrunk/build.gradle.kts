plugins {
    alias(libs.plugins.android.test)
}

android {
    namespace = "fr.bajou.shrunk"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig {
        minSdk = 31
        targetSdk = 36
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    targetProjectPath = ":app"
    // The tests run in their own process: they only see the app like a person does, so nothing has to be kept for them.
    experimentalProperties["android.experimental.self-instrumenting"] = true
    buildTypes { create("release") { signingConfig = signingConfigs.getByName("debug") } }
    sourceSets.getByName("main") { assets.directories += "../data/src/deviceFixtures/assets" }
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

androidComponents { beforeVariants { it.enable = it.buildType == "release" } }

dependencies {
    implementation(testFixtures(project(":core")))
    implementation(libs.test.junit)
    implementation(libs.test.runner)
    implementation(libs.test.uiautomator)
}
