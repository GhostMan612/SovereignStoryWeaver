plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.sovereign.storyweaver"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.sovereign.storyweaver"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0-phase0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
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
        jniLibs {
            // Mandatory for 16 KB ELF alignment on Android 15+
            useLegacyPackaging = false
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    // Bundled SQLite (FTS5 + STRICT guaranteed). Framework SQLite cannot be
    // trusted for FTS5: gate device B160V throws "no such module: fts5" from
    // android.database.sqlite (verified on-device 2026-12-06, WO-001 gate).
    // Bundled lib is 16 KB-page aligned (verified in APK).
    // Pin bumped alpha11 -> 2.5.0 release: alpha11 statement API differs
    // (Closeable vs AutoCloseable); 2.5.0 signatures verified against AAR.
    implementation("androidx.sqlite:sqlite-bundled:2.5.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
    // Real SQLite (incl. FTS5) on the JVM so WO-001 gate tests execute the
    // same schema SQL + spoiler-barrier query as on device.
    testImplementation("org.xerial:sqlite-jdbc:3.46.1.3")
    testImplementation("org.json:json:20240303")
}
