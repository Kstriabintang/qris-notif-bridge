<div align="center">

# QRIS Notif · VaroPay

**Pembayaran QRIS lunas otomatis dalam hitungan detik, tanpa cek mutasi manual.**

[![Rilis terbaru](https://img.shields.io/github/v/release/Kstriabintang/qris-notif-bridge?label=rilis&color=7c3aed)](../../releases/latest)
[![Build APK](https://github.com/Kstriabintang/qris-notif-bridge/actions/workflows/build.yml/badge.svg)](../../actions/workflows/build.yml)
![Android 9+](https://img.shields.io/badge/Android-9%2B-3ddc84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-1.9-7f52ff?logo=kotlin&logoColor=white)

<table>
  <tr>
    <td align="center"><img src="docs/screenshots/1-beranda.jpg" width="190" alt="Home: tombol ON dan uang masuk hari ini"><br><sub><b>Home</b> · status &amp; uang masuk hari ini</sub></td>
    <td align="center"><img src="docs/screenshots/2-transaksi.jpg" width="190" alt="Activity: daftar uang masuk 7 hari"><br><sub><b>Activity</b> · uang masuk &amp; tagihan</sub></td>
    <td align="center"><img src="docs/screenshots/3-log.jpg" width="190" alt="Log: notifikasi yang diteruskan ke server"><br><sub><b>Log</b> · yang diteruskan ke server</sub></td>
    <td align="center"><img src="docs/screenshots/4-setelan.jpg" width="190" alt="Settings: izin, suara, aplikasi dipantau"><br><sub><b>Settings</b> · izin, suara, aplikasi dipantau</sub></td>
  </tr>
</table>

<img src="docs/screenshots/5-notifikasi-lunas.jpg" width="380" alt="Notifikasi DANA diteruskan QRIS Notif lalu lunas di VaroPay Bot"><br>
<sub>Uang masuk di DANA → diteruskan QRIS Notif → tagihan lunas dan kabar di bot Telegram, dalam hitungan detik</sub>

</div>

Aplikasi Android pendamping **VaroPay**. Aplikasi ini membaca notifikasi uang masuk dari
DANA, GoPay, ShopeePay, dan OVO di HP toko, lalu meneruskannya ke server VaroPay lewat
HTTPS. Server mencocokkan nominal (dengan kode unik) dan menandai tagihan QRIS **lunas**
dalam hitungan detik, tanpa cek mutasi manual.

| | |
|---|---|
| Android | 9 (API 28) ke atas, semua merek |
| Server | `https://qris.ksatriabintangsamudra.com` (dikunci di aplikasi) |
| Sambungan | kode sambung sekali pakai, token per HP yang bisa dicabut |
| Kode | terbuka: siapa pun bisa memeriksa bahwa aplikasi hanya mengirim notifikasi pembayaran |

```mermaid
flowchart LR
    P([Pembeli scan QRIS]) --> W[DANA / GoPay / ShopeePay / OVO<br/>di HP toko]
    W -- notifikasi uang masuk --> A[QRIS Notif]
    A -- HTTPS + token HP --> S[(Server VaroPay)]
    S -- cocokkan nominal + kode unik --> L[Tagihan LUNAS]
    L --> B[Bot Telegram / webhook toko]
```

## Yang baru

**v1.10.34** (20 Des 2026)
- **DANA 2.156 kembali terbaca.** Sejak update DANA ini, notifikasi "Rp… diterima di …" tampil normal
  tetapi tidak diteruskan. Aplikasi kini membaca semua bagian teks notifikasi (teks panjang, baris,
  pesan, ringkasan, ticker, dan tampilan custom), bukan hanya teks utama.
- Spasi khusus (no-break, zero-width) dirapikan sebelum dicocokkan.
- Notifikasi yang tampak seperti uang masuk tetapi dilewati kini melapor **alasannya** ke server lewat
  sinyal hidup (tanpa isi teks), supaya perubahan format e-wallet berikutnya cepat ketahuan.

**v1.10** · hanya uang masuk untuk merchant terdaftar yang diteruskan; daftar merchant datang dari server.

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

> **Dari versi 1.1.x**: pasang APK ini menimpa versi lama (tidak perlu dicopot, sambungan
> tetap). Mulai v1.2 aplikasi memperbarui dirinya sendiri, jadi ini unduhan manual terakhir.
>
> **Dari versi 1.0.x**: versi lama ditandatangani kunci debug publik. Hapus dulu aplikasi
> lama (Setelan → Aplikasi → QRIS Notif → Copot), lalu pasang versi ini.

Sidik jari sertifikat resmi (SHA-256):

```
a6dccdcbe93cfebbc6c85642b34a44b38861495e143efe33b2fada118c3819c3
```

### Izin di tiap HP

Aplikasi menampilkan **satu** tombol untuk izin berikutnya yang perlu dibereskan, berurutan:

1. **Akses notifikasi.** Android 13+ bisa menolaknya dengan tulisan *Restricted setting* karena
   aplikasi dipasang dari luar Play Store. Buka info aplikasi → titik tiga di kanan atas →
   **Izinkan setelan terbatas** (*Allow restricted settings*), lalu coba lagi.
2. **Optimasi baterai** dimatikan untuk QRIS Notif.
3. **Autostart** (Xiaomi, OPPO, realme, OnePlus, vivo, Huawei, Honor, Infinix, Tecno, itel, ASUS):
   merek ini mematikan aplikasi latar belakang dengan aturan sendiri.

Pembayaran yang masuk saat aplikasi sempat dimatikan sistem tetap dibaca begitu aplikasi hidup lagi.

### Supaya notifikasi DANA tidak telat

Aplikasi ini hanya bisa meneruskan notifikasi yang **sudah muncul** di HP. HP yang tidak dicas dan
layarnya terkunci masuk mode tidur Android (Doze), lalu notifikasi DANA ditahan sampai kuncinya dibuka.

- **Biarkan HP toko selalu dicas.** HP yang dicas tidak masuk mode tidur itu.
- Mulai v1.9 aplikasi memasang alarm jam tanpa suara tiap 10 menit, sehingga Android tidak masuk tidur
  dalam walau charger dicabut. Tandanya ikon jam alarm di bilah status; baterai sedikit lebih boros.
- Nyalakan **Autostart** dan izinkan aktivitas latar belakang untuk aplikasi DANA dan Shopee juga.

## Sambungkan

1. Minta kode sambung:
   - di aplikasi tekan **Minta kode di @varopay_bot** (bot langsung mengirim kode), atau
   - Telegram **@varopay_bot** → `/sambung`, atau
   - Dashboard → **HP Pendamping** → **Tambah HP** (bisa memilih beberapa QRIS sekaligus). Dua HP boleh
     memantau QRIS yang sama sebagai cadangan; pembayaran tetap tercatat sekali.
2. Di aplikasi, ketik kodenya (contoh `ABCD-EFGH`) → **Sambungkan**.
3. Aplikasi menampilkan nama toko dan nama HP yang tersambung. HP muncul di daftar
   **Perangkat tersambung** di dashboard.

## Menu

| Menu | Isi |
|---|---|
| **Home** (Beranda) | Satu tombol besar **AKTIF / MATI** (ketuk untuk mulai, ketuk dua kali untuk berhenti), uang masuk hari ini, 5 transaksi terbaru. Bila ada yang perlu diizinkan, muncul **satu** tombol untuk membereskannya. |
| **Activity** (Transaksi) | Uang masuk / Tagihan, Hari ini / 7 hari / 30 hari. Ketuk baris untuk melihat kode dan keterangan. |
| **Log** (Notifikasi) | Uang masuk untuk merchant terdaftar yang ditangkap HP ini: terkirim, antre, atau gagal. |
| **Settings** (Setelan) | Daftar singkat dengan nilai di kanan: akses, baterai, suara, aplikasi dipantau, tes, versi, putuskan HP. |

**Hanya merchant terdaftar.** Yang diteruskan hanya kalimat uang masuk atas nama merchant yang ada di
QRIS HP ini. Promo, hadiah, chat, dan transfer pribadi dari aplikasi e-wallet yang sama tidak dikirim,
tidak disimpan, dan tidak ditampilkan. Daftar merchant datang dari server, jadi merchant baru langsung
berlaku tanpa memperbarui aplikasi.

**Multi merchant.** Tiap HP tersambung ke satu QRIS (dipilih saat meminta kode di bot). HP hanya
melihat transaksi QRIS-nya sendiri. Bila beberapa merchant berbagi QRIS itu, tiap baris diberi
nama merchant-nya, misalnya `VARO STORE · DANA · 19:44`.

Suara ketuk halus dan getar ringan menyertai setiap ketukan (dibuat oleh aplikasi sendiri,
tanpa file suara dari luar). Diam saat HP dalam mode senyap/getar, dan bisa dimatikan di
Setelan → **Suara ketuk**.

## Pembaruan otomatis

Setiap aplikasi dibuka (dan lewat sinyal hidup tiap ±10 menit), aplikasi menanyakan versi
terbaru ke server. Bila ada, muncul lembar **Pembaruan tersedia** → **Perbarui sekarang**:

1. APK diunduh dari halaman Releases repo ini (HTTPS saja, alamat lain ditolak).
2. Dicek **SHA-256** terhadap catatan rilis, **nama paket**, **versi lebih baru**, dan
   **sertifikat tanda tangan** sama dengan aplikasi yang terpasang. Satu saja beda: batal.
3. Dipasang lewat PackageInstaller. Android 12 ke atas memasang tanpa layar konfirmasi;
   Android 8 sampai 11 menampilkan satu tombol **Perbarui**. Sambungan, antrean, dan setelan
   tetap ada, layanan menyala lagi sendiri.

Pertama kali, Android meminta izin **Instal aplikasi tidak dikenal** untuk QRIS Notif
(sekali saja). Bila aplikasi sedang tidak dibuka, versi baru dikabarkan lewat notifikasi.

## Mode Jangan Ganggu

Pembacaan pembayaran **tidak terpengaruh** mode Jangan Ganggu: Android tetap menyerahkan
notifikasi DANA/GoPay/dll ke aplikasi ini, Jangan Ganggu hanya membisukan tampilannya.
Pembayaran tetap terbaca dan terkirim ke server.

Aplikasi juga bisa memberi **kabar uang masuk** sendiri (*Rp 25.000 masuk · DANA · lunas*).
Kanal kabar ini diminta tetap berbunyi saat Jangan Ganggu; bila HP menolaknya, Setelan →
**Bunyi saat Jangan Ganggu** → **Atur** → aktifkan *Abaikan Jangan Ganggu*.

## Siapkan HP

Bagian **Kesiapan HP** di menu Setelan menunjukkan hal yang harus hijau:

| Titik | Arti |
|---|---|
| Akses notifikasi | Wajib. Tanpa ini pembayaran tidak terbaca. |
| Optimasi baterai | Harus dimatikan supaya notifikasi tidak telat saat HP tidur. |
| Izin notifikasi | Android 13+: izin menampilkan "QRIS Notif aktif" dan kabar uang masuk. |
| Mode Jangan Ganggu | Informasi saja: aktif atau tidak, pembayaran tetap terbaca. |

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
POST /notif/heartbeat   {"app_version","queue","battery_ok","listener","phone_ts","reason","skip"}
                        skip = alasan notifikasi uang masuk terakhir yang dilewati (JSON tanpa isi teks)
POST /notif/unpair      (putuskan HP ini)
GET  /notif/feed?days=7 → {"today","period","pending","payments":[…],"invoices":[…]}
GET  /notif/app/latest  (tanpa token) → {"version_code","version_name","url","sha256","size"}
GET  /notif/ping        (tanpa token)
```

Semua kecuali `pair`, `app/latest`, dan `ping` wajib header `X-Notif-Token`. Jawaban
`/notif/heartbeat` juga memuat `update` (versi terbaru) untuk kabar pembaruan.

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
