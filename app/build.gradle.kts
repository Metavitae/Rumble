plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.metavitae.rumble"
    compileSdk = 34
    defaultConfig {
        applicationId = "com.metavitae.rumble"
        minSdk = 29
        targetSdk = 34
        versionCode = 13
        versionName = "0.7.1"
    }
    // Test-only key (not a release key) kept in the repo so every CI build installs over the last one.
    signingConfigs {
        getByName("debug") {
            storeFile = file("rumble-debug.jks")
            storePassword = "android"
            keyAlias = "rumble"
            keyPassword = "android"
        }
    }
    buildTypes { getByName("debug") { signingConfig = signingConfigs.getByName("debug") } }
    // The fight rules are plain Java, shared with the computer checks and the in-app Lab.
    sourceSets["main"].java.srcDirs("src/main/java", "../engine/src/main/java")
    // the 3D page loads its own files; keep them uncompressed so they open fast
    androidResources { noCompress += listOf("js", "woff2", "html", "ogg") }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation(project(":kithe-link"))   // Kithe Link, copied from LinkLab (Nov 19); LinkLab itself is never edited from here
    implementation("androidx.activity:activity-ktx:1.9.0")
    implementation("androidx.webkit:webkit:1.11.0")
    implementation("com.google.ar:core:1.44.0")
    implementation("androidx.camera:camera-core:1.3.4")
    implementation("androidx.camera:camera-camera2:1.3.4")
    implementation("androidx.camera:camera-lifecycle:1.3.4")
    implementation("androidx.camera:camera-view:1.3.4")
}
