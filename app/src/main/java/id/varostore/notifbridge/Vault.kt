package id.varostore.notifbridge

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Enkripsi token dengan kunci AES-256 di Android Keystore.
 *
 * Kuncinya dibuat dan disimpan oleh sistem Android, tidak pernah keluar dari HP dan
 * tidak bisa disalin. Jadi file pengaturan aplikasi yang tersalin (backup, root, adb)
 * tetap tidak berisi token yang bisa dipakai.
 */
object Vault {
    private const val ALIAS = "notif_token_v1"
    private const val TRANSFORM = "AES/GCM/NoPadding"

    @Synchronized
    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    /** "iv:ciphertext" (Base64). Kunci yang rusak (bug Keystore di sebagian HP) dibuat ulang sekali. */
    fun encrypt(plain: String): String = runCatching { seal(plain) }.getOrElse {
        runCatching { KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(ALIAS) }
        seal(plain)
    }

    private fun seal(plain: String): String {
        val c = Cipher.getInstance(TRANSFORM)
        c.init(Cipher.ENCRYPT_MODE, key())
        val ct = c.doFinal(plain.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(c.iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(ct, Base64.NO_WRAP)
    }

    /** null bila data rusak atau kunci sudah tidak ada (mis. data aplikasi dipulihkan di HP lain). */
    fun decrypt(stored: String): String? {
        last?.let { if (it.first == stored) return it.second }
        // Keystore sebagian HP sesekali menolak saat sibuk: tanpa diulang, HP terlihat "belum tersambung".
        repeat(3) { i ->
            open(stored)?.let { last = stored to it; return it }
            if (i < 2) Thread.sleep(60)
        }
        return null
    }

    /** Hasil buka terakhir, hanya di memori: tidak perlu memanggil Keystore di tiap notifikasi. */
    @Volatile private var last: Pair<String, String>? = null

    private fun open(stored: String): String? = runCatching {
        val parts = stored.split(":", limit = 2)
        val c = Cipher.getInstance(TRANSFORM)
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, Base64.decode(parts[0], Base64.NO_WRAP)))
        String(c.doFinal(Base64.decode(parts[1], Base64.NO_WRAP)), Charsets.UTF_8)
    }.getOrNull()
}
