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
import com.example.data.download.DownloadState
import com.example.data.engine.EngineLoadState
import com.example.data.local.LocalModelEntity
import com.example.data.preferences.UserPreferences
import com.example.ui.components.CuratedModelCard
import com.example.ui.components.CustomUrlPullCard
import com.example.ui.components.DownloadProgressCard
import com.example.ui.components.EmptyModelVaultCard
import com.example.ui.components.InstalledModelCard
import com.example.ui.components.OllamaLanBridgeCard
import com.example.ui.viewmodel.DeviceHardwareInfo
import com.example.ui.viewmodel.OllamaConnectionState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelsScreen(
    models: List<LocalModelEntity>,
    activeLocalModel: LocalModelEntity?,
    engineLoadState: EngineLoadState,
    downloadState: DownloadState,
    hardwareInfo: DeviceHardwareInfo,
    preferences: UserPreferences,
    ollamaState: OllamaConnectionState,
    onImportGgufUri: (Uri) -> Unit,
    onAttachMmproj: (LocalModelEntity, Uri) -> Unit,
    onDetachMmproj: (LocalModelEntity) -> Unit,
    onPullCurated: (CuratedGgufModel) -> Unit,
    onPullCustomUrl: (String) -> Unit,
    onCancelDownload: () -> Unit,
    onLoadModel: (LocalModelEntity) -> Unit,
    onUnloadModel: () -> Unit,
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
                        text = "${hardwareInfo.availableRamMb} MB free / ${hardwareInfo.totalRamMb} MB RAM • ${hardwareInfo.cpuCores} cores (${hardwareInfo.arch})",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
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
            if (downloadState is DownloadState.Downloading) {
                item(key = "download_progress") {
                    DownloadProgressCard(
                        downloadState = downloadState,
                        onCancelDownload = onCancelDownload
                    )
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

                    InstalledModelCard(
                        model = model,
                        isLoaded = isLoaded,
                        isLoading = isLoadingThis,
                        isSelected = isSelected,
                        onLoadAndChat = {
                            onSwitchToLocal()
                            onLoadModel(model)
                            onOpenChat()
                        },
                        onUnload = onUnloadModel,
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
                CuratedModelCard(
                    model = curated,
                    isInstalled = alreadyInstalled,
                    isDownloading = downloadState is DownloadState.Downloading,
                    onPull = { onPullCurated(curated) }
                )
            }

            item(key = "custom_url_pull") {
                CustomUrlPullCard(
                    customUrl = customUrl,
                    onCustomUrlChange = { customUrl = it },
                    isDownloading = downloadState is DownloadState.Downloading,
                    onPullCustomUrl = onPullCustomUrl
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
