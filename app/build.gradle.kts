import java.util.Base64

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val signingBase64 = System.getenv("ANDROID_KEYSTORE_BASE64")
val signingPassword = System.getenv("ANDROID_KEYSTORE_PASSWORD")
val hasReleaseSigning = !signingBase64.isNullOrBlank() && !signingPassword.isNullOrBlank()
val generatedKeystore = layout.buildDirectory.file("rotexdroid-release.p12").get().asFile

if (hasReleaseSigning) {
    generatedKeystore.parentFile.mkdirs()
    generatedKeystore.writeBytes(Base64.getDecoder().decode(requireNotNull(signingBase64)))
}

android {
    namespace = "com.rotexdroid"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.rotexdroid"
        minSdk = 26
        targetSdk = 35
        versionCode = 6
        versionName = "0.5.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = generatedKeystore
                storePassword = signingPassword
                keyAlias = "rotexdroid"
                keyPassword = signingPassword
                storeType = "PKCS12"
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            isMinifyEnabled = false
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
    }
    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.01.00"))
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")

    testImplementation("junit:junit:4.13.2")
    debugImplementation("androidx.compose.ui:ui-tooling")
}
