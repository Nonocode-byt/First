import java.io.File

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// The signing key is never stored in the repository. CI restores it from a
// secret and points COPY2WORD_KEYSTORE at the file; a local build can do the
// same. Without it the release build is left unsigned instead of silently
// falling back to a throwaway debug key.
val keystorePath: String = System.getenv("COPY2WORD_KEYSTORE") ?: ""
val keystoreFile: File? = if (keystorePath.isNotBlank()) File(keystorePath) else null
val hasSigningKey: Boolean = keystoreFile != null && keystoreFile.exists()

android {
    namespace = "com.copy2word.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.copy2word.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 3
        versionName = "1.1.1"
    }

    signingConfigs {
        if (hasSigningKey) {
            create("release") {
                storeFile = keystoreFile
                storePassword = System.getenv("COPY2WORD_STORE_PASSWORD")
                keyAlias = System.getenv("COPY2WORD_KEY_ALIAS") ?: "copy2word"
                keyPassword = System.getenv("COPY2WORD_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        // The CI workflow only runs assembleDebug, so the debug build type is
        // configured to produce a release-quality APK: not debuggable, and it is
        // re-signed with the permanent key before delivery.
        debug {
            isDebuggable = false
            isMinifyEnabled = false
        }
        release {
            isMinifyEnabled = false
            if (hasSigningKey) {
                signingConfig = signingConfigs.getByName("release")
            }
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
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation(platform("androidx.compose:compose-bom:2025.01.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    debugImplementation("androidx.compose.ui:ui-tooling")
}
