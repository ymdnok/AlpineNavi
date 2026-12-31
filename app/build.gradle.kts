plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val buildNumber = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1
// GitHub Actions run numbers were reset below the installed 0.1.479 build.
// Keep the user-facing version monotonic and use a high Android versionCode for safe upgrades.
// The paired ALPICar versionCode bump is committed on this same branch before the final rebuild.
val appVersionNumber = System.getenv("ALPINENAVI_VERSION_BASE")?.toIntOrNull()
    ?.let { it + buildNumber } ?: (buildNumber + 247)

android {
    namespace = "com.example.alpinenavi"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.example.alpinenavi"
        minSdk = 26
        targetSdk = 34
        versionCode = 1_000_000 + appVersionNumber
        versionName = "0.1.$appVersionNumber"
    }
    signingConfigs {
        create("stable") {
            storeFile = file(System.getenv("SIGNING_STORE_FILE") ?: "release-keystore.jks")
            storeType = "PKCS12"
            storePassword = System.getenv("SIGNING_STORE_PASSWORD") ?: ""
            keyAlias = System.getenv("SIGNING_KEY_ALIAS") ?: ""
            keyPassword = System.getenv("SIGNING_KEY_PASSWORD") ?: ""
        }
    }
    buildTypes {
        getByName("debug") {
            signingConfig = signingConfigs.getByName("stable")
        }
    }
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.09.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("com.mapbox.maps:android:11.8.0")

    testImplementation("junit:junit:4.13.2")
}
