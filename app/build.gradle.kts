plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.v20desk.launcher"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.v20desk.launcher"
        // LG V20 Android 7.0 Nougat (API 24)부터 최신 Android 14까지 모두 지원
        minSdk = 24
        targetSdk = 34
        versionCode = 1
        versionName = "1.0.0-v20"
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
    // 구형폰 경량화를 위해 외부 무거운 라이브러리 없이 순수 Android SDK만 사용
}
