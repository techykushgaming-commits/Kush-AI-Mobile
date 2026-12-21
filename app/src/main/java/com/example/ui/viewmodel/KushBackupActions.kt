package com.example.ui.viewmodel

import android.content.Context
import android.net.Uri
import com.example.data.backup.ChatExportHelper
import com.example.data.local.ChatSessionEntity
import com.example.data.repository.KushRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

suspend fun writeSessionMarkdownToUri(
    context: Context,
    repository: KushRepository,
    session: ChatSessionEntity,
    uri: Uri
): Result<String> = withContext(Dispatchers.IO) {
    runCatching {
        val messages = repository.getMessages(session.id)
        val markdown = ChatExportHelper.exportSessionToMarkdown(session, messages)
        context.contentResolver.openOutputStream(uri)?.use { out ->
            out.write(markdown.toByteArray(Charsets.UTF_8))
        } ?: throw IllegalStateException("Could not open export destination")
        "Exported \"${session.title}\" as Markdown"
    }
}

suspend fun writeFullBackupToUri(
    context: Context,
    repository: KushRepository,
    uri: Uri
): Result<String> = withContext(Dispatchers.IO) {
    runCatching {
        val (sessions, messages) = repository.getAllSessionsAndMessages()
        val jsonText = ChatExportHelper.encodeFullBackupJson(sessions, messages)
        context.contentResolver.openOutputStream(uri)?.use { out ->
            out.write(jsonText.toByteArray(Charsets.UTF_8))
        } ?: throw IllegalStateException("Could not open backup destination")
        "Backed up ${sessions.size} chats (${messages.size} messages)"
    }
}

suspend fun importFullBackupFromUri(
    context: Context,
    repository: KushRepository,
    uri: Uri
): Result<String> = withContext(Dispatchers.IO) {
    runCatching {
        val raw = context.contentResolver.openInputStream(uri)?.use { input ->
            input.bufferedReader(Charsets.UTF_8).readText()
        } ?: throw IllegalStateException("Could not read backup file")
        val (sessions, messages) = ChatExportHelper.decodeFullBackupJson(raw).getOrThrow()
        repository.restoreBackup(sessions, messages)
        "Restored ${sessions.size} chats (${messages.size} messages)"
    }
}
