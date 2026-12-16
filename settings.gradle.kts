pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}
rootProject.name = "QRIS Notif Bridge"
include(":app")
// Aplikasi kecil pengirim notifikasi palsu, hanya untuk uji emulator di GitHub Actions.
if (System.getenv("UJI") == "1") include(":uji")
