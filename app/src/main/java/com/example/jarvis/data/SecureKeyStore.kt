package com.example.jarvis.data

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

class SecureKeyStore(context: Context) {
    private val appContext = context.applicationContext
    private val prefs: SharedPreferences? by lazy { createEncryptedPrefs(appContext) }

    private fun createEncryptedPrefs(context: Context): SharedPreferences? = runCatching {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            context,
            FILE_NAME,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }.getOrElse { err ->
        Log.w(TAG, "EncryptedSharedPreferences fallback to private prefs", err)
        runCatching {
            context.getSharedPreferences("${FILE_NAME}_fallback", Context.MODE_PRIVATE)
        }.getOrNull()
    }

    fun getApiKey(): String = runCatching {
        prefs?.getString(KEY_GEMINI_API_KEY, "").orEmpty().trim()
    }.getOrDefault("")

    fun setApiKey(key: String) {
        runCatching {
            prefs?.edit()?.putString(KEY_GEMINI_API_KEY, key.trim())?.apply()
        }
    }

    fun clearApiKey() {
        runCatching {
            prefs?.edit()?.remove(KEY_GEMINI_API_KEY)?.apply()
        }
    }

    fun getModelId(): String = runCatching {
        prefs?.getString(KEY_GEMINI_MODEL, DEFAULT_MODEL).orEmpty().trim().ifBlank { DEFAULT_MODEL }
    }.getOrDefault(DEFAULT_MODEL)

    fun setModelId(model: String) {
        runCatching {
            prefs?.edit()?.putString(KEY_GEMINI_MODEL, model.trim().ifBlank { DEFAULT_MODEL })?.apply()
        }
    }

    companion object {
        private const val TAG = "SecureKeyStore"
        private const val FILE_NAME = "jarvis_secure_prefs"
        private const val KEY_GEMINI_API_KEY = "gemini_api_key"
        private const val KEY_GEMINI_MODEL = "gemini_model_id"
        const val DEFAULT_MODEL = "gemini-3.5-flash-lite"
    }
}
