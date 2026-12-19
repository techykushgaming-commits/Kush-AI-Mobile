package com.example.ui.components

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lan
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.preferences.UserPreferences
import com.example.ui.viewmodel.OllamaConnectionState

@Composable
fun OllamaLanBridgeCard(
    ollamaUrlInput: String,
    onOllamaUrlChange: (String) -> Unit,
    preferences: UserPreferences,
    ollamaState: OllamaConnectionState,
    onRefreshOllama: (String) -> Unit,
    onSelectOllamaModel: (String, String) -> Unit,
    onSwitchToLocal: () -> Unit,
    onOpenChat: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp))
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.Lan, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                    Text("Ollama LAN Bridge", style = MaterialTheme.typography.titleMedium)
                }
                if (preferences.useRemoteOllama) {
                    TextButton(onClick = onSwitchToLocal) { Text("Use On-Device") }
                }
            }
            Text(
                text = "Optionally connect to an Ollama server on your local Wi-Fi (OLLAMA_HOST=0.0.0.0:11434).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = ollamaUrlInput,
                    onValueChange = onOllamaUrlChange,
                    label = { Text("Ollama URL") },
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("ollama_url_input")
                )
                FilledTonalButton(
                    onClick = { onRefreshOllama(ollamaUrlInput) },
                    modifier = Modifier.testTag("connect_ollama_button")
                ) { Text("Connect") }
            }

            when (ollamaState) {
                is OllamaConnectionState.Connecting -> {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Text("Querying /api/tags...", style = MaterialTheme.typography.labelSmall)
                    }
                }
                is OllamaConnectionState.Error -> {
                    Text(ollamaState.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                is OllamaConnectionState.Connected -> {
                    if (ollamaState.models.isEmpty()) {
                        Text("Connected, but no models found on this Ollama instance.", style = MaterialTheme.typography.bodySmall)
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            ollamaState.models.forEach { remote ->
                                val active = preferences.useRemoteOllama && preferences.activeOllamaModel == remote.name
                                Surface(
                                    onClick = {
                                        onSelectOllamaModel(ollamaUrlInput, remote.name)
                                        onOpenChat()
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (active) MaterialTheme.colorScheme.secondaryContainer
                                    else MaterialTheme.colorScheme.surfaceContainerHigh,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(12.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column {
                                            Text(remote.name, style = MaterialTheme.typography.titleSmall)
                                            Text(
                                                formatModelBytes(remote.size),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        Text(
                                            text = if (active) "ACTIVE" else "Use",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.secondary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                OllamaConnectionState.Idle -> Unit
            }
        }
    }
}
