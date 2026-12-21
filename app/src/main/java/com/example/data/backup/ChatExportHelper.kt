package com.example.data.backup

import android.content.Context
import android.content.Intent
import com.example.data.local.ChatMessageEntity
import com.example.data.local.ChatSessionEntity
import com.example.data.local.MessageRole
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Serializable
data class BackupSession(
    val id: String,
    val title: String,
    val modelId: String? = null,
    val modelDisplayName: String = "Kush AI",
    val isRemoteOllama: Boolean = false,
    val systemPrompt: String = "",
    val isPinned: Boolean = false,
    val isArchived: Boolean = false,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L
)

@Serializable
data class BackupMessage(
    val id: String,
    val sessionId: String,
    val role: String,
    val content: String,
    val tokensPerSec: Double = 0.0,
    val tokenCount: Int = 0,
    val durationMs: Long = 0L,
    val branchGroupId: String = "",
    val branchIndex: Int = 0,
    val isActiveBranch: Boolean = true,
    val createdAt: Long = 0L
)

@Serializable
data class KushBackupPayload(
    val formatVersion: Int = 1,
    val exportedAt: Long = System.currentTimeMillis(),
    val sessions: List<BackupSession> = emptyList(),
    val messages: List<BackupMessage> = emptyList()
)

object ChatExportHelper {
    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun exportSessionToMarkdown(
        session: ChatSessionEntity,
        messages: List<ChatMessageEntity>
    ): String {
        val df = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
        return buildString {
            appendLine("# ${session.title}")
            appendLine()
            appendLine("- **Model:** ${session.modelDisplayName}")
            appendLine("- **Updated:** ${df.format(Date(session.updatedAt))}")
            appendLine()
            appendLine("---")
            appendLine()
            messages.filter { it.isActiveBranch }.forEach { msg ->
                val header = when (msg.role) {
                    MessageRole.USER.name -> "### You"
                    MessageRole.ASSISTANT.name -> "### Kush AI"
                    else -> "### System"
                }
                appendLine(header)
                appendLine()
                appendLine(msg.content.trim())
                appendLine()
            }
        }
    }

    fun encodeFullBackupJson(
        sessions: List<ChatSessionEntity>,
        messages: List<ChatMessageEntity>
    ): String {
        val payload = KushBackupPayload(
            formatVersion = 1,
            exportedAt = System.currentTimeMillis(),
            sessions = sessions.map { s ->
                BackupSession(
                    id = s.id,
                    title = s.title,
                    modelId = s.modelId,
                    modelDisplayName = s.modelDisplayName,
                    isRemoteOllama = s.isRemoteOllama,
                    systemPrompt = s.systemPrompt,
                    isPinned = s.isPinned,
                    isArchived = s.isArchived,
                    createdAt = s.createdAt,
                    updatedAt = s.updatedAt
                )
            },
            messages = messages.map { m ->
                BackupMessage(
                    id = m.id,
                    sessionId = m.sessionId,
                    role = m.role,
                    content = m.content,
                    tokensPerSec = m.tokensPerSec,
                    tokenCount = m.tokenCount,
                    durationMs = m.durationMs,
                    branchGroupId = m.branchGroupId,
                    branchIndex = m.branchIndex,
                    isActiveBranch = m.isActiveBranch,
                    createdAt = m.createdAt
                )
            }
        )
        return json.encodeToString(KushBackupPayload.serializer(), payload)
    }

    fun decodeFullBackupJson(rawJson: String): Result<Pair<List<ChatSessionEntity>, List<ChatMessageEntity>>> =
        runCatching {
            val payload = json.decodeFromString(KushBackupPayload.serializer(), rawJson)
            val sessions = payload.sessions.map { s ->
                ChatSessionEntity(
                    id = s.id,
                    title = s.title.ifBlank { "Restored Chat" },
                    modelId = s.modelId,
                    modelDisplayName = s.modelDisplayName,
                    isRemoteOllama = s.isRemoteOllama,
                    systemPrompt = s.systemPrompt,
                    isPinned = s.isPinned,
                    isArchived = s.isArchived,
                    createdAt = if (s.createdAt > 0L) s.createdAt else System.currentTimeMillis(),
                    updatedAt = if (s.updatedAt > 0L) s.updatedAt else System.currentTimeMillis()
                )
            }
            val validIds = sessions.map { it.id }.toSet()
            val messages = payload.messages
                .filter { it.sessionId in validIds }
                .map { m ->
                    ChatMessageEntity(
                        id = m.id,
                        sessionId = m.sessionId,
                        role = m.role,
                        content = m.content,
                        tokensPerSec = m.tokensPerSec,
                        tokenCount = m.tokenCount,
                        durationMs = m.durationMs,
                        branchGroupId = m.branchGroupId,
                        branchIndex = m.branchIndex,
                        isActiveBranch = m.isActiveBranch,
                        createdAt = if (m.createdAt > 0L) m.createdAt else System.currentTimeMillis()
                    )
                }
            sessions to messages
        }

    fun sanitizeFileName(raw: String, extension: String): String {
        val stem = raw.lowercase(Locale.US)
            .replace(Regex("[^a-z0-9._-]+"), "-")
            .trim('-')
            .take(40)
            .ifBlank { "kush-chat" }
        return "$stem.$extension"
    }

    fun sharePlainText(context: Context, title: String, text: String) {
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, title)
            putExtra(Intent.EXTRA_TEXT, text)
        }
        val chooser = Intent.createChooser(sendIntent, title).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }
}
