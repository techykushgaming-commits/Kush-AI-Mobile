package com.example.data.download

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.data.engine.GgufInspector
import com.example.data.local.ChatTemplateType
import com.example.data.local.DownloadQueueDao
import com.example.data.local.DownloadQueueEntity
import com.example.data.local.DownloadStatus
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
        val db = KushDatabase.getInstance(applicationContext)
        val queueDao = db.downloadQueueDao()
        val modelsDir = File(applicationContext.filesDir, "models").apply {
            if (!exists()) mkdirs()
        }

        while (true) {
            if (isStopped) return@withContext Result.retry()
            val item = queueDao.getNextActiveOrQueued() ?: break
            val outcome = processItem(db, queueDao, modelsDir, item)
            if (outcome == ItemOutcome.RETRY_WORKER) {
                return@withContext Result.retry()
            }
        }

        Result.success()
    }

    private enum class ItemOutcome {
        NEXT_ITEM,
        RETRY_WORKER
    }

    private suspend fun processItem(
        db: KushDatabase,
        queueDao: DownloadQueueDao,
        modelsDir: File,
        item: DownloadQueueEntity
    ): ItemOutcome {
        val safeName = DownloadControl.sanitizeGgufFileName(item.fileName)
        val targetFile = File(modelsDir, safeName)
        val partFile = File(modelsDir, "$safeName.part")

        var downloaded = if (partFile.exists()) partFile.length() else 0L
        var totalBytes = item.totalBytes

        queueDao.updateStatus(item.id, DownloadStatus.DOWNLOADING.name, errorMessage = null)
        queueDao.updateProgress(item.id, downloaded, totalBytes)

        var lastDbProgress = 0L
        var speedSampleStartTime = System.currentTimeMillis()
        var speedSampleBytes = downloaded

        val reqBuilder = Request.Builder().url(item.url.trim()).get()
        if (downloaded > 0L) {
            reqBuilder.header("Range", "bytes=$downloaded-")
        }
        val call = client.newCall(reqBuilder.build())
        DownloadControl.registerCall(item.id, call)

        try {
            call.execute().use { response ->
                when (response.code) {
                    416 -> {
                        if (partFile.exists() && partFile.length() > 0L) {
                            val check = GgufInspector.inspectFromFile(partFile)
                            if (!check.isValidGguf) {
                                partFile.delete()
                                queueDao.updateProgress(item.id, 0L, 0L)
                                return ItemOutcome.RETRY_WORKER
                            }
                        } else {
                            partFile.delete()
                            queueDao.updateProgress(item.id, 0L, 0L)
                            return ItemOutcome.RETRY_WORKER
                        }
                    }

                    in 200..299 -> {
                        val body = response.body ?: run {
                            queueDao.updateStatus(item.id, DownloadStatus.FAILED.name, "Empty response body")
                            return ItemOutcome.NEXT_ITEM
                        }
                        val isResume = response.code == 206
                        if (!isResume && downloaded > 0L) {
                            downloaded = 0L
                            speedSampleBytes = 0L
                        }
                        val contentLen = body.contentLength().coerceAtLeast(0L)
                        totalBytes = if (isResume && contentLen > 0L) {
                            downloaded + contentLen
                        } else {
                            parseTotalFromContentRange(response.header("Content-Range")) ?: contentLen
                        }
                        queueDao.updateProgress(item.id, downloaded, totalBytes)

                        body.byteStream().use { input ->
                            FileOutputStream(partFile, isResume).use { output ->
                                val buffer = ByteArray(64 * 1024)
                                var bytesRead: Int
                                while (input.read(buffer).also { bytesRead = it } != -1) {
                                    val interrupt = handleInterruptIfNeeded(queueDao, item, partFile, downloaded, totalBytes)
                                    if (interrupt != null) return interrupt
                                    if (isStopped) {
                                        queueDao.updateProgress(item.id, downloaded, totalBytes)
                                        return ItemOutcome.RETRY_WORKER
                                    }

                                    output.write(buffer, 0, bytesRead)
                                    downloaded += bytesRead

                                    val now = System.currentTimeMillis()
                                    val elapsed = now - lastDbProgress
                                    if (elapsed >= 250L) {
                                        lastDbProgress = now
                                        val speedElapsed = (now - speedSampleStartTime).coerceAtLeast(1L)
                                        val deltaBytes = (downloaded - speedSampleBytes).coerceAtLeast(0L)
                                        val bps = (deltaBytes * 1000L) / speedElapsed
                                        if (speedElapsed >= 750L) {
                                            speedSampleStartTime = now
                                            speedSampleBytes = downloaded
                                        }
                                        DownloadControl.setSpeed(item.id, bps)
                                        queueDao.updateProgress(item.id, downloaded, totalBytes)
                                        val latestStatus = queueDao.getById(item.id)?.statusEnum
                                        if (latestStatus == DownloadStatus.PAUSED) {
                                            queueDao.updateProgress(item.id, partFile.length(), totalBytes)
                                            return ItemOutcome.NEXT_ITEM
                                        } else if (latestStatus == null) {
                                            partFile.delete()
                                            return ItemOutcome.NEXT_ITEM
                                        }
                                    }
                                }
                            }
                        }
                    }

                    in 500..599, 408, 429 -> {
                        queueDao.updateProgress(item.id, downloaded, totalBytes)
                        return if (runAttemptCount < 3) {
                            ItemOutcome.RETRY_WORKER
                        } else {
                            queueDao.updateStatus(
                                item.id,
                                DownloadStatus.FAILED.name,
                                "Server busy (HTTP ${response.code}). Tap Resume to retry."
                            )
                            ItemOutcome.NEXT_ITEM
                        }
                    }

                    else -> {
                        partFile.delete()
                        queueDao.updateProgress(item.id, 0L, totalBytes)
                        queueDao.updateStatus(
                            item.id,
                            DownloadStatus.FAILED.name,
                            "Download failed (HTTP ${response.code})"
                        )
                        return ItemOutcome.NEXT_ITEM
                    }
                }
            }

            // Final check before committing file in case paused/cancelled at the very end
            val interruptBeforeCommit = handleInterruptIfNeeded(queueDao, item, partFile, partFile.length(), totalBytes)
            if (interruptBeforeCommit != null) return interruptBeforeCommit

            val meta = GgufInspector.inspectFromFile(partFile)
            if (!meta.isValidGguf) {
                partFile.delete()
                queueDao.updateProgress(item.id, 0L, totalBytes)
                queueDao.updateStatus(
                    item.id,
                    DownloadStatus.FAILED.name,
                    "Downloaded file is not a valid GGUF binary."
                )
                return ItemOutcome.NEXT_ITEM
            }

            if (targetFile.exists()) targetFile.delete()
            if (!partFile.renameTo(targetFile)) {
                partFile.copyTo(targetFile, overwrite = true)
                partFile.delete()
            }

            if (item.modelTag.startsWith(MMPROJ_TAG_PREFIX)) {
                val parentKey = item.modelTag.removePrefix(MMPROJ_TAG_PREFIX)
                attachProjectionIfInstalled(db, parentKey, targetFile)
                queueDao.markCompleted(item.id, targetFile.length(), parentKey)
            } else {
                val savedEntity = persistInstalledModel(db, item, safeName, targetFile, meta)
                queueDao.markCompleted(item.id, targetFile.length(), savedEntity.id)
            }
            return ItemOutcome.NEXT_ITEM
        } catch (_: CancellationException) {
            val interrupt = handleInterruptIfNeeded(queueDao, item, partFile, partFile.length(), totalBytes)
            return interrupt ?: ItemOutcome.RETRY_WORKER
        } catch (io: IOException) {
            val interrupt = handleInterruptIfNeeded(queueDao, item, partFile, partFile.length(), totalBytes)
            if (interrupt != null) return interrupt
            val savedSoFar = if (partFile.exists()) partFile.length() else 0L
            queueDao.updateProgress(item.id, savedSoFar, totalBytes)
            return if (isStopped) {
                ItemOutcome.RETRY_WORKER
            } else {
                queueDao.updateStatus(
                    item.id,
                    DownloadStatus.FAILED.name,
                    io.message ?: "Network interrupted (partial file saved for resume)"
                )
                ItemOutcome.NEXT_ITEM
            }
        } catch (t: Throwable) {
            val interrupt = handleInterruptIfNeeded(queueDao, item, partFile, partFile.length(), totalBytes)
            if (interrupt != null) return interrupt
            val savedSoFar = if (partFile.exists()) partFile.length() else 0L
            queueDao.updateProgress(item.id, savedSoFar, totalBytes)
            queueDao.updateStatus(
                item.id,
                DownloadStatus.FAILED.name,
                t.message ?: "Download failed"
            )
            return ItemOutcome.NEXT_ITEM
        } finally {
            DownloadControl.unregisterCall(item.id)
        }
    }

    private suspend fun handleInterruptIfNeeded(
        queueDao: DownloadQueueDao,
        item: DownloadQueueEntity,
        partFile: File,
        bytesSoFar: Long,
        totalBytes: Long
    ): ItemOutcome? {
        val signal = DownloadControl.consumeInterrupt(item.id)
        if (signal == DownloadInterrupt.PAUSE) {
            val actualBytes = if (partFile.exists()) partFile.length() else bytesSoFar
            queueDao.updateProgress(item.id, actualBytes, totalBytes)
            val row = queueDao.getById(item.id)
            if (row != null && row.statusEnum != DownloadStatus.QUEUED) {
                queueDao.updateStatus(item.id, DownloadStatus.PAUSED.name, errorMessage = null)
            }
            return ItemOutcome.NEXT_ITEM
        }
        if (signal == DownloadInterrupt.CANCEL) {
            partFile.delete()
            queueDao.deleteById(item.id)
            return ItemOutcome.NEXT_ITEM
        }
        val currentRow = queueDao.getById(item.id) ?: run {
            partFile.delete()
            return ItemOutcome.NEXT_ITEM
        }
        if (currentRow.statusEnum == DownloadStatus.PAUSED) {
            val actualBytes = if (partFile.exists()) partFile.length() else bytesSoFar
            queueDao.updateProgress(item.id, actualBytes, totalBytes)
            return ItemOutcome.NEXT_ITEM
        }
        return null
    }

    private suspend fun persistInstalledModel(
        db: KushDatabase,
        item: DownloadQueueEntity,
        safeName: String,
        targetFile: File,
        meta: com.example.data.engine.GgufMetadata
    ): LocalModelEntity {
        val prefsRepo = UserPreferencesRepository(applicationContext)
        val prefs = prefsRepo.preferences.first()
        val overrides = prefs.modelAdvancedSettings[item.id]

        val displayName = overrides?.displayName?.trim()?.ifBlank { "" }.orEmpty()
            .ifBlank { item.modelName }
            .ifBlank { meta.modelName.ifBlank { safeName.removeSuffix(".gguf") } }
        val resolvedArch = meta.architecture.takeIf { it != "unknown" } ?: item.archHint
        val resolvedQuant = item.quantHint.ifBlank { meta.quantization }
        val resolvedTag = item.modelTag.ifBlank {
            "${displayName.lowercase().replace(Regex("[^a-z0-9._-]+"), "-")}:${resolvedQuant.lowercase()}"
        }
        val resolvedParams = item.paramHint.ifBlank { GgufInspector.inferParameterCountFromName(safeName) }
        val resolvedTemplate = overrides?.chatTemplate?.takeIf { it.isNotBlank() && it != ChatTemplateType.AUTO.name }
            ?: if (item.templateName != ChatTemplateType.AUTO.name) {
                item.templateName
            } else {
                inferTemplate(safeName, resolvedArch).name
            }
        val resolvedSystemPrompt = overrides?.systemPrompt?.trim()?.ifBlank { null }
            ?: LocalModelEntity.DEFAULT_SYSTEM_PROMPT

        val existing = db.modelDao().getModelByUriOrPath(targetFile.absolutePath)
        val existingMmproj = existing?.mmprojUriOrPath
            ?: findDownloadedProjectionPath(overrides?.selectedMmprojFileName)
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
            systemPrompt = resolvedSystemPrompt,
            contextLength = meta.contextLength.coerceIn(512, 4096),
            threads = prefs.defaultThreads,
            mmprojUriOrPath = existingMmproj
        )
        db.modelDao().upsertModel(entity)
        if (overrides != null) {
            prefsRepo.copyModelAdvancedSettings(item.id, entity.id)
        }
        return entity
    }

    private suspend fun attachProjectionIfInstalled(db: KushDatabase, parentKey: String, mmprojFile: File) {
        val curated = CuratedModelRegistry.models.firstOrNull { it.id == parentKey }
        val allModels = db.modelDao().getModelById(parentKey)
            ?: curated?.let { c ->
                // Look up by curated tag if already downloaded
                db.modelDao().getModelByUriOrPath(
                    File(File(applicationContext.filesDir, "models"), DownloadControl.sanitizeGgufFileName(c.fileName)).absolutePath
                )
            }
        if (allModels != null) {
            db.modelDao().updateModel(allModels.copy(mmprojUriOrPath = mmprojFile.absolutePath))
        }
    }

    private fun findDownloadedProjectionPath(fileName: String?): String? {
        if (fileName.isNullOrBlank()) return null
        val file = File(File(applicationContext.filesDir, "models"), DownloadControl.sanitizeGgufFileName(fileName))
        return file.takeIf { it.exists() && it.length() > 0L }?.absolutePath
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
        const val UNIQUE_WORK_NAME = "kush_gguf_download_queue"
        const val MMPROJ_TAG_PREFIX = "mmproj-for:"
    }
}
