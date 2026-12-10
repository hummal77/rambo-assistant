plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.zuii.rambo"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.zuii.rambo"
        minSdk = 26
        targetSdk = 34
        versionCode = 18
        versionName = "5.0.1"
        ndk {
            // Phones only (keeps the APK smaller)
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }
    }

    signingConfigs {
        create("rambo") {
            // Fixed key so every new build installs over the old one (no uninstall needed)
            storeFile = file("rambo.keystore")
            storePassword = "rambo123"
            keyAlias = "rambo"
            keyPassword = "rambo123"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("rambo")
        }
        debug {
            signingConfig = signingConfigs.getByName("rambo")
        }
    }

    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }
}

dependencies {
    // Offline wake-word engine ("Oye Rambo")
    implementation("com.alphacephei:vosk-android:0.3.47@aar")
    implementation("net.java.dev.jna:jna:5.13.0@aar")
}
