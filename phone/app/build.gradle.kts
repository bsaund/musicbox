import java.time.LocalDate
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("com.google.devtools.ksp")
}

// Dropbox app key: -PdropboxAppKey=... or `dropboxAppKey=...` in phone/local.properties.
// The app key is not a secret (it ships inside the APK; sign-in uses PKCE, no app secret).
// Without it the app builds and shows "needs a Dropbox app key".
val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
val dropboxAppKey: String =
    (project.findProperty("dropboxAppKey") as String?) ?: localProps.getProperty("dropboxAppKey") ?: ""

android {
    namespace = "com.bsaund.musicbox"
    compileSdk = 37
    compileSdkMinor = 1

    defaultConfig {
        applicationId = "com.bsaund.musicbox"
        minSdk = 29
        targetSdk = 36
        // Minutes since 2026-01-01: always increases, so each build installs over the last.
        versionCode = ((System.currentTimeMillis() / 60_000) - 29_454_720).toInt()
        versionName = LocalDate.now().toString()
        buildConfigField("String", "DROPBOX_APP_KEY", "\"$dropboxAppKey\"")
        // Dropbox's sign-in activity returns through the db-<APP_KEY> URL scheme.
        manifestPlaceholders["dropboxScheme"] = "db-" + dropboxAppKey.ifEmpty { "missing-app-key" }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2026.12.00")
    implementation(composeBom)
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.core:core-ktx:1.20.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    implementation("androidx.media3:media3-exoplayer:1.11.2")
    implementation("androidx.media3:media3-session:1.11.2")
    implementation("androidx.work:work-runtime-ktx:2.12.0")
    implementation("androidx.room:room-runtime:2.8.5")
    implementation("androidx.room:room-ktx:2.8.5")
    ksp("androidx.room:room-compiler:2.8.5")
    implementation("com.dropbox.core:dropbox-core-sdk:8.0.2")
    implementation("com.dropbox.core:dropbox-android-sdk:8.0.2")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    implementation("io.coil-kt.coil3:coil-compose:3.7.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.11.0")
}
