package it.liberafvg.dashcam70mai.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONObject

/**
 * Stores the imported pairing in the app's private SharedPreferences,
 * encrypted field-by-field with an AES-256-GCM key kept in the platform
 * AndroidKeyStore. No Google libraries, no Tink, no androidx.security-crypto:
 * only the system KeyStore and `javax.crypto`.
 *
 * Each value is stored as `base64(iv):base64(ciphertext+tag)`.
 */
class ImportedPairingStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun has(): Boolean = prefs.contains(FIELD)

    fun save(pairing: ImportedPairing) {
        val json = JSONObject().apply {
            put("userId", pairing.userId)
            put("wifiPublicKey", pairing.wifiPublicKey)
            put("ssid", pairing.ssid)
            put("wifiPassword", pairing.wifiPassword)
            putOpt("btAesKey", pairing.btAesKey)
            putOpt("btMac", pairing.btMac)
        }.toString()
        prefs.edit().putString(FIELD, encrypt(json)).apply()
    }

    fun load(): ImportedPairing? {
        val blob = prefs.getString(FIELD, null) ?: return null
        return try {
            val json = JSONObject(decrypt(blob))
            ImportedPairing(
                userId = json.getString("userId"),
                wifiPublicKey = json.getString("wifiPublicKey"),
                ssid = json.getString("ssid"),
                wifiPassword = json.optString("wifiPassword", ""),
                btAesKey = json.optString("btAesKey", "").ifEmpty { null },
                btMac = json.optString("btMac", "").ifEmpty { null }
            )
        } catch (_: Exception) {
            null
        }
    }

    fun clear() {
        prefs.edit().remove(FIELD).apply()
    }

    private fun secretKey(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return generator.generateKey()
    }

    private fun encrypt(plaintext: String): String {
        val cipher = Cipher.getInstance(TRANSFORM)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val iv = cipher.iv
        val ct = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(ct, Base64.NO_WRAP)
    }

    private fun decrypt(blob: String): String {
        val parts = blob.split(":")
        val iv = Base64.decode(parts[0], Base64.NO_WRAP)
        val ct = Base64.decode(parts[1], Base64.NO_WRAP)
        val cipher = Cipher.getInstance(TRANSFORM)
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, iv))
        return String(cipher.doFinal(ct), Charsets.UTF_8)
    }

    companion object {
        private const val PREFS = "70mai_import"
        private const val FIELD = "pairing_v1"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val ALIAS = "70mai_import_key"
        private const val TRANSFORM = "AES/GCM/NoPadding"
    }
}
