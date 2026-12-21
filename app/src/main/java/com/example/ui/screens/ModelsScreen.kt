package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.download.CuratedGgufModel
import com.example.data.download.CuratedModelRegistry
import com.example.data.engine.EngineLoadState
import com.example.data.local.DownloadQueueEntity
import com.example.data.local.DownloadStatus
import com.example.data.local.LocalModelEntity
import com.example.data.preferences.UserPreferences
import com.example.ui.components.CuratedModelCard
import com.example.ui.components.CustomUrlPullCard
import com.example.ui.components.DownloadQueueCard
import com.example.ui.components.EmptyModelVaultCard
import com.example.ui.components.InstalledModelCard
import com.example.ui.components.OllamaLanBridgeCard
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.Alignment
import com.example.data.telemetry.DeviceHardwareInfo
import com.example.data.telemetry.DeviceTelemetry
import com.example.ui.viewmodel.BenchmarkState
import com.example.ui.viewmodel.OllamaConnectionState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelsScreen(
    models: List<LocalModelEntity>,
    activeLocalModel: LocalModelEntity?,
    engineLoadState: EngineLoadState,
    downloadQueue: List<DownloadQueueEntity>,
    downloadSpeeds: Map<String, Long>,
    benchmarkState: BenchmarkState,
    hardwareInfo: DeviceHardwareInfo,
    preferences: UserPreferences,
    ollamaState: OllamaConnectionState,
    onImportGgufUri: (Uri) -> Unit,
    onAttachMmproj: (LocalModelEntity, Uri) -> Unit,
    onDetachMmproj: (LocalModelEntity) -> Unit,
    onPullCurated: (CuratedGgufModel) -> Unit,
    onPullCustomUrl: (String) -> Unit,
    onPauseDownload: (String) -> Unit,
    onResumeDownload: (String) -> Unit,
    onPauseAllDownloads: () -> Unit,
    onResumeAllDownloads: () -> Unit,
    onCancelDownload: (String) -> Unit,
    onMoveDownloadUp: (String) -> Unit,
    onMoveDownloadDown: (String) -> Unit,
    onClearCompletedDownloads: () -> Unit,
    onLoadModel: (LocalModelEntity) -> Unit,
    onUnloadModel: () -> Unit,
    onBenchmarkModel: (LocalModelEntity) -> Unit,
    onDeleteModel: (LocalModelEntity) -> Unit,
    onEditModelfile: (LocalModelEntity) -> Unit,
    onOpenChat: () -> Unit,
    onRefreshOllama: (String) -> Unit,
    onSelectOllamaModel: (String, String) -> Unit,
    onSwitchToLocal: () -> Unit,
    modifier: Modifier = Modifier
) {
    var customUrl by rememberSaveable { mutableStateOf("") }
    var ollamaUrlInput by rememberSaveable(preferences.ollamaBaseUrl) {
        mutableStateOf(preferences.ollamaBaseUrl)
    }
    var pendingMmprojModel by remember { mutableStateOf<LocalModelEntity?>(null) }

    val ggufPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) onImportGgufUri(uri)
    }

    val mmprojPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        val target = pendingMmprojModel
        pendingMmprojModel = null
        if (uri != null && target != null) {
            onAttachMmproj(target, uri)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        TopAppBar(
            colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            title = {
                Column {
                    Text("Models Hub", style = MaterialTheme.typography.titleLarge)
                    Text(
                        text = buildString {
                            append("${hardwareInfo.availableRamMb} MB RAM free")
                            if (hardwareInfo.freeStorageMb > 0L) append(" • ${hardwareInfo.freeStorageMb} MB disk")
                            if (hardwareInfo.batteryTempC > 0f) append(" • ${hardwareInfo.batteryTempC}°C")
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (hardwareInfo.isHot) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                    )
                }
            },
            actions = {
                FilledTonalButton(
                    onClick = { ggufPicker.launch(arrayOf("*/*")) },
                    modifier = Modifier
                        .padding(end = 12.dp)
                        .testTag("import_gguf_button")
                ) {
                    Icon(Icons.Default.FolderOpen, contentDescription = "Import local GGUF", modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Import .gguf")
                }
            }
        )

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = androidx.compose.ui.Alignment.TopCenter
        ) {
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 760.dp)
            ) {
            val hasActiveQueue = downloadQueue.any {
                it.statusEnum == DownloadStatus.DOWNLOADING || it.statusEnum == DownloadStatus.QUEUED
            }
            if (downloadQueue.isNotEmpty()) {
                item(key = "download_queue") {
                    DownloadQueueCard(
                        queue = downloadQueue,
                        speedsById = downloadSpeeds,
                        onPause = onPauseDownload,
                        onResume = onResumeDownload,
                        onPauseAll = onPauseAllDownloads,
                        onResumeAll = onResumeAllDownloads,
                        onCancel = onCancelDownload,
                        onMoveUp = onMoveDownloadUp,
                        onMoveDown = onMoveDownloadDown,
                        onClearCompleted = onClearCompletedDownloads
                    )
                }
            }

            if (benchmarkState !is BenchmarkState.Idle) {
                item(key = "benchmark_status") {
                    BenchmarkStatusCard(benchmarkState)
                }
            }

            item {
                Text(
                    text = "ON-DEVICE GGUF VAULT",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (models.isEmpty()) {
                item(key = "empty_vault") {
                    EmptyModelVaultCard(onPickGguf = { ggufPicker.launch(arrayOf("*/*")) })
                }
            } else {
                items(models, key = { it.id }) { model ->
                    val isLoaded = engineLoadState is EngineLoadState.Loaded &&
                        engineLoadState.modelId == model.id && !preferences.useRemoteOllama
                    val isLoadingThis = engineLoadState is EngineLoadState.Loading &&
                        engineLoadState.modelName == model.name
                    val isSelected = activeLocalModel?.id == model.id && !preferences.useRemoteOllama

                    val compat = remember(model.sizeBytes, model.contextLength, hardwareInfo.availableRamMb, hardwareInfo.freeStorageMb) {
                        DeviceTelemetry.estimateCompatibility(model.sizeBytes, model.contextLength, hardwareInfo.availableRamMb, hardwareInfo.freeStorageMb)
                    }
                    InstalledModelCard(
                        model = model,
                        isLoaded = isLoaded,
                        isLoading = isLoadingThis,
                        isSelected = isSelected,
                        compatibility = compat,
                        onLoadAndChat = {
                            onSwitchToLocal()
                            onLoadModel(model)
                            onOpenChat()
                        },
                        onUnload = onUnloadModel,
                        onBenchmark = { onBenchmarkModel(model) },
                        onEditModelfile = { onEditModelfile(model) },
                        onAttachMmproj = {
                            pendingMmprojModel = model
                            mmprojPicker.launch(arrayOf("*/*"))
                        },
                        onDetachMmproj = { onDetachMmproj(model) },
                        onDelete = { onDeleteModel(model) }
                    )
                }
            }

            item {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "PULL STARTER MODELS (GGUF)",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            items(CuratedModelRegistry.models, key = { it.id }) { curated ->
                val alreadyInstalled = models.any { it.tag == curated.tag }
                val queueEntry = downloadQueue.firstOrNull { it.id == curated.id }
                val compat = remember(curated.sizeEstimate, hardwareInfo.availableRamMb, hardwareInfo.freeStorageMb) {
                    DeviceTelemetry.estimateDownloadCompatibility(curated.sizeEstimate, hardwareInfo.availableRamMb, hardwareInfo.freeStorageMb)
                }
                CuratedModelCard(
                    model = curated,
                    isInstalled = alreadyInstalled,
                    queueStatus = queueEntry?.statusEnum,
                    hasActiveQueue = hasActiveQueue,
                    compatibility = compat,
                    onPull = { onPullCurated(curated) },
                    onPause = { queueEntry?.let { onPauseDownload(it.id) } },
                    onResume = { queueEntry?.let { onResumeDownload(it.id) } }
                )
            }

            item(key = "custom_url_pull") {
                CustomUrlPullCard(
                    customUrl = customUrl,
                    onCustomUrlChange = { customUrl = it },
                    hasActiveQueue = hasActiveQueue,
                    onPullCustomUrl = { url ->
                        onPullCustomUrl(url)
                        if (url.trim().startsWith("http://") || url.trim().startsWith("https://")) {
                            customUrl = ""
                        }
                    }
                )
            }

            item(key = "ollama_lan_bridge") {
                OllamaLanBridgeCard(
                    ollamaUrlInput = ollamaUrlInput,
                    onOllamaUrlChange = { ollamaUrlInput = it },
                    preferences = preferences,
                    ollamaState = ollamaState,
                    onRefreshOllama = onRefreshOllama,
                    onSelectOllamaModel = onSelectOllamaModel,
                    onSwitchToLocal = onSwitchToLocal,
                    onOpenChat = onOpenChat
                )
            }
        }
        }
    }
}

@Composable
private fun BenchmarkStatusCard(state: BenchmarkState) {
    Card(
        shape = androidx.compose.foundation.shape.RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        modifier = Modifier.fillMaxWidth().testTag("benchmark_status_card")
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            when (state) {
                is BenchmarkState.Running -> {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Text("Benchmarking ${state.modelName}...", style = MaterialTheme.typography.titleSmall)
                    }
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                is BenchmarkState.Completed -> {
                    val r = state.result
                    val tps = String.format(java.util.Locale.US, "%.1f", r.tokensPerSec)
                    Text("Benchmark: ${r.modelName}", style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = "$tps tok/s gen • TTFT ${r.ttftMs} ms • ${r.tokensGenerated} tok • ${r.threads} threads",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
                is BenchmarkState.Failed -> {
                    Text("Benchmark failed: ${state.message}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                BenchmarkState.Idle -> Unit
            }
        }
    }
}
