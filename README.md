# QRIS Notif · VaroPay

Aplikasi Android pendamping **VaroPay**. Aplikasi ini membaca notifikasi uang masuk dari
DANA, GoPay, ShopeePay, dan OVO di HP toko, lalu meneruskannya ke server VaroPay lewat
HTTPS. Server mencocokkan nominal (dengan kode unik) dan menandai tagihan QRIS **lunas**
dalam hitungan detik, tanpa cek mutasi manual.

| | |
|---|---|
| Android | 8.0 (API 26) ke atas |
| Server | `https://qris.ksatriabintangsamudra.com` (dikunci di aplikasi) |
| Sambungan | kode sambung sekali pakai, token per HP yang bisa dicabut |
| Kode | terbuka: siapa pun bisa memeriksa bahwa aplikasi hanya mengirim notifikasi pembayaran |

---

## Keamanan

| Lapisan | Perlindungan |
|---|---|
| Tanda tangan APK | Kunci rilis rahasia (tidak ada di repo, hanya di GitHub Secrets). Android menolak "update" yang ditandatangani kunci lain, jadi APK palsu tidak bisa menimpa aplikasi ini. Sidik jari sertifikat dicek otomatis di setiap build. |
| Sambungan HP | Tidak ada token yang diketik atau disalin. HP ditukar dengan **kode sambung** 8 karakter yang berlaku 10 menit dan hanya bisa dipakai sekali. Percobaan kode dibatasi per IP. |
| Token | Satu token per HP. Disimpan **terenkripsi AES-256-GCM** dengan kunci Android Keystore (tidak bisa disalin keluar HP). Server hanya menyimpan hash SHA-256-nya. |
| Pencabutan | HP yang hilang dicabut dari dashboard atau @varopay_bot. Token langsung ditolak; aplikasi menyimpan notifikasi di antrean sampai disambung ulang. |
| Jaringan | Hanya HTTPS, hanya sertifikat bawaan sistem (sertifikat buatan pengguna/penyadap ditolak). Redirect tidak diikuti, jadi token tidak terbawa ke alamat lain. Token hanya dikirim di header, tidak pernah di URL. |
| Data di HP | Tidak ikut backup cloud atau pindah HP. APK rilis tidak bisa di-debug, kode diperkecil dan diacak (R8). |
| Server | Alamat server dikunci di aplikasi, tidak bisa dialihkan dari layar HP. |

## Pasang

1. Buka **[Releases](../../releases/latest)** → unduh **`qris-notif-bridge.apk`**.
2. Buka file APK → izinkan *Instal dari sumber tidak dikenal* bila diminta → **Instal**.
3. (Opsional) cocokkan sidik jari sertifikat di halaman rilis dengan yang tercantum di bawah.

> **Dari versi 1.0.x**: versi lama ditandatangani kunci debug publik. Hapus dulu aplikasi
> lama (Setelan → Aplikasi → QRIS Notif → Copot), lalu pasang versi ini. Ini hanya sekali;
> versi berikutnya bisa dipasang menimpa seperti biasa.

Sidik jari sertifikat resmi (SHA-256):

```
a6dccdcbe93cfebbc6c85642b34a44b38861495e143efe33b2fada118c3819c3
```

## Sambungkan

1. Minta kode sambung:
   - Telegram **@varopay_bot** → `/sambung`, atau
   - Dashboard → **HP Pendamping** → **Buat kode sambung**.
2. Di aplikasi, ketik kodenya (contoh `ABCD-EFGH`) → **Sambungkan**.
3. Aplikasi menampilkan nama toko dan nama HP yang tersambung. HP muncul di daftar
   **Perangkat tersambung** di dashboard.

## Siapkan HP

Bagian **Kesiapan HP** di aplikasi menunjukkan tiga hal yang harus hijau:

| Titik | Arti |
|---|---|
| Akses notifikasi | Wajib. Tanpa ini pembayaran tidak terbaca. |
| Optimasi baterai | Harus dimatikan supaya notifikasi tidak telat saat HP tidur. |
| Notifikasi status | Android 13+: izin menampilkan notifikasi "QRIS Notif aktif". |

Di bawahnya ada **saran per merek HP** (Xiaomi, Oppo/Realme, Vivo, Samsung, Huawei,
Infinix, dan lainnya) untuk pengaturan latar belakang yang sering mematikan aplikasi.
Lalu tekan **Mulai**.

## Selalu tersambung

- Notifikasi dikirim **langsung** saat muncul. Gangguan sesaat (pindah Wi-Fi/data, sinyal
  lemah) diulang cepat 2 → 5 → 10 → 20 detik, dan antrean terkirim begitu internet kembali.
  Cadangan WorkManager 1m → 5m → 15m → 1j. Notifikasi tidak pernah dibuang tanpa dicoba.
- **Sinyal hidup** tiap ±10 menit (juga saat HP tidur). Dashboard menampilkan HP
  Online/Offline, dan @varopay_bot memberi tahu pemilik bila HP tidak ada kabar 30 menit.
- **Tes kirim** di aplikasi mengukur waktu bolak-balik ke server.
- Layanan menyala lagi otomatis setelah HP restart atau aplikasi diperbarui.

## Layar Log

**Lihat log notifikasi** menampilkan 50 notifikasi terakhir dengan status:
**terkirim** (diterima server, beserta hasil cocok tagihan), **antre** (menunggu internet
atau sambungan ulang), **gagal** (ditolak permanen, mis. teks kosong).

---

## Cara kerja

```
Notifikasi DANA/GoPay/ShopeePay/OVO
  └─ NotificationListenerService (hanya paket yang dicentang, abaikan ongoing, dedup 60 dtk)
      └─ antrean lokal ─ HTTPS ─► POST /notif  (X-Notif-Token: token HP)
                                    └─ server: baca nominal → cocokkan tagihan → LUNAS
```

### Kontrak API

```
POST /notif/pair        {"code","name","model","app_version"}  → {"ok","token","device","merchant"}
POST /notif             {"title","text","package","posted_at","sent_at","attempt","app_version"}
POST /notif/heartbeat   {"app_version","queue","battery_ok","listener","phone_ts","reason"}
POST /notif/unpair      (putuskan HP ini)
GET  /notif/ping        (tanpa token)
```

Semua kecuali `pair` dan `ping` wajib header `X-Notif-Token`.

| HTTP | Perilaku aplikasi |
|---|---|
| 200 | terkirim |
| 401 | HP dicabut: notifikasi tetap di antrean, aplikasi meminta sambung ulang |
| 400 lainnya | gagal permanen |
| 429 / 5xx / tanpa internet | tetap di antrean, dicoba lagi |

### Uji tanpa transaksi asli

```bash
adb shell cmd notification post -t "DANA" tag "Kamu menerima uang Rp1000 dari Tes"
```

Notifikasi uji berasal dari paket `com.android.shell`: tambahkan lewat kolom
**Paket lain**, lalu hapus centangnya setelah selesai uji.

## Build

Butuh JDK 17 dan Android SDK 34.

```bash
./gradlew assembleDebug     # untuk uji, kunci debug di komputer sendiri
./gradlew assembleRelease   # APK rilis (perlu kunci, lihat di bawah)
```

Rilis dibuat otomatis oleh GitHub Actions saat push ke `main`. Setiap branch dan pull
request ikut di-build untuk memastikan kodenya lolos. APK rilis ditandatangani dari dua
GitHub Secrets:

| Secret | Isi |
|---|---|
| `SIGNING_KEYSTORE_B64` | file kunci PKCS12 (alias `varopay`) dalam Base64 |
| `SIGNING_STORE_PASSWORD` | password kunci |

Tanpa secret ini APK rilis tetap dibuat tetapi tidak ditandatangani dan tidak dirilis.
Kunci tidak pernah disimpan di repo (`.gitignore` menolak `*.p12`, `*.jks`, `*.keystore`).

## Struktur

```
app/src/main/java/id/varostore/notifbridge/
├── MainActivity.kt      sambungkan, status, kesiapan HP, tes, paket, putuskan
├── LogActivity.kt       layar log
├── NotifListener.kt     penangkap notifikasi + dedup
├── Sender.kt            kirim antrean + ulang cepat + jadwal WorkManager
├── FlushWorker.kt       worker WorkManager
├── Heartbeat.kt         sinyal hidup tiap ±10 menit (AlarmManager)
├── Api.kt               klien HTTPS (OkHttp, tanpa redirect)
├── Vault.kt             enkripsi token (Android Keystore, AES-256-GCM)
├── Store.kt             antrean & log lokal
├── Prefs.kt             pengaturan (token terenkripsi, paket, status)
├── KeepAliveService.kt  notifikasi permanen "QRIS Notif aktif"
├── StopReceiver.kt      tombol "Matikan"
└── BootReceiver.kt      nyala ulang setelah restart / update
```
