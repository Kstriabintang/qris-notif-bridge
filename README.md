# QRIS Notif Bridge

Aplikasi Android sederhana yang **membaca notifikasi uang masuk** dari DANA, GoPay,
ShopeePay, dan OVO di HP, lalu **meneruskannya ke server toko** lewat HTTP POST.
Server mencocokkan nominal dan menandai tagihan QRIS menjadi **LUNAS** secara otomatis.

> Tugasnya hanya satu: **tangkap notifikasi → kirim ke server → selesai.**

| | |
|---|---|
| Android | 8.0 (API 26) ke atas |
| Ukuran | ± 6 MB |
| Token | diisi di aplikasi, **tidak ada di kode** |

---

## 1. Download APK

1. Buka tab **[Releases](../../releases/latest)** di repo ini.
2. Di bagian **Assets**, unduh **`qris-notif-bridge.apk`**.

Setiap push ke `main` otomatis membuat rilis baru lewat GitHub Actions.
Versi baru bisa langsung dipasang **menimpa** versi lama; token dan pengaturan tetap tersimpan.

## 2. Install

1. Buka file APK yang sudah diunduh.
2. Jika muncul peringatan, izinkan **"Install dari sumber tidak dikenal"** untuk
   browser/File Manager yang dipakai (Setelan → Aplikasi → Akses khusus →
   *Instal aplikasi tidak dikenal*).
3. Tekan **Instal**, lalu **Buka**.

## 3. Isi server & token

1. **Server URL** sudah terisi `http://217.216.146.72:8090`. Ganti hanya jika server pindah.
2. **Token**: isi dengan token dari pemilik server (sama dengan `NOTIF_TOKEN` di server).
3. Tekan **Tes koneksi** → harus muncul **"OK · notif-receiver"**.

> Tes koneksi memakai `/notif/ping` yang tidak butuh token. Kalau token salah,
> notifikasi tetap tersimpan di antrean dan otomatis terkirim setelah token diperbaiki.

## 4. Beri akses notifikasi

1. Tekan **Beri akses notifikasi**.
2. Cari **QRIS Notif Bridge** di daftar → aktifkan → **Izinkan**.
3. Kembali ke aplikasi.

## 5. Matikan optimasi baterai

1. Tekan **Matikan optimasi baterai** → pilih **Izinkan**.
2. Khusus HP Xiaomi/Oppo/Vivo/Realme/Infinix, tambahkan juga:
   - Setelan → Aplikasi → QRIS Notif → **Mulai otomatis (Autostart): ON**
   - Penghemat baterai → **Tanpa batasan**
   - Di layar *Recent apps*, **kunci** (gembok) aplikasi ini.

## 6. Mulai

1. Pastikan aplikasi yang ingin dipantau sudah dicentang (default: DANA, GoPay,
   ShopeePay, OVO). Aplikasi lain bisa ditambah lewat kolom **Paket lain**
   (nama paket ada di link Play Store, mis. `...details?id=`**`com.contoh.app`**).
2. Tekan **Mulai** → muncul notifikasi permanen **"QRIS Notif aktif"** dan status
   berubah menjadi **● Aktif**.
3. Untuk berhenti: tekan **Berhenti** di aplikasi, atau **Matikan** di notifikasi permanen.

## 7. Layar Log

**Lihat log** menampilkan 50 notifikasi terakhir yang diproses aplikasi:

- ✅ **terkirim**: diterima server (beserta hasil cocok/tidaknya tagihan)
- ⏳ **antre**: belum terkirim (offline/server down), akan dicoba lagi otomatis
- ❌ **gagal**: ditolak server secara permanen (mis. teks kosong)

## Screenshot

Screenshot layar **Setup** dan **Log** disimpan di [`docs/screenshots/`](docs/screenshots/)
(`setup.png`, `log.png`) dan ditambahkan setelah aplikasi diuji di HP.

---

## Cara kerja

- **NotificationListenerService**: membaca notifikasi dari paket yang dicentang.
  `text` = gabungan `EXTRA_TEXT` + `EXTRA_BIG_TEXT` + `EXTRA_SUB_TEXT`
  (DANA sering hanya mengisi `BIG_TEXT`). Notifikasi *ongoing* diabaikan.
- **Dedup**: notifikasi dengan `key + text` sama dalam 60 detik hanya dikirim sekali.
- **Antrean offline**: semua notifikasi masuk antrean lokal dulu. Jika gagal kirim,
  WorkManager mencoba ulang dengan jeda **1m → 5m → 15m → 1j** saat ada internet.
  Notifikasi tidak pernah dibuang tanpa dicoba.
- **Foreground service**: notifikasi permanen supaya Android tidak mematikan listener.
  Setelah HP restart, layanan menyala lagi otomatis jika sebelumnya aktif.

### Kontrak API

```
POST {server}/notif
Content-Type: application/json
X-Notif-Token: <token dari Setup>

{"title": "DANA", "text": "Kamu menerima uang Rp77.777 dari Sari", "package": "id.dana"}
```

```
GET {server}/notif/ping      → {"ok":true,"service":"notif-receiver","ts":...}
```

| HTTP | Perilaku aplikasi |
|---|---|
| 200 | ✅ terkirim |
| 401 token salah | ⏳ tetap di antrean, dicoba lagi |
| 400 lainnya | ❌ gagal permanen |
| 5xx / tidak ada internet | ⏳ tetap di antrean, dicoba lagi |

### Uji tanpa transaksi asli

```bash
adb shell cmd notification post -t "DANA" tag "Kamu menerima uang Rp1000 dari Tes"
```

> Notifikasi uji ini berasal dari paket `com.android.shell`. Supaya ikut terkirim,
> tambahkan `com.android.shell` lewat kolom **Paket lain**, lalu hapus centangnya setelah selesai uji.

## Build sendiri

Butuh JDK 17 dan Android SDK 34.

```bash
./gradlew assembleDebug
# hasil: app/build/outputs/apk/debug/app-debug.apk
```

APK ditandatangani dengan kunci debug tetap di [`keystore/`](keystore/) supaya
update bisa menimpa versi lama. Kunci ini sengaja publik dan bukan untuk Play Store.

## Struktur

```
app/src/main/java/id/varostore/notifbridge/
├── MainActivity.kt      layar Setup
├── LogActivity.kt       layar Log
├── NotifListener.kt     penangkap notifikasi + dedup
├── Sender.kt            kirim antrean + jadwal retry
├── FlushWorker.kt       WorkManager worker
├── Api.kt               klien HTTP (OkHttp)
├── Store.kt             antrean & log lokal
├── Prefs.kt             pengaturan (URL, token, paket)
├── KeepAliveService.kt  notifikasi permanen "QRIS Notif aktif"
├── StopReceiver.kt      tombol "Matikan"
└── BootReceiver.kt      nyala ulang setelah restart
```
