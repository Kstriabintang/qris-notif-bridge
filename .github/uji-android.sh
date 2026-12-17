#!/usr/bin/env bash
# Uji aplikasi di emulator satu versi Android. Dipanggil dari workflows/uji-android.yml.
# APK rilis : buka aplikasi, HTTPS ke server asli (hanya menanyakan versi), tanpa crash.
# APK debug : baca notifikasi, proses dibunuh, HP tidur, HP menyala ulang. Alamat server
#             debug sengaja tidak ada, jadi notifikasi uji tertahan di antrean dan bisa dihitung.
set -u
P=id.varostore.notifbridge; U=id.varostore.uji; D=/data/data/$P/shared_prefs
OUT=hasil; mkdir -p $OUT; GAGAL=0
sh_() { timeout 60 adb shell "$@" 2>/dev/null | tr -d '\r'; }
SDK=$(sh_ getprop ro.build.version.sdk)
cek() { if [ "$2" = 1 ]; then echo "OK    $1"; else echo "GAGAL $1 ${3:-}"; GAGAL=$((GAGAL+1)); echo "::error::Android API $SDK: $1 ${3:-}"; fi; }
sampai() { local n=$1; shift; for _ in $(seq "$n"); do if eval "$@"; then echo 1; return; fi; sleep 1; done; echo 0; }
pid() { sh_ pidof $P | awk '{print $1}'; }
antre() { sh_ cat $D/store.xml | grep -c "Rp$1 "; }
kirim() { sh_ am broadcast -f 32 -n $U/.KirimReceiver --ei nominal "$1" --es gaya "${2:-dana}" >/dev/null; }
isi() { sh_ cat $D/store.xml | grep 'name="queue"' | sed 's/&quot;/"/g' | grep -oE '"(title|text)":"[^"]*"' | tr '\n' ' '; }
keadaan() { sh_ am broadcast -f 32 -n $P/.UjiReceiver "$@" | grep -o '{"token.*}' | head -1; }
fgs() { sh_ dumpsys activity services $P | grep -A40 KeepAliveService | grep -c "isForeground=true"; }
dalam() { sh_ dumpsys deviceidle get deep | tail -1; }
tidur() { # langkah demi langkah menuju tidur dalam, seperti HP terkunci di meja tanpa charger
  sh_ dumpsys deviceidle enable all >/dev/null; sh_ input keyevent 223 >/dev/null; sh_ dumpsys battery unplug >/dev/null; sleep 3
  local s="" _; for _ in $(seq 40); do [ "$(dalam)" != ACTIVE ] && break; sleep 1; done   # sebagian versi lambat mulai mengantuk
  for _ in 1 2 3 4 5 6 7 8; do sh_ dumpsys deviceidle step deep >/dev/null; s="$s $(dalam)"; sleep 1; done; echo "$s"; }
bangun() { sh_ dumpsys deviceidle unforce >/dev/null; sh_ dumpsys battery reset >/dev/null; sh_ input keyevent 224 >/dev/null; sh_ wm dismiss-keyguard >/dev/null; sleep 1; }
foto() { adb exec-out screencap -p > "$OUT/api$SDK-$1.png" 2>/dev/null; }
crash() { adb logcat -d 2>/dev/null | grep -A12 "FATAL EXCEPTION" | grep -A10 "Process: $P" | head -14; adb logcat -d 2>/dev/null | grep -A4 "ANR in $P" | head -6; }
ketuk() { # ketuk tulisan di layar
  sh_ rm -f /sdcard/l.xml; sh_ uiautomator dump /sdcard/l.xml >/dev/null; sh_ cat /sdcard/l.xml > l.xml
  local xy; xy=$(python3 - "$1" <<'PY'
import re,sys
t=open("l.xml",encoding="utf-8",errors="ignore").read()
for m in re.finditer(r"<node [^>]*>",t):
    n=m.group(0); x=re.search(r' text="([^"]*)"',n); b=re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',n)
    if x and b and x.group(1).lower()==sys.argv[1].lower():
        a=list(map(int,b.groups())); print((a[0]+a[2])//2,(a[1]+a[3])//2); break
PY
); [ -n "$xy" ] && sh_ input tap $xy && return 0; return 1; }
layar() { # tulisan yang sedang tampil, untuk laporan kegagalan
  echo "[$(sh_ uiautomator dump /sdcard/l.xml | tail -1 | cut -c1-60)] $(sh_ cat /sdcard/l.xml | grep -oE '(text|package)="[^"]+"' | sort -u | head -25 | tr '\n' ' ')"; }
ada() { sh_ uiautomator dump /sdcard/l.xml >/dev/null; sh_ cat /sdcard/l.xml | grep -c "$1"; }

echo "== Android $(sh_ getprop ro.build.version.release) (API $SDK)"
for _ in 1 2 3 4 5 6; do adb root >/dev/null 2>&1; sleep 3; adb wait-for-device; [ "$(sh_ id -u)" = 0 ] && break; done
cek "emulator siap (root)" "$([ "$(sh_ id -u)" = 0 ] && echo 1 || echo 0)"
# Layar utama emulator sering macet di mesin GitHub dan dialognya menutupi aplikasi. Dialog itu
# dimatikan; crash dan macet (ANR) aplikasi kita sendiri tetap diperiksa lewat logcat.
sh_ settings put global hide_error_dialogs 1 >/dev/null; sh_ settings put secure anr_show_background 0 >/dev/null
sh_ settings put global window_animation_scale 0 >/dev/null; sh_ input keyevent 82 >/dev/null; sh_ wm dismiss-keyguard >/dev/null

echo "-- APK rilis (sama dengan yang dibagikan, hanya kuncinya kunci uji)"
adb logcat -c
adb install -r app/build/outputs/apk/release/app-release.apk >/dev/null 2>&1; cek "APK rilis terpasang" "$([ -n "$(sh_ pm path $P)" ] && echo 1 || echo 0)"
sh_ am start -W -n $P/.MainActivity >/dev/null
cek "aplikasi terbuka" "$(sampai 20 '[ -n "$(pid)" ]')"
R=0   # emulator yang baru menyala sering belum tersambung internet: aplikasi dibuka ulang beberapa kali
for _ in 1 2 3 4 5 6 7 8; do
  R=$(sampai 10 'sh_ cat $D/settings.xml | grep -q latest_code'); [ "$R" = 1 ] && break
  sh_ am force-stop $P; sleep 5; sh_ am start -W -n $P/.MainActivity >/dev/null
done
cek "APK rilis menanyakan versi ke server toko" "$R"
foto 1-sambung; C=$(crash); cek "tanpa crash dan tidak macet" "$([ -z "$C" ] && echo 1 || echo 0)" "$C"
adb uninstall $P >/dev/null 2>&1

echo "-- tidur dalam tanpa aplikasi (pembanding)"
S=$(tidur); bangun; cek "pembanding: HP tanpa aplikasi memang tidur dalam" "$(echo "$S" | grep -cw IDLE)" "$S"; echo "::notice::API $SDK tanpa aplikasi:$S"

echo "-- APK debug"
adb logcat -c
adb install app/build/outputs/apk/debug/app-debug.apk >/dev/null 2>&1; adb install uji/build/outputs/apk/debug/uji-debug.apk >/dev/null 2>&1
if [ "$SDK" -ge 33 ]; then for a in $P $U; do sh_ pm grant $a android.permission.POST_NOTIFICATIONS; done; fi
sh_ dumpsys deviceidle whitelist +$P >/dev/null
K=$(keadaan --es mode siap); cek "token terenkripsi Keystore terbaca lagi" "$(echo "$K" | grep -c '"token":true')" "$K"
R=0; for _ in 1 2 3 4; do
  H=$(sh_ am broadcast -f 32 -n $P/.UjiReceiver --es mode https --es url "https://qris.ksatriabintangsamudra.com/notif/ping,https://github.com/robots.txt,https://objects.githubusercontent.com/" | grep -o 'data=.*')
  [ "$(echo "$H" | grep -o 'HTTP [0-9]* TLS' | wc -l)" = 3 ] && R=1 && break; sleep 8
done
cek "HTTPS server toko, GitHub, dan unduhan APK" "$R" "$H"; echo "::notice::API $SDK HTTPS $H"
sh_ am start -W -n $P/.MainActivity >/dev/null; sleep 2; foto 2-tanpa-izin
if [ "$SDK" -ge 33 ]; then   # tanpa izin: panduan "Restricted setting" harus muncul
  R=0; L=""; for _ in 1 2 3 4; do
    sh_ am start -W -n $P/.MainActivity >/dev/null; sleep 2
    ketuk "Allow notification access" && L="$L ketuk" || { L="$L tombol-tidak-ada: $(layar)"; foto "3-gagal"; ketuk "Wait"; sh_ input keyevent 4 >/dev/null; sleep 5; continue; }
    sleep 4; foto 3-layar-izin; L="$L->$(sh_ dumpsys activity activities | grep -m1 -oE '(topResumedActivity|mResumedActivity|ResumedActivity)[^/]*/[^ ]*' | sed 's/.*u0 //')"
    sh_ input keyevent 4 >/dev/null; sleep 3; foto 4-panduan
    [ "$(ada 'Allow restricted settings')" -ge 1 ] && R=1 && break
  done
  cek "panduan Restricted setting tampil" "$R" "$L"
  sh_ input keyevent 4 >/dev/null; sleep 1
fi
if [ "$SDK" -ge 28 ]; then sh_ cmd notification allow_listener $P/$P.NotifListener; else sh_ settings put secure enabled_notification_listeners $P/$P.NotifListener; fi
sleep 2; sh_ am start -W -n $P/.MainActivity >/dev/null
cek "layanan latar hidup" "$(sampai 20 '[ "$(fgs)" -ge 1 ]')"
K=""; R=$(sampai 25 'K=$(keadaan); echo "$K" | grep -q "\"bound\":true"'); K=$(keadaan)
cek "pembaca notifikasi tersambung" "$R" "$K"
cek "alarm tepat waktu diizinkan" "$(echo "$K" | grep -c '"exact":true')" "$K"
cek "alarm detak terpasang" "$([ "$(sh_ dumpsys alarm | grep -c "$P/.HeartbeatReceiver\|$P.HeartbeatReceiver")" -ge 1 ] && echo 1 || echo 0)"
sleep 1; foto 5-aktif
sh_ input keyevent 3 >/dev/null; sleep 1
kirim 10001; cek "notifikasi terbaca" "$(sampai 20 '[ "$(antre 10.001)" -ge 1 ]')" "$(isi)"
kirim 70007 promo; kirim 80008 transfer; sleep 4
cek "promo dan transfer pribadi dilewati" "$([ "$(antre 70.007)" = 0 ] && [ "$(antre 80.008)" = 0 ] && echo 1 || echo 0)" "$(isi)"
kirim 15005 shopee; cek "notifikasi gaya ShopeePay terbaca" "$(sampai 20 '[ "$(antre 15.005)" -ge 1 ]')" "$(isi)"

echo "-- proses dimatikan paksa (seperti pengatur daya Xiaomi / OPPO / vivo)"
A=$(pid); sh_ kill -9 "$A"; kirim 20002
cek "pembayaran saat proses mati tetap terbaca" "$(sampai 90 '[ "$(antre 20.002)" -ge 1 ]')" "$(isi)"
B=$(pid); cek "proses hidup lagi sendiri" "$([ -n "$B" ] && [ "$B" != "$A" ] && echo 1 || echo 0)" "$A -> $B"
cek "layanan latar hidup lagi sendiri" "$(sampai 30 '[ "$(fgs)" -ge 1 ]')"

echo "-- aplikasi menahan HP supaya tidak tidur dalam (notifikasi DANA tidak tertahan)"
S=$(tidur); cek "HP tidak tidur dalam selama aplikasi aktif" "$([ -n "$S" ] && ! echo "$S" | grep -qw IDLE && echo 1 || echo 0)" "$S"; echo "::notice::API $SDK dengan aplikasi:$S"
cek "alarm jam terpasang" "$([ "$(sh_ settings get system next_alarm_formatted | grep -c '[0-9]')" -ge 1 ] || [ "$(sh_ dumpsys alarm | grep -A3 -i 'next alarm clock' | grep -c '[0-9]')" -ge 1 ] && echo 1 || echo 0)"
bangun

echo "-- HP tidur (Doze)"
sh_ input keyevent 223 >/dev/null; sh_ dumpsys battery unplug >/dev/null; sh_ dumpsys deviceidle force-idle >/dev/null; sleep 3
kirim 30003; R=$(sampai 30 '[ "$(antre 30.003)" -ge 1 ]'); X=""
if [ "$R" = 0 ]; then   # bedakan: notifikasi uji tidak pernah muncul di HP, atau aplikasi tidak membacanya
  X="muncul-di-HP=$(sh_ dumpsys notification --noredact | grep -c '30\.003') proses=$(pid) tidur=$(dalam) $(keadaan | grep -o '"fgs.*"exact":[a-z]*')"
  kirim 30003; X="$X | kirim-ulang=$(sampai 40 '[ "$(antre 30.003)" -ge 1 ]') muncul=$(sh_ dumpsys notification --noredact | grep -c '30\.003') $(sh_ am broadcast -f 32 -n $U/.KirimReceiver --ei nominal 30003 --es gaya dana | tail -1)"
  adb logcat -d 2>/dev/null | grep -iE "$U|BroadcastQueue|NotificationService|NotificationListeners" | tail -25 > "$OUT/api$SDK-tidur.txt"; X="$X | $(tail -4 "$OUT/api$SDK-tidur.txt" | cut -c20-170 | tr '\n' ';')"
fi
cek "notifikasi saat HP tidur terbaca" "$R" "$X"
sh_ dumpsys deviceidle unforce >/dev/null; sh_ dumpsys battery reset >/dev/null; sh_ input keyevent 224 >/dev/null; sh_ wm dismiss-keyguard >/dev/null

echo "-- HP menyala ulang"
sh_ am kill $P; A=$(pid); [ -n "$A" ] && sh_ kill -9 "$A"
sh_ am broadcast -a android.intent.action.BOOT_COMPLETED -p $P >/dev/null
cek "layanan hidup setelah HP menyala" "$(sampai 40 '[ "$(fgs)" -ge 1 ]')"
T=""; for _ in 1 2 3 4 5 6 7 8; do T=$(keadaan); echo "$T" | grep -q '"queue":4' && break; sleep 3; done
cek "tidak ada yang hilang atau dobel (4 notifikasi, 4 antrean)" "$(echo "$T" | grep -c '"queue":4')" "$T"
echo "::notice::API $SDK isi antrean: $(isi)"
kirim 90009 lain; R=$(sampai 20 '[ "$(antre 90.009)" -ge 1 ]'); T=$(keadaan)
cek "merchant lain tidak ditampilkan di aplikasi" "$([ "$R" = 1 ] && echo "$T" | grep -q '"log":4' && echo 1 || echo 0)" "$T"
if [ "$SDK" -ge 35 ]; then
  echo "-- Android 15+: isi notifikasi mirip OTP disembunyikan sistem"
  kirim 50005 otp; sleep 6; echo "::notice::API $SDK mirip OTP: $(isi | tail -c 160)"
  if [ "$(antre 50005)" = 0 ]; then
    cek "aplikasi memberi tahu isi disembunyikan" "$(sampai 10 'sh_ dumpsys notification --noredact | grep -q "Android hid a"')"
    NA=$(sh_ cmd notification get_approved_assistant | tail -1); sh_ cmd notification disallow_assistant "$NA"; sleep 5
    NB=$(sh_ cmd notification get_approved_assistant | tail -1)
    kirim 60006 otp; cek "terbaca setelah Enhanced notifications dimatikan" "$(sampai 20 '[ "$(antre 60006)" -ge 1 ]')" "asisten: $NA -> $NB, isi: $(isi | tail -c 160)"
    echo "::notice::API $SDK asisten notifikasi $NA -> $NB, akhir antrean: $(isi | tail -c 160)"
  fi
fi
C=$(crash); cek "tanpa crash dan tidak macet" "$([ -z "$C" ] && echo 1 || echo 0)" "$C"
adb logcat -d 2>/dev/null | grep -iE "AndroidRuntime|$P" | tail -400 > "$OUT/api$SDK-logcat.txt"
echo "== API $SDK: $([ $GAGAL = 0 ] && echo LULUS || echo "$GAGAL GAGAL")"
echo "| $(sh_ getprop ro.build.version.release) (API $SDK) | $([ $GAGAL = 0 ] && echo lulus || echo "$GAGAL gagal") |" >> "${GITHUB_STEP_SUMMARY:-/dev/null}"
exit $((GAGAL > 0))
