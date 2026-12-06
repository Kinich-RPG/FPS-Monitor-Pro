plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    buildFeatures { aidl = true }
    namespace = "com.kinich.legionoverlay"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.kinich.legionoverlay"
        minSdk = 26 // Android 8.0 Oreo and newer
        targetSdk = 35
        versionCode = 2
        versionName = "1.1.0"
    }
}

dependencies {
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
}
