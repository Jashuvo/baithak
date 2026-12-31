plugins {
    id("com.android.application") version "9.5.3"
}

android {
    namespace = "com.jubayed.baithak"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.jubayed.baithak"
        minSdk = 31
        targetSdk = 36
        versionCode = 12
        versionName = "3.5.1"
        ndk { abiFilters += "arm64-v8a" }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "rules.pro")
            // The phone checks that an update comes from whoever made the first one. Keep this key (key.properties) to be able to update.
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    // The speech engine and the summary runner are used as files: one is loaded, the other is started as a program.
    packaging { jniLibs { useLegacyPackaging = true } }
}

dependencies {
    implementation(project(":core"))
    implementation(files("libs/sherpa-onnx-classes.jar", "libs/onnxruntime-classes.jar"))
    implementation("org.conscrypt:conscrypt-android:2.10.0")
}
