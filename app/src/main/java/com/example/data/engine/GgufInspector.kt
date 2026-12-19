package com.example.data.engine

import android.content.ContentResolver
import android.net.Uri
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class GgufMetadata(
    val isValidGguf: Boolean,
    val version: Int = 0,
    val tensorCount: Long = 0,
    val architecture: String = "unknown",
    val modelName: String = "",
    val quantization: String = "GGUF",
    val contextLength: Int = 2048
)

object GgufInspector {
    private const val GGUF_MAGIC = 0x46554747 // "GGUF" little-endian
    private const val MAX_KV_INSPECT = 64

    fun inspectFromUri(contentResolver: ContentResolver, uri: Uri, fallbackName: String): GgufMetadata {
        return try {
            contentResolver.openInputStream(uri)?.use { stream ->
                parseStream(stream, fallbackName)
            } ?: GgufMetadata(isValidGguf = false)
        } catch (_: Exception) {
            GgufMetadata(isValidGguf = false)
        }
    }

    fun inspectFromFile(file: File): GgufMetadata {
        return try {
            FileInputStream(file).use { stream ->
                parseStream(stream, file.name)
            }
        } catch (_: Exception) {
            GgufMetadata(isValidGguf = false)
        }
    }

    fun inferQuantizationFromName(fileName: String): String {
        val upper = fileName.uppercase()
        val known = listOf(
            "IQ2_XXS", "IQ2_XS", "IQ3_XXS", "IQ3_XS", "IQ4_NL", "IQ4_XS",
            "Q2_K", "Q3_K_S", "Q3_K_M", "Q3_K_L",
            "Q4_0", "Q4_1", "Q4_K_S", "Q4_K_M",
            "Q5_0", "Q5_1", "Q5_K_S", "Q5_K_M",
            "Q6_K", "Q8_0", "F16", "BF16", "F32"
        )
        return known.firstOrNull { upper.contains(it) } ?: "GGUF"
    }

    fun inferParameterCountFromName(fileName: String): String {
        val regex = Regex("(\\d+(?:\\.\\d+)?[BM])", RegexOption.IGNORE_CASE)
        return regex.find(fileName)?.value?.uppercase() ?: ""
    }

    internal fun parseStream(inputStream: InputStream, fallbackName: String): GgufMetadata {
        val data = DataInputStream(BufferedInputStream(inputStream, 16 * 1024))
        val magicBytes = ByteArray(4)
        data.readFully(magicBytes)
        val magic = ByteBuffer.wrap(magicBytes).order(ByteOrder.LITTLE_ENDIAN).int
        if (magic != GGUF_MAGIC) {
            return GgufMetadata(isValidGguf = false)
        }

        val version = readIntLE(data)
        if (version < 2 || version > 3) {
            return GgufMetadata(
                isValidGguf = true,
                version = version,
                quantization = inferQuantizationFromName(fallbackName)
            )
        }

        val tensorCount = readLongLE(data)
        val kvCount = readLongLE(data)

        var architecture = "unknown"
        var modelName = ""
        var contextLength = 2048

        val toRead = kvCount.coerceAtMost(MAX_KV_INSPECT.toLong()).toInt()
        for (i in 0 until toRead) {
            try {
                val key = readGgufString(data)
                val valueType = readIntLE(data)
                when {
                    key == "general.architecture" && valueType == 8 -> {
                        architecture = readGgufString(data)
                    }
                    key == "general.name" && valueType == 8 -> {
                        modelName = readGgufString(data)
                    }
                    key.endsWith(".context_length") && (valueType == 4 || valueType == 5) -> {
                        contextLength = readIntLE(data).coerceIn(512, 32768)
                    }
                    else -> {
                        skipGgufValue(data, valueType)
                    }
                }
            } catch (_: EOFException) {
                break
            } catch (_: Exception) {
                break
            }
        }

        return GgufMetadata(
            isValidGguf = true,
            version = version,
            tensorCount = tensorCount,
            architecture = architecture,
            modelName = modelName,
            quantization = inferQuantizationFromName(fallbackName),
            contextLength = contextLength
        )
    }

    private fun readIntLE(data: DataInputStream): Int {
        val b = ByteArray(4)
        data.readFully(b)
        return ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).int
    }

    private fun readLongLE(data: DataInputStream): Long {
        val b = ByteArray(8)
        data.readFully(b)
        return ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).long
    }

    private fun readGgufString(data: DataInputStream): String {
        val len = readLongLE(data)
        if (len < 0 || len > 1_048_576) {
            throw IllegalStateException("Oversized GGUF string: $len")
        }
        val bytes = ByteArray(len.toInt())
        data.readFully(bytes)
        return String(bytes, Charsets.UTF_8)
    }

    private fun skipFullyBytes(data: DataInputStream, count: Long) {
        var remaining = count
        while (remaining > 0) {
            val skipped = data.skip(remaining)
            if (skipped <= 0) {
                if (data.read() == -1) throw EOFException()
                remaining -= 1
            } else {
                remaining -= skipped
            }
        }
    }

    private fun skipGgufValue(data: DataInputStream, valueType: Int) {
        when (valueType) {
            0, 1, 7 -> skipFullyBytes(data, 1) // UINT8, INT8, BOOL
            2, 3 -> skipFullyBytes(data, 2) // UINT16, INT16
            4, 5, 6 -> skipFullyBytes(data, 4) // UINT32, INT32, FLOAT32
            8 -> { // STRING
                val len = readLongLE(data)
                if (len < 0 || len > 16_777_216) throw IllegalStateException("Oversized GGUF string")
                skipFullyBytes(data, len)
            }
            9 -> { // ARRAY
                val elemType = readIntLE(data)
                val count = readLongLE(data)
                if (count < 0 || count > 1_000_000) throw IllegalStateException("Oversized GGUF array")
                for (j in 0 until count) {
                    skipGgufValue(data, elemType)
                }
            }
            10, 11, 12 -> skipFullyBytes(data, 8) // UINT64, INT64, FLOAT64
            else -> throw IllegalStateException("Unknown GGUF type: $valueType")
        }
    }
}
