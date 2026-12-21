package com.example.ui.components

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.engine.EngineLoadState
import com.example.data.local.ChatMessageEntity
import com.example.data.local.LocalModelEntity
import com.example.data.local.MessageRole
import com.example.ui.viewmodel.BranchInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

private val starterPrompts = listOf(
    "Explain how quantized GGUF models work on mobile",
    "Write a clean Kotlin coroutine retry helper",
    "Compare 4-bit Q4_K_M vs 8-bit Q8_0 quantization",
    "Help me brainstorm a weekend side project"
)

@Composable
fun ActiveModelSelectorPill(
    models: List<LocalModelEntity>,
    activeLabel: String,
    isRemote: Boolean,
    engineLoadState: EngineLoadState,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onSelectLocalModel: (LocalModelEntity) -> Unit,
    onSwitchToLocal: () -> Unit,
    onNavigateToModels: () -> Unit
) {
    Box {
        Surface(
            onClick = { onExpandedChange(true) },
            shape = RoundedCornerShape(50),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier
                .testTag("active_model_pill")
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(50))
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val dotColor = when {
                    isRemote -> MaterialTheme.colorScheme.secondary
                    engineLoadState is EngineLoadState.Loaded -> MaterialTheme.colorScheme.primary
                    engineLoadState is EngineLoadState.Loading -> MaterialTheme.colorScheme.tertiary
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                }
                if (engineLoadState is EngineLoadState.Loading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(12.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.tertiary
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(dotColor)
                    )
                }
                Text(
                    text = activeLabel,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 180.dp)
                )
            }
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { onExpandedChange(false) }
        ) {
            if (models.isEmpty() && !isRemote) {
                DropdownMenuItem(
                    text = { Text("Import or pull a GGUF model...") },
                    leadingIcon = { Icon(Icons.Default.Memory, contentDescription = null) },
                    onClick = {
                        onExpandedChange(false)
                        onNavigateToModels()
                    }
                )
            } else {
                models.forEach { model ->
                    val isLoaded = engineLoadState is EngineLoadState.Loaded &&
                        engineLoadState.modelId == model.id && !isRemote
                    val visionSuffix = if (!model.mmprojUriOrPath.isNullOrBlank()) " • Vision" else ""
                    DropdownMenuItem(
                        text = {
                            Column {
                                Text(model.name, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "${model.quantization} • ${model.architecture}$visionSuffix",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        },
                        trailingIcon = {
                            if (isLoaded) {
                                Text(
                                    "ACTIVE",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        },
                        onClick = {
                            onExpandedChange(false)
                            onSwitchToLocal()
                            onSelectLocalModel(model)
                        }
                    )
                }
                DropdownMenuItem(
                    text = { Text("Manage models & Ollama LAN") },
                    leadingIcon = { Icon(Icons.Default.Terminal, contentDescription = null) },
                    onClick = {
                        onExpandedChange(false)
                        onNavigateToModels()
                    }
                )
            }
        }
    }
}

@Composable
fun EmptyChatState(
    hasAnyModel: Boolean,
    activeModelName: String?,
    engineLoadState: EngineLoadState,
    onNavigateToModels: () -> Unit,
    onPromptClick: (String) -> Unit
) {
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Card(
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(24.dp))
            ) {
                Box(modifier = Modifier.fillMaxWidth()) {
                    Image(
                        painter = painterResource(id = R.drawable.img_kush_hero_1797352019021),
                        contentDescription = "Kush AI offline neural studio",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(172.dp)
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(172.dp)
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(
                                        Color.Transparent,
                                        MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.85f),
                                        MaterialTheme.colorScheme.surfaceContainer
                                    )
                                )
                            )
                    )
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(20.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Default.Bolt, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text("KUSH AI STUDIO", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = if (hasAnyModel) "Ready on ${activeModelName ?: "Local GGUF"}" else "Private Offline GGUF Runner",
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = if (hasAnyModel) {
                                if (engineLoadState is EngineLoadState.Loaded) "Weights loaded in RAM. Zero cloud calls."
                                else "Send a prompt below to load weights & stream tokens."
                            } else {
                                "Import any .gguf model from your device, pull a compact starter model, or bridge to Ollama on your LAN."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (!hasAnyModel) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 20.dp, end = 20.dp, bottom = 20.dp)
                    ) {
                        Button(
                            onClick = onNavigateToModels,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("empty_open_models_button")
                        ) {
                            Icon(Icons.Default.Memory, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Open Models Hub")
                        }
                    }
                }
            }
        }

        item {
            Text(
                text = "QUICK PROMPTS",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }

        items(starterPrompts) { prompt ->
            Surface(
                onClick = { if (hasAnyModel) onPromptClick(prompt) else onNavigateToModels() },
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.AutoAwesome,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(text = prompt, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                }
            }
        }
    }
}

@Composable
fun ChatMessageBubble(
    message: ChatMessageEntity,
    isLastAssistant: Boolean,
    isGenerating: Boolean,
    branchInfo: BranchInfo?,
    onSwitchBranch: (groupId: String, targetId: String) -> Unit,
    onCopy: () -> Unit,
    onShare: () -> Unit,
    onCopiedToast: () -> Unit,
    onRegenerate: () -> Unit,
    onContinue: () -> Unit,
    onEditMessage: (message: ChatMessageEntity, newContent: String, resend: Boolean) -> Unit
) {
    when (message.role) {
        MessageRole.USER.name -> {
            UserMessageBubbleWithMenu(
                message = message,
                isGenerating = isGenerating,
                onCopyAll = { onCopy() },
                onShare = { onShare() },
                onEditMessage = onEditMessage
            )
        }

        MessageRole.SYSTEM.name -> {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
            ) {
                Text(
                    text = message.content,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.padding(14.dp)
                )
            }
        }

        else -> {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                MarkdownMessageText(content = message.content, onCopied = onCopiedToast)

                if (message.tokenCount > 0) {
                    val tpsStr = String.format(Locale.US, "%.1f", message.tokensPerSec)
                    Text(
                        text = "$tpsStr tok/s • ${message.tokenCount} tok",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.tertiary
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    if (branchInfo != null && branchInfo.totalCount > 1) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = { branchInfo.prevMessageId?.let { onSwitchBranch(branchInfo.groupId, it) } },
                                enabled = branchInfo.prevMessageId != null && !isGenerating,
                                modifier = Modifier.size(48.dp).testTag("branch_prev_button")
                            ) {
                                Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Previous reply", modifier = Modifier.size(18.dp))
                            }
                            Text(
                                text = "${branchInfo.currentIndex + 1}/${branchInfo.totalCount}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            IconButton(
                                onClick = { branchInfo.nextMessageId?.let { onSwitchBranch(branchInfo.groupId, it) } },
                                enabled = branchInfo.nextMessageId != null && !isGenerating,
                                modifier = Modifier.size(48.dp).testTag("branch_next_button")
                            ) {
                                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Next reply", modifier = Modifier.size(18.dp))
                            }
                        }
                    } else {
                        Spacer(modifier = Modifier.width(1.dp))
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onCopy, modifier = Modifier.size(48.dp)) {
                            Icon(
                                imageVector = Icons.Outlined.ContentCopy,
                                contentDescription = "Copy response",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        IconButton(onClick = onShare, modifier = Modifier.size(48.dp).testTag("share_response_button")) {
                            Icon(
                                imageVector = Icons.Outlined.Share,
                                contentDescription = "Share response",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        if (isLastAssistant && !isGenerating) {
                            IconButton(onClick = onContinue, modifier = Modifier.size(48.dp).testTag("continue_response_button")) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                                    contentDescription = "Continue generating",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            IconButton(onClick = onRegenerate, modifier = Modifier.size(48.dp).testTag("regenerate_response_button")) {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = "Regenerate response",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun StreamingAssistantBubble(
    content: String,
    tokensPerSec: Double,
    tokenCount: Int
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f), RoundedCornerShape(18.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (content.isBlank()) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = "Evaluating prompt & warming KV cache...",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        } else {
            MarkdownMessageText(content = content, isStreaming = true)
            val tpsStr = String.format(Locale.US, "%.1f", tokensPerSec)
            Text(
                text = "STREAMING • $tpsStr tok/s • $tokenCount tok",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}
