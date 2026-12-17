plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Nomor build dari GitHub Actions (run number); lokal = 1
val buildNo = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()

// Kunci rilis TIDAK pernah ada di repo. GitHub Actions mengisi variabel ini dari
// GitHub Secrets. Tanpa variabel ini APK rilis tetap dibuat (untuk uji build), tetapi
// tidak ditandatangani sehingga tidak bisa dipasang.
val signStore: String? = System.getenv("SIGNING_STORE_FILE")
    ?.takeIf { it.isNotBlank() && file(it).exists() }
// Hanya untuk uji emulator (.github/workflows/uji-android.yml): APK debug diarahkan ke alamat yang
// tidak ada, supaya uji tidak pernah mengirim apa pun ke server toko.
val ujiServer: String? = System.getenv("UJI_SERVER")?.takeIf { it.isNotBlank() }
val signPass: String = System.getenv("SIGNING_STORE_PASSWORD").orEmpty().trim()

android {
    namespace = "id.varostore.notifbridge"
    compileSdk = 34

    defaultConfig {
        applicationId = "id.varostore.notifbridge"
        minSdk = 28   // Android 9
        targetSdk = 34
        versionCode = buildNo
        versionName = "1.10.$buildNo"
        // Alamat server dikunci di aplikasi: tidak bisa diganti dari layar HP.
        buildConfigField("String", "SERVER_URL", "\"https://qris.ksatriabintangsamudra.com\"")
    }

    signingConfigs {
        if (signStore != null) {
            create("release") {
                storeFile = file(signStore)
                storeType = "pkcs12"
                storePassword = signPass
                keyAlias = System.getenv("SIGNING_KEY_ALIAS")?.ifBlank { null } ?: "varopay"
                keyPassword = signPass
                enableV1Signing = false   // skema v2 + v3 sudah cukup
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (signStore != null) signingConfig = signingConfigs.getByName("release")
        }
        // debug memakai kunci debug bawaan Android SDK di komputer masing-masing
        debug {
            if (ujiServer != null) buildConfigField("String", "SERVER_URL", "\"$ujiServer\"")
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
        buildConfig = true
    }
    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.work:work-runtime-ktx:2.9.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
}
