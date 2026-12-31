plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("app.cash.paparazzi")
}
android {
    namespace = "id.apu.musecontrol"
    compileSdk = 35
    defaultConfig {
        applicationId = "id.apu.musecontrol"
        minSdk = 29
        targetSdk = 35
        versionCode = 42
        versionName = "0.7.0.0.20-beta"
    }
    // Signing permanen dari secret CI (KEYSTORE_FILE hasil decode
    // KEYSTORE_B64 + KEYSTORE_PASS, alias musecontrol). Tanpa
    // secret (fork/PR lokal) fallback debug; workflow release
    // gagal duluan kalau secret kosong, jadi rilis resmi tidak
    // pernah diam-diam bertanda debug.
    signingConfigs {
        val ksFile = System.getenv("KEYSTORE_FILE")
        val ksPass = System.getenv("KEYSTORE_PASS")
        if (!ksFile.isNullOrBlank() && !ksPass.isNullOrBlank()) {
            create("release") {
                storeFile = file(ksFile)
                storePassword = ksPass
                keyAlias = "musecontrol"
                keyPassword = ksPass
            }
        }
    }
    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("release")
                ?: signingConfigs.getByName("debug")
        }
    }
    buildFeatures { compose = true; buildConfig = true }
    lint { baseline = file("lint-baseline.xml") }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.11.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.webkit:webkit:1.12.1")
    implementation("androidx.work:work-runtime:2.10.0")
    implementation("androidx.core:core:1.15.0")
    implementation("androidx.compose.animation:animation")
    // Liquid Glass asli library GitHub Kyant0/AndroidLiquidGlass
    // (Apache-2.0), bukan shader bikinan sendiri. 1.0.1 dipilih:
    // Compose 1.9.5/Kotlin 2.2.21, compileSdk 35 tetap; 2.0.2
    // narik Compose 1.13/Kotlin 2.4/compileSdk 37.
    implementation("io.github.kyant0:backdrop:1.0.1")
    testImplementation("junit:junit:4.13.2")
}
