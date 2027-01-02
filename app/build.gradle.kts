plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val rideKeystorePath = System.getenv("RIDE_KEYSTORE_PATH")
val rideKeystorePassword = System.getenv("RIDE_KEYSTORE_PASSWORD")
val rideKeyAlias = System.getenv("RIDE_KEY_ALIAS")

android {
    namespace = "id.istiyanto.ridejournal"
    compileSdk = 35

    defaultConfig {
        applicationId = "id.istiyanto.ridejournal"
        minSdk = 26
        targetSdk = 35
        versionCode = 21
        versionName = "1.1.1"
    }

    signingConfigs {
        if (!rideKeystorePath.isNullOrBlank() &&
            !rideKeystorePassword.isNullOrBlank() &&
            !rideKeyAlias.isNullOrBlank()
        ) {
            create("persistent") {
                storeFile = file(rideKeystorePath)
                storePassword = rideKeystorePassword
                keyAlias = rideKeyAlias
                keyPassword = rideKeystorePassword
            }
        }
    }

    buildTypes {
        getByName("debug") {
            if (!rideKeystorePath.isNullOrBlank() &&
                !rideKeystorePassword.isNullOrBlank() &&
                !rideKeyAlias.isNullOrBlank()
            ) {
                signingConfig = signingConfigs.getByName("persistent")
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
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.core:core-splashscreen:1.0.1")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("org.osmdroid:osmdroid-android:6.1.20")
    debugImplementation("androidx.compose.ui:ui-tooling")
}
