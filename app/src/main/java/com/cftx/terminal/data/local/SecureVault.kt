package com.cftx.terminal.data.local

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Hardware-backed AES-256-GCM vault using AndroidKeyStore.
 * Stores Bybit Mainnet API credentials and operator session metadata locally.
 */
class SecureVault(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun saveBybitCredentials(apiKey: String, apiSecret: String) {
        prefs.edit()
            .putString(KEY_BYBIT_API_KEY, encrypt(apiKey.trim()))
            .putString(KEY_BYBIT_API_SECRET, encrypt(apiSecret.trim()))
            .apply()
    }

    fun clearBybitCredentials() {
        prefs.edit()
            .remove(KEY_BYBIT_API_KEY)
            .remove(KEY_BYBIT_API_SECRET)
            .apply()
    }

    fun getBybitApiKey(): String? = prefs.getString(KEY_BYBIT_API_KEY, null)?.let { decrypt(it) }

    fun getBybitApiSecret(): String? = prefs.getString(KEY_BYBIT_API_SECRET, null)?.let { decrypt(it) }

    fun hasBybitCredentials(): Boolean {
        return !getBybitApiKey().isNullOrBlank() && !getBybitApiSecret().isNullOrBlank()
    }

    fun getMaskedBybitKey(): String? {
        return maskKey(getBybitApiKey())
    }

    fun saveDemoCredentials(apiKey: String, apiSecret: String) {
        prefs.edit()
            .putString(KEY_BYBIT_DEMO_API_KEY, encrypt(apiKey.trim()))
            .putString(KEY_BYBIT_DEMO_API_SECRET, encrypt(apiSecret.trim()))
            .apply()
    }

    fun clearDemoCredentials() {
        prefs.edit()
            .remove(KEY_BYBIT_DEMO_API_KEY)
            .remove(KEY_BYBIT_DEMO_API_SECRET)
            .apply()
    }

    fun getDemoApiKey(): String? = prefs.getString(KEY_BYBIT_DEMO_API_KEY, null)?.let { decrypt(it) }

    fun getDemoApiSecret(): String? = prefs.getString(KEY_BYBIT_DEMO_API_SECRET, null)?.let { decrypt(it) }

    fun hasDemoCredentials(): Boolean {
        return !getDemoApiKey().isNullOrBlank() && !getDemoApiSecret().isNullOrBlank()
    }

    fun getMaskedDemoKey(): String? {
        return maskKey(getDemoApiKey())
    }

    fun getApiKeyFor(mode: TradingMode): String? =
        if (mode == TradingMode.DEMO) getDemoApiKey() else getBybitApiKey()

    fun getApiSecretFor(mode: TradingMode): String? =
        if (mode == TradingMode.DEMO) getDemoApiSecret() else getBybitApiSecret()

    fun hasCredentialsFor(mode: TradingMode): Boolean =
        if (mode == TradingMode.DEMO) hasDemoCredentials() else hasBybitCredentials()

    fun getMaskedKeyFor(mode: TradingMode): String? =
        if (mode == TradingMode.DEMO) getMaskedDemoKey() else getMaskedBybitKey()

    private fun maskKey(key: String?): String? {
        if (key == null) return null
        if (key.length <= 8) return "••••••••"
        return "${key.take(4)}••••${key.takeLast(4)}"
    }

    fun saveOperatorEmail(email: String) {
        prefs.edit().putString(KEY_OPERATOR_EMAIL, email.trim()).apply()
    }

    fun getOperatorEmail(): String = prefs.getString(KEY_OPERATOR_EMAIL, "") ?: ""

    fun setBiometricEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_BIOMETRIC_ENABLED, enabled).apply()
    }

    fun isBiometricEnabled(): Boolean = prefs.getBoolean(KEY_BIOMETRIC_ENABLED, true)

    fun setSessionAuthenticated(authenticated: Boolean) {
        prefs.edit().putBoolean(KEY_SESSION_ACTIVE, authenticated).apply()
    }

    fun isSessionAuthenticated(): Boolean = prefs.getBoolean(KEY_SESSION_ACTIVE, false)

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existingKey = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
        if (existingKey != null) return existingKey

        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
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
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val cipherBytes = cipher.doFinal(plainText.toByteArray(StandardCharsets.UTF_8))
        val ivB64 = Base64.encodeToString(iv, Base64.NO_WRAP)
        val dataB64 = Base64.encodeToString(cipherBytes, Base64.NO_WRAP)
        return "$ivB64:$dataB64"
    }

    private fun decrypt(payload: String): String? {
        return runCatching {
            val parts = payload.split(":")
            if (parts.size != 2) return null
            val iv = Base64.decode(parts[0], Base64.NO_WRAP)
            val cipherBytes = Base64.decode(parts[1], Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
            String(cipher.doFinal(cipherBytes), StandardCharsets.UTF_8)
        }.getOrNull()
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "cftx_aes256_master_key"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
        private const val PREFS_NAME = "cftx_secure_vault"

        private const val KEY_BYBIT_API_KEY = "enc_bybit_api_key"
        private const val KEY_BYBIT_API_SECRET = "enc_bybit_api_secret"
        private const val KEY_BYBIT_DEMO_API_KEY = "enc_bybit_demo_api_key"
        private const val KEY_BYBIT_DEMO_API_SECRET = "enc_bybit_demo_api_secret"
        private const val KEY_OPERATOR_EMAIL = "operator_email"
        private const val KEY_BIOMETRIC_ENABLED = "biometric_enabled"
        private const val KEY_SESSION_ACTIVE = "session_active"
    }
}
