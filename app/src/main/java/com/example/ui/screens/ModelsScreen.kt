package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Link
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.download.CuratedGgufModel
import com.example.data.download.CuratedModelRegistry
import com.example.data.download.ProjectionModelOption
import com.example.data.engine.EngineLoadState
import com.example.data.local.DownloadQueueEntity
import com.example.data.local.DownloadStatus
import com.example.data.local.LocalModelEntity
import com.example.data.preferences.ModelAdvancedSettings
import com.example.data.preferences.UserPreferences
import com.example.data.telemetry.DeviceHardwareInfo
import com.example.data.telemetry.DeviceTelemetry
import com.example.ui.components.CuratedModelCard
import com.example.ui.components.CustomUrlPullCard
import com.example.ui.components.DownloadQueueCard
import com.example.ui.components.EmptyModelVaultCard
import com.example.ui.components.InstalledModelCard
import com.example.ui.components.ModelSettingsBottomSheet
import com.example.ui.components.OllamaLanBridgeCard
import com.example.ui.components.RemoveCuratedModelDialog
import com.example.ui.viewmodel.BenchmarkState
import com.example.ui.viewmodel.OllamaConnectionState
import kotlinx.coroutines.launch
import java.util.Locale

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
    onPullProjection: (CuratedGgufModel, ProjectionModelOption) -> Unit,
    onPullCustomUrl: (String) -> Unit,
    onPauseDownload: (String) -> Unit,
    onResumeDownload: (String) -> Unit,
    onPauseAllDownloads: () -> Unit,
    onResumeAllDownloads: () -> Unit,
    onCancelDownload: (String) -> Unit,
    onMoveDownloadUp: (String) -> Unit,
    onMoveDownloadDown: (String) -> Unit,
    onClearCompletedDownloads: () -> Unit,
    onHideCuratedModel: (String) -> Unit,
    onRestoreHiddenCuratedModels: () -> Unit,
    onSaveModelAdvancedSettings: (String, ModelAdvancedSettings) -> Unit,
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
    val context = LocalContext.current
    var customUrl by rememberSaveable { mutableStateOf("") }
    var ollamaUrlInput by rememberSaveable(preferences.ollamaBaseUrl) {
        mutableStateOf(preferences.ollamaBaseUrl)
    }
    var pendingMmprojModel by remember { mutableStateOf<LocalModelEntity?>(null) }
    var readyExpanded by rememberSaveable { mutableStateOf(true) }
    var downloadExpanded by rememberSaveable { mutableStateOf(true) }
    var showAddMenu by remember { mutableStateOf(false) }
    var expandedCuratedIds by remember { mutableStateOf(setOf<String>()) }
    var pendingRemoveCurated by remember { mutableStateOf<CuratedGgufModel?>(null) }
    var settingsCurated by remember { mutableStateOf<CuratedGgufModel?>(null) }

    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    val visibleCurated = remember(preferences.hiddenCuratedModelIds) {
        CuratedModelRegistry.models.filter { it.id !in preferences.hiddenCuratedModelIds }
    }
    val hiddenCount = CuratedModelRegistry.models.size - visibleCurated.size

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

    val projectionStatusFor: (CuratedGgufModel, ProjectionModelOption) -> DownloadStatus? = { curated, proj ->
        val expectedId = "mmproj-${curated.id}-${proj.fileName.lowercase().hashCode()}"
        downloadQueue.firstOrNull { it.id == expectedId || it.fileName == proj.fileName }?.statusEnum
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
                    Text("Models", style = MaterialTheme.typography.titleLarge)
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
                IconButton(
                    onClick = { ggufPicker.launch(arrayOf("*/*")) },
                    modifier = Modifier.testTag("import_gguf_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.FolderOpen,
                        contentDescription = "Import local .gguf",
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        )

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 92.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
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

                item(key = "ready_header") {
                    CollapsibleSectionHeader(
                        title = "Ready to Use",
                        subtitle = null,
                        expanded = readyExpanded,
                        onToggle = { readyExpanded = !readyExpanded },
                        testTag = "section_ready_to_use"
                    )
                }

                if (readyExpanded) {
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
                }

                item(key = "available_header") {
                    Spacer(modifier = Modifier.height(6.dp))
                    CollapsibleSectionHeader(
                        title = "Available to Download",
                        subtitle = "Use + button to find more models",
                        expanded = downloadExpanded,
                        onToggle = { downloadExpanded = !downloadExpanded },
                        testTag = "section_available_download",
                        trailingAction = if (hiddenCount > 0) {
                            {
                                TextButton(
                                    onClick = onRestoreHiddenCuratedModels,
                                    modifier = Modifier.testTag("restore_hidden_models_button")
                                ) {
                                    Text("Restore ($hiddenCount)")
                                }
                            }
                        } else null
                    )
                }

                if (downloadExpanded) {
                    if (visibleCurated.isEmpty()) {
                        item(key = "all_curated_hidden") {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp))
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "All starter models removed from list.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    TextButton(onClick = onRestoreHiddenCuratedModels) { Text("Restore") }
                                }
                            }
                        }
                    } else {
                        items(visibleCurated, key = { it.id }) { curated ->
                            val alreadyInstalled = models.any { it.tag == curated.tag }
                            val queueEntry = downloadQueue.firstOrNull { it.id == curated.id }
                            val settings = preferences.modelAdvancedSettings[curated.id] ?: ModelAdvancedSettings(
                                chatTemplate = curated.chatTemplate.name,
                                visionEnabled = curated.supportsVision,
                                selectedMmprojFileName = curated.projectionModels.firstOrNull()?.fileName
                            )
                            val compat = remember(curated.sizeEstimate, hardwareInfo.availableRamMb, hardwareInfo.freeStorageMb) {
                                DeviceTelemetry.estimateDownloadCompatibility(curated.sizeEstimate, hardwareInfo.availableRamMb, hardwareInfo.freeStorageMb)
                            }
                            CuratedModelCard(
                                model = curated,
                                settings = settings,
                                isInstalled = alreadyInstalled,
                                isExpanded = curated.id in expandedCuratedIds,
                                queueStatus = queueEntry?.statusEnum,
                                hasActiveQueue = hasActiveQueue,
                                compatibility = compat,
                                projectionQueueStatus = { proj -> projectionStatusFor(curated, proj) },
                                onPull = { onPullCurated(curated) },
                                onPause = { queueEntry?.let { onPauseDownload(it.id) } },
                                onResume = { queueEntry?.let { onResumeDownload(it.id) } },
                                onOpenSettings = { settingsCurated = curated },
                                onRequestRemove = { pendingRemoveCurated = curated },
                                onToggleExpand = {
                                    expandedCuratedIds = if (curated.id in expandedCuratedIds) {
                                        expandedCuratedIds - curated.id
                                    } else {
                                        expandedCuratedIds + curated.id
                                    }
                                },
                                onToggleVision = { enabled ->
                                    val nextProj = if (enabled) {
                                        settings.selectedMmprojFileName ?: curated.projectionModels.firstOrNull()?.fileName
                                    } else null
                                    onSaveModelAdvancedSettings(
                                        curated.id,
                                        settings.copy(visionEnabled = enabled, selectedMmprojFileName = nextProj)
                                    )
                                },
                                onProjectionAction = { proj ->
                                    val isSelected = settings.selectedMmprojFileName == proj.fileName
                                    val nextProj = if (isSelected) null else proj.fileName
                                    onSaveModelAdvancedSettings(
                                        curated.id,
                                        settings.copy(visionEnabled = nextProj != null, selectedMmprojFileName = nextProj)
                                    )
                                    if (alreadyInstalled && nextProj != null) {
                                        onPullProjection(curated, proj)
                                    }
                                },
                                onOpenHuggingFace = {
                                    val url = curated.resolvedHuggingFaceUrl
                                    if (url.isNotBlank()) {
                                        runCatching {
                                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                        }
                                    }
                                }
                            )
                        }
                    }
                }

                item(key = "custom_url_pull") {
                    Spacer(modifier = Modifier.height(6.dp))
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

            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(16.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shadowElevation = 6.dp,
                    modifier = Modifier
                        .size(56.dp)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp))
                        .clickable { showAddMenu = true }
                        .testTag("add_model_fab")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = "Add or import model",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }

                DropdownMenu(
                    expanded = showAddMenu,
                    onDismissRequest = { showAddMenu = false }
                ) {
                    DropdownMenuItem(
                        text = { Text("Import local .gguf") },
                        leadingIcon = { Icon(Icons.Default.FolderOpen, contentDescription = null) },
                        onClick = {
                            showAddMenu = false
                            ggufPicker.launch(arrayOf("*/*"))
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Pull custom GGUF URL") },
                        leadingIcon = { Icon(Icons.Default.Link, contentDescription = null) },
                        onClick = {
                            showAddMenu = false
                            scope.launch {
                                val targetIdx = (listState.layoutInfo.totalItemsCount - 2).coerceAtLeast(0)
                                listState.animateScrollToItem(targetIdx)
                            }
                        }
                    )
                    if (hiddenCount > 0) {
                        DropdownMenuItem(
                            text = { Text("Restore removed models ($hiddenCount)") },
                            onClick = {
                                showAddMenu = false
                                onRestoreHiddenCuratedModels()
                            }
                        )
                    }
                }
            }
        }
    }

    pendingRemoveCurated?.let { target ->
        RemoveCuratedModelDialog(
            modelName = target.name,
            onDismiss = { pendingRemoveCurated = null },
            onConfirmRemove = {
                onHideCuratedModel(target.id)
                pendingRemoveCurated = null
            }
        )
    }

    settingsCurated?.let { target ->
        val currentSettings = preferences.modelAdvancedSettings[target.id] ?: ModelAdvancedSettings(
            chatTemplate = target.chatTemplate.name,
            visionEnabled = target.supportsVision,
            selectedMmprojFileName = target.projectionModels.firstOrNull()?.fileName
        )
        ModelSettingsBottomSheet(
            model = target,
            settings = currentSettings,
            projectionQueueStatus = { proj -> projectionStatusFor(target, proj) },
            onSaveSettings = { updated -> onSaveModelAdvancedSettings(target.id, updated) },
            onDownloadProjection = { proj ->
                onSaveModelAdvancedSettings(
                    target.id,
                    currentSettings.copy(visionEnabled = true, selectedMmprojFileName = proj.fileName)
                )
                onPullProjection(target, proj)
            },
            onDismiss = { settingsCurated = null }
        )
    }
}

@Composable
private fun CollapsibleSectionHeader(
    title: String,
    subtitle: String?,
    expanded: Boolean,
    onToggle: () -> Unit,
    testTag: String,
    trailingAction: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
            .padding(vertical = 4.dp)
            .testTag(testTag),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.secondary
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        trailingAction?.invoke()
        Icon(
            imageVector = if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
            contentDescription = if (expanded) "Collapse $title" else "Expand $title",
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun BenchmarkStatusCard(state: BenchmarkState) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("benchmark_status_card")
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
                    val tps = String.format(Locale.US, "%.1f", r.tokensPerSec)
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
