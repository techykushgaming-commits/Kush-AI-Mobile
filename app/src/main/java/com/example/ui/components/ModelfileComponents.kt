package com.example.ui.components

import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.preferences.ThemeMode
import com.example.data.preferences.UserPreferences
import kotlin.math.roundToInt

@Composable
fun AiMemoryCard(
    memoryTurnLimit: Int,
    onSetMemoryTurnLimit: (Int) -> Unit
) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp))
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            val memoryLabel = when (memoryTurnLimit) {
                -1 -> "Auto-fit to context"
                0 -> "Current prompt only (0)"
                1 -> "Last 1 past prompt"
                else -> "Last $memoryTurnLimit past prompts"
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("AI MEMORY", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                Text(memoryLabel, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            }
            Text(
                text = "Limit how many past prompts from the active chat the AI remembers. Older turns also auto-trim to fit context length.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    0 to "None (0)",
                    2 to "2",
                    4 to "4",
                    8 to "8",
                    16 to "16",
                    -1 to "Auto-fit"
                ).forEach { (limitVal, chipLabel) ->
                    FilterChip(
                        selected = memoryTurnLimit == limitVal,
                        onClick = { onSetMemoryTurnLimit(limitVal) },
                        label = { Text(chipLabel) },
                        modifier = Modifier.testTag("memory_preset_$limitVal")
                    )
                }
            }
            if (memoryTurnLimit >= 0) {
                Slider(
                    value = memoryTurnLimit.toFloat(),
                    onValueChange = { onSetMemoryTurnLimit(it.roundToInt()) },
                    valueRange = 0f..20f,
                    modifier = Modifier.testTag("ai_memory_slider")
                )
            }
        }
    }
}

@Composable
fun StudioAppearanceCard(
    preferences: UserPreferences,
    onSetThemeMode: (ThemeMode) -> Unit,
    onSetDefaultThreads: (Int) -> Unit
) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp))
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("STUDIO APPEARANCE", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                ThemeMode.entries.forEachIndexed { index, mode ->
                    SegmentedButton(
                        selected = preferences.themeMode == mode,
                        onClick = { onSetThemeMode(mode) },
                        shape = SegmentedButtonDefaults.itemShape(
                            index = index,
                            count = ThemeMode.entries.size
                        )
                    ) {
                        Text(mode.name.lowercase().replaceFirstChar { it.uppercase() })
                    }
                }
            }

            val maxThreads = androidx.compose.runtime.remember {
                Runtime.getRuntime().availableProcessors().coerceIn(4, 12)
            }
            ParameterSlider(
                label = "Default CPU Threads",
                valueLabel = "${preferences.defaultThreads}",
                value = preferences.defaultThreads.toFloat(),
                range = 1f..maxThreads.toFloat(),
                onValueChange = { onSetDefaultThreads(it.roundToInt()) }
            )
        }
    }
}

@Composable
fun ParameterSlider(
    label: String,
    valueLabel: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            Text(
                text = valueLabel,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range
        )
    }
}

@Composable
fun PerformanceThermalCard(
    preferences: UserPreferences,
    hardwareInfo: com.example.data.telemetry.DeviceHardwareInfo,
    onSetKvCachePersistence: (Boolean) -> Unit,
    onSetLowPowerMode: (Boolean) -> Unit,
    onSetAutoThrottleThermal: (Boolean) -> Unit
) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp))
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("PERFORMANCE & THERMALS", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                if (hardwareInfo.batteryTempC > 0f) {
                    Text(
                        text = "${hardwareInfo.batteryTempC}°C • ${hardwareInfo.batteryPercent}%",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (hardwareInfo.isHot) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.tertiary
                    )
                }
            }

            ToggleSettingRow(
                title = "KV Cache Persistence",
                subtitle = "Save & restore llama.cpp session state to speed up returning to a chat.",
                checked = preferences.kvCachePersistence,
                testTag = "toggle_kv_cache",
                onCheckedChange = onSetKvCachePersistence
            )
            ToggleSettingRow(
                title = "Low-Power Thread Cap",
                subtitle = "Cap generation to 2 CPU threads to save battery and keep the device cool.",
                checked = preferences.lowPowerMode,
                testTag = "toggle_low_power",
                onCheckedChange = onSetLowPowerMode
            )
            ToggleSettingRow(
                title = "Auto Thermal Throttle",
                subtitle = "Automatically reduce threads if battery temperature reaches 41°C.",
                checked = preferences.autoThrottleThermal,
                testTag = "toggle_thermal_throttle",
                onCheckedChange = onSetAutoThrottleThermal
            )
        }
    }
}

@Composable
private fun ToggleSettingRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        androidx.compose.material3.Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}

