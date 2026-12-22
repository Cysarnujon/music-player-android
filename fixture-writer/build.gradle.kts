plugins {
    id("com.android.application")
}

android {
    namespace = "com.nexus.music.fixturewriter"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.nexus.music.fixturewriter"
        minSdk = 29
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
