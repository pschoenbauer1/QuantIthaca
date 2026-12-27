plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.quantithaca.psfolders"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.quantithaca.psfolders"
        minSdk = 29
        targetSdk = 36
        versionCode = 1
        versionName = "0.1"
        buildConfigField("String", "SPOTIFY_CLIENT_ID", "\"${providers.gradleProperty("spotifyFoldersClientId").getOrElse("").trim()}\"")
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
    // Kept in one place; a library module such as :spotify can't include an .aar file
    implementation(files("../alarm/libs/spotify-app-remote-release-0.8.0.aar"))
    implementation(libs.gson) // used by the Spotify library
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.coil.compose) // cover images
    implementation(libs.coil.network.okhttp)
    testImplementation(libs.junit)
    testImplementation(libs.json)
}
