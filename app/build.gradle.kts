plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "app.relay"
    compileSdk = 35

    defaultConfig {
        applicationId = "app.relay.forward"
        minSdk = 34          // Android 14+
        targetSdk = 35
        versionCode = 19
        versionName = "3.0.1"
        // Pure Kotlin, no native code: runs on 32-bit (armeabi-v7a) and 64-bit phones alike.
    }

    signingConfigs {
        // Permanent release key: app/release.jks is decrypted in CI from release.jks.enc
        // using the RELAY_SIGNING_PASSWORD secret. Same key every build, so updates install over each other.
        create("release") {
            val pw = System.getenv("RELAY_SIGNING_PASSWORD")
            if (pw != null && file("release.jks").exists()) {
                storeFile = file("release.jks")
                storePassword = pw
                keyAlias = "relay"
                keyPassword = pw
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // CI passes -PdebugSign so the GitHub APK installs directly.
            // F-Droid builds unsigned and signs with its own key.
            val release = signingConfigs.getByName("release")
            if (release.storeFile != null) signingConfig = release
            else if (project.hasProperty("debugSign")) signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.10.01"))
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
}
