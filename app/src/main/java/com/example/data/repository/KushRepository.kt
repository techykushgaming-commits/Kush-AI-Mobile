package com.example.data.repository

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import com.example.data.download.CuratedGgufModel
import com.example.data.download.ModelDownloadManager
import com.example.data.download.ProjectionModelOption
import com.example.data.engine.BenchmarkResult
import com.example.data.engine.EngineLoadState
import com.example.data.engine.GenerationChunk
import com.example.data.engine.GgufInspector
import com.example.data.engine.LocalLlamaEngine
import com.example.data.local.ChatDao
import com.example.data.local.ChatMessageEntity
import com.example.data.local.ChatSessionEntity
import com.example.data.local.ChatTemplateType
import com.example.data.local.DownloadQueueEntity
import com.example.data.local.KushDatabase
import com.example.data.local.LocalModelEntity
import com.example.data.local.MessageRole
import com.example.data.local.ModelDao
import com.example.data.local.ModelSourceType
import com.example.data.preferences.ModelAdvancedSettings
import com.example.data.preferences.ThemeMode
import com.example.data.preferences.UserPreferences
import com.example.data.preferences.UserPreferencesRepository
import com.example.data.remote.OllamaApiClient
import com.example.data.remote.OllamaChatOptions
import com.example.data.remote.OllamaRemoteModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

class KushRepository(
    private val context: Context
) {
    private val database: KushDatabase = KushDatabase.getInstance(context)
    private val modelDao: ModelDao = database.modelDao()
    private val chatDao: ChatDao = database.chatDao()
    private val prefsRepo = UserPreferencesRepository(context)
    private val localEngine = LocalLlamaEngine(context.contentResolver)
    private val downloadManager = ModelDownloadManager(context, database.downloadQueueDao())
    private val ollamaClient = OllamaApiClient()

    val models: Flow<List<LocalModelEntity>> = modelDao.observeAllModels()
    val sessions: Flow<List<ChatSessionEntity>> = chatDao.observeSessions()
    val preferences: Flow<UserPreferences> = prefsRepo.preferences
    val engineLoadState: StateFlow<EngineLoadState> = localEngine.loadState
    val downloadQueue: Flow<List<DownloadQueueEntity>> = downloadManager.downloadQueue
    val downloadSpeeds: StateFlow<Map<String, Long>> = downloadManager.speedById

    fun observeMessages(sessionId: String): Flow<List<ChatMessageEntity>> =
        chatDao.observeMessagesForSession(sessionId)

    fun observeAllMessages(sessionId: String): Flow<List<ChatMessageEntity>> =
        chatDao.observeAllMessagesForSession(sessionId)

    suspend fun getMessages(sessionId: String): List<ChatMessageEntity> =
        chatDao.getMessagesForSession(sessionId)

    suspend fun getAllMessagesForSession(sessionId: String): List<ChatMessageEntity> =
        chatDao.getAllMessagesForSession(sessionId)

    suspend fun searchSessions(query: String): List<ChatSessionEntity> =
        if (query.isBlank()) emptyList() else chatDao.searchSessions(query.trim())

    suspend fun importLocalGgufUri(uri: Uri, defaultThreads: Int): Result<LocalModelEntity> =
        withContext(Dispatchers.IO) {
            try {
                // Return existing entry if same URI was already imported
                modelDao.getModelByUriOrPath(uri.toString())?.let { existing ->
                    prefsRepo.setActiveLocalModelId(existing.id)
                    prefsRepo.setUseRemoteOllama(false)
                    return@withContext Result.success(existing)
                }

                val resolvedUriOrPath = resolvePersistableOrCopy(uri, prefix = "model") { displayName, rawSize ->
                    val meta = GgufInspector.inspectFromUri(context.contentResolver, uri, displayName)
                    if (!meta.isValidGguf) {
                        throw IllegalArgumentException("'$displayName' does not have a valid GGUF header.")
                    }
                    meta to rawSize
                }

                val cleanName = resolvedUriOrPath.displayName.removeSuffix(".gguf").removeSuffix(".GGUF")
                val meta = resolvedUriOrPath.meta
                val tagName = meta.modelName.ifBlank { cleanName }
                    .lowercase()
                    .replace(Regex("[^a-z0-9._-]+"), "-")
                    .trim('-')
                val quant = meta.quantization.lowercase()
                val paramLabel = GgufInspector.inferParameterCountFromName(resolvedUriOrPath.displayName)
                val inferredTemplate = inferTemplateFromNameOrArch(resolvedUriOrPath.displayName, meta.architecture)

                val entity = LocalModelEntity(
                    id = UUID.randomUUID().toString(),
                    name = meta.modelName.ifBlank { cleanName },
                    tag = "$tagName:$quant",
                    sourceType = resolvedUriOrPath.sourceType,
                    uriOrPath = resolvedUriOrPath.uriOrPath,
                    sizeBytes = resolvedUriOrPath.sizeBytes,
                    architecture = meta.architecture,
                    quantization = meta.quantization,
                    parameterLabel = paramLabel,
                    chatTemplate = inferredTemplate.name,
                    contextLength = meta.contextLength.coerceIn(512, 4096),
                    threads = defaultThreads
                )
                modelDao.upsertModel(entity)
                prefsRepo.setActiveLocalModelId(entity.id)
                prefsRepo.setUseRemoteOllama(false)
                Result.success(entity)
            } catch (t: Throwable) {
                Result.failure(t)
            }
        }

    suspend fun attachMmprojToModel(model: LocalModelEntity, uri: Uri): Result<LocalModelEntity> =
        withContext(Dispatchers.IO) {
            try {
                val resolved = resolvePersistableOrCopy(uri, prefix = "mmproj_${model.id}") { displayName, rawSize ->
                    val meta = GgufInspector.inspectFromUri(context.contentResolver, uri, displayName)
                    if (!meta.isValidGguf) {
                        throw IllegalArgumentException("'$displayName' is not a valid GGUF mmproj file.")
                    }
                    meta to rawSize
                }
                deleteManagedMmprojIfNeeded(model.mmprojUriOrPath)
                val updated = model.copy(mmprojUriOrPath = resolved.uriOrPath)
                modelDao.updateModel(updated)
                Result.success(updated)
            } catch (t: Throwable) {
                Result.failure(t)
            }
        }

    suspend fun detachMmprojFromModel(model: LocalModelEntity): LocalModelEntity =
        withContext(Dispatchers.IO) {
            deleteManagedMmprojIfNeeded(model.mmprojUriOrPath)
            val updated = model.copy(mmprojUriOrPath = null)
            modelDao.updateModel(updated)
            updated
        }

    private data class ResolvedGgufSource(
        val displayName: String,
        val sourceType: String,
        val uriOrPath: String,
        val sizeBytes: Long,
        val meta: com.example.data.engine.GgufMetadata
    )

    private fun resolvePersistableOrCopy(
        uri: Uri,
        prefix: String,
        inspect: (displayName: String, rawSize: Long) -> Pair<com.example.data.engine.GgufMetadata, Long>
    ): ResolvedGgufSource {
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
        val isPersisted = context.contentResolver.persistedUriPermissions.any {
            it.uri == uri && it.isReadPermission
        }
        val (displayName, rawSize) = queryUriNameAndSize(uri)
        val (meta, inspectedSize) = inspect(displayName, rawSize)

        return if (isPersisted) {
            ResolvedGgufSource(
                displayName = displayName,
                sourceType = ModelSourceType.IMPORTED_URI.name,
                uriOrPath = uri.toString(),
                sizeBytes = inspectedSize,
                meta = meta
            )
        } else {
            val copiedFile = copyUriToLocalModelsDir(uri, "${prefix}_$displayName")
            ResolvedGgufSource(
                displayName = displayName,
                sourceType = ModelSourceType.DOWNLOADED_FILE.name,
                uriOrPath = copiedFile.absolutePath,
                sizeBytes = copiedFile.length(),
                meta = meta
            )
        }
    }

    private fun deleteManagedMmprojIfNeeded(mmprojUriOrPath: String?) {
        if (mmprojUriOrPath.isNullOrBlank()) return
        val modelsDirPath = downloadManager.modelsDirectory().absolutePath
        if (mmprojUriOrPath.startsWith(modelsDirPath)) {
            downloadManager.deleteModelFile(mmprojUriOrPath)
        }
    }

    private fun copyUriToLocalModelsDir(uri: Uri, displayName: String): File {
        val safeBase = displayName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            .let { if (it.endsWith(".gguf", ignoreCase = true)) it else "$it.gguf" }
        val dir = downloadManager.modelsDirectory()
        var target = File(dir, safeBase)
        if (target.exists()) {
            val stem = safeBase.removeSuffix(".gguf").removeSuffix(".GGUF")
            target = File(dir, "${stem}_${System.currentTimeMillis()}.gguf")
        }
        val input = context.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("Unable to read selected GGUF file.")
        input.use { src ->
            target.outputStream().use { dst ->
                src.copyTo(dst, bufferSize = 64 * 1024)
            }
        }
        return target
    }

    suspend fun enqueueCuratedDownload(
        curated: CuratedGgufModel,
        settings: ModelAdvancedSettings? = null
    ): Result<String> = downloadManager.enqueueCuratedDownload(curated, settings)

    suspend fun enqueueProjectionDownload(
        parentModelId: String,
        parentModelName: String,
        option: ProjectionModelOption
    ): Result<String> = downloadManager.enqueueProjectionDownload(parentModelId, parentModelName, option)

    suspend fun enqueueCustomUrlDownload(url: String): Result<String> =
        downloadManager.enqueueCustomUrlDownload(url)

    suspend fun pauseDownload(id: String) = downloadManager.pauseDownload(id)
    suspend fun resumeDownload(id: String) = downloadManager.resumeDownload(id)
    suspend fun pauseAllDownloads() = downloadManager.pauseAll()
    suspend fun resumeAllDownloads() = downloadManager.resumeAll()
    suspend fun cancelDownloadItem(id: String) = downloadManager.cancelDownload(id)
    suspend fun moveDownloadUp(id: String) = downloadManager.moveUp(id)
    suspend fun moveDownloadDown(id: String) = downloadManager.moveDown(id)
    suspend fun clearCompletedDownloads() = downloadManager.clearCompleted()
    suspend fun resumePendingQueueOnLaunch() = downloadManager.resumePendingQueueOnLaunch()

    suspend fun deleteModel(model: LocalModelEntity) {
        if (engineLoadState.value is EngineLoadState.Loaded &&
            (engineLoadState.value as EngineLoadState.Loaded).modelId == model.id
        ) {
            localEngine.unloadModel()
        }
        if (model.sourceType == ModelSourceType.DOWNLOADED_FILE.name) {
            downloadManager.deleteModelFile(model.uriOrPath)
        }
        deleteManagedMmprojIfNeeded(model.mmprojUriOrPath)
        modelDao.deleteModelById(model.id)
        // If deleted model was active in preferences, reset so another available model or null is selected
        prefsRepo.preferences.firstOrNull()?.let { prefs ->
            if (prefs.activeLocalModelId == model.id) {
                prefsRepo.setActiveLocalModelId(null)
            }
        }
    }

    suspend fun setActiveLocalModelId(modelId: String?) = prefsRepo.setActiveLocalModelId(modelId)

    suspend fun updateModelConfig(model: LocalModelEntity) {
        modelDao.updateModel(model)
    }

    suspend fun selectLocalModel(model: LocalModelEntity): Result<Int> {
        prefsRepo.setActiveLocalModelId(model.id)
        prefsRepo.setUseRemoteOllama(false)
        modelDao.updateLastUsed(model.id, System.currentTimeMillis())
        return localEngine.loadModel(model)
    }

    suspend fun loadModelIntoMemory(model: LocalModelEntity): Result<Int> {
        modelDao.updateLastUsed(model.id, System.currentTimeMillis())
        return localEngine.loadModel(model)
    }

    suspend fun unloadLocalModel() = localEngine.unloadModel()

    fun generateLocalStream(
        model: LocalModelEntity,
        systemPrompt: String,
        history: List<ChatMessageEntity>,
        pastPromptLimit: Int,
        imageUris: List<Uri> = emptyList(),
        kvCacheFile: File? = null,
        threadOverride: Int? = null,
        advancedSettings: ModelAdvancedSettings? = null
    ): Flow<GenerationChunk> = localEngine.generateStream(
        model = model,
        systemPrompt = systemPrompt,
        history = history,
        pastPromptLimit = pastPromptLimit,
        imageUris = imageUris,
        kvCacheFile = kvCacheFile,
        threadOverride = threadOverride,
        advancedSettings = advancedSettings
    )

    fun kvCacheFileFor(sessionId: String, modelId: String): File {
        val dir = File(context.filesDir, "kv_cache").apply { if (!exists()) mkdirs() }
        val safeKey = "${sessionId}_${modelId}".replace(Regex("[^a-zA-Z0-9._-]"), "_")
        return File(dir, "$safeKey.bin")
    }

    fun deleteKvCacheForSession(sessionId: String) {
        runCatching {
            val dir = File(context.filesDir, "kv_cache")
            if (dir.exists()) {
                dir.listFiles { f -> f.name.startsWith("${sessionId}_") }?.forEach { it.delete() }
            }
        }
    }

    suspend fun countTokens(text: String): Int = localEngine.countTokens(text)

    suspend fun benchmarkModel(model: LocalModelEntity, threadCount: Int): Result<BenchmarkResult> =
        localEngine.benchmarkModel(model, threadCount)

    suspend fun stopLocalGeneration() = localEngine.stopGeneration()

    suspend fun fetchOllamaModels(baseUrl: String): Result<List<OllamaRemoteModel>> =
        ollamaClient.fetchModels(baseUrl)

    suspend fun saveOllamaConfig(baseUrl: String, useRemote: Boolean, modelName: String) {
        prefsRepo.setOllamaConfig(baseUrl, useRemote, modelName)
    }

    suspend fun setUseRemoteOllama(useRemote: Boolean) = prefsRepo.setUseRemoteOllama(useRemote)

    fun generateOllamaStream(
        baseUrl: String,
        modelName: String,
        systemPrompt: String,
        history: List<ChatMessageEntity>,
        options: OllamaChatOptions,
        pastPromptLimit: Int
    ): Flow<GenerationChunk> {
        val trimmedHistory = com.example.data.engine.PromptFormatter.trimHistory(
            history = history,
            systemPrompt = systemPrompt,
            pastPromptLimit = pastPromptLimit,
            contextLength = options.num_ctx,
            maxPredictTokens = 512
        )
        return ollamaClient.streamChat(baseUrl, modelName, systemPrompt, trimmedHistory, options)
    }

    fun stopOllamaGeneration() = ollamaClient.cancelActiveStream()

    suspend fun createSession(
        modelId: String?,
        modelDisplayName: String,
        isRemoteOllama: Boolean,
        systemPrompt: String
    ): ChatSessionEntity {
        val session = ChatSessionEntity(
            id = UUID.randomUUID().toString(),
            title = "New Chat",
            modelId = modelId,
            modelDisplayName = modelDisplayName,
            isRemoteOllama = isRemoteOllama,
            systemPrompt = systemPrompt
        )
        chatDao.upsertSession(session)
        prefsRepo.setActiveSessionId(session.id)
        return session
    }

    suspend fun getSession(sessionId: String): ChatSessionEntity? = chatDao.getSessionById(sessionId)

    suspend fun setActiveSessionId(sessionId: String?) = prefsRepo.setActiveSessionId(sessionId)

    suspend fun saveMessage(message: ChatMessageEntity) {
        chatDao.upsertMessage(message)
        chatDao.touchSession(message.sessionId, System.currentTimeMillis())
    }

    suspend fun updateSessionTitle(sessionId: String, title: String) {
        chatDao.updateSessionTitle(sessionId, title.take(48), System.currentTimeMillis())
    }

    suspend fun updateSessionSystemPrompt(sessionId: String, systemPrompt: String) {
        chatDao.updateSessionSystemPrompt(sessionId, systemPrompt, System.currentTimeMillis())
    }

    suspend fun syncSessionModel(
        sessionId: String,
        modelId: String?,
        modelDisplayName: String,
        isRemoteOllama: Boolean,
        systemPrompt: String
    ) {
        chatDao.updateSessionModel(
            sessionId = sessionId,
            modelId = modelId,
            modelDisplayName = modelDisplayName,
            isRemoteOllama = isRemoteOllama,
            systemPrompt = systemPrompt,
            updatedAt = System.currentTimeMillis()
        )
    }

    suspend fun clearSessionMessages(sessionId: String) {
        deleteKvCacheForSession(sessionId)
        chatDao.clearMessagesForSession(sessionId)
        chatDao.updateSessionTitle(sessionId, "New Chat", System.currentTimeMillis())
    }

    suspend fun deleteMessagesByIds(ids: List<String>) {
        if (ids.isNotEmpty()) {
            chatDao.deleteMessagesByIds(ids)
        }
    }

    suspend fun deleteSession(sessionId: String) {
        deleteKvCacheForSession(sessionId)
        chatDao.deleteSessionById(sessionId)
    }

    suspend fun setSessionPinned(sessionId: String, pinned: Boolean) =
        chatDao.updateSessionPinned(sessionId, pinned)

    suspend fun setSessionArchived(sessionId: String, archived: Boolean) =
        chatDao.updateSessionArchived(sessionId, archived)

    suspend fun setBranchGroupId(messageId: String, groupId: String) =
        chatDao.setBranchGroupId(messageId, groupId)

    suspend fun deactivateBranchGroup(sessionId: String, groupId: String) =
        chatDao.deactivateBranchGroup(sessionId, groupId)

    suspend fun activateBranchMessage(messageId: String) =
        chatDao.activateBranchMessage(messageId)

    suspend fun getAllSessionsAndMessages(): Pair<List<ChatSessionEntity>, List<ChatMessageEntity>> =
        withContext(Dispatchers.IO) {
            chatDao.getAllSessions() to chatDao.getAllMessages()
        }

    suspend fun restoreBackup(
        sessions: List<ChatSessionEntity>,
        messages: List<ChatMessageEntity>
    ) = withContext(Dispatchers.IO) {
        if (sessions.isNotEmpty()) chatDao.upsertSessions(sessions)
        if (messages.isNotEmpty()) chatDao.upsertMessages(messages)
    }

    suspend fun setDefaultThreads(threads: Int) = prefsRepo.setDefaultThreads(threads)
    suspend fun setThemeMode(mode: ThemeMode) = prefsRepo.setThemeMode(mode)
    suspend fun setMemoryTurnLimit(limit: Int) = prefsRepo.setMemoryTurnLimit(limit)
    suspend fun setKvCachePersistence(enabled: Boolean) = prefsRepo.setKvCachePersistence(enabled)
    suspend fun setLowPowerMode(enabled: Boolean) = prefsRepo.setLowPowerMode(enabled)
    suspend fun setAutoThrottleThermal(enabled: Boolean) = prefsRepo.setAutoThrottleThermal(enabled)
    suspend fun hideCuratedModel(modelId: String) = prefsRepo.hideCuratedModel(modelId)
    suspend fun restoreHiddenCuratedModels() = prefsRepo.restoreHiddenCuratedModels()
    suspend fun saveModelAdvancedSettings(modelKey: String, settings: ModelAdvancedSettings) =
        prefsRepo.saveModelAdvancedSettings(modelKey, settings)

    private fun queryUriNameAndSize(uri: Uri): Pair<String, Long> {
        var name = "local-model.gguf"
        var size = 0L
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (nameIdx >= 0) name = cursor.getString(nameIdx) ?: name
                if (sizeIdx >= 0) size = cursor.getLong(sizeIdx)
            }
        }
        return name to size
    }

    private fun inferTemplateFromNameOrArch(name: String, architecture: String): ChatTemplateType {
        val lower = "$name $architecture".lowercase()
        return when {
            lower.contains("llama-3") || lower.contains("llama3") -> ChatTemplateType.LLAMA3
            lower.contains("gemma") -> ChatTemplateType.GEMMA
            lower.contains("phi-3") || lower.contains("phi3") -> ChatTemplateType.PHI3
            lower.contains("qwen") || lower.contains("smol") -> ChatTemplateType.CHATML
            lower.contains("tinyllama") || lower.contains("alpaca") -> ChatTemplateType.ALPACA
            else -> ChatTemplateType.AUTO
        }
    }
}
