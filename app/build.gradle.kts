plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("app.cash.paparazzi")
}
android {
    namespace = "id.apu.musecontrol"
    compileSdk = 36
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
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    // jvmTarget diatur di blok kotlin di bawah
    buildFeatures { compose = true; buildConfig = true }
    packaging {
        resources.excludes += setOf(
            "META-INF/DEPENDENCIES", "META-INF/LICENSE",
            "META-INF/LICENSE.txt", "META-INF/NOTICE",
            "META-INF/NOTICE.txt", "META-INF/*.kotlin_module",
        )
    }
    // Baseline lint: temuan lama dibekukan di lint-baseline.xml,
    // temuan baru gagal CI. Regenerasi: gradle updateLintBaseline
    // Detector NullSafeMutableLiveData & FrequentlyChangingValue dari
    // dependensi baru tidak kompatibel dengan lint AGP 8.7.3
    // (crash Incompatible lint API), jadi dinonaktifkan sampai AGP naik.
    lint {
        baseline = file("lint-baseline.xml")
        abortOnError = true
        warningsAsErrors = false
        disable += setOf("NullSafeMutableLiveData", "FrequentlyChangingValue")
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        // Robolectric butuh akses internet buat unduh android-all;
        // di CI tersedia. Tanpa ini test Robolectric gagal load.
        unitTests.all { it.systemProperty("robolectric.dependency.repo.id", "central"); if (!it.name.contains("Paparazzi")) it.filter.excludeTestsMatching("id.apu.musecontrol.ScreenshotTest") }
    }
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }; dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.01.01"))
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.0")
    implementation("androidx.work:work-runtime-ktx:2.11.2")
    implementation("androidx.datastore:datastore-preferences:1.2.1")
    implementation("androidx.webkit:webkit:1.16.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    implementation("io.github.kyant0:backdrop:2.0.2"); testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.17")
    testImplementation("androidx.test:core:1.7.0")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.11.0")
}
