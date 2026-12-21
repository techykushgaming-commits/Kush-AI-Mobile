package com.example.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Lan
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.HideImage
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Speed
import com.example.R
import com.example.data.download.CuratedGgufModel
import com.example.data.local.DownloadStatus
import com.example.data.local.LocalModelEntity
import com.example.data.preferences.UserPreferences
import com.example.data.telemetry.CompatibilityEstimate
import com.example.data.telemetry.CompatibilityLevel
import com.example.ui.viewmodel.OllamaConnectionState
import java.util.Locale

@Composable
fun EmptyModelVaultCard(onPickGguf: () -> Unit) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(20.dp))
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Image(
                painter = painterResource(id = R.drawable.img_model_vault_1797352017575),
                contentDescription = "Local model weights vault",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(120.dp)
                    .clip(RoundedCornerShape(20.dp))
            )
            Text("No GGUF Models Yet", style = MaterialTheme.typography.titleMedium)
            Text(
                text = "Import a .gguf file stored on your device or pull a compact model below to run 100% offline.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedButton(onClick = onPickGguf, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.FolderOpen, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Select Local .gguf File")
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun InstalledModelCard(
    model: LocalModelEntity,
    isLoaded: Boolean,
    isLoading: Boolean,
    isSelected: Boolean,
    compatibility: CompatibilityEstimate,
    onLoadAndChat: () -> Unit,
    onUnload: () -> Unit,
    onBenchmark: () -> Unit,
    onEditModelfile: () -> Unit,
    onAttachMmproj: () -> Unit,
    onDetachMmproj: () -> Unit,
    onDelete: () -> Unit
) {
    val hasVision = !model.mmprojUriOrPath.isNullOrBlank()
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isLoaded || isSelected) MaterialTheme.colorScheme.surfaceContainerHigh
            else MaterialTheme.colorScheme.surfaceContainerLow
        ),
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = if (isLoaded) 1.5.dp else 1.dp,
                color = if (isLoaded) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                shape = RoundedCornerShape(18.dp)
            )
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = model.name,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = model.tag,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (hasVision) {
                        Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.secondaryContainer) {
                            Text(
                                text = "VISION",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                    if (isLoaded) {
                        Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.primaryContainer) {
                            Text(
                                text = "IN RAM",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }

            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                MetadataTag(model.quantization)
                if (model.architecture != "unknown") MetadataTag(model.architecture)
                if (model.sizeBytes > 0) MetadataTag(formatBytes(model.sizeBytes))
                MetadataTag("ctx ${model.contextLength}")
            }

            if (compatibility.level != CompatibilityLevel.GOOD) {
                CompatibilityBadge(compatibility)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = onLoadAndChat,
                    enabled = !isLoading,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                    } else {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (isLoaded) "Chat" else "kush run",
                        maxLines = 1,
                        softWrap = false
                    )
                }

                if (isLoaded) {
                    IconButton(onClick = onUnload) {
                        Icon(Icons.Default.StopCircle, contentDescription = "Unload from RAM", tint = MaterialTheme.colorScheme.tertiary)
                    }
                }

                IconButton(
                    onClick = if (hasVision) onDetachMmproj else onAttachMmproj,
                    modifier = Modifier.testTag("mmproj_button_${model.id}")
                ) {
                    Icon(
                        imageVector = if (hasVision) Icons.Outlined.HideImage else Icons.Outlined.Visibility,
                        contentDescription = if (hasVision) "Remove vision mmproj" else "Attach vision mmproj",
                        tint = if (hasVision) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                IconButton(onClick = onBenchmark, modifier = Modifier.testTag("bench_button_${model.id}")) {
                    Icon(Icons.Default.Speed, contentDescription = "Benchmark model speed", tint = MaterialTheme.colorScheme.primary)
                }

                IconButton(onClick = onEditModelfile) {
                    Icon(Icons.Default.Tune, contentDescription = "Configure Modelfile")
                }

                IconButton(onClick = onDelete) {
                    Icon(Icons.Default.DeleteOutline, contentDescription = "Delete model", tint = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

@Composable
fun CuratedModelCard(
    model: CuratedGgufModel,
    isInstalled: Boolean,
    queueStatus: DownloadStatus?,
    hasActiveQueue: Boolean,
    compatibility: CompatibilityEstimate,
    onPull: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp))
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.Memory, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(model.name, style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = "${model.parameterLabel} • ${model.quantization} • ${model.sizeEstimate}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(model.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                val actionClick = when {
                    isInstalled -> onPull
                    queueStatus == DownloadStatus.DOWNLOADING || queueStatus == DownloadStatus.QUEUED -> onPause
                    queueStatus == DownloadStatus.PAUSED || queueStatus == DownloadStatus.FAILED -> onResume
                    else -> onPull
                }
                val actionLabel = when {
                    isInstalled -> "Pulled"
                    queueStatus == DownloadStatus.DOWNLOADING -> "Pause"
                    queueStatus == DownloadStatus.QUEUED -> "Queued"
                    queueStatus == DownloadStatus.PAUSED -> "Resume"
                    queueStatus == DownloadStatus.FAILED -> "Retry"
                    hasActiveQueue -> "Queue"
                    else -> "Pull"
                }
                val actionIcon = when {
                    isInstalled -> null
                    queueStatus == DownloadStatus.DOWNLOADING || queueStatus == DownloadStatus.QUEUED -> Icons.Default.Pause
                    queueStatus == DownloadStatus.PAUSED -> Icons.Default.PlayArrow
                    queueStatus == DownloadStatus.FAILED -> Icons.Default.Refresh
                    else -> Icons.Default.Download
                }
                FilledTonalButton(
                    onClick = actionClick,
                    enabled = !isInstalled,
                    modifier = Modifier.testTag("curated_action_${model.id}")
                ) {
                    if (actionIcon != null) {
                        Icon(actionIcon, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                    }
                    Text(actionLabel, maxLines = 1, softWrap = false)
                }
            }
            if (!isInstalled && compatibility.level != CompatibilityLevel.GOOD) {
                CompatibilityBadge(compatibility)
            }
        }
    }
}

@Composable
private fun CompatibilityBadge(estimate: CompatibilityEstimate) {
    val bg = if (estimate.level == CompatibilityLevel.INSUFFICIENT) {
        MaterialTheme.colorScheme.errorContainer
    } else {
        MaterialTheme.colorScheme.tertiaryContainer
    }
    val fg = if (estimate.level == CompatibilityLevel.INSUFFICIENT) {
        MaterialTheme.colorScheme.onErrorContainer
    } else {
        MaterialTheme.colorScheme.onTertiaryContainer
    }
    Surface(shape = RoundedCornerShape(10.dp), color = bg, modifier = Modifier.fillMaxWidth()) {
        Text(
            text = estimate.message,
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
        )
    }
}

@Composable
fun CustomUrlPullCard(
    customUrl: String,
    onCustomUrlChange: (String) -> Unit,
    hasActiveQueue: Boolean,
    onPullCustomUrl: (String) -> Unit
) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp))
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Default.Link, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text("Pull Custom GGUF URL", style = MaterialTheme.typography.titleMedium)
            }
            Text(
                text = "Paste any direct Hugging Face resolve link ending in .gguf. Add multiple URLs to build a resumable download queue.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedTextField(
                value = customUrl,
                onValueChange = onCustomUrlChange,
                placeholder = { Text("https://huggingface.co/.../resolve/main/model.gguf") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("custom_gguf_url_input")
            )
            Button(
                onClick = { onPullCustomUrl(customUrl) },
                enabled = customUrl.isNotBlank(),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("pull_custom_url_button")
            ) {
                Icon(Icons.Default.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(if (hasActiveQueue) "Add URL to Queue" else "kush pull URL")
            }
        }
    }
}

@Composable
private fun MetadataTag(label: String) {
    Surface(shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

fun formatModelBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1024.0) String.format(Locale.US, "%.2f GB", mb / 1024.0)
    else String.format(Locale.US, "%.0f MB", mb)
}

private fun formatBytes(bytes: Long): String = formatModelBytes(bytes)
