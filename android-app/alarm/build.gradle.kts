plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.quantithaca.psspotify"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.quantithaca.psspotify"
        minSdk = 29
        targetSdk = 36
        versionCode = 1
        versionName = "0.1"
        buildConfigField("String", "SPOTIFY_CLIENT_ID", "\"${providers.gradleProperty("spotifyClientId").getOrElse("").trim()}\"")
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(project(":spotify"))
    // From github.com/spotify/android-sdk; Spotify doesn't publish it to a Maven repository
    implementation(files("libs/spotify-app-remote-release-0.8.0.aar"))
    implementation(libs.gson) // used by the Spotify library
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    testImplementation(libs.junit)
    testImplementation(libs.json)
}
