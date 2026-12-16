// Pengirim notifikasi palsu untuk uji emulator (lihat .github/uji-android.sh). Tidak pernah dirilis.
plugins {
    id("com.android.application")
}

android {
    namespace = "id.varostore.uji"
    compileSdk = 34
    defaultConfig {
        applicationId = "id.varostore.uji"
        minSdk = 24
        targetSdk = 34
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
