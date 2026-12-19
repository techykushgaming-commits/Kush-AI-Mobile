package com.example.data.download

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.example.data.local.ChatTemplateType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.io.File
import java.util.concurrent.TimeUnit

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
    val fileName: String
)

sealed interface DownloadState {
    data object Idle : DownloadState
    data class Downloading(
        val modelId: String,
        val modelName: String,
        val bytesDownloaded: Long,
        val totalBytes: Long
    ) : DownloadState {
        val progress: Float
            get() = if (totalBytes > 0L) (bytesDownloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
    }

    data class Completed(val modelId: String, val modelName: String) : DownloadState
    data class Failed(val message: String) : DownloadState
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
        )
    )
}

class ModelDownloadManager(private val context: Context) {
    private val workManager = WorkManager.getInstance(context.applicationContext)

    val downloadState: Flow<DownloadState> = workManager
        .getWorkInfosForUniqueWorkFlow(GgufDownloadWorker.UNIQUE_WORK_NAME)
        .map { infos -> mapWorkInfosToState(infos) }

    fun modelsDirectory(): File {
        return File(context.filesDir, "models").apply {
            if (!exists()) mkdirs()
        }
    }

    fun enqueueCuratedDownload(curated: CuratedGgufModel) {
        enqueueDownload(
            modelId = curated.id,
            modelName = curated.name,
            modelTag = curated.tag,
            url = curated.downloadUrl,
            fileName = curated.fileName,
            archHint = curated.architecture,
            quantHint = curated.quantization,
            paramHint = curated.parameterLabel,
            templateName = curated.chatTemplate.name
        )
    }

    fun enqueueCustomUrlDownload(url: String): Result<Unit> {
        val cleanUrl = url.trim()
        if (!cleanUrl.startsWith("http://") && !cleanUrl.startsWith("https://")) {
            return Result.failure(IllegalArgumentException("Enter a valid http(s) GGUF URL."))
        }
        val fileName = cleanUrl.substringAfterLast('/').substringBefore('?').ifBlank { "custom-model.gguf" }
        val displayName = fileName.removeSuffix(".gguf").removeSuffix(".GGUF")
        enqueueDownload(
            modelId = "custom-${fileName.hashCode()}",
            modelName = displayName,
            modelTag = "",
            url = cleanUrl,
            fileName = fileName,
            archHint = "unknown",
            quantHint = "",
            paramHint = "",
            templateName = ChatTemplateType.AUTO.name
        )
        return Result.success(Unit)
    }

    private fun enqueueDownload(
        modelId: String,
        modelName: String,
        modelTag: String,
        url: String,
        fileName: String,
        archHint: String,
        quantHint: String,
        paramHint: String,
        templateName: String
    ) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val request = OneTimeWorkRequestBuilder<GgufDownloadWorker>()
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.SECONDS)
            .addTag("$TAG_MODEL_ID$modelId")
            .addTag("$TAG_MODEL_NAME$modelName")
            .setInputData(
                GgufDownloadWorker.buildInputData(
                    modelId = modelId,
                    modelName = modelName,
                    modelTag = modelTag,
                    url = url,
                    fileName = fileName,
                    archHint = archHint,
                    quantHint = quantHint,
                    paramHint = paramHint,
                    templateName = templateName
                )
            )
            .build()

        workManager.enqueueUniqueWork(
            GgufDownloadWorker.UNIQUE_WORK_NAME,
            ExistingWorkPolicy.KEEP,
            request
        )
    }

    fun cancelDownload() {
        workManager.cancelUniqueWork(GgufDownloadWorker.UNIQUE_WORK_NAME)
        modelsDirectory().listFiles { f -> f.name.endsWith(".part") }?.forEach { it.delete() }
    }

    fun clearDownloadState() {
        workManager.pruneWork()
    }

    fun deleteModelFile(path: String) {
        runCatching { File(path).delete() }
    }

    private fun mapWorkInfosToState(infos: List<WorkInfo>): DownloadState {
        val active = infos.firstOrNull {
            it.state == WorkInfo.State.RUNNING || it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.BLOCKED
        }
        if (active != null) {
            val tagId = active.tags.firstOrNull { it.startsWith(TAG_MODEL_ID) }?.removePrefix(TAG_MODEL_ID)
            val tagName = active.tags.firstOrNull { it.startsWith(TAG_MODEL_NAME) }?.removePrefix(TAG_MODEL_NAME)
            val id = active.progress.getString(GgufDownloadWorker.KEY_MODEL_ID) ?: tagId ?: "downloading"
            val name = active.progress.getString(GgufDownloadWorker.KEY_MODEL_NAME)
                ?: tagName
                ?: if (active.state == WorkInfo.State.ENQUEUED) "Waiting for network..." else "Downloading GGUF..."
            val bytes = active.progress.getLong(GgufDownloadWorker.KEY_BYTES_DOWNLOADED, 0L)
            val total = active.progress.getLong(GgufDownloadWorker.KEY_TOTAL_BYTES, 0L)
            return DownloadState.Downloading(id, name, bytes, total)
        }

        val latest = infos.lastOrNull() ?: return DownloadState.Idle
        return when (latest.state) {
            WorkInfo.State.SUCCEEDED -> {
                val id = latest.outputData.getString(GgufDownloadWorker.KEY_MODEL_ID) ?: ""
                val name = latest.outputData.getString(GgufDownloadWorker.KEY_MODEL_NAME) ?: "GGUF Model"
                DownloadState.Completed(id, name)
            }
            WorkInfo.State.FAILED -> {
                val err = latest.outputData.getString(GgufDownloadWorker.KEY_ERROR) ?: "Download failed"
                DownloadState.Failed(err)
            }
            else -> DownloadState.Idle
        }
    }

    companion object {
        private const val TAG_MODEL_ID = "kush_model_id:"
        private const val TAG_MODEL_NAME = "kush_model_name:"
    }
}
