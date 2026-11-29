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
        // Set by GitHub Actions; the release tag is b<versionCode> so the app can compare.
        versionCode = (System.getenv("VERSION_CODE") ?: "1").toInt()
        versionName = System.getenv("VERSION_NAME") ?: "1.0-dev"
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
    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    // QR code on the Photos screen (pure Java, tiny after R8).
    implementation("com.google.zxing:core:3.5.3")
    // Talk to the Fire TV's own ADB (127.0.0.1:5555) to enable the Home-button service without a PC/app.
    implementation("dev.mobile:dadb:1.2.10")
}
