plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.zion.physicalkeypro"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.zion.physicalkeypro"
        minSdk = 30
        targetSdk = 35
        versionCode = 27
        versionName = "0.10.1"
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("debug") // sideload-friendly; swap for a real key later
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
}
