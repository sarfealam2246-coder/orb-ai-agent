package com.sarfealam.orbai.security

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

class SecureVault(context: Context) {

    private val prefs: SharedPreferences by lazy {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()

        EncryptedSharedPreferences.create(
            context,
            "orb_ai_secure_vault",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    var userName: String
        get() = prefs.getString("user_name", "भाई") ?: "भाई"
        set(value) = prefs.edit().putString("user_name", value.trim().ifEmpty { "भाई" }).apply()

    var nvidiaApiKey: String
        get() = prefs.getString("nvidia_key", "") ?: ""
        set(value) = prefs.edit().putString("nvidia_key", value.trim()).apply()

    var geminiApiKey: String
        get() = prefs.getString("gemini_key", "") ?: ""
        set(value) = prefs.edit().putString("gemini_key", value.trim()).apply()

    var nvidiaModel: String
        get() = prefs.getString("nvidia_model", "meta/llama-3.3-70b-instruct")
            ?: "meta/llama-3.3-70b-instruct"
        set(value) = prefs.edit().putString("nvidia_model", value.trim()).apply()
}
