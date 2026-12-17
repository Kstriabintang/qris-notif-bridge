package id.varostore.uji;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

/** adb shell am broadcast -n id.varostore.uji/.KirimReceiver --ei nominal 10001 */
public class KirimReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        int nominal = i.getIntExtra("nominal", 10001);
        String rp = "Rp" + String.format(java.util.Locale.GERMANY, "%,d", nominal);   // 10001 -> Rp10.001
        // Bentuk kalimat sama dengan notifikasi DANA dan ShopeePay; nama dan saldo contoh
        String judul = "Pembayaran Masuk", isi = rp + " diterima di Toko Contoh, Konter.";
        if ("otp".equals(i.getStringExtra("gaya"))) isi = "Rp" + nominal + " diterima di Toko Contoh, Konter.";
        // Bukan untuk merchant terdaftar: tidak boleh diteruskan
        if ("promo".equals(i.getStringExtra("gaya"))) { judul = "Ini Voucher s.d. " + rp + " Untukmu"; isi = "Pakai sekarang! Cek di sini"; }
        if ("transfer".equals(i.getStringExtra("gaya"))) { judul = "DANA"; isi = rp + " telah dikirim ke BUDI - ****0000"; }
        if ("lain".equals(i.getStringExtra("gaya"))) isi = rp + " diterima di Warung Lain.";
        if ("shopee".equals(i.getStringExtra("gaya"))) {
            judul = "Dana Berhasil Dicairkan";
            isi = "Kamu telah menerima pencairan dana sebesar " + rp
                + " dari TOKO CONTOH. Total saldo ShopeePay-mu saat ini adalah Rp50.000.";
        }
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(new NotificationChannel("uji", "Uji", NotificationManager.IMPORTANCE_DEFAULT));
            b = new Notification.Builder(c, "uji");
        } else {
            b = new Notification.Builder(c);
        }
        nm.notify(nominal, b.setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(judul).setContentText(isi).build());
    }
}
