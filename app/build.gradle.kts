plugins {
    id("com.android.application") version "8.8.2"
    id("org.jetbrains.kotlin.android") version "2.0.21"
}
android {
    namespace = "org.blackbike.lab"
    compileSdk = 35
    defaultConfig {
        applicationId = "org.blackbike.lab"
        minSdk = 30
        targetSdk = 35
        versionCode = 18
        versionName = "1.0.0"
    }
}
