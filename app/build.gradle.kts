plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.ossi.launcher"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.ossi.launcher"
        minSdk = 25
        targetSdk = 30
        versionCode = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        versionName = "1.0." + (System.getenv("GITHUB_RUN_NUMBER") ?: "0")
    }

    signingConfigs {
        create("ossi") {
            storeFile = file("ossi.keystore")
            storePassword = "ossilauncher"
            keyAlias = "ossi"
            keyPassword = "ossilauncher"
        }
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("ossi")
        }
        getByName("debug") {
            signingConfig = signingConfigs.getByName("ossi")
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
