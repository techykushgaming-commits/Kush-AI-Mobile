package com.example.ui.viewmodel

import android.app.Application
import android.net.Uri
import com.example.data.engine.GenerationChunk
import com.example.data.engine.PromptFormatter
import com.example.data.local.ChatMessageEntity
import com.example.data.local.ChatSessionEntity
import com.example.data.local.LocalModelEntity
import com.example.data.local.MessageRole
import com.example.data.preferences.UserPreferences
import com.example.data.remote.OllamaChatOptions
import com.example.data.remote.OllamaRemoteModel
import com.example.data.repository.KushRepository
import com.example.data.telemetry.DeviceHardwareInfo
import com.example.data.telemetry.DeviceTelemetry
import kotlinx.coroutines.flow.Flow
import java.util.UUID

sealed interface OllamaConnectionState {
    data object Idle : OllamaConnectionState
    data object Connecting : OllamaConnectionState
    data class Connected(val models: List<OllamaRemoteModel>) : OllamaConnectionState
    data class Error(val message: String) : OllamaConnectionState
}

data class BranchInfo(
    val groupId: String,
    val currentIndex: Int,
    val totalCount: Int,
    val prevMessageId: String?,
    val nextMessageId: String?
)

data class ContextUsage(
    val usedTokens: Int,
    val maxTokens: Int
) {
    val ratio: Float get() = if (maxTokens > 0) (usedTokens.toFloat() / maxTokens.toFloat()).coerceIn(0f, 1f) else 0f
}

fun readDeviceHardwareInfo(application: Application): DeviceHardwareInfo =
    DeviceTelemetry.read(application)

fun computeBranchInfoMap(allMessages: List<ChatMessageEntity>): Map<String, BranchInfo> {
    val grouped = allMessages
        .filter { it.branchGroupId.isNotBlank() }
        .groupBy { it.branchGroupId }

    val result = mutableMapOf<String, BranchInfo>()
    grouped.forEach { (groupId, siblingsRaw) ->
        if (siblingsRaw.size <= 1) return@forEach
        val siblings = siblingsRaw.sortedWith(compareBy({ it.branchIndex }, { it.createdAt }))
        siblings.forEachIndexed { idx, msg ->
            result[msg.id] = BranchInfo(
                groupId = groupId,
                currentIndex = idx,
                totalCount = siblings.size,
                prevMessageId = siblings.getOrNull(idx - 1)?.id,
                nextMessageId = siblings.getOrNull(idx + 1)?.id
            )
        }
    }
    return result
}

fun buildKushHelpText(): String =
    "Kush AI Commands:\n" +
        "• /clear — Clear current chat\n" +
        "• /system <prompt> — Update system prompt\n" +
        "• /stats — Show RAM, storage, battery & model stats\n" +
        "• /unload — Free GGUF weights\n" +
        "• /help — Show reference"

fun buildKushStatsText(loadedModelName: String?, hw: DeviceHardwareInfo): String = buildString {
    appendLine("Device Telemetry:")
    appendLine("• Loaded GGUF: ${loadedModelName ?: "None"}")
    appendLine("• RAM Free: ${hw.availableRamMb} MB / ${hw.totalRamMb} MB")
    if (hw.freeStorageMb > 0L) appendLine("• Storage Free: ${hw.freeStorageMb} MB")
    if (hw.batteryPercent >= 0) {
        val tempStr = if (hw.batteryTempC > 0f) " • ${hw.batteryTempC}°C" else ""
        appendLine("• Battery: ${hw.batteryPercent}%$tempStr")
    }
    append("• CPU Cores: ${hw.cpuCores} (${hw.arch})")
}

fun buildInferenceStream(
    repository: KushRepository,
    session: ChatSessionEntity,
    history: List<ChatMessageEntity>,
    useRemote: Boolean,
    localModel: LocalModelEntity?,
    prefs: UserPreferences,
    imageUris: List<Uri>,
    threadOverride: Int? = null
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
        val kvFile = if (prefs.kvCachePersistence && localModel != null && imageUris.isEmpty()) {
            repository.kvCacheFileFor(session.id, localModel.id)
        } else {
            null
        }
        repository.generateLocalStream(
            model = localModel!!,
            systemPrompt = sysPrompt,
            history = history,
            pastPromptLimit = prefs.memoryTurnLimit,
            imageUris = imageUris,
            kvCacheFile = kvFile,
            threadOverride = threadOverride,
            advancedSettings = prefs.modelAdvancedSettings[localModel.id]
        )
    }
}

suspend fun collectInferenceStream(
    stream: Flow<GenerationChunk>,
    sessionId: String,
    repository: KushRepository,
    onProgress: (text: String, tokens: Int, tps: Double) -> Unit,
    onErrorEvent: suspend (String) -> Unit,
    branchGroupId: String = "",
    branchIndex: Int = 0,
    extendTarget: ChatMessageEntity? = null
) {
    val partialBuilder = StringBuilder()
    var lastTps = 0.0
    var lastTokens = 0
    var finalSaved = false

    fun mergeExtended(base: String, continuation: String): String {
        val cleanBase = base.trimEnd()
        val cleanCont = continuation.trimStart()
        if (cleanCont.isEmpty()) return cleanBase
        val sep = if (cleanBase.isEmpty() || cleanBase.endsWith('\n') || cleanCont.startsWith('\n') ||
            cleanCont.firstOrNull()?.let { it in listOf('.', ',', '!', '?', ':', ';') } == true
        ) "" else " "
        return cleanBase + sep + cleanCont
    }

    suspend fun saveMsg(content: String, tps: Double, tokens: Int, durationMs: Long) {
        if (extendTarget != null) {
            val combined = mergeExtended(extendTarget.content, content)
            repository.saveMessage(
                extendTarget.copy(
                    content = combined,
                    tokensPerSec = tps,
                    tokenCount = extendTarget.tokenCount + tokens,
                    durationMs = extendTarget.durationMs + durationMs
                )
            )
        } else {
            repository.saveMessage(
                ChatMessageEntity(
                    id = UUID.randomUUID().toString(),
                    sessionId = sessionId,
                    role = MessageRole.ASSISTANT.name,
                    content = content,
                    tokensPerSec = tps,
                    tokenCount = tokens,
                    durationMs = durationMs,
                    branchGroupId = branchGroupId,
                    branchIndex = branchIndex,
                    isActiveBranch = true
                )
            )
        }
    }

    try {
        stream.collect { chunk ->
            when (chunk) {
                is GenerationChunk.Token -> {
                    partialBuilder.append(chunk.text)
                    lastTokens = chunk.totalTokens
                    lastTps = chunk.tokensPerSec
                    val display = if (extendTarget != null) {
                        mergeExtended(extendTarget.content, partialBuilder.toString())
                    } else {
                        partialBuilder.toString()
                    }
                    onProgress(display, lastTokens, lastTps)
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

suspend fun calculateContextUsage(
    activeMessages: List<ChatMessageEntity>,
    systemPrompt: String,
    memoryTurnLimit: Int,
    contextLength: Int,
    maxPredictTokens: Int,
    repository: KushRepository,
    isLocalLoaded: Boolean
): ContextUsage {
    val trimmed = PromptFormatter.trimHistory(
        history = activeMessages,
        systemPrompt = systemPrompt,
        pastPromptLimit = memoryTurnLimit,
        contextLength = contextLength,
        maxPredictTokens = maxPredictTokens
    )
    val joined = buildString {
        if (systemPrompt.isNotBlank()) appendLine(systemPrompt)
        trimmed.forEach { appendLine(it.content) }
    }
    val tokens = if (isLocalLoaded && joined.isNotBlank()) {
        repository.countTokens(joined)
    } else {
        PromptFormatter.estimateTokens(joined)
    }
    val framed = tokens + (trimmed.size * 8) + if (systemPrompt.isNotBlank()) 16 else 0
    return ContextUsage(usedTokens = framed, maxTokens = contextLength)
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

suspend fun applyEditedUserMessage(
    repository: KushRepository,
    session: ChatSessionEntity,
    target: ChatMessageEntity,
    newContent: String,
    resend: Boolean
): List<ChatMessageEntity>? {
    val trimmed = newContent.trim()
    if (trimmed.isEmpty()) return null
    val updated = target.copy(content = trimmed)
    val allMessages = repository.getMessages(session.id)
    val targetIdx = allMessages.indexOfFirst { it.id == target.id }
    if (targetIdx < 0) return null

    repository.saveMessage(updated)

    val firstUserId = allMessages.firstOrNull { it.role == MessageRole.USER.name }?.id
    if (firstUserId == target.id) {
        val cleanTitle = trimmed.lineSequence().firstOrNull()?.take(42).orEmpty().ifBlank { session.title }
        repository.updateSessionTitle(session.id, cleanTitle)
    }

    if (!resend) return null

    val trailingIds = if (targetIdx + 1 < allMessages.size) {
        allMessages.subList(targetIdx + 1, allMessages.size).map { it.id }
    } else {
        emptyList()
    }
    if (trailingIds.isNotEmpty()) {
        repository.deleteMessagesByIds(trailingIds)
    }
    repository.deleteKvCacheForSession(session.id)
    return allMessages.subList(0, targetIdx) + updated
}
