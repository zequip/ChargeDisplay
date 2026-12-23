plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.zequi.chargedisplay"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.zequi.batterypeep"
        minSdk = 26
        targetSdk = 34
        // The release workflow passes the real values; plain builds use these
        versionCode = (project.findProperty("appVersionCode") as String?)?.toIntOrNull() ?: 1
        versionName = (project.findProperty("appVersionName") as String?) ?: "dev"
        manifestPlaceholders["appLabel"] = "BatteryPeep"
    }

    signingConfigs {
        create("release") {
            // Filled in by the release workflow from the GitHub secrets
            val path = System.getenv("KEYSTORE_PATH")
            if (path != null) {
                storeFile = file(path)
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            // Test builds can live next to the real app on the same phone
            applicationIdSuffix = ".debug"
            manifestPlaceholders["appLabel"] = "BatteryPeep debug"
        }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
        }
    }

    lint {
        checkReleaseBuilds = false
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
}
