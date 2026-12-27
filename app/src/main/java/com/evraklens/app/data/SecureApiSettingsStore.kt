package com.evraklens.app.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class SecureApiSettingsStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    )

    fun isAiEnabled(): Boolean {
        return prefs.getBoolean(KEY_AI_ENABLED, true)
    }

    fun setAiEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AI_ENABLED, enabled).apply()
    }

    fun loadAll(): List<ApiProviderConfig> {
        val orderedTypes = loadOrderedTypes()
        return orderedTypes.map { loadConfig(it) }
    }

    fun loadConfig(type: ApiProviderType): ApiProviderConfig {
        val prefix = type.name.lowercase()
        val encryptedKey = prefs.getString("${prefix}_api_key_enc", "").orEmpty()
        return ApiProviderConfig(
            type = type,
            enabled = prefs.getBoolean("${prefix}_enabled", false),
            baseUrl = prefs.getString("${prefix}_base_url", type.defaultBaseUrl)
                ?: type.defaultBaseUrl,
            modelName = prefs.getString("${prefix}_model_name", type.defaultModel)
                ?: type.defaultModel,
            apiKey = decrypt(encryptedKey)
        )
    }

    fun saveAll(configs: List<ApiProviderConfig>) {
        val editor = prefs.edit()
        val savedOrder = configs.map { it.type } +
            ApiProviderType.entries.filterNot { candidate -> configs.any { it.type == candidate } }
        editor.putString(KEY_PROVIDER_ORDER, savedOrder.joinToString(",") { it.name })

        configs.forEach { config ->
            val prefix = config.type.name.lowercase()
            editor.putBoolean("${prefix}_enabled", config.enabled)
            editor.putString("${prefix}_base_url", config.baseUrl.trim())
            editor.putString("${prefix}_model_name", config.modelName.trim())
            editor.putString("${prefix}_api_key_enc", encrypt(config.apiKey.trim()))
        }
        editor.apply()
    }

    private fun loadOrderedTypes(): List<ApiProviderType> {
        val raw = prefs.getString(KEY_PROVIDER_ORDER, "").orEmpty()
        val parsed = raw.split(",")
            .mapNotNull { token ->
                val cleaned = token.trim()
                if (cleaned.isEmpty()) null else runCatching { ApiProviderType.valueOf(cleaned) }.getOrNull()
            }
            .distinct()
        val missing = ApiProviderType.entries.filterNot { it in parsed }
        return parsed + missing
    }

    private fun getOrCreateSecretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existingKey = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
        if (existingKey != null) return existingKey

        val keyGenerator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            ANDROID_KEYSTORE
        )
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    private fun encrypt(plainText: String): String {
        if (plainText.isEmpty()) return ""
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
        val ivEncoded = Base64.encodeToString(cipher.iv, Base64.NO_WRAP)
        val dataEncoded = Base64.encodeToString(
            cipher.doFinal(plainText.toByteArray(Charsets.UTF_8)),
            Base64.NO_WRAP
        )
        return "$ivEncoded:$dataEncoded"
    }

    private fun decrypt(encodedPayload: String): String {
        if (encodedPayload.isEmpty()) return ""
        return runCatching {
            val parts = encodedPayload.split(":")
            if (parts.size != 2) return ""
            val iv = Base64.decode(parts[0], Base64.NO_WRAP)
            val cipherBytes = Base64.decode(parts[1], Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(
                Cipher.DECRYPT_MODE,
                getOrCreateSecretKey(),
                GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv)
            )
            String(cipher.doFinal(cipherBytes), Charsets.UTF_8)
        }.getOrDefault("")
    }

    companion object {
        private const val PREFS_NAME = "evraklens_api_settings"
        private const val KEY_PROVIDER_ORDER = "provider_order"
        private const val KEY_AI_ENABLED = "ai_enabled"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "evraklens_api_master_key"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_LENGTH_BITS = 128
    }
}
