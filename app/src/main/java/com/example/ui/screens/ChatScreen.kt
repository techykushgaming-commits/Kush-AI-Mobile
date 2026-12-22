package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AddComment
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.ui.platform.LocalContext
import com.example.data.backup.ChatExportHelper
import com.example.data.engine.EngineLoadState
import com.example.data.local.ChatMessageEntity
import com.example.data.local.LocalModelEntity
import com.example.data.local.MessageRole
import com.example.data.preferences.UserPreferences
import com.example.data.telemetry.DeviceHardwareInfo
import com.example.ui.components.ActiveModelSelectorPill
import com.example.ui.components.ChatMessageBubble
import com.example.ui.components.EmptyChatState
import com.example.ui.components.StreamingAssistantBubble
import com.example.ui.components.VisionImageAttachmentPreview
import com.example.ui.viewmodel.BranchInfo
import com.example.ui.viewmodel.ContextUsage

private val slashCommands = listOf(
    "/clear" to "Clear current conversation",
    "/stats" to "Show RAM, CPU & loaded GGUF stats",
    "/system " to "Set custom system prompt",
    "/unload" to "Unload model from RAM",
    "/help" to "List available commands"
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    models: List<LocalModelEntity>,
    activeModel: LocalModelEntity?,
    preferences: UserPreferences,
    engineLoadState: EngineLoadState,
    messages: List<ChatMessageEntity>,
    branchInfoMap: Map<String, BranchInfo>,
    contextUsage: ContextUsage,
    hardwareInfo: DeviceHardwareInfo,
    isGenerating: Boolean,
    streamingContent: String,
    liveTokensPerSec: Double,
    liveTokenCount: Int,
    selectedImageUri: Uri?,
    onSelectImageUri: (Uri?) -> Unit,
    onOpenDrawer: () -> Unit,
    onNewChat: () -> Unit,
    onClearChat: () -> Unit,
    onSelectLocalModel: (LocalModelEntity) -> Unit,
    onSwitchToLocal: () -> Unit,
    onNavigateToModels: () -> Unit,
    onSendMessage: (String, Uri?) -> Unit,
    onStopGeneration: () -> Unit,
    onRegenerate: () -> Unit,
    onContinue: () -> Unit,
    onSwitchBranch: (groupId: String, targetId: String) -> Unit,
    onEditMessage: (message: ChatMessageEntity, newContent: String, resend: Boolean) -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var inputText by rememberSaveable { mutableStateOf("") }
    var modelMenuExpanded by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current

    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            onSelectImageUri(uri)
        }
    }

    val isRemote = preferences.useRemoteOllama && preferences.activeOllamaModel.isNotBlank()
    val visionEnabled = !isRemote && !activeModel?.mmprojUriOrPath.isNullOrBlank()
    val activeLabel = when {
        isRemote -> "${preferences.activeOllamaModel} (LAN)"
        activeModel != null -> activeModel.name
        else -> "Select Model"
    }

    val density = LocalDensity.current
    val imeInsets = WindowInsets.ime
    val navBarInsets = WindowInsets.navigationBars
    val isImeVisible by remember {
        derivedStateOf { imeInsets.getBottom(density) > navBarInsets.getBottom(density) }
    }

    LaunchedEffect(messages.size) {
        val total = messages.size + if (isGenerating) 1 else 0
        if (total > 0) {
            listState.animateScrollToItem((total - 1).coerceAtLeast(0))
        }
    }

    LaunchedEffect(isImeVisible) {
        val total = messages.size + if (isGenerating) 1 else 0
        if (isImeVisible && total > 0) {
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            if (lastVisible >= total - 3) {
                listState.animateScrollToItem((total - 1).coerceAtLeast(0))
            }
        }
    }

    LaunchedEffect(isGenerating, streamingContent.length) {
        if (isGenerating && !listState.canScrollForward) {
            val total = messages.size + 1
            listState.scrollToItem((total - 1).coerceAtLeast(0))
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        TopAppBar(
            colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            navigationIcon = {
                IconButton(
                    onClick = onOpenDrawer,
                    modifier = Modifier.testTag("history_drawer_button")
                ) {
                    Icon(imageVector = Icons.Default.Menu, contentDescription = "Open chat history")
                }
            },
            title = {
                ActiveModelSelectorPill(
                    models = models,
                    activeLabel = activeLabel,
                    isRemote = isRemote,
                    engineLoadState = engineLoadState,
                    expanded = modelMenuExpanded,
                    onExpandedChange = { modelMenuExpanded = it },
                    onSelectLocalModel = onSelectLocalModel,
                    onSwitchToLocal = onSwitchToLocal,
                    onNavigateToModels = onNavigateToModels
                )
            },
            actions = {
                if (messages.isNotEmpty()) {
                    IconButton(
                        onClick = onClearChat,
                        modifier = Modifier.testTag("clear_chat_button")
                    ) {
                        Icon(imageVector = Icons.Outlined.DeleteSweep, contentDescription = "Clear conversation")
                    }
                }
                IconButton(
                    onClick = onNewChat,
                    modifier = Modifier.testTag("new_chat_button")
                ) {
                    Icon(imageVector = Icons.Default.AddComment, contentDescription = "New chat")
                }
            }
        )

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.TopCenter
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 760.dp)
            ) {
                if (messages.isEmpty() && !isGenerating) {
                    EmptyChatState(
                        hasAnyModel = models.isNotEmpty() || isRemote,
                        activeModelName = activeModel?.name ?: preferences.activeOllamaModel.takeIf { isRemote },
                        engineLoadState = engineLoadState,
                        onNavigateToModels = onNavigateToModels,
                        onPromptClick = { prompt -> onSendMessage(prompt, null) }
                    )
                } else {
                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(messages, key = { it.id }) { msg ->
                            ChatMessageBubble(
                                message = msg,
                                isLastAssistant = msg == messages.lastOrNull { it.role == MessageRole.ASSISTANT.name },
                                isGenerating = isGenerating,
                                branchInfo = branchInfoMap[msg.id],
                                onSwitchBranch = onSwitchBranch,
                                onCopy = {
                                    clipboard.setText(AnnotatedString(msg.content))
                                    onShowMessage("Copied to clipboard")
                                },
                                onShare = {
                                    val shareTitle = if (msg.role == MessageRole.USER.name) "Share Prompt" else "Share Kush AI Reply"
                                    ChatExportHelper.sharePlainText(context, shareTitle, msg.content)
                                },
                                onCopiedToast = { onShowMessage("Copied to clipboard") },
                                onRegenerate = onRegenerate,
                                onContinue = onContinue,
                                onEditMessage = onEditMessage
                            )
                        }

                        if (isGenerating) {
                            item(key = "streaming_bubble") {
                                StreamingAssistantBubble(
                                    content = streamingContent,
                                    tokensPerSec = liveTokensPerSec,
                                    tokenCount = liveTokenCount
                                )
                            }
                        }
                    }
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 760.dp)
                .align(Alignment.CenterHorizontally)
        ) {
            AnimatedVisibility(visible = inputText.startsWith("/")) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    slashCommands.forEach { (cmd, desc) ->
                        AssistChip(
                            onClick = {
                                if (cmd.endsWith(" ")) {
                                    inputText = cmd
                                } else {
                                    onSendMessage(cmd, null)
                                    inputText = ""
                                }
                            },
                            label = { Text("$cmd  $desc", style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }
            }

            AnimatedVisibility(visible = selectedImageUri != null) {
                selectedImageUri?.let { uri ->
                    Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                        VisionImageAttachmentPreview(
                            uri = uri,
                            onRemove = { onSelectImageUri(null) }
                        )
                    }
                }
            }

            if (messages.isNotEmpty() || hardwareInfo.isWarm || hardwareInfo.isHot || preferences.lowPowerMode) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    val meterColor = when {
                        contextUsage.ratio >= 0.9f -> MaterialTheme.colorScheme.error
                        contextUsage.ratio >= 0.72f -> MaterialTheme.colorScheme.tertiary
                        else -> MaterialTheme.colorScheme.primary
                    }
                    LinearProgressIndicator(
                        progress = { contextUsage.ratio },
                        color = meterColor,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("context_usage_meter")
                    )
                    Text(
                        text = "ctx ${contextUsage.usedTokens}/${contextUsage.maxTokens}",
                        style = MaterialTheme.typography.labelSmall,
                        color = meterColor
                    )
                    if (hardwareInfo.isHot || hardwareInfo.isWarm || preferences.lowPowerMode) {
                        val badgeText = when {
                            hardwareInfo.isHot -> "${hardwareInfo.batteryTempC}°C HOT"
                            hardwareInfo.isWarm -> "${hardwareInfo.batteryTempC}°C"
                            else -> "LOW PWR"
                        }
                        Text(
                            text = badgeText,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (hardwareInfo.isHot) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.tertiary
                        )
                    }
                }
            }
        }

        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 2.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 760.dp)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (visionEnabled) {
                        IconButton(
                            onClick = {
                                imagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            },
                            enabled = !isGenerating,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("attach_image_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.AddPhotoAlternate,
                                contentDescription = "Attach image for vision",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }

                    OutlinedTextField(
                        value = inputText,
                        onValueChange = { inputText = it },
                        placeholder = {
                            Text(
                                text = when {
                                    models.isEmpty() && !isRemote -> "Import a .gguf model or type /help..."
                                    visionEnabled -> "Ask about text or attach an image..."
                                    else -> "Message Kush AI or type / for commands..."
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        maxLines = 5,
                        shape = RoundedCornerShape(24.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow
                        ),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(
                            onSend = {
                                if (!isGenerating && (inputText.isNotBlank() || selectedImageUri != null)) {
                                    onSendMessage(inputText, selectedImageUri)
                                    inputText = ""
                                }
                            }
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("chat_input")
                    )

                    if (isGenerating) {
                        FilledIconButton(
                            onClick = onStopGeneration,
                            colors = IconButtonDefaults.filledIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.error
                            ),
                            modifier = Modifier
                                .size(52.dp)
                                .testTag("stop_button")
                        ) {
                            Icon(imageVector = Icons.Default.Stop, contentDescription = "Stop generation")
                        }
                    } else {
                        val canSend = inputText.isNotBlank() || selectedImageUri != null
                        FilledIconButton(
                            onClick = {
                                if (canSend) {
                                    onSendMessage(inputText, selectedImageUri)
                                    inputText = ""
                                }
                            },
                            enabled = canSend,
                            modifier = Modifier
                                .size(52.dp)
                                .testTag("send_button")
                        ) {
                            Icon(imageVector = Icons.AutoMirrored.Filled.Send, contentDescription = "Send prompt")
                        }
                    }
                }
            }
        }
    }
}
