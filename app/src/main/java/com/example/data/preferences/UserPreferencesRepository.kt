package com.example.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "kush_ai_prefs")

enum class ThemeMode {
    SYSTEM,
    DARK,
    LIGHT
}

data class UserPreferences(
    val activeLocalModelId: String? = null,
    val activeSessionId: String? = null,
    val ollamaBaseUrl: String = "http://192.168.1.100:11434",
    val useRemoteOllama: Boolean = false,
    val activeOllamaModel: String = "",
    val defaultThreads: Int = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(2, 6),
    val themeMode: ThemeMode = ThemeMode.DARK,
    val memoryTurnLimit: Int = 2, // -1 = Auto-fit to context, 0 = Current prompt only, >0 = Past prompt limit
    val kvCachePersistence: Boolean = true,
    val lowPowerMode: Boolean = false,
    val autoThrottleThermal: Boolean = true,
    val hiddenCuratedModelIds: Set<String> = emptySet(),
    val modelAdvancedSettings: Map<String, ModelAdvancedSettings> = emptyMap()
)

class UserPreferencesRepository(private val context: Context) {
    private object Keys {
        val ACTIVE_LOCAL_MODEL_ID = stringPreferencesKey("active_local_model_id")
        val ACTIVE_SESSION_ID = stringPreferencesKey("active_session_id")
        val OLLAMA_BASE_URL = stringPreferencesKey("ollama_base_url")
        val USE_REMOTE_OLLAMA = booleanPreferencesKey("use_remote_ollama")
        val ACTIVE_OLLAMA_MODEL = stringPreferencesKey("active_ollama_model")
        val DEFAULT_THREADS = intPreferencesKey("default_threads")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val MEMORY_TURN_LIMIT = intPreferencesKey("memory_turn_limit")
        val KV_CACHE_PERSISTENCE = booleanPreferencesKey("kv_cache_persistence")
        val LOW_POWER_MODE = booleanPreferencesKey("low_power_mode")
        val AUTO_THROTTLE_THERMAL = booleanPreferencesKey("auto_throttle_thermal")
        val HIDDEN_CURATED_MODEL_IDS = stringSetPreferencesKey("hidden_curated_model_ids")
        val MODEL_ADVANCED_SETTINGS_JSON = stringPreferencesKey("model_advanced_settings_json")
    }

    val preferences: Flow<UserPreferences> = context.dataStore.data.map { prefs ->
        val defaultThreadFallback = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(2, 6)
        UserPreferences(
            activeLocalModelId = prefs[Keys.ACTIVE_LOCAL_MODEL_ID],
            activeSessionId = prefs[Keys.ACTIVE_SESSION_ID],
            ollamaBaseUrl = prefs[Keys.OLLAMA_BASE_URL] ?: "http://192.168.1.100:11434",
            useRemoteOllama = prefs[Keys.USE_REMOTE_OLLAMA] ?: false,
            activeOllamaModel = prefs[Keys.ACTIVE_OLLAMA_MODEL] ?: "",
            defaultThreads = prefs[Keys.DEFAULT_THREADS] ?: defaultThreadFallback,
            themeMode = prefs[Keys.THEME_MODE]?.let {
                runCatching { ThemeMode.valueOf(it) }.getOrNull()
            } ?: ThemeMode.DARK,
            memoryTurnLimit = prefs[Keys.MEMORY_TURN_LIMIT] ?: 2,
            kvCachePersistence = prefs[Keys.KV_CACHE_PERSISTENCE] ?: true,
            lowPowerMode = prefs[Keys.LOW_POWER_MODE] ?: false,
            autoThrottleThermal = prefs[Keys.AUTO_THROTTLE_THERMAL] ?: true,
            hiddenCuratedModelIds = prefs[Keys.HIDDEN_CURATED_MODEL_IDS] ?: emptySet(),
            modelAdvancedSettings = ModelAdvancedSettingsCodec.decodeMap(prefs[Keys.MODEL_ADVANCED_SETTINGS_JSON])
        )
    }

    suspend fun setActiveLocalModelId(modelId: String?) {
        context.dataStore.edit { prefs ->
            if (modelId == null) prefs.remove(Keys.ACTIVE_LOCAL_MODEL_ID)
            else prefs[Keys.ACTIVE_LOCAL_MODEL_ID] = modelId
        }
    }

    suspend fun setActiveSessionId(sessionId: String?) {
        context.dataStore.edit { prefs ->
            if (sessionId == null) prefs.remove(Keys.ACTIVE_SESSION_ID)
            else prefs[Keys.ACTIVE_SESSION_ID] = sessionId
        }
    }

    suspend fun setOllamaConfig(baseUrl: String, useRemote: Boolean, modelName: String) {
        val trimmed = baseUrl.trim().trimEnd('/')
        val normalized = if (trimmed.isNotBlank() &&
            !trimmed.startsWith("http://", ignoreCase = true) &&
            !trimmed.startsWith("https://", ignoreCase = true)
        ) {
            "http://$trimmed"
        } else {
            trimmed
        }
        context.dataStore.edit { prefs ->
            prefs[Keys.OLLAMA_BASE_URL] = normalized
            prefs[Keys.USE_REMOTE_OLLAMA] = useRemote
            prefs[Keys.ACTIVE_OLLAMA_MODEL] = modelName
        }
    }

    suspend fun setUseRemoteOllama(useRemote: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[Keys.USE_REMOTE_OLLAMA] = useRemote
        }
    }

    suspend fun setDefaultThreads(threads: Int) {
        context.dataStore.edit { prefs ->
            prefs[Keys.DEFAULT_THREADS] = threads.coerceIn(1, 12)
        }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.dataStore.edit { prefs ->
            prefs[Keys.THEME_MODE] = mode.name
        }
    }

    suspend fun setMemoryTurnLimit(limit: Int) {
        context.dataStore.edit { prefs ->
            prefs[Keys.MEMORY_TURN_LIMIT] = limit.coerceIn(-1, 20)
        }
    }

    suspend fun setKvCachePersistence(enabled: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[Keys.KV_CACHE_PERSISTENCE] = enabled
        }
    }

    suspend fun setLowPowerMode(enabled: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[Keys.LOW_POWER_MODE] = enabled
        }
    }

    suspend fun setAutoThrottleThermal(enabled: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[Keys.AUTO_THROTTLE_THERMAL] = enabled
        }
    }

    suspend fun hideCuratedModel(modelId: String) {
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.HIDDEN_CURATED_MODEL_IDS] ?: emptySet()
            prefs[Keys.HIDDEN_CURATED_MODEL_IDS] = current + modelId
        }
    }

    suspend fun restoreHiddenCuratedModels() {
        context.dataStore.edit { prefs ->
            prefs.remove(Keys.HIDDEN_CURATED_MODEL_IDS)
        }
    }

    suspend fun saveModelAdvancedSettings(modelKey: String, settings: ModelAdvancedSettings) {
        context.dataStore.edit { prefs ->
            val current = ModelAdvancedSettingsCodec.decodeMap(prefs[Keys.MODEL_ADVANCED_SETTINGS_JSON]).toMutableMap()
            current[modelKey] = settings
            prefs[Keys.MODEL_ADVANCED_SETTINGS_JSON] = ModelAdvancedSettingsCodec.encodeMap(current)
        }
    }

    suspend fun copyModelAdvancedSettings(fromKey: String, toKey: String) {
        if (fromKey == toKey) return
        context.dataStore.edit { prefs ->
            val current = ModelAdvancedSettingsCodec.decodeMap(prefs[Keys.MODEL_ADVANCED_SETTINGS_JSON]).toMutableMap()
            val source = current[fromKey] ?: return@edit
            current[toKey] = source
            prefs[Keys.MODEL_ADVANCED_SETTINGS_JSON] = ModelAdvancedSettingsCodec.encodeMap(current)
        }
    }
}
