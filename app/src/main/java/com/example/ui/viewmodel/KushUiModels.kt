package com.example.ui.viewmodel

import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.net.Uri
import android.os.Build
import com.example.data.engine.GenerationChunk
import com.example.data.local.ChatMessageEntity
import com.example.data.local.ChatSessionEntity
import com.example.data.local.LocalModelEntity
import com.example.data.local.MessageRole
import com.example.data.preferences.UserPreferences
import com.example.data.remote.OllamaChatOptions
import com.example.data.remote.OllamaRemoteModel
import com.example.data.repository.KushRepository
import kotlinx.coroutines.flow.Flow
import java.util.UUID

data class DeviceHardwareInfo(
    val totalRamMb: Long,
    val availableRamMb: Long,
    val cpuCores: Int,
    val arch: String
)

sealed interface OllamaConnectionState {
    data object Idle : OllamaConnectionState
    data object Connecting : OllamaConnectionState
    data class Connected(val models: List<OllamaRemoteModel>) : OllamaConnectionState
    data class Error(val message: String) : OllamaConnectionState
}

fun readDeviceHardwareInfo(application: Application): DeviceHardwareInfo {
    val am = application.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
    val memInfo = ActivityManager.MemoryInfo()
    am.getMemoryInfo(memInfo)
    val totalMb = memInfo.totalMem / (1024L * 1024L)
    val availMb = memInfo.availMem / (1024L * 1024L)
    val cores = Runtime.getRuntime().availableProcessors()
    val abi = Build.SUPPORTED_ABIS.firstOrNull() ?: "arm64-v8a"
    return DeviceHardwareInfo(
        totalRamMb = totalMb,
        availableRamMb = availMb,
        cpuCores = cores,
        arch = abi
    )
}

fun buildKushHelpText(): String =
    "Kush AI Commands:\n" +
        "• /clear — Clear current chat\n" +
        "• /system <prompt> — Update system prompt\n" +
        "• /stats — Show RAM, CPU & loaded model info\n" +
        "• /unload — Free GGUF weights\n" +
        "• /help — Show reference"

fun buildKushStatsText(loadedModelName: String?, hw: DeviceHardwareInfo): String =
    "Device Telemetry:\n" +
        "• Loaded GGUF: ${loadedModelName ?: "None"}\n" +
        "• RAM Available: ${hw.availableRamMb} MB / ${hw.totalRamMb} MB\n" +
        "• CPU Cores: ${hw.cpuCores} (${hw.arch})"

fun buildInferenceStream(
    repository: KushRepository,
    session: ChatSessionEntity,
    history: List<ChatMessageEntity>,
    useRemote: Boolean,
    localModel: LocalModelEntity?,
    prefs: UserPreferences,
    imageUris: List<Uri>
): Flow<GenerationChunk> {
    val sysPrompt = if (!useRemote && localModel != null) {
        localModel.systemPrompt.ifBlank { session.systemPrompt }
    } else {
        session.systemPrompt
    }
    return if (useRemote) {
        repository.generateOllamaStream(
            baseUrl = prefs.ollamaBaseUrl,
            modelName = prefs.activeOllamaModel,
            systemPrompt = sysPrompt,
            history = history,
            options = OllamaChatOptions(
                temperature = localModel?.temperature ?: 0.7,
                top_p = localModel?.topP ?: 0.9,
                top_k = localModel?.topK ?: 40,
                repeat_penalty = localModel?.repeatPenalty ?: 1.1,
                num_ctx = localModel?.contextLength ?: 2048
            ),
            pastPromptLimit = prefs.memoryTurnLimit
        )
    } else {
        repository.generateLocalStream(
            model = localModel!!,
            systemPrompt = sysPrompt,
            history = history,
            pastPromptLimit = prefs.memoryTurnLimit,
            imageUris = imageUris
        )
    }
}

suspend fun collectInferenceStream(
    stream: Flow<GenerationChunk>,
    sessionId: String,
    repository: KushRepository,
    onProgress: (text: String, tokens: Int, tps: Double) -> Unit,
    onErrorEvent: suspend (String) -> Unit
) {
    val partialBuilder = StringBuilder()
    var lastTps = 0.0
    var lastTokens = 0
    var finalSaved = false

    suspend fun saveMsg(content: String, tps: Double, tokens: Int, durationMs: Long) {
        repository.saveMessage(
            ChatMessageEntity(
                id = UUID.randomUUID().toString(),
                sessionId = sessionId,
                role = MessageRole.ASSISTANT.name,
                content = content,
                tokensPerSec = tps,
                tokenCount = tokens,
                durationMs = durationMs
            )
        )
    }

    try {
        stream.collect { chunk ->
            when (chunk) {
                is GenerationChunk.Token -> {
                    partialBuilder.append(chunk.text)
                    lastTokens = chunk.totalTokens
                    lastTps = chunk.tokensPerSec
                    onProgress(partialBuilder.toString(), lastTokens, lastTps)
                }
                is GenerationChunk.Completed -> {
                    val content = chunk.fullText.ifBlank { partialBuilder.toString() }.trim()
                    if (content.isNotEmpty()) {
                        saveMsg(content, chunk.tokensPerSec, chunk.totalTokens, chunk.durationMs)
                    }
                    finalSaved = true
                }
                is GenerationChunk.Failed -> {
                    val partial = partialBuilder.toString().trim()
                    if (partial.isNotEmpty()) {
                        saveMsg("$partial\n\n[Stopped: ${chunk.message}]", lastTps, lastTokens, 0L)
                        finalSaved = true
                    }
                    onErrorEvent(chunk.message)
                }
            }
        }
    } finally {
        if (!finalSaved && partialBuilder.isNotEmpty()) {
            saveMsg(partialBuilder.toString().trim(), lastTps, lastTokens, 0L)
        }
    }
}

suspend fun executeSlashCommand(
    command: String,
    repository: KushRepository,
    activeSession: ChatSessionEntity?,
    activeLocalModel: LocalModelEntity?,
    useRemoteOllama: Boolean,
    loadedModelName: String?,
    hardwareInfo: DeviceHardwareInfo,
    onClearChat: () -> Unit,
    onUnloadModel: () -> Unit,
    onEvent: suspend (String) -> Unit
) {
    suspend fun postNote(content: String) {
        val session = activeSession ?: repository.createSession(
            modelId = activeLocalModel?.id,
            modelDisplayName = activeLocalModel?.name ?: "Kush AI",
            isRemoteOllama = useRemoteOllama,
            systemPrompt = LocalModelEntity.DEFAULT_SYSTEM_PROMPT
        )
        repository.saveMessage(
            ChatMessageEntity(
                id = UUID.randomUUID().toString(),
                sessionId = session.id,
                role = MessageRole.SYSTEM.name,
                content = content
            )
        )
    }

    val lower = command.lowercase()
    when {
        lower == "/clear" -> onClearChat()
        lower == "/unload" -> onUnloadModel()
        lower == "/help" -> postNote(buildKushHelpText())
        lower == "/stats" -> postNote(buildKushStatsText(loadedModelName, hardwareInfo))
        lower.startsWith("/system ") -> {
            val newPrompt = command.substringAfter(" ").trim()
            if (newPrompt.isNotBlank()) {
                activeSession?.let { repository.updateSessionSystemPrompt(it.id, newPrompt) }
                activeLocalModel?.let { repository.updateModelConfig(it.copy(systemPrompt = newPrompt)) }
                onEvent("System prompt updated")
            }
        }
        else -> onEvent("Unknown command. Type /help for commands.")
    }
}

suspend fun restoreSessionModelBinding(
    sessionId: String,
    sessions: List<ChatSessionEntity>,
    models: List<LocalModelEntity>,
    repository: KushRepository
) {
    repository.setActiveSessionId(sessionId)
    val target = sessions.firstOrNull { it.id == sessionId } ?: repository.getSession(sessionId) ?: return
    if (target.isRemoteOllama) {
        repository.setUseRemoteOllama(true)
    } else if (target.modelId != null) {
        val matchingModel = models.firstOrNull { it.id == target.modelId }
        if (matchingModel != null) {
            repository.setUseRemoteOllama(false)
            repository.setActiveLocalModelId(matchingModel.id)
        }
    }
}
