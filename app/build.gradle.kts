import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// WO-010 (M-05): the release proxy endpoint is configuration, never a
// committed placeholder. Resolution order: Gradle property, local.properties,
// environment variable, then a documented clean HTTPS placeholder. A value
// that is non-HTTPS or still uses .invalid fails the build.
val localProperties = Properties().apply {
    rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}

fun configuredValue(name: String): String? =
    providers.gradleProperty(name).orNull
        ?: localProperties.getProperty(name)
        ?: providers.environmentVariable(name).orNull

val releaseProxyUrl = configuredValue("STORYWEAVER_PROXY_URL")
    ?: "https://proxy.sovereignstoryweaver.example"
require(releaseProxyUrl.startsWith("https://") && !releaseProxyUrl.contains(".invalid")) {
    "STORYWEAVER_PROXY_URL must be an https URL and must not use the .invalid placeholder: $releaseProxyUrl"
}
// Optional: the Google OAuth client id for Credential Manager sign-in. Empty
// keeps the free reader fully usable with no sign-in prompt at all.
val googleOauthClientId = configuredValue("GOOGLE_OAUTH_CLIENT_ID") ?: ""
// Optional Play Billing subscription product ids (must match Play Console).
// Empty hides the upgrade UI entirely.
val billingProductStandard = configuredValue("STORYWEAVER_BILLING_PRODUCT_STANDARD") ?: ""
val billingProductUltra = configuredValue("STORYWEAVER_BILLING_PRODUCT_ULTRA") ?: ""

android {
    namespace = "com.sovereign.storyweaver"
    compileSdk = 35
    // WO-005: NDK for the vendored llama.cpp runtime (storyweaver_llama).
    // Same version as the HuntingDog reference port; the laptop/CI build
    // must have this NDK + CMake 3.22.1 (see app/src/main/cpp/CMakeLists.txt).
    ndkVersion = "27.2.12479018"

    defaultConfig {
        applicationId = "com.sovereign.storyweaver"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        // Reconciled 12 Dec 2026: WO-007/008/010 shipped after the old 0.6.0-wo006 label.
        versionName = "0.7.0-wo010"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // WO-006: debug/local-dev proxy endpoint (adb reverse tcp:8080). The
        // client refuses non-loopback http at runtime (TLS-only rule).
        buildConfigField("String", "PROXY_BASE_URL", "\"http://127.0.0.1:8080\"")
        // WO-010: empty means sign-in is unavailable and the free reader
        // never prompts (the sign-in UI is hidden).
        buildConfigField("String", "GOOGLE_OAUTH_CLIENT_ID", "\"$googleOauthClientId\"")
        buildConfigField("String", "BILLING_PRODUCT_STANDARD", "\"$billingProductStandard\"")
        buildConfigField("String", "BILLING_PRODUCT_ULTRA", "\"$billingProductUltra\"")
        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }

    // Play upload signing: the keystore and its passwords live OUTSIDE the
    // repo (local.properties is gitignored). When absent, release stays
    // unsigned (debug builds are unaffected).
    signingConfigs {
        val storePath = localProperties.getProperty("STORYWEAVER_UPLOAD_STORE_FILE")
        val storePass = localProperties.getProperty("STORYWEAVER_UPLOAD_STORE_PASSWORD")
        val alias = localProperties.getProperty("STORYWEAVER_UPLOAD_KEY_ALIAS")
        val keyPass = localProperties.getProperty("STORYWEAVER_UPLOAD_KEY_PASSWORD")
        if (storePath != null && storePass != null && alias != null && keyPass != null) {
            create("release") {
                storeFile = file(storePath)
                storePassword = storePass
                keyAlias = alias
                keyPassword = keyPass
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfigs.findByName("release")?.let { signingConfig = it }
            // WO-006/WO-010: release proxy endpoint MUST be https (loopback
            // http is debug-only via adb reverse); resolved above from
            // STORYWEAVER_PROXY_URL with a build-time validity check.
            buildConfigField("String", "PROXY_BASE_URL", "\"$releaseProxyUrl\"")
        }
    }
    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }

    // WO-005: vendored llama.cpp via FetchContent (port of HuntingDog's
    // CMakeLists.txt, lib renamed storyweaver_llama). The .so is arm64-v8a
    // only (abiFilters above); its 16 KB ELF alignment must be verified in
    // the APK on the laptop/CI gate, like the Godot libs in WO-002.
    externalNativeBuild {
        cmake {
            version = "3.22.1"
            path = file("src/main/cpp/CMakeLists.txt")
        }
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
    androidResources {
        // WO-002: Godot engine mmaps the .pck from APK assets; a DEFLATED
        // entry fails pack mounting ("Couldn't load res://project.binary"
        // on device). Stored (uncompressed) is required — same setting the
        // Godot editor writes into exported Android projects.
        noCompress += "pck"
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
    // WO-002: official Godot 4 Android library (arm64-v8a via abiFilters;
    // Compatibility/GLES3 renderer is selected by godot_room/project.godot).
    // Version pinned to 4.7.2.stable: measured LOAD alignment of the AAR's
    // libgodot_android.so/libc++_shared.so is 0x1000 (4 KB) in 4.3.0/4.4.1
    // but 0x4000 (16 KB) in 4.7.2 — the WO-002 hard invariant. Java plugin/
    // fragment API used here is unchanged across those versions (verified
    // via javap). The .pck is exported with the matching 4.7.2 editor.
    implementation("org.godotengine:godot:4.7.2.stable")
    // GodotFragment extends androidx.fragment.app.Fragment; godot AAR expects
    // the host app to supply Fragment (provided-scope upstream).
    implementation("androidx.fragment:fragment-ktx:1.8.5")
    // WO-004: MediaSessionService foreground playback (lock-screen/notification
    // controls). Custom AudioTrack pipeline feeds the session player state;
    // no ExoPlayer renderer is used in this phase.
    implementation("androidx.media3:media3-session:1.4.1")
    // copy-A A2: libarchive for RAR/7z/CB7/CBR archives (Mihon ArchiveReader
    // port). The wrapper (me.zhanghai.android.libarchive, zhanghai/
    // libarchive-android) is Apache-2.0 (LICENSE verified live) and the
    // native libarchive C library is BSD-2-Clause. The bundled
    // libarchive-jni.so 16 KB ELF alignment is a laptop/CI leg — unverified
    // on this VM (no Gradle/Android build here). Version 1.1.7 is the one
    // Mihon main pins in gradle/libs.versions.toml.
    // PIN NOTE (WO-007 merge): 1.1.7 declares minCompileSdk=37, which AGP
    // 8.7.3 cannot target (max 35) — its AAR-metadata check fails the build.
    // 1.1.6 declares minCompileSdk=1 and ships a 16 KB-aligned libarchive-jni
    // (verified: LOAD align 0x4000); the ArchiveReader API surface used here
    // is stable across both. Revisit when AGP/compileSdk move past 35.
    implementation("me.zhanghai.android.libarchive:library:1.1.6")
    // WO-005 line (merged): SharedGgufDownloader uses SAF DocumentFile APIs.
    implementation("androidx.documentfile:documentfile:1.0.1")
    // REA pass-2 copy (jsoup, MIT — see NOTICE): EPUB OPF/container.xml
    // parsing in data/EpubParser.kt. jsoup is the parser Mihon's EpubReader
    // uses; version 1.24.1 is the one Mihon main pins in
    // gradle/libs.versions.toml (verified live 8 Dec 2026). Pure JVM
    // library — no native libs, ELF gate unaffected. The XHTML → text
    // path (data/HtmlTextExtractor.kt) stays regex-based by design and
    // does not use this dependency.
    implementation("org.jsoup:jsoup:1.24.1")
    // WO-007: on-device speech-bubble OCR (ML Kit bundled models; runtime in
    // Play services — AAR itself ships no native libs, ELF gate unaffected).
    implementation("com.google.mlkit:text-recognition:16.0.1")
    // WO-010 (m-15): optional Google Sign-In through Credential Manager. The
    // free reader never triggers it; the UI is hidden unless a client id is
    // configured. Pure JVM/AndroidX libs, no native libs.
    implementation("androidx.credentials:credentials:1.3.0")
    implementation("androidx.credentials:credentials-play-services-auth:1.3.0")
    implementation("com.google.android.libraries.identity.googleid:googleid:1.1.0")
    // Play Billing client for the optional premium subscription. The proxy
    // verifies purchase tokens; the client never grants entitlement itself.
    implementation("com.android.billingclient:billing-ktx:6.2.1")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
    // Real SQLite (incl. FTS5) on the JVM so WO-001 gate tests execute the
    // same schema SQL + spoiler-barrier query as on device.
    testImplementation("org.xerial:sqlite-jdbc:3.46.1.3")
    testImplementation("org.json:json:20240303")
    // WO-005: device tests (fd load, grant loss) — @Ignore'd, Moto G leg only.
    androidTestImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
}
