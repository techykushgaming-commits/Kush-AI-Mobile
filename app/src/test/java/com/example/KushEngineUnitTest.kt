package com.example

import com.example.data.engine.GgufInspector
import com.example.data.engine.PromptFormatter
import com.example.data.local.ChatMessageEntity
import com.example.data.local.ChatTemplateType
import com.example.data.local.MessageRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class KushEngineUnitTest {

    @Test
    fun ggufInspector_parsesValidV3HeaderMetadata() {
        val out = ByteArrayOutputStream()
        fun writeIntLE(v: Int) {
            out.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v).array())
        }
        fun writeLongLE(v: Long) {
            out.write(ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(v).array())
        }
        fun writeStr(s: String) {
            val bytes = s.toByteArray(Charsets.UTF_8)
            writeLongLE(bytes.size.toLong())
            out.write(bytes)
        }

        // Magic "GGUF"
        out.write(byteArrayOf('G'.code.toByte(), 'G'.code.toByte(), 'U'.code.toByte(), 'F'.code.toByte()))
        writeIntLE(3) // version 3
        writeLongLE(120L) // tensor count
        writeLongLE(3L) // kv count

        // KV 1: general.architecture = "qwen2"
        writeStr("general.architecture")
        writeIntLE(8) // STRING
        writeStr("qwen2")

        // KV 2: general.name = "Qwen2.5-0.5B"
        writeStr("general.name")
        writeIntLE(8) // STRING
        writeStr("Qwen2.5-0.5B")

        // KV 3: qwen2.context_length = 4096
        writeStr("qwen2.context_length")
        writeIntLE(4) // UINT32
        writeIntLE(4096)

        val meta = GgufInspector.parseStream(
            ByteArrayInputStream(out.toByteArray()),
            "qwen2.5-0.5b-instruct-q4_k_m.gguf"
        )

        assertTrue(meta.isValidGguf)
        assertEquals(3, meta.version)
        assertEquals(120L, meta.tensorCount)
        assertEquals("qwen2", meta.architecture)
        assertEquals("Qwen2.5-0.5B", meta.modelName)
        assertEquals("Q4_K_M", meta.quantization)
        assertEquals(4096, meta.contextLength)
    }

    @Test
    fun ggufInspector_rejectsInvalidMagic() {
        val meta = GgufInspector.parseStream(
            ByteArrayInputStream("NOT_GGUF_DATA".toByteArray()),
            "fake.gguf"
        )
        assertFalse(meta.isValidGguf)
    }

    @Test
    fun promptFormatter_formatsChatMlAndLlama3Correctly() {
        val history = listOf(
            ChatMessageEntity(
                id = "1",
                sessionId = "s1",
                role = MessageRole.USER.name,
                content = "Hello Kush AI"
            )
        )

        val chatml = PromptFormatter.formatFallbackPrompt(
            templateType = ChatTemplateType.CHATML,
            architecture = "qwen2",
            systemPrompt = "Be brief.",
            history = history
        )
        assertTrue(chatml.contains("<|im_start|>system\nBe brief.<|im_end|>"))
        assertTrue(chatml.contains("<|im_start|>user\nHello Kush AI<|im_end|>"))
        assertTrue(chatml.endsWith("<|im_start|>assistant\n"))

        val llama3 = PromptFormatter.formatFallbackPrompt(
            templateType = ChatTemplateType.LLAMA3,
            architecture = "llama",
            systemPrompt = "Be brief.",
            history = history
        )
        assertTrue(llama3.contains("<|begin_of_text|>"))
        assertTrue(llama3.contains("<|start_header_id|>user<|end_header_id|>"))
        assertTrue(llama3.endsWith("<|start_header_id|>assistant<|end_header_id|>\n\n"))
    }

    @Test
    fun promptFormatter_trimHistory_enforcesPastPromptLimitAndFiltersSystem() {
        val history = listOf(
            ChatMessageEntity(id = "1", sessionId = "s1", role = MessageRole.USER.name, content = "Prompt 1"),
            ChatMessageEntity(id = "2", sessionId = "s1", role = MessageRole.ASSISTANT.name, content = "Reply 1"),
            ChatMessageEntity(id = "sys", sessionId = "s1", role = MessageRole.SYSTEM.name, content = "/stats info"),
            ChatMessageEntity(id = "3", sessionId = "s1", role = MessageRole.USER.name, content = "Prompt 2"),
            ChatMessageEntity(id = "4", sessionId = "s1", role = MessageRole.ASSISTANT.name, content = "Reply 2"),
            ChatMessageEntity(id = "5", sessionId = "s1", role = MessageRole.USER.name, content = "Prompt 3")
        )

        val zeroPast = PromptFormatter.trimHistory(
            history = history,
            systemPrompt = "You are helpful.",
            pastPromptLimit = 0,
            contextLength = 2048
        )
        assertEquals(listOf("Prompt 3"), zeroPast.map { it.content })

        val onePast = PromptFormatter.trimHistory(
            history = history,
            systemPrompt = "You are helpful.",
            pastPromptLimit = 1,
            contextLength = 2048
        )
        assertEquals(listOf("Prompt 2", "Reply 2", "Prompt 3"), onePast.map { it.content })
    }

    @Test
    fun promptFormatter_trimHistory_respectsContextTokenBudget() {
        val longOld = "A".repeat(3000)
        val history = listOf(
            ChatMessageEntity(id = "1", sessionId = "s1", role = MessageRole.USER.name, content = longOld),
            ChatMessageEntity(id = "2", sessionId = "s1", role = MessageRole.ASSISTANT.name, content = "Old reply"),
            ChatMessageEntity(id = "3", sessionId = "s1", role = MessageRole.USER.name, content = "Latest question")
        )

        val trimmed = PromptFormatter.trimHistory(
            history = history,
            systemPrompt = "Short system prompt",
            pastPromptLimit = -1,
            contextLength = 512,
            maxPredictTokens = 256
        )
        assertEquals(listOf("Old reply", "Latest question"), trimmed.map { it.content })
    }

    @Test
    fun downloadQueueEntity_buildsValidEntryForCuratedRegistry() {
        val sample = com.example.data.download.CuratedModelRegistry.models.first()
        val entry = com.example.data.local.DownloadQueueEntity(
            id = sample.id,
            modelName = sample.name,
            modelTag = sample.tag,
            url = sample.downloadUrl,
            fileName = sample.fileName,
            archHint = sample.architecture,
            quantHint = sample.quantization,
            paramHint = sample.parameterLabel,
            templateName = sample.chatTemplate.name,
            bytesDownloaded = 250L,
            totalBytes = 1000L
        )
        assertEquals(sample.id, entry.id)
        assertEquals(sample.downloadUrl, entry.url)
        assertEquals(com.example.data.local.DownloadStatus.QUEUED, entry.statusEnum)
        assertEquals(0.25f, entry.progress, 0.001f)
        assertTrue(sample.fileName.endsWith(".gguf"))
    }
}
