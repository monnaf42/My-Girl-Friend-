package com.example.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private const val TAG = "SettingsStore"
private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
private const val KEY_ALIAS = "monnaf_user_api_key_aes"
private const val TRANSFORMATION = "AES/GCM/NoPadding"

private val Context.monnafDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "monnaf_settings"
)

data class AppSettings(
    val autoTtsEnabled: Boolean = false,
    val learnStyleEnabled: Boolean = true,
    val languagePreference: LanguagePreference = LanguagePreference.AUTO,
    val customApiKey: String = "",
    val hasCustomApiKey: Boolean = false,
    val lastPersonaId: String = CompanionPersona.PREMIKA.id
)

class SettingsStore(private val context: Context) {
    private object Keys {
        val AUTO_TTS = booleanPreferencesKey("auto_tts_enabled")
        val LEARN_STYLE = booleanPreferencesKey("learn_style_enabled")
        val LANGUAGE = stringPreferencesKey("language_preference")
        val ENCRYPTED_API_KEY = stringPreferencesKey("encrypted_gemini_api_key")
        val LAST_PERSONA = stringPreferencesKey("last_persona_id")
    }

    val settingsFlow: Flow<AppSettings> = context.monnafDataStore.data.map { prefs ->
        val encryptedKey = prefs[Keys.ENCRYPTED_API_KEY].orEmpty()
        val decryptedKey = if (encryptedKey.isNotBlank()) decrypt(encryptedKey) else ""
        AppSettings(
            autoTtsEnabled = prefs[Keys.AUTO_TTS] ?: false,
            learnStyleEnabled = prefs[Keys.LEARN_STYLE] ?: true,
            languagePreference = LanguagePreference.fromCode(
                prefs[Keys.LANGUAGE] ?: LanguagePreference.AUTO.code
            ),
            customApiKey = decryptedKey,
            hasCustomApiKey = decryptedKey.isNotBlank(),
            lastPersonaId = prefs[Keys.LAST_PERSONA] ?: CompanionPersona.PREMIKA.id
        )
    }

    suspend fun setAutoTts(enabled: Boolean) {
        context.monnafDataStore.edit { it[Keys.AUTO_TTS] = enabled }
    }

    suspend fun setLearnStyle(enabled: Boolean) {
        context.monnafDataStore.edit { it[Keys.LEARN_STYLE] = enabled }
    }

    suspend fun setLanguage(preference: LanguagePreference) {
        context.monnafDataStore.edit { it[Keys.LANGUAGE] = preference.code }
    }

    suspend fun setLastPersona(personaId: String) {
        context.monnafDataStore.edit { it[Keys.LAST_PERSONA] = personaId }
    }

    suspend fun saveCustomApiKey(rawKey: String) {
        val trimmed = rawKey.trim()
        context.monnafDataStore.edit { prefs ->
            if (trimmed.isEmpty()) {
                prefs.remove(Keys.ENCRYPTED_API_KEY)
            } else {
                val cipherText = encrypt(trimmed)
                if (cipherText.isNotEmpty()) {
                    prefs[Keys.ENCRYPTED_API_KEY] = cipherText
                }
            }
        }
    }

    private fun getOrCreateSecretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return generator.generateKey()
    }

    private fun encrypt(plainText: String): String {
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
            val iv = cipher.iv
            val encrypted = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
            val combined = ByteArray(1 + iv.size + encrypted.size)
            combined[0] = iv.size.toByte()
            System.arraycopy(iv, 0, combined, 1, iv.size)
            System.arraycopy(encrypted, 0, combined, 1 + iv.size, encrypted.size)
            Base64.encodeToString(combined, Base64.NO_WRAP)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to encrypt API key", e)
            ""
        }
    }

    private fun decrypt(encoded: String): String {
        return try {
            val combined = Base64.decode(encoded, Base64.NO_WRAP)
            if (combined.size < 2) return ""
            val ivLength = combined[0].toInt() and 0xFF
            if (combined.size <= 1 + ivLength) return ""
            val iv = combined.copyOfRange(1, 1 + ivLength)
            val encrypted = combined.copyOfRange(1 + ivLength, combined.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateSecretKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(encrypted), Charsets.UTF_8)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to decrypt API key", e)
            ""
        }
    }
}
