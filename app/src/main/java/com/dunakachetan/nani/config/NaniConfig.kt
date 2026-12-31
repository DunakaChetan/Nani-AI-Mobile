package com.dunakachetan.nani.config

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.dunakachetan.nani.BuildConfig

data class EndpointSettings(
    val ollamaUrl: String,
    val ollamaModel: String,
    val sttUrl: String,
    val ttsUrl: String,
    val ocrUrl: String,
    val tavilyApiKey: String,
    val speakReplies: Boolean,
    val localOnly: Boolean,
    val userName: String,
)

/**
 * Holds encrypted local preferences seeded from bundled `.env` / GitHub Secrets
 * defaults (`BuildConfig.DEFAULT_*`) so the app works immediately out-of-the-box.
 */
class NaniConfig(context: Context) {
    private val prefs: SharedPreferences = createSecurePrefs(context)

    private fun createSecurePrefs(context: Context): SharedPreferences {
        return try {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                context,
                "nani_secure_prefs",
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            )
        } catch (_: Throwable) {
            context.getSharedPreferences("nani_fallback_prefs", Context.MODE_PRIVATE)
        }
    }

    fun getEndpoints(): EndpointSettings {
        return EndpointSettings(
            ollamaUrl = (prefs.getString("ollama_url", null) ?: BuildConfig.DEFAULT_OLLAMA_URL).trim().trimEnd('/'),
            ollamaModel = (prefs.getString("ollama_model", null) ?: BuildConfig.DEFAULT_MODEL_NAME).trim().ifEmpty { "qwen3.5:9b" },
            sttUrl = (prefs.getString("stt_url", null) ?: BuildConfig.DEFAULT_STT_URL).trim(),
            ttsUrl = (prefs.getString("tts_url", null) ?: BuildConfig.DEFAULT_TTS_URL).trim(),
            ocrUrl = (prefs.getString("ocr_url", null) ?: BuildConfig.DEFAULT_OCR_URL).trim(),
            tavilyApiKey = (prefs.getString("tavily_api_key", null) ?: BuildConfig.DEFAULT_TAVILY_API_KEY).trim(),
            speakReplies = prefs.getBoolean("speak_replies", false),
            localOnly = prefs.getBoolean("local_only", false),
            userName = (prefs.getString("user_name", null) ?: "Chetan").trim().ifEmpty { "Chetan" },
        )
    }

    fun updateEndpoints(
        ollamaUrl: String? = null,
        ollamaModel: String? = null,
        sttUrl: String? = null,
        ttsUrl: String? = null,
        ocrUrl: String? = null,
        tavilyApiKey: String? = null,
        speakReplies: Boolean? = null,
        localOnly: Boolean? = null,
        userName: String? = null,
    ) {
        prefs.edit().apply {
            ollamaUrl?.let { putString("ollama_url", it.trim().trimEnd('/')) }
            ollamaModel?.let { putString("ollama_model", it.trim()) }
            sttUrl?.let { putString("stt_url", it.trim()) }
            ttsUrl?.let { putString("tts_url", it.trim()) }
            ocrUrl?.let { putString("ocr_url", it.trim()) }
            tavilyApiKey?.let { putString("tavily_api_key", it.trim()) }
            speakReplies?.let { putBoolean("speak_replies", it) }
            localOnly?.let { putBoolean("local_only", it) }
            userName?.let { putString("user_name", it.trim()) }
        }.apply()
    }

    fun getRawString(key: String): String? = prefs.getString(key, null)

    fun putRawString(key: String, value: String) {
        prefs.edit().putString(key, value).apply()
    }
}
