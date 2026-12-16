// ALPINAVのソースはリポジトリ直下の app/ をそのまま使う(コピーしない)
plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.example.alpinenavi"
    compileSdk = 37
    defaultConfig { minSdk = 29 }
    sourceSets.getByName("main") {
        manifest.srcFile("AndroidManifest.xml")
        kotlin.directories.add("../../app/src/main/java")
        res.directories.add("../../app/src/main/res")
        assets.srcDirs.add("../../app/src/main/assets")
    }
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.foundation)
    implementation(libs.compose.animation)
    implementation(libs.activity.compose)
    implementation(libs.core.ktx)
    implementation("androidx.compose.material3:material3")
    implementation("com.mapbox.maps:android:11.8.0")
}
