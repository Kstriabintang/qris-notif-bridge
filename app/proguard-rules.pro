# Komponen yang dipanggil Android lewat manifest (Activity, Service, Receiver) dan
# Worker WorkManager sudah otomatis dijaga oleh AGP / aturan bawaan library.

# Simpan nomor baris supaya laporan crash tetap bisa dibaca.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# OkHttp mendeteksi penyedia TLS opsional ini saat runtime; tidak dipakai di Android.
-dontwarn org.bouncycastle.jsse.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
