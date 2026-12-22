package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.download.CuratedGgufModel
import com.example.data.download.ProjectionModelOption
import com.example.data.local.ChatTemplateType
import com.example.data.local.DownloadStatus
import com.example.data.preferences.ModelAdvancedSettings

@Composable
fun RemoveCuratedModelDialog(
    modelName: String,
    onDismiss: () -> Unit,
    onConfirmRemove: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = { Text("Remove Model") },
        text = {
            Text(
                text = "Are you sure you want to remove this model from the list?",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("remove_model_cancel")
            ) {
                Text("CANCEL")
            }
        },
        confirmButton = {
            TextButton(
                onClick = onConfirmRemove,
                modifier = Modifier.testTag("remove_model_confirm")
            ) {
                Text("REMOVE", color = MaterialTheme.colorScheme.primary)
            }
        }
    )
}

@Composable
fun CuratedModelDetailsPanel(
    model: CuratedGgufModel,
    settings: ModelAdvancedSettings,
    projectionQueueStatus: (ProjectionModelOption) -> DownloadStatus?,
    onToggleVision: (Boolean) -> Unit,
    onProjectionAction: (ProjectionModelOption) -> Unit,
    onOpenHuggingFace: () -> Unit
) {
    val effectiveName = settings.displayName.ifBlank { model.name }
    val visionChecked = model.supportsVision && (settings.visionEnabled || settings.selectedMmprojFileName != null)

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        DetailsInfoBox(label = "Model Name", value = effectiveName)

        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = model.description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
            )
        }

        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Visibility,
                        contentDescription = null,
                        tint = if (model.supportsVision) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                    Column {
                        Text(
                            text = "Vision",
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (model.supportsVision) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (!model.supportsVision) {
                            Text(
                                text = "Text-only model",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                Switch(
                    checked = visionChecked,
                    onCheckedChange = onToggleVision,
                    enabled = model.supportsVision,
                    modifier = Modifier.testTag("curated_vision_switch_${model.id}")
                )
            }
        }

        if (model.projectionModels.isNotEmpty()) {
            ProjectionModelsSectionCard(
                projectionModels = model.projectionModels,
                selectedFileName = settings.selectedMmprojFileName,
                queueStatusFor = projectionQueueStatus,
                useCheckStyle = true,
                onProjectionClick = onProjectionAction
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            DetailsInfoBox(
                label = "Parameters:",
                value = model.parameterLabel.ifBlank { "—" },
                modifier = Modifier.weight(1f)
            )
            DetailsInfoBox(
                label = "Author",
                value = model.resolvedAuthor,
                modifier = Modifier.weight(1f)
            )
        }

        if (model.resolvedHuggingFaceUrl.isNotBlank()) {
            OutlinedButton(
                onClick = onOpenHuggingFace,
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("open_hf_card_${model.id}")
            ) {
                Icon(
                    imageVector = Icons.Default.OpenInNew,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("View Model Card on Hugging Face", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun DetailsInfoBox(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = value,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ProjectionModelsSectionCard(
    projectionModels: List<ProjectionModelOption>,
    selectedFileName: String?,
    queueStatusFor: (ProjectionModelOption) -> DownloadStatus?,
    useCheckStyle: Boolean,
    onProjectionClick: (ProjectionModelOption) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Projection Models",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (projectionModels.isEmpty()) {
                Text(
                    text = "No bundled projection model for this GGUF. Attach a local mmproj.gguf on the Ready to Use card after downloading.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                projectionModels.forEach { proj ->
                    val status = queueStatusFor(proj)
                    val isSelected = selectedFileName == proj.fileName || status == DownloadStatus.COMPLETED
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(
                                width = 1.dp,
                                color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                shape = RoundedCornerShape(12.dp)
                            )
                            .clickable { onProjectionClick(proj) }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(3.dp)
                                    .height(34.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(MaterialTheme.colorScheme.primary)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = proj.fileName.removeSuffix(".gguf"),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val sub = when (status) {
                                    DownloadStatus.DOWNLOADING -> "${proj.sizeLabel} • Downloading"
                                    DownloadStatus.QUEUED -> "${proj.sizeLabel} • Queued"
                                    DownloadStatus.COMPLETED -> "${proj.sizeLabel} • Ready"
                                    else -> proj.sizeLabel
                                }
                                Text(
                                    text = sub,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
                                modifier = Modifier.size(34.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = if (useCheckStyle && isSelected) Icons.Default.Check
                                        else if (status == DownloadStatus.COMPLETED) Icons.Default.Check
                                        else Icons.Default.Download,
                                        contentDescription = "Projection model action",
                                        tint = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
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
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ModelSettingsBottomSheet(
    model: CuratedGgufModel,
    settings: ModelAdvancedSettings,
    projectionQueueStatus: (ProjectionModelOption) -> DownloadStatus?,
    onSaveSettings: (ModelAdvancedSettings) -> Unit,
    onDownloadProjection: (ProjectionModelOption) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var nameInput by remember(model.id, settings.displayName) {
        mutableStateOf(settings.displayName.ifBlank { model.name })
    }
    var systemPromptInput by remember(model.id, settings.systemPrompt) {
        mutableStateOf(settings.systemPrompt)
    }
    var newStopWord by remember { mutableStateOf("") }
    var showTemplatePicker by remember { mutableStateOf(false) }

    val selectedTemplate = runCatching {
        ChatTemplateType.valueOf(settings.chatTemplate)
    }.getOrDefault(model.chatTemplate)

    val commitStopWord: () -> Unit = {
        val trimmed = newStopWord.trim()
        if (trimmed.isNotEmpty() && trimmed !in settings.stopWords) {
            onSaveSettings(settings.copy(stopWords = settings.stopWords + trimmed))
        }
        newStopWord = ""
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Model Settings", style = MaterialTheme.typography.titleLarge)
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("model_settings_close")
                ) {
                    Icon(Icons.Default.Close, contentDescription = "Close model settings")
                }
            }

            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(20.dp))
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("Model Name", style = MaterialTheme.typography.labelLarge)
                    OutlinedTextField(
                        value = nameInput,
                        onValueChange = {
                            nameInput = it
                            onSaveSettings(settings.copy(displayName = it))
                        },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("model_settings_name")
                    )

                    SettingsSwitchRow(
                        label = "BOS",
                        checked = settings.addBos,
                        testTag = "model_settings_bos",
                        onCheckedChange = { onSaveSettings(settings.copy(addBos = it)) }
                    )
                    SettingsSwitchRow(
                        label = "EOS",
                        checked = settings.addEos,
                        testTag = "model_settings_eos",
                        onCheckedChange = { onSaveSettings(settings.copy(addEos = it)) }
                    )
                    SettingsSwitchRow(
                        label = "Add Generation Prompt",
                        checked = settings.addGenerationPrompt,
                        testTag = "model_settings_add_gen_prompt",
                        onCheckedChange = { onSaveSettings(settings.copy(addGenerationPrompt = it)) }
                    )

                    OutlinedTextField(
                        value = systemPromptInput,
                        onValueChange = {
                            systemPromptInput = it
                            onSaveSettings(settings.copy(systemPrompt = it))
                        },
                        placeholder = { Text("System Prompt") },
                        minLines = 2,
                        maxLines = 4,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("model_settings_system_prompt")
                    )

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Template:", style = MaterialTheme.typography.bodyLarge)
                            Text(
                                text = selectedTemplate.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        TextButton(
                            onClick = { showTemplatePicker = true },
                            modifier = Modifier.testTag("model_settings_template_edit")
                        ) {
                            Text("Edit")
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    Text(
                        text = "STOP WORDS",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (settings.stopWords.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            settings.stopWords.forEach { word ->
                                InputChip(
                                    selected = false,
                                    onClick = {
                                        onSaveSettings(settings.copy(stopWords = settings.stopWords - word))
                                    },
                                    label = { Text(word) },
                                    trailingIcon = {
                                        Icon(
                                            Icons.Default.Close,
                                            contentDescription = "Remove stop word $word",
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                )
                            }
                        }
                    }
                    OutlinedTextField(
                        value = newStopWord,
                        onValueChange = { newStopWord = it },
                        placeholder = { Text("Add new stop word") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { commitStopWord() }),
                        trailingIcon = {
                            IconButton(
                                onClick = commitStopWord,
                                modifier = Modifier.testTag("model_settings_add_stop")
                            ) {
                                Icon(Icons.Default.Add, contentDescription = "Add stop word")
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("model_settings_stop_input")
                    )
                }
            }

            Text(
                text = "Multimodal Settings",
                style = MaterialTheme.typography.titleMedium
            )
            ProjectionModelsSectionCard(
                projectionModels = model.projectionModels,
                selectedFileName = settings.selectedMmprojFileName,
                queueStatusFor = projectionQueueStatus,
                useCheckStyle = false,
                onProjectionClick = onDownloadProjection
            )
        }
    }

    if (showTemplatePicker) {
        AlertDialog(
            onDismissRequest = { showTemplatePicker = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text("Chat Template") },
            text = {
                Column {
                    ChatTemplateType.entries.forEach { template ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onSaveSettings(settings.copy(chatTemplate = template.name))
                                    showTemplatePicker = false
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = selectedTemplate == template,
                                onClick = {
                                    onSaveSettings(settings.copy(chatTemplate = template.name))
                                    showTemplatePicker = false
                                }
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(template.label, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showTemplatePicker = false }) { Text("Close") }
            }
        )
    }
}

@Composable
private fun SettingsSwitchRow(
    label: String,
    checked: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge)
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}
