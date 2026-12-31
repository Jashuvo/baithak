import java.util.Properties

plugins {
    id("com.android.application")
}

// The release key stays outside git: keystore.properties names it. Without that file the build is signed with the debug key.
val keys = Properties().apply { rootProject.file("keystore.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) } }

android {
    sourceSets.getByName("main") { kotlin.directories.add("../core/src/main/kotlin"); jniLibs.directories.add("libs") }
    namespace = "com.jubayed.baithak"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.jubayed.baithak"
        minSdk = 31
        targetSdk = 36
        versionCode = 13
        versionName = "3.5.2"
        ndk { abiFilters += "arm64-v8a" }
    }
    signingConfigs {
        if (!keys.isEmpty) create("release") {
            storeFile = file(keys.getProperty("storeFile")); storePassword = keys.getProperty("storePassword")
            keyAlias = keys.getProperty("keyAlias"); keyPassword = keys.getProperty("keyPassword")
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "rules.pro")
            // The phone checks that an update comes from whoever made the first one. Keep this key (key.properties) to be able to update.
            signingConfig = signingConfigs.getByName(if (keys.isEmpty) "debug" else "release")
        }
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    // The speech engine and the summary runner are used as files: one is loaded, the other is started as a program.
    packaging { jniLibs { useLegacyPackaging = true } }
}

dependencies {
    implementation(files("libs/sherpa-onnx-classes.jar", "libs/onnxruntime-classes.jar"))
    implementation("org.conscrypt:conscrypt-android:2.10.0")
}
