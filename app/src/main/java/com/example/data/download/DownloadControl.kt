package com.example.data.download

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import okhttp3.Call
import java.util.concurrent.ConcurrentHashMap

enum class DownloadInterrupt {
    PAUSE,
    CANCEL
}

object DownloadControl {
    private val activeCalls = ConcurrentHashMap<String, Call>()
    private val interrupts = ConcurrentHashMap<String, DownloadInterrupt>()

    private val _speedsBytesPerSec = MutableStateFlow<Map<String, Long>>(emptyMap())
    val speedsBytesPerSec: StateFlow<Map<String, Long>> = _speedsBytesPerSec.asStateFlow()

    fun registerCall(id: String, call: Call) {
        interrupts.remove(id)
        activeCalls[id] = call
    }

    fun unregisterCall(id: String) {
        activeCalls.remove(id)
        clearSpeed(id)
    }

    fun requestInterrupt(id: String, type: DownloadInterrupt) {
        interrupts[id] = type
        activeCalls[id]?.cancel()
        if (type == DownloadInterrupt.PAUSE || type == DownloadInterrupt.CANCEL) {
            clearSpeed(id)
        }
    }

    fun peekInterrupt(id: String): DownloadInterrupt? = interrupts[id]

    fun consumeInterrupt(id: String): DownloadInterrupt? = interrupts.remove(id)

    fun setSpeed(id: String, bytesPerSec: Long) {
        val clamped = bytesPerSec.coerceAtLeast(0L)
        _speedsBytesPerSec.update { current ->
            if (current[id] == clamped) current else current + (id to clamped)
        }
    }

    fun clearSpeed(id: String) {
        _speedsBytesPerSec.update { current ->
            if (current.containsKey(id)) current - id else current
        }
    }

    fun sanitizeGgufFileName(fileName: String): String {
        val cleaned = fileName.trim().ifBlank { "model.gguf" }
            .replace(Regex("[^a-zA-Z0-9._-]"), "_")
        return if (cleaned.endsWith(".gguf", ignoreCase = true)) cleaned else "$cleaned.gguf"
    }

    fun formatEta(remainingBytes: Long, speedBytesPerSec: Long): String? {
        if (remainingBytes <= 0L || speedBytesPerSec <= 1024L) return null
        val seconds = remainingBytes / speedBytesPerSec
        return when {
            seconds < 60L -> "${seconds}s left"
            seconds < 3600L -> "${seconds / 60L}m ${seconds % 60L}s left"
            else -> "${seconds / 3600L}h ${(seconds % 3600L) / 60L}m left"
        }
    }
}
