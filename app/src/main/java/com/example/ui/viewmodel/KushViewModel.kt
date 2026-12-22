package com.example.ui.viewmodel

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.download.CuratedGgufModel
import com.example.data.download.ProjectionModelOption
import com.example.data.engine.BenchmarkResult
import com.example.data.engine.EngineLoadState
import com.example.data.local.ChatMessageEntity
import com.example.data.local.ChatSessionEntity
import com.example.data.local.DownloadQueueEntity
import com.example.data.local.DownloadStatus
import com.example.data.local.LocalModelEntity
import com.example.data.local.MessageRole
import com.example.data.preferences.ModelAdvancedSettings
import com.example.data.preferences.ThemeMode
import com.example.data.preferences.UserPreferences
import com.example.data.repository.KushRepository
import com.example.data.telemetry.DeviceHardwareInfo
import com.example.data.telemetry.DeviceTelemetry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.UUID

sealed interface BenchmarkState {
    data object Idle : BenchmarkState
    data class Running(val modelName: String) : BenchmarkState
    data class Completed(val result: BenchmarkResult) : BenchmarkState
    data class Failed(val message: String) : BenchmarkState
}

@OptIn(ExperimentalCoroutinesApi::class)
class KushViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = KushRepository(application.applicationContext)

    val preferences: StateFlow<UserPreferences> = repository.preferences
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UserPreferences())
    val models: StateFlow<List<LocalModelEntity>> = repository.models
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val sessions: StateFlow<List<ChatSessionEntity>> = repository.sessions
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val engineLoadState: StateFlow<EngineLoadState> = repository.engineLoadState
    val downloadQueue: StateFlow<List<DownloadQueueEntity>> = repository.downloadQueue
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val downloadSpeeds: StateFlow<Map<String, Long>> = repository.downloadSpeeds

    val activeLocalModel: StateFlow<LocalModelEntity?> = combine(models, preferences) { list, prefs ->
        list.firstOrNull { it.id == prefs.activeLocalModelId } ?: list.firstOrNull()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val activeSession: StateFlow<ChatSessionEntity?> = combine(sessions, preferences) { list, prefs ->
        list.firstOrNull { it.id == prefs.activeSessionId } ?: list.firstOrNull { !it.isArchived } ?: list.firstOrNull()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    private val allSessionMessages: StateFlow<List<ChatMessageEntity>> = activeSession
        .flatMapLatest { s -> if (s == null) flowOf(emptyList()) else repository.observeAllMessages(s.id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val messages: StateFlow<List<ChatMessageEntity>> = allSessionMessages
        .map { list -> list.filter { it.isActiveBranch } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val branchInfoMap: StateFlow<Map<String, BranchInfo>> = allSessionMessages
        .map { computeBranchInfoMap(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()
    private val _searchResults = MutableStateFlow<List<ChatSessionEntity>>(emptyList())
    val searchResults: StateFlow<List<ChatSessionEntity>> = _searchResults.asStateFlow()

    private val _contextUsage = MutableStateFlow(ContextUsage(0, 2048))
    val contextUsage: StateFlow<ContextUsage> = _contextUsage.asStateFlow()

    private val _benchmarkState = MutableStateFlow<BenchmarkState>(BenchmarkState.Idle)
    val benchmarkState: StateFlow<BenchmarkState> = _benchmarkState.asStateFlow()

    private val _isGenerating = MutableStateFlow(false)
    val isGenerating: StateFlow<Boolean> = _isGenerating.asStateFlow()
    private val _streamingContent = MutableStateFlow("")
    val streamingContent: StateFlow<String> = _streamingContent.asStateFlow()
    private val _liveTokensPerSec = MutableStateFlow(0.0)
    val liveTokensPerSec: StateFlow<Double> = _liveTokensPerSec.asStateFlow()
    private val _liveTokenCount = MutableStateFlow(0)
    val liveTokenCount: StateFlow<Int> = _liveTokenCount.asStateFlow()
    private val _ollamaState = MutableStateFlow<OllamaConnectionState>(OllamaConnectionState.Idle)
    val ollamaState: StateFlow<OllamaConnectionState> = _ollamaState.asStateFlow()
    private val _hardwareInfo = MutableStateFlow(readDeviceHardwareInfo(application))
    val hardwareInfo: StateFlow<DeviceHardwareInfo> = _hardwareInfo.asStateFlow()
    private val _selectedImageUri = MutableStateFlow<Uri?>(null)
    val selectedImageUri: StateFlow<Uri?> = _selectedImageUri.asStateFlow()
    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val events: SharedFlow<String> = _events.asSharedFlow()

    private var generationJob: Job? = null
    private var pendingAutoLoadModelId: String? = null
    private var initializedDownloadSnapshots = false
    private val seenCompletedIds = mutableSetOf<String>()

    init {
        viewModelScope.launch {
            repository.resumePendingQueueOnLaunch()
        }
        viewModelScope.launch {
            repository.downloadQueue.collect { queue ->
                if (!initializedDownloadSnapshots) {
                    initializedDownloadSnapshots = true
                    queue.filter { it.statusEnum == DownloadStatus.COMPLETED }.forEach { seenCompletedIds.add(it.id) }
                    return@collect
                }
                val activeCompletedIds = queue.filter { it.statusEnum == DownloadStatus.COMPLETED }.map { it.id }.toSet()
                seenCompletedIds.retainAll(activeCompletedIds)
                queue.filter { it.statusEnum == DownloadStatus.COMPLETED && it.id !in seenCompletedIds }.forEach { done ->
                    seenCompletedIds.add(done.id)
                    val targetId = done.resultModelId ?: done.id
                    _events.emit("Pulled ${done.modelName} ready for offline inference")
                    if (engineLoadState.value !is EngineLoadState.Loaded && !_isGenerating.value) {
                        val ready = models.value.firstOrNull { it.id == targetId }
                        if (ready != null) loadLocalModel(ready) else pendingAutoLoadModelId = targetId
                    }
                }
            }
        }
        viewModelScope.launch {
            models.collect { list ->
                val pendingId = pendingAutoLoadModelId ?: return@collect
                val target = list.firstOrNull { it.id == pendingId } ?: return@collect
                pendingAutoLoadModelId = null
                loadLocalModel(target)
            }
        }
        viewModelScope.launch {
            combine(messages, activeLocalModel, preferences, engineLoadState) { msgs, model, prefs, load ->
                Triple(msgs, model, prefs to (load is EngineLoadState.Loaded))
            }.collect { (msgs, model, pair) ->
                val (prefs, isLoaded) = pair
                val ctxLen = model?.contextLength ?: 2048
                val sysPrompt = model?.systemPrompt ?: activeSession.value?.systemPrompt.orEmpty()
                _contextUsage.value = calculateContextUsage(
                    msgs, sysPrompt, prefs.memoryTurnLimit, ctxLen, model?.maxTokens ?: 512, repository, isLoaded
                )
            }
        }
    }

    fun refreshHardwareInfo() { _hardwareInfo.value = readDeviceHardwareInfo(getApplication()) }
    fun selectImageUri(uri: Uri?) { _selectedImageUri.value = uri }

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
        viewModelScope.launch {
            _searchResults.value = if (query.isBlank()) emptyList() else repository.searchSessions(query)
        }
    }

    fun importGgufUri(uri: Uri) {
        viewModelScope.launch {
            repository.importLocalGgufUri(uri, preferences.value.defaultThreads)
                .onSuccess { model -> _events.emit("Imported ${model.name} (${model.quantization})"); loadLocalModel(model) }
                .onFailure { err -> _events.emit(err.message ?: "Failed to import GGUF file") }
        }
    }

    fun attachMmproj(model: LocalModelEntity, uri: Uri) {
        viewModelScope.launch {
            repository.attachMmprojToModel(model, uri)
                .onSuccess { updated ->
                    _events.emit("Attached vision mmproj to ${updated.name}")
                    if ((engineLoadState.value as? EngineLoadState.Loaded)?.modelId == updated.id) repository.loadModelIntoMemory(updated)
                }
                .onFailure { err -> _events.emit(err.message ?: "Failed to attach mmproj GGUF") }
        }
    }

    fun detachMmproj(model: LocalModelEntity) {
        viewModelScope.launch {
            val updated = repository.detachMmprojFromModel(model)
            _selectedImageUri.value = null
            _events.emit("Removed vision mmproj from ${updated.name}")
            if ((engineLoadState.value as? EngineLoadState.Loaded)?.modelId == updated.id) repository.loadModelIntoMemory(updated)
        }
    }

    fun pullCuratedModel(curated: CuratedGgufModel) {
        viewModelScope.launch {
            val saved = preferences.value.modelAdvancedSettings[curated.id] ?: ModelAdvancedSettings(
                chatTemplate = curated.chatTemplate.name,
                visionEnabled = curated.supportsVision,
                selectedMmprojFileName = curated.projectionModels.firstOrNull()?.fileName
            )
            repository.enqueueCuratedDownload(curated, saved)
                .onSuccess { msg -> _events.emit(msg) }
                .onFailure { err -> _events.emit(err.message ?: "Failed to queue download") }
        }
    }

    fun pullProjectionModel(curated: CuratedGgufModel, option: ProjectionModelOption) {
        viewModelScope.launch {
            val displayName = preferences.value.modelAdvancedSettings[curated.id]?.displayName
                ?.ifBlank { curated.name } ?: curated.name
            repository.enqueueProjectionDownload(curated.id, displayName, option)
                .onSuccess { msg -> _events.emit(msg) }
                .onFailure { err -> _events.emit(err.message ?: "Failed to queue projection model") }
        }
    }

    fun hideCuratedModel(modelId: String) {
        viewModelScope.launch {
            repository.cancelDownloadItem(modelId)
            repository.hideCuratedModel(modelId)
            _events.emit("Model removed from list")
        }
    }

    fun restoreHiddenCuratedModels() {
        viewModelScope.launch {
            repository.restoreHiddenCuratedModels()
            _events.emit("Restored starter models")
        }
    }

    fun saveModelAdvancedSettings(modelKey: String, settings: ModelAdvancedSettings) {
        viewModelScope.launch {
            repository.saveModelAdvancedSettings(modelKey, settings)
            // Also keep matching installed model record in sync if already downloaded
            val curated = com.example.data.download.CuratedModelRegistry.models.firstOrNull { it.id == modelKey }
            if (curated != null) {
                models.value.firstOrNull { it.tag == curated.tag }?.let { installed ->
                    val updatedName = settings.displayName.trim().ifBlank { installed.name }
                    val updatedPrompt = settings.systemPrompt.trim().ifBlank { installed.systemPrompt }
                    val updatedTemplate = settings.chatTemplate.ifBlank { installed.chatTemplate }
                    repository.saveModelAdvancedSettings(installed.id, settings)
                    repository.updateModelConfig(
                        installed.copy(
                            name = updatedName,
                            systemPrompt = updatedPrompt,
                            chatTemplate = updatedTemplate
                        )
                    )
                }
            }
        }
    }

    fun pullCustomGgufUrl(url: String) {
        viewModelScope.launch {
            repository.enqueueCustomUrlDownload(url)
                .onSuccess { msg -> _events.emit(msg) }
                .onFailure { err -> _events.emit(err.message ?: "Invalid GGUF URL") }
        }
    }

    fun pauseDownload(id: String) {
        viewModelScope.launch { repository.pauseDownload(id); _events.emit("Download paused") }
    }

    fun resumeDownload(id: String) {
        viewModelScope.launch { repository.resumeDownload(id); _events.emit("Download resumed") }
    }

    fun pauseAllDownloads() {
        viewModelScope.launch { repository.pauseAllDownloads(); _events.emit("All downloads paused") }
    }

    fun resumeAllDownloads() {
        viewModelScope.launch { repository.resumeAllDownloads(); _events.emit("Resumed download queue") }
    }

    fun cancelDownloadItem(id: String) {
        viewModelScope.launch {
            if (pendingAutoLoadModelId == id) pendingAutoLoadModelId = null
            repository.cancelDownloadItem(id)
        }
    }

    fun moveDownloadUp(id: String) {
        viewModelScope.launch { repository.moveDownloadUp(id) }
    }

    fun moveDownloadDown(id: String) {
        viewModelScope.launch { repository.moveDownloadDown(id) }
    }

    fun clearCompletedDownloads() {
        viewModelScope.launch { repository.clearCompletedDownloads() }
    }

    fun loadLocalModel(model: LocalModelEntity) {
        viewModelScope.launch {
            val res = repository.selectLocalModel(model)
            syncActiveSessionToLocal(model)
            res.onSuccess { refreshHardwareInfo(); _events.emit("Loaded ${model.name} into memory") }
                .onFailure { err -> _events.emit(err.message ?: "Could not load ${model.name}") }
        }
    }

    fun unloadLocalModel() {
        viewModelScope.launch { repository.unloadLocalModel(); refreshHardwareInfo(); _events.emit("Model unloaded from RAM") }
    }

    fun deleteLocalModel(model: LocalModelEntity) {
        viewModelScope.launch { repository.deleteModel(model); refreshHardwareInfo(); _events.emit("Removed ${model.name}") }
    }

    fun updateModelConfig(updated: LocalModelEntity) {
        viewModelScope.launch {
            repository.updateModelConfig(updated)
            if (activeLocalModel.value?.id == updated.id && !preferences.value.useRemoteOllama) syncActiveSessionToLocal(updated)
            _events.emit("Updated Modelfile config for ${updated.name}")
        }
    }

    fun runBenchmark(model: LocalModelEntity) {
        if (_isGenerating.value || _benchmarkState.value is BenchmarkState.Running) return
        viewModelScope.launch {
            refreshHardwareInfo()
            val (threads, reason) = DeviceTelemetry.resolveEffectiveThreads(
                model.threads, preferences.value.lowPowerMode, preferences.value.autoThrottleThermal, _hardwareInfo.value.batteryTempC
            )
            if (reason != null) _events.emit("Benchmark using $reason")
            _benchmarkState.value = BenchmarkState.Running(model.name)
            repository.benchmarkModel(model, threads)
                .onSuccess { _benchmarkState.value = BenchmarkState.Completed(it); refreshHardwareInfo() }
                .onFailure { _benchmarkState.value = BenchmarkState.Failed(it.message ?: "Benchmark failed") }
        }
    }

    fun refreshOllamaModels(baseUrl: String) {
        viewModelScope.launch {
            _ollamaState.value = OllamaConnectionState.Connecting
            repository.fetchOllamaModels(baseUrl)
                .onSuccess { list ->
                    _ollamaState.value = OllamaConnectionState.Connected(list)
                    repository.saveOllamaConfig(baseUrl, preferences.value.useRemoteOllama, preferences.value.activeOllamaModel.ifBlank { list.firstOrNull()?.name.orEmpty() })
                }
                .onFailure { err -> _ollamaState.value = OllamaConnectionState.Error(err.message ?: "Unable to reach Ollama server at $baseUrl") }
        }
    }

    fun selectOllamaModel(baseUrl: String, modelName: String) {
        viewModelScope.launch {
            repository.saveOllamaConfig(baseUrl, true, modelName)
            _selectedImageUri.value = null
            activeSession.value?.let { s ->
                repository.syncSessionModel(s.id, null, "$modelName (LAN)", true, s.systemPrompt)
            }
            _events.emit("Switched to Ollama LAN model: $modelName")
        }
    }

    fun switchToLocalMode() {
        viewModelScope.launch {
            repository.setUseRemoteOllama(false)
            activeLocalModel.value?.let { model ->
                syncActiveSessionToLocal(model)
                if (engineLoadState.value !is EngineLoadState.Loaded) repository.loadModelIntoMemory(model)
            }
        }
    }

    fun createNewChat() {
        viewModelScope.launch {
            val prefs = preferences.value
            val localModel = activeLocalModel.value
            val isRemote = prefs.useRemoteOllama && prefs.activeOllamaModel.isNotBlank()
            val modelName = if (isRemote) "${prefs.activeOllamaModel} (LAN)" else localModel?.name ?: "No Model"
            repository.createSession(if (isRemote) null else localModel?.id, modelName, isRemote, localModel?.systemPrompt ?: LocalModelEntity.DEFAULT_SYSTEM_PROMPT)
        }
    }

    fun selectSession(sessionId: String) {
        viewModelScope.launch {
            _selectedImageUri.value = null
            restoreSessionModelBinding(sessionId, sessions.value, models.value, repository)
        }
    }

    fun renameSession(sessionId: String, title: String) {
        val clean = title.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch { repository.updateSessionTitle(sessionId, clean); _events.emit("Renamed chat") }
    }

    fun togglePinSession(session: ChatSessionEntity) {
        viewModelScope.launch { repository.setSessionPinned(session.id, !session.isPinned) }
    }

    fun toggleArchiveSession(session: ChatSessionEntity) {
        viewModelScope.launch {
            val next = !session.isArchived
            repository.setSessionArchived(session.id, next)
            _events.emit(if (next) "Chat archived" else "Chat restored")
        }
    }

    fun deleteSession(sessionId: String) {
        viewModelScope.launch {
            val wasActive = activeSession.value?.id == sessionId
            repository.deleteSession(sessionId)
            if (wasActive) repository.setActiveSessionId(sessions.value.firstOrNull { it.id != sessionId && !it.isArchived }?.id)
        }
    }

    fun clearCurrentChat() {
        val current = activeSession.value ?: return
        viewModelScope.launch { repository.clearSessionMessages(current.id); _events.emit("Cleared conversation") }
    }

    fun exportActiveSessionMarkdown(uri: Uri) {
        val session = activeSession.value ?: return
        viewModelScope.launch {
            writeSessionMarkdownToUri(getApplication(), repository, session, uri)
                .onSuccess { _events.emit(it) }
                .onFailure { _events.emit(it.message ?: "Export failed") }
        }
    }

    fun exportAllBackupJson(uri: Uri) {
        viewModelScope.launch {
            writeFullBackupToUri(getApplication(), repository, uri)
                .onSuccess { _events.emit(it) }
                .onFailure { _events.emit(it.message ?: "Backup failed") }
        }
    }

    fun importBackupJson(uri: Uri) {
        viewModelScope.launch {
            importFullBackupFromUri(getApplication(), repository, uri)
                .onSuccess { _events.emit(it) }
                .onFailure { _events.emit(it.message ?: "Invalid backup file") }
        }
    }

    fun sendMessage(rawInput: String, imageUri: Uri? = _selectedImageUri.value) {
        val trimmed = rawInput.trim()
        if ((trimmed.isEmpty() && imageUri == null) || _isGenerating.value) return
        if (trimmed.startsWith("/")) { handleSlashCommand(trimmed); return }

        val prefs = preferences.value
        val useRemote = prefs.useRemoteOllama && prefs.activeOllamaModel.isNotBlank()
        val localModel = activeLocalModel.value
        if (!useRemote && localModel == null) { _events.tryEmit("Import or pull a GGUF model first in the Models tab."); return }
        if (imageUri != null && (useRemote || localModel?.mmprojUriOrPath.isNullOrBlank())) {
            _events.tryEmit("Attach an mmproj.gguf to your local model before sending images."); return
        }

        val promptBody = trimmed.ifEmpty { "Describe this image." }
        val storedUserText = if (imageUri != null) "[Image attached]\n$promptBody" else promptBody
        _selectedImageUri.value = null

        generationJob = viewModelScope.launch {
            val session = activeSession.value ?: repository.createSession(
                if (useRemote) null else localModel?.id,
                if (useRemote) "${prefs.activeOllamaModel} (LAN)" else localModel?.name ?: "Local GGUF",
                useRemote, localModel?.systemPrompt ?: LocalModelEntity.DEFAULT_SYSTEM_PROMPT
            )
            val existingMessages = repository.getMessages(session.id)
            val userMsg = ChatMessageEntity(UUID.randomUUID().toString(), session.id, MessageRole.USER.name, storedUserText)
            repository.saveMessage(userMsg)
            if (existingMessages.isEmpty() || session.title == "New Chat") {
                repository.updateSessionTitle(session.id, promptBody.lineSequence().firstOrNull()?.take(42).orEmpty().ifBlank { "Image Chat" })
            }
            runInference(session, existingMessages + userMsg, useRemote, localModel, prefs, listOfNotNull(imageUri))
        }
    }

    fun regenerateLastResponse() {
        if (_isGenerating.value) return
        val session = activeSession.value ?: return
        val currentMessages = messages.value
        val lastUserIdx = currentMessages.indexOfLast { it.role == MessageRole.USER.name }
        if (lastUserIdx < 0) return

        val prefs = preferences.value
        val useRemote = prefs.useRemoteOllama && prefs.activeOllamaModel.isNotBlank()
        val localModel = activeLocalModel.value
        if (!useRemote && localModel == null) { _events.tryEmit("Select a model before regenerating."); return }

        generationJob = viewModelScope.launch {
            val lastAssistant = currentMessages.subList(lastUserIdx + 1, currentMessages.size)
                .lastOrNull { it.role == MessageRole.ASSISTANT.name }
            val groupId = lastAssistant?.branchGroupId?.ifBlank { null } ?: UUID.randomUUID().toString()
            if (lastAssistant != null && lastAssistant.branchGroupId.isBlank()) {
                repository.setBranchGroupId(lastAssistant.id, groupId)
            }
            val allInSession = repository.getAllMessagesForSession(session.id)
            val nextIdx = (allInSession.filter { it.branchGroupId == groupId }.maxOfOrNull { it.branchIndex } ?: -1) + 1
            repository.deactivateBranchGroup(session.id, groupId)
            val historyUpToUser = currentMessages.subList(0, lastUserIdx + 1)
            runInference(session, historyUpToUser, useRemote, localModel, prefs, emptyList(), groupId, nextIdx)
        }
    }

    fun switchBranch(groupId: String, targetMessageId: String) {
        val session = activeSession.value ?: return
        viewModelScope.launch {
            repository.deactivateBranchGroup(session.id, groupId)
            repository.activateBranchMessage(targetMessageId)
        }
    }

    fun continueLastResponse() {
        if (_isGenerating.value) return
        val session = activeSession.value ?: return
        val lastAssistant = messages.value.lastOrNull { it.role == MessageRole.ASSISTANT.name } ?: return
        val prefs = preferences.value
        val useRemote = prefs.useRemoteOllama && prefs.activeOllamaModel.isNotBlank()
        val localModel = activeLocalModel.value
        if (!useRemote && localModel == null) { _events.tryEmit("Select a model before continuing."); return }

        val continuePrompt = ChatMessageEntity(
            id = "continue_prompt",
            sessionId = session.id,
            role = MessageRole.USER.name,
            content = "Continue your previous response seamlessly from right where you left off. Do not repeat what you already wrote."
        )
        generationJob = viewModelScope.launch {
            runInference(session, messages.value + continuePrompt, useRemote, localModel, prefs, emptyList(), extendTarget = lastAssistant)
        }
    }

    fun editUserMessage(message: ChatMessageEntity, newContent: String, resend: Boolean) {
        if (_isGenerating.value && resend) return
        val session = activeSession.value ?: return
        val prefs = preferences.value
        val useRemote = prefs.useRemoteOllama && prefs.activeOllamaModel.isNotBlank()
        val localModel = activeLocalModel.value
        if (resend && !useRemote && localModel == null) { _events.tryEmit("Select a model before resending."); return }
        generationJob = viewModelScope.launch {
            val history = applyEditedUserMessage(repository, session, message, newContent, resend)
            if (history != null) runInference(session, history, useRemote, localModel, prefs, emptyList())
            else _events.emit("Message updated")
        }
    }

    fun stopGeneration() {
        viewModelScope.launch {
            if (preferences.value.useRemoteOllama) repository.stopOllamaGeneration() else repository.stopLocalGeneration()
        }
    }

    fun setThemeMode(mode: ThemeMode) { viewModelScope.launch { repository.setThemeMode(mode) } }
    fun setDefaultThreads(threads: Int) { viewModelScope.launch { repository.setDefaultThreads(threads) } }
    fun setMemoryTurnLimit(limit: Int) { viewModelScope.launch { repository.setMemoryTurnLimit(limit) } }
    fun setKvCachePersistence(enabled: Boolean) { viewModelScope.launch { repository.setKvCachePersistence(enabled) } }
    fun setLowPowerMode(enabled: Boolean) { viewModelScope.launch { repository.setLowPowerMode(enabled) } }
    fun setAutoThrottleThermal(enabled: Boolean) { viewModelScope.launch { repository.setAutoThrottleThermal(enabled) } }

    private suspend fun syncActiveSessionToLocal(model: LocalModelEntity) {
        activeSession.value?.let { s -> repository.syncSessionModel(s.id, model.id, model.name, false, model.systemPrompt) }
    }

    private suspend fun runInference(
        session: ChatSessionEntity,
        history: List<ChatMessageEntity>,
        useRemote: Boolean,
        localModel: LocalModelEntity?,
        prefs: UserPreferences,
        imageUris: List<Uri>,
        branchGroupId: String = "",
        branchIndex: Int = 0,
        extendTarget: ChatMessageEntity? = null
    ) {
        refreshHardwareInfo()
        val (effectiveThreads, throttleNotice) = if (!useRemote && localModel != null) {
            DeviceTelemetry.resolveEffectiveThreads(localModel.threads, prefs.lowPowerMode, prefs.autoThrottleThermal, _hardwareInfo.value.batteryTempC)
        } else null to null
        if (throttleNotice != null) _events.tryEmit(throttleNotice)

        _isGenerating.value = true
        _streamingContent.value = extendTarget?.content.orEmpty()
        _liveTokensPerSec.value = 0.0
        _liveTokenCount.value = 0

        val stream = buildInferenceStream(repository, session, history, useRemote, localModel, prefs, imageUris, effectiveThreads)
        try {
            collectInferenceStream(
                stream, session.id, repository,
                onProgress = { text, tokens, tps -> _streamingContent.value = text; _liveTokenCount.value = tokens; _liveTokensPerSec.value = tps },
                onErrorEvent = { msg -> _events.emit(msg) },
                branchGroupId = branchGroupId, branchIndex = branchIndex, extendTarget = extendTarget
            )
        } finally {
            _isGenerating.value = false
            _streamingContent.value = ""
            refreshHardwareInfo()
        }
    }

    private fun handleSlashCommand(command: String) {
        viewModelScope.launch {
            refreshHardwareInfo()
            executeSlashCommand(
                command, repository, activeSession.value, activeLocalModel.value,
                preferences.value.useRemoteOllama, (engineLoadState.value as? EngineLoadState.Loaded)?.modelName,
                _hardwareInfo.value, ::clearCurrentChat, ::unloadLocalModel
            ) { msg -> _events.emit(msg) }
        }
    }

    override fun onCleared() {
        super.onCleared()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch { repository.unloadLocalModel() }
    }
}
