package com.example.data.engine

import android.content.ContentResolver
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.example.data.local.ChatMessageEntity
import com.example.data.local.ChatTemplateType
import com.example.data.local.LocalModelEntity
import com.example.data.local.ModelSourceType
import com.example.data.preferences.ModelAdvancedSettings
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

data class BenchmarkResult(
    val modelName: String,
    val threads: Int,
    val tokensGenerated: Int,
    val ttftMs: Long,
    val totalMs: Long,
    val tokensPerSec: Double
)

class LocalLlamaEngine(
    private val contentResolver: ContentResolver
) {
    private val llama = LlamaAndroid(contentResolver)
    private val mutex = Mutex()

    private var activeContextId: Int? = null
    private var activeLoadedModel: LocalModelEntity? = null
    private var activeKvSessionKey: String? = null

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

                val modelFd = pfd.detachFd()
                val mmprojFd = mmprojPfd?.detachFd()

                val params = mutableMapOf<String, Any>(
                    "model" to uri.toString(),
                    "model_fd" to modelFd,
                    "n_ctx" to model.contextLength.coerceIn(512, 8192),
                    "n_batch" to 512,
                    "n_threads" to model.threads.coerceIn(1, 12),
                    "n_gpu_layers" to 0,
                    "use_mmap" to true,
                    "use_mlock" to false,
                    "embedding" to false
                )
                if (mmprojFd != null) {
                    params["mmproj_fd"] = mmprojFd
                }

                // Ownership of detached FDs now belongs to native llama.cpp.
                val result = llama.startEngine(params) { token ->
                    tokenSink?.invoke(token)
                }

                val errorMsg = result?.get("error") as? String
                val contextId = result?.get("contextId") as? Int
                if (errorMsg != null || contextId == null) {
                    val msg = errorMsg ?: "Failed to initialize llama.cpp context"
                    _loadState.value = EngineLoadState.Error(msg)
                    return@withContext Result.failure(IllegalStateException(msg))
                }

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
        imageUris: List<Uri> = emptyList(),
        kvCacheFile: File? = null,
        threadOverride: Int? = null,
        advancedSettings: ModelAdvancedSettings? = null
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
                val formattedPrompt = buildPrompt(
                    ctxId = ctxId,
                    templateType = templateType,
                    architecture = model.architecture,
                    systemPrompt = systemPrompt,
                    history = trimmedHistory,
                    advancedSettings = advancedSettings
                )
                val customStops = advancedSettings?.stopWords?.filter { it.isNotBlank() }.orEmpty()
                val stopWords = (PromptFormatter.defaultStopTokens(templateType, model.architecture) + customStops).distinct()

                val effectiveThreads = (threadOverride ?: model.threads).coerceIn(1, 12)
                val sessionKey = kvCacheFile?.absolutePath
                if (sessionKey != null && activeKvSessionKey != sessionKey && kvCacheFile.exists() && kvCacheFile.length() > 0L) {
                    runCatching { llama.loadSession(ctxId, sessionKey).firstOrNull() }
                    activeKvSessionKey = sessionKey
                }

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

                val openedImagePfds = mutableListOf<ParcelFileDescriptor>()
                var imageFdsDetached = false
                try {
                    imageUris.forEach { imgUri ->
                        contentResolver.openFileDescriptor(imgUri, "r")?.let { openedImagePfds.add(it) }
                    }

                    val completionParams = mutableMapOf<String, Any>(
                        "prompt" to formattedPrompt,
                        "temperature" to model.temperature,
                        "top_k" to model.topK,
                        "top_p" to model.topP,
                        "penalty_repeat" to model.repeatPenalty,
                        "n_threads" to effectiveThreads,
                        "n_predict" to model.maxTokens.coerceIn(64, 4096),
                        "stop" to stopWords,
                        "emit_partial_completion" to true
                    )
                    if (openedImagePfds.isNotEmpty()) {
                        // Detach only after all image FDs open cleanly so native llama.cpp owns them.
                        completionParams["image_fds"] = openedImagePfds.map { it.detachFd() }
                        imageFdsDetached = true
                    }

                    val result = llama.launchCompletion(ctxId, completionParams)
                    val durationMs = (System.currentTimeMillis() - startedAt).coerceAtLeast(1L)
                    val errorMsg = result?.get("error") as? String
                    if (errorMsg != null) {
                        send(GenerationChunk.Failed(errorMsg))
                    } else {
                        if (sessionKey != null && kvCacheFile != null) {
                            runCatching {
                                kvCacheFile.parentFile?.mkdirs()
                                llama.saveSession(ctxId, sessionKey, model.contextLength.coerceIn(512, 8192)).firstOrNull()
                                activeKvSessionKey = sessionKey
                            }
                        }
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
                    if (!imageFdsDetached) {
                        openedImagePfds.forEach { pfd -> runCatching { pfd.close() } }
                    }
                }
            }
        }
    }

    suspend fun countTokens(text: String): Int = withContext(Dispatchers.IO) {
        if (text.isBlank()) return@withContext 0
        val ctxId = activeContextId ?: return@withContext PromptFormatter.estimateTokens(text)
        runCatching {
            val map = llama.tokenize(ctxId, text).firstOrNull()
            @Suppress("UNCHECKED_CAST")
            (map?.get("tokens") as? List<Any>)?.size
        }.getOrNull() ?: PromptFormatter.estimateTokens(text)
    }

    suspend fun benchmarkModel(model: LocalModelEntity, threadCount: Int): Result<BenchmarkResult> =
        withContext(Dispatchers.IO) {
            val loaded = loadModel(model)
            if (loaded.isFailure) {
                return@withContext Result.failure(loaded.exceptionOrNull() ?: IllegalStateException("Failed to load model"))
            }
            val ctxId = activeContextId ?: return@withContext Result.failure(IllegalStateException("Context unavailable"))
            mutex.withLock {
                val safeThreads = threadCount.coerceIn(1, 12)
                val benchPrompt = "Write a concise technical paragraph explaining how quantization reduces LLM memory usage on mobile devices."
                val startedAt = System.currentTimeMillis()
                var firstTokenAt = 0L
                var tokenCount = 0
                tokenSink = { token ->
                    if (token.isNotEmpty()) {
                        if (firstTokenAt == 0L) firstTokenAt = System.currentTimeMillis()
                        tokenCount += 1
                    }
                }
                try {
                    val result = llama.launchCompletion(
                        ctxId,
                        mapOf(
                            "prompt" to benchPrompt,
                            "temperature" to 0.0,
                            "n_threads" to safeThreads,
                            "n_predict" to 64,
                            "emit_partial_completion" to true
                        )
                    )
                    val err = result?.get("error") as? String
                    if (err != null) return@withLock Result.failure(IllegalStateException(err))
                    val totalMs = (System.currentTimeMillis() - startedAt).coerceAtLeast(1L)
                    val ttftMs = if (firstTokenAt > 0L) (firstTokenAt - startedAt).coerceAtLeast(1L) else totalMs
                    val genMs = (totalMs - ttftMs).coerceAtLeast(1L)
                    val genTps = if (tokenCount > 1) (tokenCount - 1) / (genMs / 1000.0) else tokenCount / (totalMs / 1000.0)
                    Result.success(
                        BenchmarkResult(
                            modelName = model.name,
                            threads = safeThreads,
                            tokensGenerated = tokenCount,
                            ttftMs = ttftMs,
                            totalMs = totalMs,
                            tokensPerSec = genTps
                        )
                    )
                } catch (t: Throwable) {
                    Result.failure(t)
                } finally {
                    tokenSink = null
                    activeKvSessionKey = null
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
        history: List<ChatMessageEntity>,
        advancedSettings: ModelAdvancedSettings? = null
    ): String {
        val addGen = advancedSettings?.addGenerationPrompt ?: true
        val addBos = advancedSettings?.addBos ?: false
        val addEos = advancedSettings?.addEos ?: false
        if (templateType == ChatTemplateType.AUTO && addGen && !addBos && !addEos) {
            val formattedByGguf = runCatching {
                val messages = PromptFormatter.buildOpenAiMessages(systemPrompt, history)
                llama.getFormattedChat(ctxId, messages, "").firstOrNull()
            }.getOrNull()

            if (!formattedByGguf.isNullOrBlank()) {
                return formattedByGguf
            }
        }
        return PromptFormatter.formatFallbackPrompt(
            templateType = templateType,
            architecture = architecture,
            systemPrompt = systemPrompt,
            history = history,
            addGenerationPrompt = addGen,
            addBos = addBos,
            addEos = addEos
        )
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
        activeKvSessionKey = null
    }
}
