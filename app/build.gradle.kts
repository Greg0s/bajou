plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "fr.magicwand.essai"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig {
        applicationId = "fr.magicwand.essai"
        minSdk = 31
        targetSdk = 36
        versionCode = 1
        versionName = "0.1-essai"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    signingConfigs {
        // Clé de test sans valeur, partagée pour que chaque nouvelle version d'essai
        // s'installe par-dessus la précédente. La clé du Play Store n'ira jamais ici.
        getByName("debug") {
            storeFile = file("essai.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }
    buildTypes {
        release {
            // Sert à mesurer des durées, faussées sur une version debug. Le code n'est pas réduit :
            // il reste identique à celui que vérifient les tests sur téléphone simulé.
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    buildFeatures { compose = true }
    testOptions.managedDevices.localDevices {
        create("pixel") {
            device = "Pixel 6"
            apiLevel = 34
            systemImageSource = "aosp-atd"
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
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.activity.compose)
    implementation(libs.media3.transformer)
    implementation(libs.media3.muxer)
    implementation(libs.exifinterface)
    androidTestImplementation(libs.test.runner)
    androidTestImplementation(libs.test.junit)
    androidTestImplementation(libs.test.rules)
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.test)
    debugImplementation(libs.compose.test.manifest)
}
