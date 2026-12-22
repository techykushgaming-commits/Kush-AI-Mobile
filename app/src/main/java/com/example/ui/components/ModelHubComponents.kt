package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Lan
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.UnfoldLess
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.HideImage
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import com.example.R
import com.example.data.download.CuratedGgufModel
import com.example.data.download.ProjectionModelOption
import com.example.data.local.DownloadStatus
import com.example.data.local.LocalModelEntity
import com.example.data.preferences.ModelAdvancedSettings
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
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isLoaded || isSelected) MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f)
            else MaterialTheme.colorScheme.background
        ),
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = if (isLoaded) 1.25.dp else 1.dp,
                color = if (isLoaded) MaterialTheme.colorScheme.primary.copy(alpha = 0.65f) else MaterialTheme.colorScheme.outlineVariant,
                shape = RoundedCornerShape(20.dp)
            )
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = if (hasVision) Icons.Outlined.Visibility else Icons.Outlined.ChatBubbleOutline,
                    contentDescription = if (hasVision) "Vision model" else "Text model",
                    tint = if (hasVision) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = model.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (model.sizeBytes > 0) {
                        Icon(
                            imageVector = Icons.Outlined.Memory,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = formatBytes(model.sizeBytes),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    if (isLoaded) {
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary)
                        )
                    }
                }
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
    settings: ModelAdvancedSettings,
    isInstalled: Boolean,
    isExpanded: Boolean,
    queueStatus: DownloadStatus?,
    hasActiveQueue: Boolean,
    compatibility: CompatibilityEstimate,
    projectionQueueStatus: (ProjectionModelOption) -> DownloadStatus?,
    onPull: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onOpenSettings: () -> Unit,
    onRequestRemove: () -> Unit,
    onToggleExpand: () -> Unit,
    onToggleVision: (Boolean) -> Unit,
    onProjectionAction: (ProjectionModelOption) -> Unit,
    onOpenHuggingFace: () -> Unit
) {
    val effectiveName = settings.displayName.ifBlank { model.name }
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.background,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(20.dp))
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = if (model.supportsVision) Icons.Outlined.Visibility else Icons.Outlined.ChatBubbleOutline,
                    contentDescription = if (model.supportsVision) "Vision model" else "Text model",
                    tint = if (model.supportsVision) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = effectiveName,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Memory,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = model.sizeEstimate.removePrefix("~"),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }

            if (!isInstalled && compatibility.level != CompatibilityLevel.GOOD) {
                CompatibilityBadge(compatibility)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                val actionClick = when {
                    isInstalled -> onPull
                    queueStatus == DownloadStatus.DOWNLOADING || queueStatus == DownloadStatus.QUEUED -> onPause
                    queueStatus == DownloadStatus.PAUSED || queueStatus == DownloadStatus.FAILED -> onResume
                    else -> onPull
                }
                val actionLabel = when {
                    isInstalled -> "Downloaded"
                    queueStatus == DownloadStatus.DOWNLOADING -> "Pause"
                    queueStatus == DownloadStatus.QUEUED -> "Queued"
                    queueStatus == DownloadStatus.PAUSED -> "Resume"
                    queueStatus == DownloadStatus.FAILED -> "Retry"
                    hasActiveQueue -> "Queue"
                    else -> "Download"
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
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f),
                        contentColor = MaterialTheme.colorScheme.primary
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("curated_action_${model.id}")
                ) {
                    if (actionIcon != null) {
                        Icon(actionIcon, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    Text(actionLabel, maxLines = 1, softWrap = false)
                }

                Spacer(modifier = Modifier.width(4.dp))

                IconButton(
                    onClick = onOpenSettings,
                    modifier = Modifier.testTag("curated_settings_${model.id}")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Settings,
                        contentDescription = "Model settings",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(
                    onClick = onRequestRemove,
                    modifier = Modifier.testTag("curated_remove_${model.id}")
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Remove model from list",
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(
                    onClick = onToggleExpand,
                    modifier = Modifier.testTag("curated_more_${model.id}")
                ) {
                    Icon(
                        imageVector = if (isExpanded) Icons.Default.UnfoldLess else Icons.Default.UnfoldMore,
                        contentDescription = if (isExpanded) "Collapse model details" else "Expand model details",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            AnimatedVisibility(visible = isExpanded) {
                CuratedModelDetailsPanel(
                    model = model,
                    settings = settings,
                    projectionQueueStatus = projectionQueueStatus,
                    onToggleVision = onToggleVision,
                    onProjectionAction = onProjectionAction,
                    onOpenHuggingFace = onOpenHuggingFace
                )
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
