package com.example.data.remote

import com.example.data.engine.GenerationChunk
import com.example.data.local.ChatMessageEntity
import com.example.data.local.MessageRole
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit

@Serializable
data class OllamaTagsResponse(
    val models: List<OllamaRemoteModel> = emptyList()
)

@Serializable
data class OllamaRemoteModel(
    val name: String,
    val size: Long = 0L,
    val details: OllamaModelDetails? = null
)

@Serializable
data class OllamaModelDetails(
    val family: String = "",
    val parameter_size: String = "",
    val quantization_level: String = ""
)

@Serializable
data class OllamaChatMessage(
    val role: String,
    val content: String
)

@Serializable
data class OllamaChatOptions(
    val temperature: Double = 0.7,
    val top_p: Double = 0.9,
    val top_k: Int = 40,
    val repeat_penalty: Double = 1.1,
    val num_ctx: Int = 2048
)

@Serializable
data class OllamaChatRequest(
    val model: String,
    val messages: List<OllamaChatMessage>,
    val stream: Boolean = true,
    val options: OllamaChatOptions? = null
)

@Serializable
data class OllamaStreamChunk(
    val message: OllamaChatMessage? = null,
    val done: Boolean = false,
    val eval_count: Int? = null,
    val eval_duration: Long? = null,
    val error: String? = null
)

class OllamaApiClient {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .build()

    @Volatile
    private var activeCall: okhttp3.Call? = null

    private fun normalizeBaseUrl(raw: String): String {
        val trimmed = raw.trim().trimEnd('/')
        if (trimmed.isBlank()) return ""
        return if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) trimmed else "http://$trimmed"
    }

    suspend fun fetchModels(baseUrl: String): Result<List<OllamaRemoteModel>> = withContext(Dispatchers.IO) {
        val cleanUrl = normalizeBaseUrl(baseUrl)
        if (cleanUrl.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Enter an Ollama server URL"))
        }
        return@withContext try {
            val request = Request.Builder()
                .url("$cleanUrl/api/tags")
                .get()
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext Result.failure(IllegalStateException("HTTP ${response.code}: ${response.message}"))
                }
                val body = response.body?.string().orEmpty()
                val parsed = json.decodeFromString<OllamaTagsResponse>(body)
                Result.success(parsed.models)
            }
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    fun streamChat(
        baseUrl: String,
        modelName: String,
        systemPrompt: String,
        history: List<ChatMessageEntity>,
        options: OllamaChatOptions = OllamaChatOptions()
    ): Flow<GenerationChunk> = channelFlow {
        withContext(Dispatchers.IO) {
            val cleanUrl = normalizeBaseUrl(baseUrl)
            if (cleanUrl.isBlank()) {
                send(GenerationChunk.Failed("Ollama server URL is empty"))
                return@withContext
            }
            val messages = buildList {
                if (systemPrompt.isNotBlank()) {
                    add(OllamaChatMessage("system", systemPrompt.trim()))
                }
                history.forEach { msg ->
                    val role = when (msg.role) {
                        MessageRole.USER.name -> "user"
                        MessageRole.ASSISTANT.name -> "assistant"
                        else -> "system"
                    }
                    if (msg.content.isNotBlank()) {
                        add(OllamaChatMessage(role, msg.content))
                    }
                }
            }

            val payload = json.encodeToString(
                OllamaChatRequest.serializer(),
                OllamaChatRequest(
                    model = modelName,
                    messages = messages,
                    stream = true,
                    options = options
                )
            )

            val request = Request.Builder()
                .url("$cleanUrl/api/chat")
                .post(payload.toRequestBody("application/json".toMediaType()))
                .build()

            val call = client.newCall(request)
            activeCall = call

            val startedAt = System.currentTimeMillis()
            val fullText = StringBuilder()
            var tokenCount = 0

            try {
                call.execute().use { response ->
                    if (!response.isSuccessful) {
                        send(GenerationChunk.Failed("Ollama error ${response.code}: ${response.message}"))
                        return@withContext
                    }
                    val stream = response.body?.byteStream()
                    if (stream == null) {
                        send(GenerationChunk.Failed("Empty response from Ollama server"))
                        return@withContext
                    }

                    BufferedReader(InputStreamReader(stream)).use { reader ->
                        var line: String?
                        while (reader.readLine().also { line = it } != null) {
                            val trimmed = line?.trim().orEmpty()
                            if (trimmed.isEmpty()) continue
                            val chunk = runCatching {
                                json.decodeFromString<OllamaStreamChunk>(trimmed)
                            }.getOrNull() ?: continue

                            if (chunk.error != null) {
                                send(GenerationChunk.Failed(chunk.error))
                                return@withContext
                            }

                            val delta = chunk.message?.content.orEmpty()
                            if (delta.isNotEmpty()) {
                                fullText.append(delta)
                                tokenCount += 1
                                val elapsedSec = ((System.currentTimeMillis() - startedAt).coerceAtLeast(1L)) / 1000.0
                                send(GenerationChunk.Token(delta, tokenCount, tokenCount / elapsedSec))
                            }

                            if (chunk.done) {
                                val durationMs = (System.currentTimeMillis() - startedAt).coerceAtLeast(1L)
                                val evalCount = chunk.eval_count ?: tokenCount
                                val evalDurSec = chunk.eval_duration?.let { it / 1_000_000_000.0 }
                                    ?: (durationMs / 1000.0)
                                val tps = if (evalDurSec > 0) evalCount / evalDurSec else 0.0
                                send(GenerationChunk.Completed(fullText.toString(), evalCount, durationMs, tps))
                                return@withContext
                            }
                        }
                    }

                    val durationMs = (System.currentTimeMillis() - startedAt).coerceAtLeast(1L)
                    val tps = tokenCount / (durationMs / 1000.0)
                    send(GenerationChunk.Completed(fullText.toString(), tokenCount, durationMs, tps))
                }
            } catch (t: Throwable) {
                if (call.isCanceled()) {
                    val durationMs = (System.currentTimeMillis() - startedAt).coerceAtLeast(1L)
                    val tps = if (tokenCount > 0) tokenCount / (durationMs / 1000.0) else 0.0
                    send(GenerationChunk.Completed(fullText.toString(), tokenCount, durationMs, tps))
                } else {
                    send(GenerationChunk.Failed(t.message ?: "Failed to connect to Ollama"))
                }
            } finally {
                activeCall = null
            }
        }
    }

    fun cancelActiveStream() {
        activeCall?.cancel()
    }
}
