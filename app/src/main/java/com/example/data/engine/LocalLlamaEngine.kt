package com.example.data.engine

import android.content.ContentResolver
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.example.data.local.ChatMessageEntity
import com.example.data.local.ChatTemplateType
import com.example.data.local.LocalModelEntity
import com.example.data.local.ModelSourceType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.nehuatl.llamacpp.LlamaAndroid
import java.io.File

sealed interface EngineLoadState {
    data object Unloaded : EngineLoadState
    data class Loading(val modelName: String) : EngineLoadState
    data class Loaded(val modelId: String, val modelName: String, val contextId: Int) : EngineLoadState
    data class Error(val message: String) : EngineLoadState
}

sealed interface GenerationChunk {
    data class Token(val text: String, val totalTokens: Int, val tokensPerSec: Double) : GenerationChunk
    data class Completed(val fullText: String, val totalTokens: Int, val durationMs: Long, val tokensPerSec: Double) : GenerationChunk
    data class Failed(val message: String) : GenerationChunk
}

class LocalLlamaEngine(
    private val contentResolver: ContentResolver
) {
    private val llama = LlamaAndroid(contentResolver)
    private val mutex = Mutex()

    private var activeContextId: Int? = null
    private var activeModelFd: ParcelFileDescriptor? = null
    private var activeMmprojFd: ParcelFileDescriptor? = null
    private var activeLoadedModel: LocalModelEntity? = null

    @Volatile
    private var tokenSink: ((String) -> Unit)? = null

    private val _loadState = MutableStateFlow<EngineLoadState>(EngineLoadState.Unloaded)
    val loadState: StateFlow<EngineLoadState> = _loadState.asStateFlow()

    suspend fun loadModel(model: LocalModelEntity): Result<Int> = withContext(Dispatchers.IO) {
        mutex.withLock {
            try {
                // Skip reload if same model is already loaded with matching context length
                val current = activeLoadedModel
                val currentId = activeContextId
                if (current != null && currentId != null &&
                    current.id == model.id &&
                    current.contextLength == model.contextLength &&
                    current.threads == model.threads &&
                    current.mmprojUriOrPath == model.mmprojUriOrPath
                ) {
                    return@withContext Result.success(currentId)
                }

                releaseInternal()
                _loadState.value = EngineLoadState.Loading(model.name)

                val uri = resolveUri(model)
                val pfd = try {
                    contentResolver.openFileDescriptor(uri, "r")
                } catch (_: SecurityException) {
                    throw IllegalStateException("File permission expired for ${model.name}. Please re-import the .gguf file.")
                } ?: throw IllegalStateException("Cannot open GGUF file descriptor. Please re-import the model.")

                if (!llama.isGGUF(uri)) {
                    pfd.close()
                    throw IllegalArgumentException("Selected file is not a valid GGUF model.")
                }

                var mmprojPfd: ParcelFileDescriptor? = null
                if (!model.mmprojUriOrPath.isNullOrBlank()) {
                    val mmUri = if (model.mmprojUriOrPath.startsWith("content://") || model.mmprojUriOrPath.startsWith("file://")) {
                        Uri.parse(model.mmprojUriOrPath)
                    } else {
                        Uri.fromFile(File(model.mmprojUriOrPath))
                    }
                    mmprojPfd = try {
                        contentResolver.openFileDescriptor(mmUri, "r")
                    } catch (_: SecurityException) {
                        pfd.close()
                        throw IllegalStateException("Vision mmproj permission expired. Please re-attach mmproj.gguf.")
                    } ?: run {
                        pfd.close()
                        throw IllegalStateException("Cannot open vision mmproj.gguf file.")
                    }
                }

                val params = mutableMapOf<String, Any>(
                    "model" to uri.toString(),
                    "model_fd" to pfd.fd,
                    "n_ctx" to model.contextLength.coerceIn(512, 8192),
                    "n_batch" to 512,
                    "n_threads" to model.threads.coerceIn(1, 12),
                    "n_gpu_layers" to 0,
                    "use_mmap" to true,
                    "use_mlock" to false,
                    "embedding" to false
                )
                if (mmprojPfd != null) {
                    params["mmproj_fd"] = mmprojPfd.fd
                }

                val result = llama.startEngine(params) { token ->
                    tokenSink?.invoke(token)
                }

                val errorMsg = result?.get("error") as? String
                val contextId = result?.get("contextId") as? Int
                if (errorMsg != null || contextId == null) {
                    pfd.close()
                    mmprojPfd?.close()
                    val msg = errorMsg ?: "Failed to initialize llama.cpp context"
                    _loadState.value = EngineLoadState.Error(msg)
                    return@withContext Result.failure(IllegalStateException(msg))
                }

                activeModelFd = pfd
                activeMmprojFd = mmprojPfd
                activeContextId = contextId
                activeLoadedModel = model
                _loadState.value = EngineLoadState.Loaded(model.id, model.name, contextId)
                Result.success(contextId)
            } catch (t: Throwable) {
                releaseInternal()
                val msg = t.message ?: "Failed to load GGUF model"
                _loadState.value = EngineLoadState.Error(msg)
                Result.failure(t)
            }
        }
    }

    fun generateStream(
        model: LocalModelEntity,
        systemPrompt: String,
        history: List<ChatMessageEntity>,
        pastPromptLimit: Int,
        imageUris: List<Uri> = emptyList()
    ): Flow<GenerationChunk> = channelFlow {
        if (imageUris.isNotEmpty() && model.mmprojUriOrPath.isNullOrBlank()) {
            send(GenerationChunk.Failed("Attach a vision mmproj.gguf to this model before sending images."))
            return@channelFlow
        }

        val current = activeLoadedModel
        val contextId = activeContextId
        val needsReload = contextId == null ||
            current == null ||
            current.id != model.id ||
            current.contextLength != model.contextLength ||
            current.threads != model.threads ||
            current.mmprojUriOrPath != model.mmprojUriOrPath

        if (needsReload) {
            val loaded = loadModel(model)
            if (loaded.isFailure) {
                send(GenerationChunk.Failed(loaded.exceptionOrNull()?.message ?: "Model failed to load"))
                return@channelFlow
            }
        }

        val ctxId = activeContextId
        if (ctxId == null) {
            send(GenerationChunk.Failed("Engine context is unavailable"))
            return@channelFlow
        }

        withContext(Dispatchers.IO) {
            mutex.withLock {
                val templateType = runCatching {
                    ChatTemplateType.valueOf(model.chatTemplate)
                }.getOrDefault(ChatTemplateType.AUTO)

                val trimmedHistory = PromptFormatter.trimHistory(
                    history = history,
                    systemPrompt = systemPrompt,
                    pastPromptLimit = pastPromptLimit,
                    contextLength = model.contextLength,
                    maxPredictTokens = model.maxTokens
                )
                val formattedPrompt = buildPrompt(ctxId, templateType, model.architecture, systemPrompt, trimmedHistory)
                val stopWords = PromptFormatter.defaultStopTokens(templateType, model.architecture)

                val startedAt = System.currentTimeMillis()
                var tokenCount = 0
                val buffer = StringBuilder()

                tokenSink = { token ->
                    if (token.isNotEmpty()) {
                        tokenCount += 1
                        buffer.append(token)
                        val elapsedSec = ((System.currentTimeMillis() - startedAt).coerceAtLeast(1L)) / 1000.0
                        val tps = tokenCount / elapsedSec
                        trySend(GenerationChunk.Token(token, tokenCount, tps))
                    }
                }

                val imagePfds = mutableListOf<ParcelFileDescriptor>()
                try {
                    imageUris.forEach { imgUri ->
                        contentResolver.openFileDescriptor(imgUri, "r")?.let { imagePfds.add(it) }
                    }

                    val completionParams = mutableMapOf<String, Any>(
                        "prompt" to formattedPrompt,
                        "temperature" to model.temperature,
                        "top_k" to model.topK,
                        "top_p" to model.topP,
                        "penalty_repeat" to model.repeatPenalty,
                        "n_threads" to model.threads.coerceIn(1, 12),
                        "n_predict" to model.maxTokens.coerceIn(64, 4096),
                        "stop" to stopWords,
                        "emit_partial_completion" to true
                    )
                    if (imagePfds.isNotEmpty()) {
                        completionParams["image_fds"] = imagePfds.map { it.fd }
                    }

                    val result = llama.launchCompletion(ctxId, completionParams)
                    val durationMs = (System.currentTimeMillis() - startedAt).coerceAtLeast(1L)
                    val errorMsg = result?.get("error") as? String
                    if (errorMsg != null) {
                        send(GenerationChunk.Failed(errorMsg))
                    } else {
                        val finalText = (result?.get("text") as? String)?.takeIf { it.isNotBlank() }
                            ?: buffer.toString()
                        val cleaned = cleanStopArtifacts(finalText, stopWords)
                        val finalTps = if (tokenCount > 0) tokenCount / (durationMs / 1000.0) else 0.0
                        send(GenerationChunk.Completed(cleaned, tokenCount, durationMs, finalTps))
                    }
                } catch (t: Throwable) {
                    send(GenerationChunk.Failed(t.message ?: "Inference failed"))
                } finally {
                    tokenSink = null
                    imagePfds.forEach { pfd -> runCatching { pfd.close() } }
                }
            }
        }
    }

    suspend fun stopGeneration() = withContext(Dispatchers.IO) {
        val ctxId = activeContextId ?: return@withContext
        runCatching {
            llama.stopCompletion(ctxId)
        }
    }

    suspend fun unloadModel() = withContext(Dispatchers.IO) {
        mutex.withLock {
            releaseInternal()
            _loadState.value = EngineLoadState.Unloaded
        }
    }

    private suspend fun buildPrompt(
        ctxId: Int,
        templateType: ChatTemplateType,
        architecture: String,
        systemPrompt: String,
        history: List<ChatMessageEntity>
    ): String {
        if (templateType == ChatTemplateType.AUTO) {
            val formattedByGguf = runCatching {
                val messages = PromptFormatter.buildOpenAiMessages(systemPrompt, history)
                llama.getFormattedChat(ctxId, messages, "").firstOrNull()
            }.getOrNull()

            if (!formattedByGguf.isNullOrBlank()) {
                return formattedByGguf
            }
        }
        return PromptFormatter.formatFallbackPrompt(templateType, architecture, systemPrompt, history)
    }

    private fun cleanStopArtifacts(text: String, stopWords: List<String>): String {
        var result = text
        stopWords.forEach { stop ->
            if (result.endsWith(stop)) {
                result = result.removeSuffix(stop)
            }
        }
        return result.trim()
    }

    private fun resolveUri(model: LocalModelEntity): Uri {
        return if (model.sourceType == ModelSourceType.DOWNLOADED_FILE.name) {
            Uri.fromFile(File(model.uriOrPath))
        } else {
            Uri.parse(model.uriOrPath)
        }
    }

    private fun releaseInternal() {
        tokenSink = null
        activeContextId?.let { id ->
            runCatching { llama.releaseContext(id) }
        }
        activeContextId = null
        activeLoadedModel = null
        runCatching { activeModelFd?.close() }
        activeModelFd = null
        runCatching { activeMmprojFd?.close() }
        activeMmprojFd = null
    }
}
