plugins {
    alias(libs.plugins.android.application)
}

val appVersion = "0.4.14"

android {
    namespace = "com.simoneluconi.betterauto"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.simoneluconi.betterauto"
        minSdk = 29
        targetSdk = 37
        versionName = appVersion
        versionCode = appVersion.split('.').map(String::toInt).let { (major, minor, patch) -> major * 10000 + minor * 100 + patch }
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
    }

    // This APK is now only a thin package for the ALPINAV library.
    // Do not compile or package BetterAuto's original app sources/resources.
    sourceSets {
        getByName("main") {
            java.exclude("com/simoneluconi/betterauto/**")
            res.setSrcDirs(emptyList<String>())
            assets.setSrcDirs(emptyList<String>())
        }
    }

    packaging {
        dex { useLegacyPackaging = true }
        jniLibs { useLegacyPackaging = true }
    }

    signingConfigs {
        System.getenv("SIGNING_STORE_FILE")?.let { store ->
            create("stable") {
                storeFile = file(store)
                storeType = "PKCS12"
                storePassword = System.getenv("SIGNING_STORE_PASSWORD")
                keyAlias = System.getenv("SIGNING_KEY_ALIAS")
                keyPassword = System.getenv("SIGNING_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        signingConfigs.findByName("stable")?.let { getByName("debug").signingConfig = it }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("stable")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    // ALPINAV source, Compose UI, Mapbox, resources and navigation logic.
    implementation(project(":alpinavi"))
}
