package de.d6downloader.remote.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class Pairing(val seed: ByteArray, val server: String, val pcName: String)

/** Der Seed liegt nur mit einem Schlüssel aus dem Android-Keystore verschlüsselt in den SharedPreferences. */
class PairingStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("pairing", Context.MODE_PRIVATE)

    fun load(): Pairing? {
        val stored = prefs.getString("seed", null) ?: return null
        return try {
            val data = Base64.decode(stored, Base64.NO_WRAP)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, data, 0, 12))
            Pairing(
                cipher.doFinal(data, 12, data.size - 12),
                prefs.getString("server", null) ?: return null,
                prefs.getString("pc", null) ?: "PC",
            )
        } catch (e: GeneralSecurityException) {
            null // Schlüssel weg (etwa Gerät zurückgesetzt): neu koppeln
        } catch (e: IllegalArgumentException) {
            null
        }
    }

    fun save(pairing: Pairing) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val data = cipher.iv + cipher.doFinal(pairing.seed)
        prefs.edit()
            .putString("seed", Base64.encodeToString(data, Base64.NO_WRAP))
            .putString("server", pairing.server)
            .putString("pc", pairing.pcName)
            .apply()
    }

    fun clear() {
        prefs.edit().clear().apply()
    }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as SecretKey?)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    private companion object {
        const val ALIAS = "d6remote-seed"
    }
}
