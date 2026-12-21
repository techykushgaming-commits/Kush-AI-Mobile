package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.example.data.local.ChatTemplateType
import com.example.data.local.LocalModelEntity
import com.example.data.preferences.ThemeMode
import com.example.data.preferences.UserPreferences
import com.example.data.telemetry.DeviceHardwareInfo
import com.example.ui.components.AiMemoryCard
import com.example.ui.components.ParameterSlider
import com.example.ui.components.PerformanceThermalCard
import com.example.ui.components.StudioAppearanceCard
import com.example.ui.theme.JetBrainsMonoFontFamily
import java.util.Locale
import kotlin.math.roundToInt

private val personaPresets = listOf(
    "General" to LocalModelEntity.DEFAULT_SYSTEM_PROMPT,
    "Kotlin Pro" to "You are an expert Android & Kotlin engineer. Give concise, idiomatic, production-ready answers.",
    "Terminal" to "Be ultra concise. Answer in bullet points or commands with minimal prose.",
    "Tutor" to "Explain concepts step by step using clear analogies and short examples."
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelfileScreen(
    activeModel: LocalModelEntity?,
    preferences: UserPreferences,
    hardwareInfo: DeviceHardwareInfo,
    onSaveModelConfig: (LocalModelEntity) -> Unit,
    onNavigateToModels: () -> Unit,
    onSetThemeMode: (ThemeMode) -> Unit,
    onSetDefaultThreads: (Int) -> Unit,
    onSetMemoryTurnLimit: (Int) -> Unit,
    onSetKvCachePersistence: (Boolean) -> Unit,
    onSetLowPowerMode: (Boolean) -> Unit,
    onSetAutoThrottleThermal: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val clipboard = LocalClipboardManager.current
    val maxThreads = remember { Runtime.getRuntime().availableProcessors().coerceIn(4, 12) }

    var systemPrompt by remember(activeModel?.id) {
        mutableStateOf(activeModel?.systemPrompt ?: LocalModelEntity.DEFAULT_SYSTEM_PROMPT)
    }
    var chatTemplate by remember(activeModel?.id) {
        mutableStateOf(
            activeModel?.chatTemplate?.let {
                runCatching { ChatTemplateType.valueOf(it) }.getOrNull()
            } ?: ChatTemplateType.AUTO
        )
    }
    var temperature by remember(activeModel?.id) {
        mutableDoubleStateOf(activeModel?.temperature ?: 0.7)
    }
    var topP by remember(activeModel?.id) {
        mutableDoubleStateOf(activeModel?.topP ?: 0.9)
    }
    var topK by remember(activeModel?.id) {
        mutableIntStateOf(activeModel?.topK ?: 40)
    }
    var repeatPenalty by remember(activeModel?.id) {
        mutableDoubleStateOf(activeModel?.repeatPenalty ?: 1.1)
    }
    var contextLength by remember(activeModel?.id) {
        mutableIntStateOf(activeModel?.contextLength ?: 2048)
    }
    var maxTokens by remember(activeModel?.id) {
        mutableIntStateOf(activeModel?.maxTokens ?: 512)
    }
    var threads by remember(activeModel?.id) {
        mutableIntStateOf(activeModel?.threads ?: preferences.defaultThreads)
    }

    LaunchedEffect(activeModel) {
        if (activeModel != null) {
            systemPrompt = activeModel.systemPrompt
            chatTemplate = runCatching { ChatTemplateType.valueOf(activeModel.chatTemplate) }
                .getOrDefault(ChatTemplateType.AUTO)
            temperature = activeModel.temperature
            topP = activeModel.topP
            topK = activeModel.topK
            repeatPenalty = activeModel.repeatPenalty
            contextLength = activeModel.contextLength
            maxTokens = activeModel.maxTokens
            threads = activeModel.threads
        }
    }

    val modelfilePreview = remember(
        activeModel?.tag, systemPrompt, temperature, topP, topK, repeatPenalty, contextLength, maxTokens
    ) {
        buildString {
            appendLine("FROM ${activeModel?.tag ?: "your-model:q4_k_m"}")
            appendLine("PARAMETER temperature ${String.format(Locale.US, "%.2f", temperature)}")
            appendLine("PARAMETER top_p ${String.format(Locale.US, "%.2f", topP)}")
            appendLine("PARAMETER top_k $topK")
            appendLine("PARAMETER repeat_penalty ${String.format(Locale.US, "%.2f", repeatPenalty)}")
            appendLine("PARAMETER num_ctx $contextLength")
            appendLine("PARAMETER num_predict $maxTokens")
            appendLine("SYSTEM \"\"\"")
            appendLine(systemPrompt.trim())
            append("\"\"\"")
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        TopAppBar(
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.background
            ),
            title = {
                Column {
                    Text("Modelfile Studio", style = MaterialTheme.typography.titleLarge)
                    Text(
                        text = activeModel?.name ?: "Engine & Appearance Settings",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            },
            actions = {
                if (activeModel != null) {
                    Button(
                        onClick = {
                            onSaveModelConfig(
                                activeModel.copy(
                                    systemPrompt = systemPrompt,
                                    chatTemplate = chatTemplate.name,
                                    temperature = temperature,
                                    topP = topP,
                                    topK = topK,
                                    repeatPenalty = repeatPenalty,
                                    contextLength = contextLength,
                                    maxTokens = maxTokens,
                                    threads = threads
                                )
                            )
                        },
                        modifier = Modifier
                            .padding(end = 12.dp)
                            .testTag("save_modelfile_button")
                    ) {
                        Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Save")
                    }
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
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 760.dp)
            ) {
            if (preferences.useRemoteOllama && preferences.activeOllamaModel.isNotBlank()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Ollama LAN mode active (${preferences.activeOllamaModel}). Temperature, Top P/K, Repeat Penalty & Context Length below also apply to remote LAN prompts.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                }
            }

            if (activeModel == null) {
                item {
                    Card(
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp))
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text("No GGUF Model Selected", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "Import or pull a GGUF model in the Models Hub to customize its Modelfile, prompt template, and sampling parameters.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            OutlinedButton(onClick = onNavigateToModels) {
                                Text("Go to Models Hub")
                            }
                        }
                    }
                }
            } else {
                item {
                    Card(
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp))
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text("SYSTEM PROMPT", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                personaPresets.forEach { (label, prompt) ->
                                    FilterChip(
                                        selected = systemPrompt.trim() == prompt,
                                        onClick = { systemPrompt = prompt },
                                        label = { Text(label) }
                                    )
                                }
                            }
                            OutlinedTextField(
                                value = systemPrompt,
                                onValueChange = { systemPrompt = it },
                                minLines = 3,
                                maxLines = 6,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("system_prompt_input")
                            )
                        }
                    }
                }

                item {
                    Card(
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp))
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text("CHAT TEMPLATE", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                ChatTemplateType.entries.forEach { tmpl ->
                                    FilterChip(
                                        selected = chatTemplate == tmpl,
                                        onClick = { chatTemplate = tmpl },
                                        label = { Text(tmpl.label) }
                                    )
                                }
                            }

                            ParameterSlider(
                                label = "Temperature",
                                valueLabel = String.format(Locale.US, "%.2f", temperature),
                                value = temperature.toFloat(),
                                range = 0f..1.5f,
                                onValueChange = { temperature = (it * 20).roundToInt() / 20.0 }
                            )
                            ParameterSlider(
                                label = "Top P",
                                valueLabel = String.format(Locale.US, "%.2f", topP),
                                value = topP.toFloat(),
                                range = 0.1f..1.0f,
                                onValueChange = { topP = (it * 20).roundToInt() / 20.0 }
                            )
                            ParameterSlider(
                                label = "Top K",
                                valueLabel = "$topK",
                                value = topK.toFloat(),
                                range = 5f..100f,
                                onValueChange = { topK = it.roundToInt() }
                            )
                            ParameterSlider(
                                label = "Repeat Penalty",
                                valueLabel = String.format(Locale.US, "%.2f", repeatPenalty),
                                value = repeatPenalty.toFloat(),
                                range = 1.0f..1.5f,
                                onValueChange = { repeatPenalty = (it * 20).roundToInt() / 20.0 }
                            )
                            ParameterSlider(
                                label = "Context Length (num_ctx)",
                                valueLabel = "$contextLength",
                                value = contextLength.toFloat(),
                                range = 512f..4096f,
                                onValueChange = { contextLength = (it / 256f).roundToInt() * 256 }
                            )
                            ParameterSlider(
                                label = "Max Tokens (num_predict)",
                                valueLabel = "$maxTokens",
                                value = maxTokens.toFloat(),
                                range = 128f..2048f,
                                onValueChange = { maxTokens = (it / 64f).roundToInt() * 64 }
                            )
                            ParameterSlider(
                                label = "CPU Threads",
                                valueLabel = "$threads",
                                value = threads.toFloat(),
                                range = 1f..maxThreads.toFloat(),
                                onValueChange = { threads = it.roundToInt() }
                            )
                        }
                    }
                }

                item {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp))
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "GENERATED MODELFILE",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                IconButton(
                                    onClick = { clipboard.setText(AnnotatedString(modelfilePreview)) }
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.ContentCopy,
                                        contentDescription = "Copy Modelfile"
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = modelfilePreview,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontFamily = JetBrainsMonoFontFamily
                                ),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }

            item {
                AiMemoryCard(
                    memoryTurnLimit = preferences.memoryTurnLimit,
                    onSetMemoryTurnLimit = onSetMemoryTurnLimit
                )
            }

            item {
                PerformanceThermalCard(
                    preferences = preferences,
                    hardwareInfo = hardwareInfo,
                    onSetKvCachePersistence = onSetKvCachePersistence,
                    onSetLowPowerMode = onSetLowPowerMode,
                    onSetAutoThrottleThermal = onSetAutoThrottleThermal
                )
            }

            item {
                StudioAppearanceCard(
                    preferences = preferences,
                    onSetThemeMode = onSetThemeMode,
                    onSetDefaultThreads = onSetDefaultThreads
                )
            }
        }
        }
    }
}
