package com.nuvio.app.features.caliumaccount

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Android Calium account storage: the token is encrypted with an Android Keystore AES/GCM key
 * (same scheme as `PlatformMdbListAuthPersistence`), cached account data and sync state use
 * ordinary app preferences. If the Keystore is unavailable the token simply is not persisted;
 * it is never written in clear text.
 */
internal object CaliumPlatformAccountStorage : CaliumAccountStorage {
    private const val PREFERENCES_NAME = "nuvio_calium_account"
    private const val KEY_ALIAS = "com.nuvio.app.calium.account.token.v1"
    private const val TOKEN_KEY = "secure_token"

    private var preferences: SharedPreferences? = null
    private val lock = Any()

    fun initialize(context: Context) {
        preferences = context.applicationContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
    }

    override fun loadSecureToken(): String? = synchronized(lock) {
        val prefs = preferences ?: return@synchronized null
        val value = prefs.getString(TOKEN_KEY, null) ?: return@synchronized null
        try {
            val parts = value.split('.', limit = 2)
            require(parts.size == 2)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, decode(parts[0])))
            cipher.updateAAD("$KEY_ALIAS:$TOKEN_KEY".toByteArray(Charsets.UTF_8))
            cipher.doFinal(decode(parts[1])).toString(Charsets.UTF_8)
        } catch (_: Exception) {
            prefs.edit().remove(TOKEN_KEY).apply()
            null
        }
    }

    override fun saveSecureToken(token: String): Unit = synchronized(lock) {
        val prefs = preferences ?: return@synchronized
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        cipher.updateAAD("$KEY_ALIAS:$TOKEN_KEY".toByteArray(Charsets.UTF_8))
        val encrypted = cipher.doFinal(token.toByteArray(Charsets.UTF_8))
        prefs.edit().putString(TOKEN_KEY, "${encode(cipher.iv)}.${encode(encrypted)}").apply()
    }

    override fun clearSecureToken(): Unit = synchronized(lock) {
        preferences?.edit()?.remove(TOKEN_KEY)?.apply()
    }

    override fun loadValue(key: String): String? = preferences?.getString(key, null)

    override fun saveValue(key: String, value: String) {
        preferences?.edit()?.putString(key, value)?.apply()
    }

    override fun removeValue(key: String) {
        preferences?.edit()?.remove(key)?.apply()
    }

    private fun secretKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(
                KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build(),
            )
            generateKey()
        }
    }

    private fun encode(value: ByteArray): String = Base64.encodeToString(value, Base64.NO_WRAP)

    private fun decode(value: String): ByteArray = Base64.decode(value, Base64.NO_WRAP)
}
