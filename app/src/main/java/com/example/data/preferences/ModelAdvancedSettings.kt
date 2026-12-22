package com.example.data.preferences

import com.example.data.local.ChatTemplateType
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

@Serializable
data class ModelAdvancedSettings(
    val displayName: String = "",
    val addBos: Boolean = false,
    val addEos: Boolean = false,
    val addGenerationPrompt: Boolean = true,
    val systemPrompt: String = "",
    val chatTemplate: String = ChatTemplateType.AUTO.name,
    val stopWords: List<String> = emptyList(),
    val visionEnabled: Boolean = false,
    val selectedMmprojFileName: String? = null
)

object ModelAdvancedSettingsCodec {
    private val json = Json { ignoreUnknownKeys = true }
    private val mapSerializer = MapSerializer(String.serializer(), ModelAdvancedSettings.serializer())

    fun encodeMap(map: Map<String, ModelAdvancedSettings>): String =
        json.encodeToString(mapSerializer, map)

    fun decodeMap(raw: String?): Map<String, ModelAdvancedSettings> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching { json.decodeFromString(mapSerializer, raw) }.getOrDefault(emptyMap())
    }
}
