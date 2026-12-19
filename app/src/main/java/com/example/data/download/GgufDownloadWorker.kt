package com.example.data.download

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.data.engine.GgufInspector
import com.example.data.local.ChatTemplateType
import com.example.data.local.KushDatabase
import com.example.data.local.LocalModelEntity
import com.example.data.local.ModelSourceType
import com.example.data.preferences.UserPreferencesRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit

class GgufDownloadWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val modelId = inputData.getString(KEY_MODEL_ID) ?: return@withContext Result.failure()
        val modelName = inputData.getString(KEY_MODEL_NAME) ?: "GGUF Model"
        val modelTag = inputData.getString(KEY_MODEL_TAG) ?: ""
        val url = inputData.getString(KEY_URL) ?: return@withContext Result.failure()
        val fileName = inputData.getString(KEY_FILE_NAME) ?: "model.gguf"
        val archHint = inputData.getString(KEY_ARCH_HINT) ?: "unknown"
        val quantHint = inputData.getString(KEY_QUANT_HINT) ?: ""
        val paramHint = inputData.getString(KEY_PARAM_HINT) ?: ""
        val templateName = inputData.getString(KEY_TEMPLATE_NAME) ?: ChatTemplateType.AUTO.name

        val modelsDir = File(applicationContext.filesDir, "models").apply {
            if (!exists()) mkdirs()
        }
        val safeName = fileName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            .let { if (it.endsWith(".gguf", ignoreCase = true)) it else "$it.gguf" }
        val targetFile = File(modelsDir, safeName)
        val partFile = File(modelsDir, "$safeName.part")

        var downloaded = if (partFile.exists()) partFile.length() else 0L
        var totalBytes = 0L

        try {
            val reqBuilder = Request.Builder().url(url.trim()).get()
            if (downloaded > 0L) {
                reqBuilder.header("Range", "bytes=$downloaded-")
            }
            val call = client.newCall(reqBuilder.build())

            call.execute().use { response ->
                when (response.code) {
                    416 -> {
                        // Partial file may already be complete or server range mismatched; restart cleanly
                        if (partFile.exists() && partFile.length() > 0L) {
                            val check = GgufInspector.inspectFromFile(partFile)
                            if (!check.isValidGguf) {
                                partFile.delete()
                                return@withContext Result.retry()
                            }
                        } else {
                            partFile.delete()
                            return@withContext Result.retry()
                        }
                    }
                    in 200..299 -> {
                        val body = response.body ?: return@withContext failWith(
                            partFile = partFile,
                            deletePart = false,
                            message = "Empty response body"
                        )
                        val isResume = response.code == 206
                        if (!isResume && downloaded > 0L) {
                            // Server ignored Range header; restart from 0
                            downloaded = 0L
                        }
                        val contentLen = body.contentLength().coerceAtLeast(0L)
                        totalBytes = if (isResume && contentLen > 0L) {
                            downloaded + contentLen
                        } else {
                            parseTotalFromContentRange(response.header("Content-Range")) ?: contentLen
                        }

                        setProgress(
                            workDataOf(
                                KEY_MODEL_ID to modelId,
                                KEY_MODEL_NAME to modelName,
                                KEY_BYTES_DOWNLOADED to downloaded,
                                KEY_TOTAL_BYTES to totalBytes
                            )
                        )

                        var lastEmit = 0L
                        body.byteStream().use { input ->
                            FileOutputStream(partFile, isResume).use { output ->
                                val buffer = ByteArray(64 * 1024)
                                var bytesRead: Int
                                while (input.read(buffer).also { bytesRead = it } != -1) {
                                    if (isStopped) {
                                        return@withContext Result.retry()
                                    }
                                    output.write(buffer, 0, bytesRead)
                                    downloaded += bytesRead
                                    val now = System.currentTimeMillis()
                                    if (now - lastEmit > 200L) {
                                        lastEmit = now
                                        setProgress(
                                            workDataOf(
                                                KEY_MODEL_ID to modelId,
                                                KEY_MODEL_NAME to modelName,
                                                KEY_BYTES_DOWNLOADED to downloaded,
                                                KEY_TOTAL_BYTES to totalBytes
                                            )
                                        )
                                    }
                                }
                            }
                        }
                    }
                    in 500..599, 408, 429 -> {
                        return@withContext Result.retry()
                    }
                    else -> {
                        return@withContext failWith(
                            partFile = partFile,
                            deletePart = true,
                            message = "Download failed (HTTP ${response.code})"
                        )
                    }
                }
            }

            val meta = GgufInspector.inspectFromFile(partFile)
            if (!meta.isValidGguf) {
                return@withContext failWith(
                    partFile = partFile,
                    deletePart = true,
                    message = "Downloaded file is not a valid GGUF binary."
                )
            }

            if (targetFile.exists()) targetFile.delete()
            if (!partFile.renameTo(targetFile)) {
                partFile.copyTo(targetFile, overwrite = true)
                partFile.delete()
            }

            val db = KushDatabase.getInstance(applicationContext)
            val prefsRepo = UserPreferencesRepository(applicationContext)
            val prefs = prefsRepo.preferences.first()

            val displayName = modelName.ifBlank {
                meta.modelName.ifBlank { safeName.removeSuffix(".gguf") }
            }
            val resolvedArch = meta.architecture.takeIf { it != "unknown" } ?: archHint
            val resolvedQuant = quantHint.ifBlank { meta.quantization }
            val resolvedTag = modelTag.ifBlank {
                "${displayName.lowercase().replace(Regex("[^a-z0-9._-]+"), "-")}:${resolvedQuant.lowercase()}"
            }
            val resolvedParams = paramHint.ifBlank { GgufInspector.inferParameterCountFromName(safeName) }
            val resolvedTemplate = if (templateName != ChatTemplateType.AUTO.name) {
                templateName
            } else {
                inferTemplate(safeName, resolvedArch).name
            }

            val existing = db.modelDao().getModelByUriOrPath(targetFile.absolutePath)
            val entity = LocalModelEntity(
                id = existing?.id ?: UUID.randomUUID().toString(),
                name = displayName,
                tag = resolvedTag,
                sourceType = ModelSourceType.DOWNLOADED_FILE.name,
                uriOrPath = targetFile.absolutePath,
                sizeBytes = targetFile.length(),
                architecture = resolvedArch,
                quantization = resolvedQuant,
                parameterLabel = resolvedParams,
                chatTemplate = resolvedTemplate,
                contextLength = meta.contextLength.coerceIn(512, 4096),
                threads = prefs.defaultThreads
            )
            db.modelDao().upsertModel(entity)
            prefsRepo.setActiveLocalModelId(entity.id)
            prefsRepo.setUseRemoteOllama(false)

            Result.success(
                workDataOf(
                    KEY_MODEL_ID to entity.id,
                    KEY_MODEL_NAME to entity.name
                )
            )
        } catch (_: CancellationException) {
            // Keep .part file if paused/stopped by OS so next attempt resumes cleanly
            Result.failure(workDataOf(KEY_ERROR to "Download paused"))
        } catch (io: IOException) {
            // Transient network drop: keep .part and let WorkManager retry with Range resume
            if (runAttemptCount < 3) {
                Result.retry()
            } else {
                failWith(
                    partFile = partFile,
                    deletePart = false,
                    message = io.message ?: "Network interrupted (partial download saved for resume)"
                )
            }
        } catch (t: Throwable) {
            failWith(
                partFile = partFile,
                deletePart = false,
                message = t.message ?: "Download failed"
            )
        }
    }

    private fun failWith(partFile: File, deletePart: Boolean, message: String): Result {
        if (deletePart) partFile.delete()
        return Result.failure(workDataOf(KEY_ERROR to message))
    }

    private fun parseTotalFromContentRange(header: String?): Long? {
        if (header.isNullOrBlank()) return null
        return header.substringAfter('/').toLongOrNull()
    }

    private fun inferTemplate(name: String, arch: String): ChatTemplateType {
        val lower = "$name $arch".lowercase()
        return when {
            lower.contains("llama-3") || lower.contains("llama3") -> ChatTemplateType.LLAMA3
            lower.contains("gemma") -> ChatTemplateType.GEMMA
            lower.contains("phi-3") || lower.contains("phi3") -> ChatTemplateType.PHI3
            lower.contains("qwen") || lower.contains("smol") -> ChatTemplateType.CHATML
            lower.contains("tinyllama") || lower.contains("alpaca") -> ChatTemplateType.ALPACA
            else -> ChatTemplateType.AUTO
        }
    }

    companion object {
        const val UNIQUE_WORK_NAME = "kush_gguf_download"
        const val KEY_MODEL_ID = "model_id"
        const val KEY_MODEL_NAME = "model_name"
        const val KEY_MODEL_TAG = "model_tag"
        const val KEY_URL = "url"
        const val KEY_FILE_NAME = "file_name"
        const val KEY_ARCH_HINT = "arch_hint"
        const val KEY_QUANT_HINT = "quant_hint"
        const val KEY_PARAM_HINT = "param_hint"
        const val KEY_TEMPLATE_NAME = "template_name"
        const val KEY_BYTES_DOWNLOADED = "bytes_downloaded"
        const val KEY_TOTAL_BYTES = "total_bytes"
        const val KEY_ERROR = "error"

        fun buildInputData(
            modelId: String,
            modelName: String,
            modelTag: String,
            url: String,
            fileName: String,
            archHint: String,
            quantHint: String,
            paramHint: String,
            templateName: String
        ): Data = workDataOf(
            KEY_MODEL_ID to modelId,
            KEY_MODEL_NAME to modelName,
            KEY_MODEL_TAG to modelTag,
            KEY_URL to url,
            KEY_FILE_NAME to fileName,
            KEY_ARCH_HINT to archHint,
            KEY_QUANT_HINT to quantHint,
            KEY_PARAM_HINT to paramHint,
            KEY_TEMPLATE_NAME to templateName
        )
    }
}
