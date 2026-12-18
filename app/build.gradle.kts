plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.aamacro.v2"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.aamacro.v2"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "2.0-Android"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    // Offline OCR สำหรับตรวจจับปุ่ม Yes/Start/Next/Replay, ฟักทอง/ตั๋ว, HP, Buy Gum และ Secret Drop
    implementation("com.google.mlkit:text-recognition:16.0.1")
}
