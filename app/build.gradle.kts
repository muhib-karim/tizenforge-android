plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "io.github.tizenforge.host"
    compileSdk = 35

    defaultConfig {
        applicationId = "io.github.tizenforge.host"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0-poc"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    // Extract libtizenforge.so to nativeLibraryDir so ProcessBuilder can exec it.
    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
    }
}
