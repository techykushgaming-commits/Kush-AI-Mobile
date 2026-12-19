package com.example.ui.viewmodel

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.download.CuratedGgufModel
import com.example.data.download.DownloadState
import com.example.data.engine.EngineLoadState
import com.example.data.local.ChatMessageEntity
import com.example.data.local.ChatSessionEntity
import com.example.data.local.LocalModelEntity
import com.example.data.local.MessageRole
import com.example.data.preferences.ThemeMode
import com.example.data.preferences.UserPreferences
import com.example.data.repository.KushRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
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
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.UUID

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class KushViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = KushRepository(application.applicationContext)

    val preferences: StateFlow<UserPreferences> = repository.preferences
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UserPreferences())

    val models: StateFlow<List<LocalModelEntity>> = repository.models
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val sessions: StateFlow<List<ChatSessionEntity>> = repository.sessions
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val engineLoadState: StateFlow<EngineLoadState> = repository.engineLoadState
    val downloadState: StateFlow<DownloadState> = repository.downloadState
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), DownloadState.Idle)

    val activeLocalModel: StateFlow<LocalModelEntity?> = combine(models, preferences) { list, prefs ->
        list.firstOrNull { it.id == prefs.activeLocalModelId } ?: list.firstOrNull()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val activeSession: StateFlow<ChatSessionEntity?> = combine(sessions, preferences) { list, prefs ->
        list.firstOrNull { it.id == prefs.activeSessionId } ?: list.firstOrNull()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val messages: StateFlow<List<ChatMessageEntity>> = activeSession
        .flatMapLatest { session ->
            if (session == null) flowOf(emptyList())
            else repository.observeMessages(session.id)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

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

    init {
        viewModelScope.launch {
            repository.downloadState.collect { state ->
                when (state) {
                    is DownloadState.Completed -> {
                        repository.clearDownloadState()
                        _events.emit("Pulled ${state.modelName} ready for offline inference")
                        val ready = models.value.firstOrNull { it.id == state.modelId }
                        if (ready != null) {
                            loadLocalModel(ready)
                        } else {
                            pendingAutoLoadModelId = state.modelId
                        }
                    }
                    is DownloadState.Failed -> {
                        repository.clearDownloadState()
                        _events.emit(state.message)
                    }
                    else -> Unit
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
    }

    fun refreshHardwareInfo() {
        _hardwareInfo.value = readDeviceHardwareInfo(getApplication())
    }

    fun selectImageUri(uri: Uri?) {
        _selectedImageUri.value = uri
    }

    fun importGgufUri(uri: Uri) {
        viewModelScope.launch {
            val res = repository.importLocalGgufUri(uri, preferences.value.defaultThreads)
            res.onSuccess { model ->
                _events.emit("Imported ${model.name} (${model.quantization})")
                loadLocalModel(model)
            }.onFailure { err ->
                _events.emit(err.message ?: "Failed to import GGUF file")
            }
        }
    }

    fun attachMmproj(model: LocalModelEntity, uri: Uri) {
        viewModelScope.launch {
            val res = repository.attachMmprojToModel(model, uri)
            res.onSuccess { updated ->
                _events.emit("Attached vision mmproj to ${updated.name}")
                val loadedId = (engineLoadState.value as? EngineLoadState.Loaded)?.modelId
                if (loadedId == updated.id) {
                    repository.loadModelIntoMemory(updated)
                }
            }.onFailure { err ->
                _events.emit(err.message ?: "Failed to attach mmproj GGUF")
            }
        }
    }

    fun detachMmproj(model: LocalModelEntity) {
        viewModelScope.launch {
            val updated = repository.detachMmprojFromModel(model)
            _selectedImageUri.value = null
            _events.emit("Removed vision mmproj from ${updated.name}")
            val loadedId = (engineLoadState.value as? EngineLoadState.Loaded)?.modelId
            if (loadedId == updated.id) {
                repository.loadModelIntoMemory(updated)
            }
        }
    }

    fun pullCuratedModel(curated: CuratedGgufModel) {
        if (downloadState.value is DownloadState.Downloading) {
            _events.tryEmit("Another download is already running")
            return
        }
        repository.enqueueCuratedDownload(curated)
        _events.tryEmit("Queued resumable download: ${curated.name}")
    }

    fun pullCustomGgufUrl(url: String) {
        if (downloadState.value is DownloadState.Downloading) {
            _events.tryEmit("Another download is already running")
            return
        }
        repository.enqueueCustomUrlDownload(url)
            .onSuccess { _events.tryEmit("Queued resumable GGUF download") }
            .onFailure { err -> _events.tryEmit(err.message ?: "Invalid GGUF URL") }
    }

    fun cancelDownload() {
        repository.cancelDownload()
        pendingAutoLoadModelId = null
        _events.tryEmit("Download cancelled")
    }

    fun loadLocalModel(model: LocalModelEntity) {
        viewModelScope.launch {
            val res = repository.selectLocalModel(model)
            syncActiveSessionToLocal(model)
            res.onSuccess {
                refreshHardwareInfo()
                _events.emit("Loaded ${model.name} into memory")
            }.onFailure { err ->
                _events.emit(err.message ?: "Could not load ${model.name}")
            }
        }
    }

    fun unloadLocalModel() {
        viewModelScope.launch {
            repository.unloadLocalModel()
            refreshHardwareInfo()
            _events.emit("Model unloaded from RAM")
        }
    }

    fun deleteLocalModel(model: LocalModelEntity) {
        viewModelScope.launch {
            repository.deleteModel(model)
            refreshHardwareInfo()
            _events.emit("Removed ${model.name}")
        }
    }

    fun updateModelConfig(updated: LocalModelEntity) {
        viewModelScope.launch {
            repository.updateModelConfig(updated)
            if (activeLocalModel.value?.id == updated.id && !preferences.value.useRemoteOllama) {
                syncActiveSessionToLocal(updated)
            }
            _events.emit("Updated Modelfile config for ${updated.name}")
        }
    }

    fun refreshOllamaModels(baseUrl: String) {
        viewModelScope.launch {
            _ollamaState.value = OllamaConnectionState.Connecting
            val res = repository.fetchOllamaModels(baseUrl)
            res.onSuccess { list ->
                _ollamaState.value = OllamaConnectionState.Connected(list)
                repository.saveOllamaConfig(
                    baseUrl = baseUrl,
                    useRemote = preferences.value.useRemoteOllama,
                    modelName = preferences.value.activeOllamaModel.ifBlank { list.firstOrNull()?.name.orEmpty() }
                )
            }.onFailure { err ->
                _ollamaState.value = OllamaConnectionState.Error(
                    err.message ?: "Unable to reach Ollama server at $baseUrl"
                )
            }
        }
    }

    fun selectOllamaModel(baseUrl: String, modelName: String) {
        viewModelScope.launch {
            repository.saveOllamaConfig(baseUrl = baseUrl, useRemote = true, modelName = modelName)
            _selectedImageUri.value = null
            activeSession.value?.let { session ->
                repository.syncSessionModel(
                    sessionId = session.id,
                    modelId = null,
                    modelDisplayName = "$modelName (LAN)",
                    isRemoteOllama = true,
                    systemPrompt = session.systemPrompt
                )
            }
            _events.emit("Switched to Ollama LAN model: $modelName")
        }
    }

    fun switchToLocalMode() {
        viewModelScope.launch {
            repository.setUseRemoteOllama(false)
            activeLocalModel.value?.let { model ->
                syncActiveSessionToLocal(model)
                if (engineLoadState.value !is EngineLoadState.Loaded) {
                    repository.loadModelIntoMemory(model)
                }
            }
        }
    }

    fun createNewChat() {
        viewModelScope.launch {
            val prefs = preferences.value
            val localModel = activeLocalModel.value
            val isRemote = prefs.useRemoteOllama && prefs.activeOllamaModel.isNotBlank()
            val modelName = if (isRemote) "${prefs.activeOllamaModel} (LAN)" else localModel?.name ?: "No Model"
            val sysPrompt = localModel?.systemPrompt ?: LocalModelEntity.DEFAULT_SYSTEM_PROMPT
            repository.createSession(
                modelId = if (isRemote) null else localModel?.id,
                modelDisplayName = modelName,
                isRemoteOllama = isRemote,
                systemPrompt = sysPrompt
            )
        }
    }

    fun selectSession(sessionId: String) {
        viewModelScope.launch {
            _selectedImageUri.value = null
            restoreSessionModelBinding(sessionId, sessions.value, models.value, repository)
        }
    }

    fun deleteSession(sessionId: String) {
        viewModelScope.launch {
            val wasActive = activeSession.value?.id == sessionId
            repository.deleteSession(sessionId)
            if (wasActive) {
                val next = sessions.value.firstOrNull { it.id != sessionId }
                repository.setActiveSessionId(next?.id)
            }
        }
    }

    fun clearCurrentChat() {
        val current = activeSession.value ?: return
        viewModelScope.launch {
            repository.clearSessionMessages(current.id)
            _events.emit("Cleared conversation")
        }
    }

    fun sendMessage(rawInput: String, imageUri: Uri? = _selectedImageUri.value) {
        val trimmed = rawInput.trim()
        if ((trimmed.isEmpty() && imageUri == null) || _isGenerating.value) return

        if (trimmed.startsWith("/")) {
            handleSlashCommand(trimmed)
            return
        }

        val prefs = preferences.value
        val useRemote = prefs.useRemoteOllama && prefs.activeOllamaModel.isNotBlank()
        val localModel = activeLocalModel.value

        if (!useRemote && localModel == null) {
            _events.tryEmit("Import or pull a GGUF model first in the Models tab.")
            return
        }
        if (imageUri != null && (useRemote || localModel?.mmprojUriOrPath.isNullOrBlank())) {
            _events.tryEmit("Attach an mmproj.gguf to your local model before sending images.")
            return
        }

        val promptBody = trimmed.ifEmpty { "Describe this image." }
        val storedUserText = if (imageUri != null) "[Image attached]\n$promptBody" else promptBody
        _selectedImageUri.value = null

        generationJob = viewModelScope.launch {
            val session = activeSession.value ?: repository.createSession(
                modelId = if (useRemote) null else localModel?.id,
                modelDisplayName = if (useRemote) "${prefs.activeOllamaModel} (LAN)" else localModel?.name ?: "Local GGUF",
                isRemoteOllama = useRemote,
                systemPrompt = localModel?.systemPrompt ?: LocalModelEntity.DEFAULT_SYSTEM_PROMPT
            )

            val existingMessages = repository.getMessages(session.id)
            val userMsg = ChatMessageEntity(
                id = UUID.randomUUID().toString(),
                sessionId = session.id,
                role = MessageRole.USER.name,
                content = storedUserText
            )
            repository.saveMessage(userMsg)

            if (existingMessages.isEmpty() || session.title == "New Chat") {
                val cleanTitle = promptBody.lineSequence().firstOrNull()?.take(42).orEmpty().ifBlank { "Image Chat" }
                repository.updateSessionTitle(session.id, cleanTitle)
            }

            runInference(
                session = session,
                history = existingMessages + userMsg,
                useRemote = useRemote,
                localModel = localModel,
                prefs = prefs,
                imageUris = listOfNotNull(imageUri)
            )
        }
    }

    fun regenerateLastResponse() {
        if (_isGenerating.value) return
        val session = activeSession.value ?: return
        val currentMessages = messages.value
        val lastUserIndex = currentMessages.indexOfLast { it.role == MessageRole.USER.name }
        if (lastUserIndex < 0) return

        val prefs = preferences.value
        val useRemote = prefs.useRemoteOllama && prefs.activeOllamaModel.isNotBlank()
        val localModel = activeLocalModel.value
        if (!useRemote && localModel == null) {
            _events.tryEmit("Select a model before regenerating.")
            return
        }

        val staleIds = currentMessages.subList(lastUserIndex + 1, currentMessages.size).map { it.id }
        val historyUpToUser = currentMessages.subList(0, lastUserIndex + 1)
        generationJob = viewModelScope.launch {
            repository.deleteMessagesByIds(staleIds)
            runInference(session, historyUpToUser, useRemote, localModel, prefs, emptyList())
        }
    }

    fun stopGeneration() {
        viewModelScope.launch {
            if (preferences.value.useRemoteOllama) repository.stopOllamaGeneration()
            else repository.stopLocalGeneration()
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { repository.setThemeMode(mode) }
    }

    fun setDefaultThreads(threads: Int) {
        viewModelScope.launch { repository.setDefaultThreads(threads) }
    }

    fun setMemoryTurnLimit(limit: Int) {
        viewModelScope.launch { repository.setMemoryTurnLimit(limit) }
    }

    private suspend fun syncActiveSessionToLocal(model: LocalModelEntity) {
        activeSession.value?.let { session ->
            repository.syncSessionModel(
                sessionId = session.id,
                modelId = model.id,
                modelDisplayName = model.name,
                isRemoteOllama = false,
                systemPrompt = model.systemPrompt
            )
        }
    }

    private suspend fun runInference(
        session: ChatSessionEntity,
        history: List<ChatMessageEntity>,
        useRemote: Boolean,
        localModel: LocalModelEntity?,
        prefs: UserPreferences,
        imageUris: List<Uri>
    ) {
        _isGenerating.value = true
        _streamingContent.value = ""
        _liveTokensPerSec.value = 0.0
        _liveTokenCount.value = 0

        val stream = buildInferenceStream(repository, session, history, useRemote, localModel, prefs, imageUris)
        try {
            collectInferenceStream(
                stream = stream,
                sessionId = session.id,
                repository = repository,
                onProgress = { text, tokens, tps ->
                    _streamingContent.value = text
                    _liveTokenCount.value = tokens
                    _liveTokensPerSec.value = tps
                },
                onErrorEvent = { msg -> _events.emit(msg) }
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
                command = command,
                repository = repository,
                activeSession = activeSession.value,
                activeLocalModel = activeLocalModel.value,
                useRemoteOllama = preferences.value.useRemoteOllama,
                loadedModelName = (engineLoadState.value as? EngineLoadState.Loaded)?.modelName,
                hardwareInfo = _hardwareInfo.value,
                onClearChat = ::clearCurrentChat,
                onUnloadModel = ::unloadLocalModel,
                onEvent = { msg -> _events.emit(msg) }
            )
        }
    }

    override fun onCleared() {
        super.onCleared()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch { repository.unloadLocalModel() }
    }
}
