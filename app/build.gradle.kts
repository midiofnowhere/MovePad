plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.movepad"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.movepad"
        minSdk = 26
        targetSdk = 29
        versionCode = 1
        versionName = "1.0"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
// Zero third-party dependencies: only the platform SDK.
