package com.example.data.download

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.example.data.local.ChatTemplateType
import com.example.data.local.DownloadQueueDao
import com.example.data.local.DownloadQueueEntity
import com.example.data.local.DownloadStatus
import com.example.data.preferences.ModelAdvancedSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit

data class ProjectionModelOption(
    val fileName: String,
    val sizeLabel: String,
    val downloadUrl: String
)

data class CuratedGgufModel(
    val id: String,
    val name: String,
    val tag: String,
    val parameterLabel: String,
    val quantization: String,
    val sizeEstimate: String,
    val architecture: String,
    val chatTemplate: ChatTemplateType,
    val description: String,
    val downloadUrl: String,
    val fileName: String,
    val author: String = "",
    val huggingFaceUrl: String = "",
    val projectionModels: List<ProjectionModelOption> = emptyList()
) {
    val supportsVision: Boolean get() = projectionModels.isNotEmpty()
    val resolvedAuthor: String
        get() = author.ifBlank {
            downloadUrl.substringAfter("huggingface.co/", "").substringBefore('/').ifBlank { "Community" }
        }
    val resolvedHuggingFaceUrl: String
        get() = huggingFaceUrl.ifBlank {
            if (downloadUrl.contains("huggingface.co/")) {
                downloadUrl.substringBefore("/resolve/")
            } else ""
        }
}

object CuratedModelRegistry {
    val models: List<CuratedGgufModel> = listOf(
        CuratedGgufModel(
            id = "smollm2-135m-q4",
            name = "SmolLM2 135M",
            tag = "smollm2:135m-q4_k_m",
            parameterLabel = "135M",
            quantization = "Q4_K_M",
            sizeEstimate = "~105 MB",
            architecture = "llama",
            chatTemplate = ChatTemplateType.CHATML,
            description = "Ultra-lightweight starter model. Fast on any Android device or emulator.",
            downloadUrl = "https://huggingface.co/bartowski/SmolLM2-135M-Instruct-GGUF/resolve/main/SmolLM2-135M-Instruct-Q4_K_M.gguf",
            fileName = "SmolLM2-135M-Instruct-Q4_K_M.gguf"
        ),
        CuratedGgufModel(
            id = "smollm2-360m-q4",
            name = "SmolLM2 360M",
            tag = "smollm2:360m-q4_k_m",
            parameterLabel = "360M",
            quantization = "Q4_K_M",
            sizeEstimate = "~271 MB",
            architecture = "llama",
            chatTemplate = ChatTemplateType.CHATML,
            description = "Compact instruct model with balanced speed and coherence for mobile.",
            downloadUrl = "https://huggingface.co/bartowski/SmolLM2-360M-Instruct-GGUF/resolve/main/SmolLM2-360M-Instruct-Q4_K_M.gguf",
            fileName = "SmolLM2-360M-Instruct-Q4_K_M.gguf"
        ),
        CuratedGgufModel(
            id = "qwen25-0.5b-q4",
            name = "Qwen 2.5 0.5B",
            tag = "qwen2.5:0.5b-q4_k_m",
            parameterLabel = "0.5B",
            quantization = "Q4_K_M",
            sizeEstimate = "~398 MB",
            architecture = "qwen2",
            chatTemplate = ChatTemplateType.CHATML,
            description = "Strong multilingual & coding assistant in under 400 MB.",
            downloadUrl = "https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct-GGUF/resolve/main/qwen2.5-0.5b-instruct-q4_k_m.gguf",
            fileName = "qwen2.5-0.5b-instruct-q4_k_m.gguf"
        ),
        CuratedGgufModel(
            id = "llama32-1b-q4",
            name = "Llama 3.2 1B",
            tag = "llama3.2:1b-q4_k_m",
            parameterLabel = "1B",
            quantization = "Q4_K_M",
            sizeEstimate = "~808 MB",
            architecture = "llama",
            chatTemplate = ChatTemplateType.LLAMA3,
            description = "Meta's mobile-optimized 1B instruct model for general reasoning.",
            downloadUrl = "https://huggingface.co/bartowski/Llama-3.2-1B-Instruct-GGUF/resolve/main/Llama-3.2-1B-Instruct-Q4_K_M.gguf",
            fileName = "Llama-3.2-1B-Instruct-Q4_K_M.gguf"
        ),
        CuratedGgufModel(
            id = "qwen25-1.5b-q4",
            name = "Qwen 2.5 1.5B",
            tag = "qwen2.5:1.5b-q4_k_m",
            parameterLabel = "1.5B",
            quantization = "Q4_K_M",
            sizeEstimate = "~1.1 GB",
            architecture = "qwen2",
            chatTemplate = ChatTemplateType.CHATML,
            description = "High-capability compact model for coding, summaries, and Q&A.",
            downloadUrl = "https://huggingface.co/Qwen/Qwen2.5-1.5B-Instruct-GGUF/resolve/main/qwen2.5-1.5b-instruct-q4_k_m.gguf",
            fileName = "qwen2.5-1.5b-instruct-q4_k_m.gguf"
        ),
        CuratedGgufModel(
            id = "smolvlm-500m-q8",
            name = "SmolVLM 500M",
            tag = "smolvlm:500m-q8_0",
            parameterLabel = "500M",
            quantization = "Q8_0",
            sizeEstimate = "~436 MB",
            architecture = "llama",
            chatTemplate = ChatTemplateType.CHATML,
            description = "Vision capabilities.",
            downloadUrl = "https://huggingface.co/ggml-org/SmolVLM-500M-Instruct-GGUF/resolve/main/SmolVLM-500M-Instruct-Q8_0.gguf",
            fileName = "SmolVLM-500M-Instruct-Q8_0.gguf",
            author = "ggml-org",
            huggingFaceUrl = "https://huggingface.co/ggml-org/SmolVLM-500M-Instruct-GGUF",
            projectionModels = listOf(
                ProjectionModelOption(
                    fileName = "mmproj-SmolVLM-500M-Instruct-f16.gguf",
                    sizeLabel = "199 MB",
                    downloadUrl = "https://huggingface.co/ggml-org/SmolVLM-500M-Instruct-GGUF/resolve/main/mmproj-SmolVLM-500M-Instruct-f16.gguf"
                )
            )
        )
    )
}

class ModelDownloadManager(
    private val context: Context,
    private val queueDao: DownloadQueueDao
) {
    private val workManager = WorkManager.getInstance(context.applicationContext)

    val downloadQueue: Flow<List<DownloadQueueEntity>> = queueDao.observeQueue()
    val speedById: StateFlow<Map<String, Long>> = DownloadControl.speedsBytesPerSec

    fun modelsDirectory(): File {
        return File(context.filesDir, "models").apply {
            if (!exists()) mkdirs()
        }
    }

    suspend fun enqueueCuratedDownload(
        curated: CuratedGgufModel,
        settings: ModelAdvancedSettings? = null
    ): Result<String> {
        val displayName = settings?.displayName?.trim()?.ifBlank { curated.name } ?: curated.name
        val templateName = settings?.chatTemplate?.takeIf { it.isNotBlank() } ?: curated.chatTemplate.name
        val mainRes = enqueueOrResume(
            id = curated.id,
            modelName = displayName,
            modelTag = curated.tag,
            url = curated.downloadUrl,
            fileName = curated.fileName,
            archHint = curated.architecture,
            quantHint = curated.quantization,
            paramHint = curated.parameterLabel,
            templateName = templateName
        )
        val shouldQueueVision = (settings?.visionEnabled == true || settings?.selectedMmprojFileName != null) &&
            curated.projectionModels.isNotEmpty()
        if (mainRes.isSuccess && shouldQueueVision) {
            val proj = curated.projectionModels.firstOrNull { it.fileName == settings?.selectedMmprojFileName }
                ?: curated.projectionModels.first()
            enqueueProjectionDownload(curated.id, displayName, proj)
        }
        return mainRes
    }

    suspend fun enqueueProjectionDownload(
        parentModelId: String,
        parentModelName: String,
        option: ProjectionModelOption
    ): Result<String> = enqueueOrResume(
        id = "mmproj-${parentModelId}-${option.fileName.lowercase().hashCode()}",
        modelName = "${option.fileName.removeSuffix(".gguf")} ($parentModelName)",
        modelTag = "${GgufDownloadWorker.MMPROJ_TAG_PREFIX}$parentModelId",
        url = option.downloadUrl,
        fileName = option.fileName,
        archHint = "mmproj",
        quantHint = "F16",
        paramHint = "",
        templateName = ChatTemplateType.AUTO.name
    )

    suspend fun enqueueCustomUrlDownload(url: String): Result<String> {
        val cleanUrl = url.trim()
        if (!cleanUrl.startsWith("http://") && !cleanUrl.startsWith("https://")) {
            return Result.failure(IllegalArgumentException("Enter a valid http(s) GGUF URL."))
        }
        val rawFileName = cleanUrl.substringAfterLast('/').substringBefore('?').ifBlank { "custom-model.gguf" }
        val safeName = DownloadControl.sanitizeGgufFileName(rawFileName)
        val displayName = safeName.removeSuffix(".gguf").removeSuffix(".GGUF")
        return enqueueOrResume(
            id = "custom-${safeName.lowercase().hashCode()}",
            modelName = displayName,
            modelTag = "",
            url = cleanUrl,
            fileName = safeName,
            archHint = "unknown",
            quantHint = "",
            paramHint = "",
            templateName = ChatTemplateType.AUTO.name
        )
    }

    private suspend fun enqueueOrResume(
        id: String,
        modelName: String,
        modelTag: String,
        url: String,
        fileName: String,
        archHint: String,
        quantHint: String,
        paramHint: String,
        templateName: String
    ): Result<String> = withContext(Dispatchers.IO) {
        val safeName = DownloadControl.sanitizeGgufFileName(fileName)
        val existing = queueDao.getById(id) ?: queueDao.getByFileName(safeName)
        if (existing != null) {
            return@withContext when (existing.statusEnum) {
                DownloadStatus.DOWNLOADING -> Result.success("${existing.modelName} is already downloading")
                DownloadStatus.QUEUED -> Result.success("${existing.modelName} is already in the queue")
                DownloadStatus.PAUSED, DownloadStatus.FAILED -> {
                    queueDao.updateStatus(existing.id, DownloadStatus.QUEUED.name, errorMessage = null)
                    kickQueue()
                    Result.success("Resumed ${existing.modelName} in download queue")
                }
                DownloadStatus.COMPLETED -> {
                    val partSize = partFileFor(safeName).takeIf { it.exists() }?.length() ?: 0L
                    val order = queueDao.getMaxOrder() + 1
                    queueDao.upsert(
                        existing.copy(
                            status = DownloadStatus.QUEUED.name,
                            bytesDownloaded = partSize,
                            totalBytes = 0L,
                            queueOrder = order,
                            errorMessage = null,
                            updatedAt = System.currentTimeMillis()
                        )
                    )
                    kickQueue()
                    Result.success("Added ${existing.modelName} to queue")
                }
            }
        }

        val partSize = partFileFor(safeName).takeIf { it.exists() }?.length() ?: 0L
        val nextOrder = queueDao.getMaxOrder() + 1
        val item = DownloadQueueEntity(
            id = id,
            modelName = modelName,
            modelTag = modelTag,
            url = url,
            fileName = safeName,
            archHint = archHint,
            quantHint = quantHint,
            paramHint = paramHint,
            templateName = templateName,
            status = DownloadStatus.QUEUED.name,
            bytesDownloaded = partSize,
            queueOrder = nextOrder
        )
        queueDao.upsert(item)
        val activeOrQueuedCount = queueDao.getAll().count {
            it.statusEnum == DownloadStatus.DOWNLOADING || it.statusEnum == DownloadStatus.QUEUED
        }
        kickQueue()
        val msg = if (activeOrQueuedCount > 1) {
            "Queued $modelName (#$activeOrQueuedCount in queue)"
        } else {
            "Started downloading $modelName"
        }
        Result.success(msg)
    }

    suspend fun pauseDownload(id: String) = withContext(Dispatchers.IO) {
        val item = queueDao.getById(id) ?: return@withContext
        if (item.statusEnum == DownloadStatus.DOWNLOADING) {
            queueDao.updateStatus(id, DownloadStatus.PAUSED.name, errorMessage = null)
            DownloadControl.requestInterrupt(id, DownloadInterrupt.PAUSE)
        } else if (item.statusEnum == DownloadStatus.QUEUED) {
            queueDao.updateStatus(id, DownloadStatus.PAUSED.name, errorMessage = null)
        }
    }

    suspend fun resumeDownload(id: String) = withContext(Dispatchers.IO) {
        val item = queueDao.getById(id) ?: return@withContext
        if (item.statusEnum == DownloadStatus.PAUSED || item.statusEnum == DownloadStatus.FAILED) {
            queueDao.updateStatus(id, DownloadStatus.QUEUED.name, errorMessage = null)
            kickQueue()
        }
    }

    suspend fun pauseAll() = withContext(Dispatchers.IO) {
        val all = queueDao.getAll()
        all.filter { it.statusEnum == DownloadStatus.QUEUED || it.statusEnum == DownloadStatus.DOWNLOADING }
            .forEach { item ->
                queueDao.updateStatus(item.id, DownloadStatus.PAUSED.name, errorMessage = null)
                if (item.statusEnum == DownloadStatus.DOWNLOADING) {
                    DownloadControl.requestInterrupt(item.id, DownloadInterrupt.PAUSE)
                }
            }
    }

    suspend fun resumeAll() = withContext(Dispatchers.IO) {
        val all = queueDao.getAll()
        val pausedOrFailed = all.filter {
            it.statusEnum == DownloadStatus.PAUSED || it.statusEnum == DownloadStatus.FAILED
        }
        if (pausedOrFailed.isEmpty()) return@withContext
        pausedOrFailed.forEach { item ->
            queueDao.updateStatus(item.id, DownloadStatus.QUEUED.name, errorMessage = null)
        }
        kickQueue()
    }

    suspend fun cancelDownload(id: String) = withContext(Dispatchers.IO) {
        val item = queueDao.getById(id) ?: return@withContext
        val partFile = partFileFor(item.fileName)
        if (item.statusEnum == DownloadStatus.DOWNLOADING) {
            DownloadControl.requestInterrupt(id, DownloadInterrupt.CANCEL)
            queueDao.deleteById(id)
            runCatching { partFile.delete() }
        } else {
            queueDao.deleteById(id)
            runCatching { partFile.delete() }
        }
    }

    suspend fun moveUp(id: String) = withContext(Dispatchers.IO) {
        val queued = queueDao.getAll().filter { it.statusEnum == DownloadStatus.QUEUED }
        val idx = queued.indexOfFirst { it.id == id }
        if (idx <= 0) return@withContext
        val current = queued[idx]
        val prev = queued[idx - 1]
        queueDao.updateOrder(current.id, prev.queueOrder)
        queueDao.updateOrder(prev.id, current.queueOrder)
    }

    suspend fun moveDown(id: String) = withContext(Dispatchers.IO) {
        val queued = queueDao.getAll().filter { it.statusEnum == DownloadStatus.QUEUED }
        val idx = queued.indexOfFirst { it.id == id }
        if (idx < 0 || idx >= queued.lastIndex) return@withContext
        val current = queued[idx]
        val next = queued[idx + 1]
        queueDao.updateOrder(current.id, next.queueOrder)
        queueDao.updateOrder(next.id, current.queueOrder)
    }

    suspend fun clearCompleted() = withContext(Dispatchers.IO) {
        queueDao.clearCompleted()
    }

    suspend fun resumePendingQueueOnLaunch() = withContext(Dispatchers.IO) {
        val hasPending = queueDao.getAll().any {
            it.statusEnum == DownloadStatus.QUEUED || it.statusEnum == DownloadStatus.DOWNLOADING
        }
        if (hasPending) kickQueue()
    }

    private fun kickQueue() {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val request = OneTimeWorkRequestBuilder<GgufDownloadWorker>()
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.SECONDS)
            .build()

        workManager.enqueueUniqueWork(
            GgufDownloadWorker.UNIQUE_WORK_NAME,
            ExistingWorkPolicy.KEEP,
            request
        )
    }

    private fun partFileFor(fileName: String): File {
        val safeName = DownloadControl.sanitizeGgufFileName(fileName)
        return File(modelsDirectory(), "$safeName.part")
    }

    fun deleteModelFile(path: String) {
        runCatching { File(path).delete() }
    }
}
