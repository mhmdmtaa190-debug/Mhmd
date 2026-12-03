package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.midadDataStore: DataStore<Preferences> by preferencesDataStore(name = "midad_settings")

data class InferenceSettings(
    val modelUri: String = "",
    val modelDisplayName: String = "",
    val contextSize: Int = 768,
    val maxTokens: Int = 256,
    val threads: Int = 2,
    val temperature: Float = 0.6f,
    val webSearchEnabled: Boolean = true,
    val lowMemoryGuardEnabled: Boolean = true,
    val searchTimeoutSeconds: Int = 6,
    val lastTopic: String = ""
)

class AppSettingsRepository(private val context: Context) {

    private object Keys {
        val MODEL_URI = stringPreferencesKey("model_uri")
        val MODEL_DISPLAY_NAME = stringPreferencesKey("model_display_name")
        val CONTEXT_SIZE = intPreferencesKey("context_size")
        val MAX_TOKENS = intPreferencesKey("max_tokens")
        val THREADS = intPreferencesKey("threads")
        val TEMPERATURE = floatPreferencesKey("temperature")
        val WEB_SEARCH_ENABLED = booleanPreferencesKey("web_search_enabled")
        val LOW_MEMORY_GUARD = booleanPreferencesKey("low_memory_guard")
        val SEARCH_TIMEOUT_SEC = intPreferencesKey("search_timeout_sec")
        val LAST_TOPIC = stringPreferencesKey("last_topic")
    }

    val settingsFlow: Flow<InferenceSettings> = context.midadDataStore.data.map { prefs ->
        InferenceSettings(
            modelUri = prefs[Keys.MODEL_URI] ?: "",
            modelDisplayName = prefs[Keys.MODEL_DISPLAY_NAME] ?: "",
            contextSize = prefs[Keys.CONTEXT_SIZE] ?: 768,
            maxTokens = prefs[Keys.MAX_TOKENS] ?: 256,
            threads = prefs[Keys.THREADS] ?: 2,
            temperature = prefs[Keys.TEMPERATURE] ?: 0.6f,
            webSearchEnabled = prefs[Keys.WEB_SEARCH_ENABLED] ?: true,
            lowMemoryGuardEnabled = prefs[Keys.LOW_MEMORY_GUARD] ?: true,
            searchTimeoutSeconds = prefs[Keys.SEARCH_TIMEOUT_SEC] ?: 6,
            lastTopic = prefs[Keys.LAST_TOPIC] ?: ""
        )
    }

    suspend fun saveModelSelection(uri: String, displayName: String) {
        context.midadDataStore.edit { prefs ->
            prefs[Keys.MODEL_URI] = uri
            prefs[Keys.MODEL_DISPLAY_NAME] = displayName
        }
    }

    suspend fun clearModelSelection() {
        context.midadDataStore.edit { prefs ->
            prefs[Keys.MODEL_URI] = ""
            prefs[Keys.MODEL_DISPLAY_NAME] = ""
        }
    }

    suspend fun updateContextSize(contextSize: Int) {
        context.midadDataStore.edit { it[Keys.CONTEXT_SIZE] = contextSize.coerceIn(256, 2048) }
    }

    suspend fun updateMaxTokens(maxTokens: Int) {
        context.midadDataStore.edit { it[Keys.MAX_TOKENS] = maxTokens.coerceIn(64, 512) }
    }

    suspend fun updateThreads(threads: Int) {
        context.midadDataStore.edit { it[Keys.THREADS] = threads.coerceIn(1, 4) }
    }

    suspend fun updateTemperature(temperature: Float) {
        context.midadDataStore.edit { it[Keys.TEMPERATURE] = temperature.coerceIn(0.1f, 1.2f) }
    }

    suspend fun updateWebSearchEnabled(enabled: Boolean) {
        context.midadDataStore.edit { it[Keys.WEB_SEARCH_ENABLED] = enabled }
    }

    suspend fun updateLowMemoryGuard(enabled: Boolean) {
        context.midadDataStore.edit { it[Keys.LOW_MEMORY_GUARD] = enabled }
    }

    suspend fun updateSearchTimeout(seconds: Int) {
        context.midadDataStore.edit { it[Keys.SEARCH_TIMEOUT_SEC] = seconds.coerceIn(3, 12) }
    }

    suspend fun updateLastTopic(topic: String) {
        context.midadDataStore.edit { it[Keys.LAST_TOPIC] = topic }
    }
}
