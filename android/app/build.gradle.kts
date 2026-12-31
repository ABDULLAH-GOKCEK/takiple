plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.yazili.cocuktakip"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.yazili.cocuktakip"
        minSdk = 26
        targetSdk = 35
        versionCode = 53
        versionName = "1.2.3"
        resourceConfigurations += listOf("tr", "en", "ar")
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }
    }

    flavorDimensions += "distribution"
    productFlavors {
        create("direct") {
            dimension = "distribution"
            buildConfigField("boolean", "IS_STORE_BUILD", "false")
            buildConfigField("String", "STORE_UPDATE_URL", "\"https://gokcekag-evlatguvende.hf.space/\"")
        }
        create("store") {
            dimension = "distribution"
            buildConfigField("boolean", "IS_STORE_BUILD", "true")
            buildConfigField("String", "STORE_UPDATE_URL", "\"https://gokcekag-evlatguvende.hf.space/\"")
        }
    }

    signingConfigs {
        create("release") {
            val keystoreFile = file("kalkanrehber-release.jks")
            storeFile = if (keystoreFile.exists()) keystoreFile else file("../kalkanrehber-release.jks")
            storePassword = System.getenv("KEYSTORE_PASSWORD") ?: "kalkan2026"
            keyAlias = System.getenv("KEY_ALIAS") ?: "kalkanrehber"
            keyPassword = System.getenv("KEY_PASSWORD") ?: "kalkan2026"
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.getByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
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
        buildConfig = true
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.10.01"))
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.journeyapps:zxing-android-embedded:4.3.0")
    implementation("com.google.zxing:core:3.5.3")
    implementation("com.google.mlkit:text-recognition:16.0.1")

    testImplementation("junit:junit:4.13.2")
}
