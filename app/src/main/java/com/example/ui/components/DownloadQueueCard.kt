package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.download.DownloadControl
import com.example.data.local.DownloadQueueEntity
import com.example.data.local.DownloadStatus

@Composable
fun DownloadQueueCard(
    queue: List<DownloadQueueEntity>,
    speedsById: Map<String, Long>,
    onPause: (String) -> Unit,
    onResume: (String) -> Unit,
    onPauseAll: () -> Unit,
    onResumeAll: () -> Unit,
    onCancel: (String) -> Unit,
    onMoveUp: (String) -> Unit,
    onMoveDown: (String) -> Unit,
    onClearCompleted: () -> Unit
) {
    val activeCount = queue.count { it.statusEnum == DownloadStatus.DOWNLOADING }
    val queuedItems = queue.filter { it.statusEnum == DownloadStatus.QUEUED }
    val pausedOrFailedCount = queue.count {
        it.statusEnum == DownloadStatus.PAUSED || it.statusEnum == DownloadStatus.FAILED
    }
    val completedCount = queue.count { it.statusEnum == DownloadStatus.COMPLETED }

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f), RoundedCornerShape(18.dp))
            .testTag("download_queue_card")
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "DOWNLOAD QUEUE (${queue.size})",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    val summary = buildList {
                        if (activeCount > 0) add("$activeCount pulling")
                        if (queuedItems.isNotEmpty()) add("${queuedItems.size} queued")
                        if (pausedOrFailedCount > 0) add("$pausedOrFailedCount paused")
                        if (completedCount > 0) add("$completedCount done")
                    }.joinToString(" • ")
                    Text(
                        text = summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (activeCount + queuedItems.size > 0) {
                        TextButton(
                            onClick = onPauseAll,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            modifier = Modifier.testTag("pause_all_downloads_button")
                        ) {
                            Text("Pause all")
                        }
                    } else if (pausedOrFailedCount > 0) {
                        TextButton(
                            onClick = onResumeAll,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            modifier = Modifier.testTag("resume_all_downloads_button")
                        ) {
                            Text("Resume all")
                        }
                    }
                    if (completedCount > 0) {
                        TextButton(
                            onClick = onClearCompleted,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            modifier = Modifier.testTag("clear_completed_downloads_button")
                        ) {
                            Text("Clear")
                        }
                    }
                }
            }

            queue.forEachIndexed { index, item ->
                if (index > 0) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                }
                val queuedIdx = queuedItems.indexOfFirst { it.id == item.id }
                DownloadQueueRow(
                    item = item,
                    queuePosition = if (queuedIdx >= 0) queuedIdx + 1 else null,
                    canMoveUp = queuedIdx > 0,
                    canMoveDown = queuedIdx >= 0 && queuedIdx < queuedItems.lastIndex,
                    speedBytesPerSec = speedsById[item.id] ?: 0L,
                    onPause = { onPause(item.id) },
                    onResume = { onResume(item.id) },
                    onCancel = { onCancel(item.id) },
                    onMoveUp = { onMoveUp(item.id) },
                    onMoveDown = { onMoveDown(item.id) }
                )
            }
        }
    }
}

@Composable
private fun DownloadQueueRow(
    item: DownloadQueueEntity,
    queuePosition: Int?,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    speedBytesPerSec: Long,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit
) {
    val status = item.statusEnum
    val badgeText = when (status) {
        DownloadStatus.DOWNLOADING -> "PULLING"
        DownloadStatus.QUEUED -> if (queuePosition != null) "QUEUED #$queuePosition" else "QUEUED"
        DownloadStatus.PAUSED -> "PAUSED"
        DownloadStatus.COMPLETED -> "DONE"
        DownloadStatus.FAILED -> "FAILED"
    }
    val badgeBg = when (status) {
        DownloadStatus.DOWNLOADING -> MaterialTheme.colorScheme.primaryContainer
        DownloadStatus.QUEUED -> MaterialTheme.colorScheme.surfaceContainerHighest
        DownloadStatus.PAUSED -> MaterialTheme.colorScheme.tertiaryContainer
        DownloadStatus.COMPLETED -> MaterialTheme.colorScheme.secondaryContainer
        DownloadStatus.FAILED -> MaterialTheme.colorScheme.errorContainer
    }
    val badgeFg = when (status) {
        DownloadStatus.DOWNLOADING -> MaterialTheme.colorScheme.onPrimaryContainer
        DownloadStatus.QUEUED -> MaterialTheme.colorScheme.onSurfaceVariant
        DownloadStatus.PAUSED -> MaterialTheme.colorScheme.onTertiaryContainer
        DownloadStatus.COMPLETED -> MaterialTheme.colorScheme.onSecondaryContainer
        DownloadStatus.FAILED -> MaterialTheme.colorScheme.onErrorContainer
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = item.modelName,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Surface(shape = RoundedCornerShape(6.dp), color = badgeBg) {
                        Text(
                            text = badgeText,
                            style = MaterialTheme.typography.labelSmall,
                            color = badgeFg,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }

                val detailLine = buildString {
                    if (item.totalBytes > 0L) {
                        append("${formatModelBytes(item.bytesDownloaded)} / ${formatModelBytes(item.totalBytes)}")
                    } else if (item.bytesDownloaded > 0L) {
                        append("${formatModelBytes(item.bytesDownloaded)} saved")
                    } else if (status == DownloadStatus.QUEUED) {
                        append("Waiting in queue")
                    } else if (status == DownloadStatus.DOWNLOADING) {
                        append("Connecting...")
                    }
                    if (status == DownloadStatus.DOWNLOADING && speedBytesPerSec > 1024L) {
                        append(" • ${formatModelBytes(speedBytesPerSec)}/s")
                        val remaining = (item.totalBytes - item.bytesDownloaded).coerceAtLeast(0L)
                        DownloadControl.formatEta(remaining, speedBytesPerSec)?.let { append(" • $it") }
                    }
                }
                if (detailLine.isNotEmpty()) {
                    Text(
                        text = detailLine,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                if (canMoveUp) {
                    IconButton(onClick = onMoveUp, modifier = Modifier.testTag("queue_up_${item.id}")) {
                        Icon(
                            Icons.Default.ArrowUpward,
                            contentDescription = "Move up in queue",
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (canMoveDown) {
                    IconButton(onClick = onMoveDown, modifier = Modifier.testTag("queue_down_${item.id}")) {
                        Icon(
                            Icons.Default.ArrowDownward,
                            contentDescription = "Move down in queue",
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                when (status) {
                    DownloadStatus.DOWNLOADING, DownloadStatus.QUEUED -> {
                        IconButton(onClick = onPause, modifier = Modifier.testTag("queue_pause_${item.id}")) {
                            Icon(
                                Icons.Default.Pause,
                                contentDescription = "Pause download",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    DownloadStatus.PAUSED -> {
                        IconButton(onClick = onResume, modifier = Modifier.testTag("queue_resume_${item.id}")) {
                            Icon(
                                Icons.Default.PlayArrow,
                                contentDescription = "Resume download",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    DownloadStatus.FAILED -> {
                        IconButton(onClick = onResume, modifier = Modifier.testTag("queue_retry_${item.id}")) {
                            Icon(
                                Icons.Default.Refresh,
                                contentDescription = "Retry download",
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                    DownloadStatus.COMPLETED -> {
                        Icon(
                            Icons.Default.CheckCircle,
                            contentDescription = "Completed",
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier
                                .padding(horizontal = 12.dp)
                                .size(20.dp)
                        )
                    }
                }
                IconButton(onClick = onCancel, modifier = Modifier.testTag("queue_cancel_${item.id}")) {
                    Icon(
                        Icons.Default.Close,
                        contentDescription = if (status == DownloadStatus.COMPLETED) "Dismiss" else "Cancel download",
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        AnimatedVisibility(visible = status != DownloadStatus.COMPLETED) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                val indicatorColor = when (status) {
                    DownloadStatus.PAUSED -> MaterialTheme.colorScheme.tertiary
                    DownloadStatus.FAILED -> MaterialTheme.colorScheme.error
                    else -> MaterialTheme.colorScheme.primary
                }
                if (status == DownloadStatus.DOWNLOADING && item.totalBytes <= 0L) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp),
                        color = indicatorColor,
                        trackColor = trackColor
                    )
                } else if (item.totalBytes > 0L) {
                    LinearProgressIndicator(
                        progress = { item.progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp),
                        color = indicatorColor,
                        trackColor = trackColor
                    )
                }
                if (status == DownloadStatus.FAILED && !item.errorMessage.isNullOrBlank()) {
                    Text(
                        text = item.errorMessage,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }
}
