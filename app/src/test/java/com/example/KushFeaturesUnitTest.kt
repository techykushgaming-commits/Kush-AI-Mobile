package com.example

import com.example.data.backup.ChatExportHelper
import com.example.data.local.ChatMessageEntity
import com.example.data.local.ChatSessionEntity
import com.example.data.local.MessageRole
import com.example.data.telemetry.CompatibilityLevel
import com.example.data.telemetry.DeviceTelemetry
import com.example.ui.viewmodel.computeBranchInfoMap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KushFeaturesUnitTest {

    @Test
    fun backupJson_roundTripsSessionsAndMessages() {
        val session = ChatSessionEntity(
            id = "s1",
            title = "Test Chat",
            modelId = "m1",
            modelDisplayName = "Qwen 2.5 0.5B",
            isPinned = true,
            isArchived = false,
            createdAt = 1000L,
            updatedAt = 2000L
        )
        val msg = ChatMessageEntity(
            id = "msg1",
            sessionId = "s1",
            role = MessageRole.USER.name,
            content = "Hello offline AI",
            branchGroupId = "g1",
            branchIndex = 0,
            isActiveBranch = true,
            createdAt = 1500L
        )

        val encoded = ChatExportHelper.encodeFullBackupJson(listOf(session), listOf(msg))
        val decoded = ChatExportHelper.decodeFullBackupJson(encoded).getOrThrow()

        assertEquals(1, decoded.first.size)
        assertEquals(1, decoded.second.size)
        assertEquals("Test Chat", decoded.first.first().title)
        assertTrue(decoded.first.first().isPinned)
        assertEquals("Hello offline AI", decoded.second.first().content)
        assertEquals("g1", decoded.second.first().branchGroupId)
    }

    @Test
    fun markdownExport_skipsInactiveBranches() {
        val session = ChatSessionEntity(
            id = "s1",
            title = "Notes",
            modelId = null,
            modelDisplayName = "SmolLM2"
        )
        val messages = listOf(
            ChatMessageEntity("1", "s1", MessageRole.USER.name, "Hi", isActiveBranch = true),
            ChatMessageEntity("2", "s1", MessageRole.ASSISTANT.name, "Old reply", isActiveBranch = false),
            ChatMessageEntity("3", "s1", MessageRole.ASSISTANT.name, "New reply", isActiveBranch = true)
        )
        val md = ChatExportHelper.exportSessionToMarkdown(session, messages)
        assertTrue(md.contains("# Notes"))
        assertTrue(md.contains("New reply"))
        assertTrue(!md.contains("Old reply"))
    }

    @Test
    fun branchInfoMap_computesPrevAndNextCorrectly() {
        val msgs = listOf(
            ChatMessageEntity("a", "s1", MessageRole.ASSISTANT.name, "v1", branchGroupId = "grp", branchIndex = 0),
            ChatMessageEntity("b", "s1", MessageRole.ASSISTANT.name, "v2", branchGroupId = "grp", branchIndex = 1),
            ChatMessageEntity("c", "s1", MessageRole.ASSISTANT.name, "v3", branchGroupId = "grp", branchIndex = 2)
        )
        val map = computeBranchInfoMap(msgs)
        assertEquals(3, map.size)
        val middle = map["b"]
        assertNotNull(middle)
        assertEquals(1, middle?.currentIndex)
        assertEquals(3, middle?.totalCount)
        assertEquals("a", middle?.prevMessageId)
        assertEquals("c", middle?.nextMessageId)
        assertNull(map["a"]?.prevMessageId)
        assertNull(map["c"]?.nextMessageId)
    }

    @Test
    fun deviceTelemetry_estimatesCompatibilityAndThrottling() {
        val bigModel = DeviceTelemetry.estimateCompatibility(
            modelBytes = 1500L * 1024L * 1024L,
            contextLength = 4096,
            freeRamMb = 1200L,
            freeStorageMb = 4000L
        )
        assertEquals(CompatibilityLevel.INSUFFICIENT, bigModel.level)

        val lowDisk = DeviceTelemetry.estimateDownloadCompatibility(
            sizeEstimateLabel = "~1.1 GB",
            freeRamMb = 6000L,
            freeStorageMb = 500L
        )
        assertEquals(CompatibilityLevel.INSUFFICIENT, lowDisk.level)

        val (throttled, reason) = DeviceTelemetry.resolveEffectiveThreads(
            configuredThreads = 6,
            lowPowerMode = false,
            autoThrottleThermal = true,
            batteryTempC = 42.5f
        )
        assertEquals(2, throttled)
        assertNotNull(reason)
    }

    @Test
    fun userPreferences_defaultAiMemoryIsTwo() {
        val prefs = com.example.data.preferences.UserPreferences()
        assertEquals(2, prefs.memoryTurnLimit)

        val history = listOf(
            ChatMessageEntity("u1", "s1", MessageRole.USER.name, "Turn 1"),
            ChatMessageEntity("a1", "s1", MessageRole.ASSISTANT.name, "Reply 1"),
            ChatMessageEntity("u2", "s1", MessageRole.USER.name, "Turn 2"),
            ChatMessageEntity("a2", "s1", MessageRole.ASSISTANT.name, "Reply 2"),
            ChatMessageEntity("u3", "s1", MessageRole.USER.name, "Turn 3"),
            ChatMessageEntity("a3", "s1", MessageRole.ASSISTANT.name, "Reply 3"),
            ChatMessageEntity("u4", "s1", MessageRole.USER.name, "Current turn")
        )
        val trimmed = com.example.data.engine.PromptFormatter.trimHistory(
            history = history,
            systemPrompt = "You are Kush AI",
            pastPromptLimit = prefs.memoryTurnLimit,
            contextLength = 2048
        )
        assertTrue(trimmed.none { it.id == "u1" || it.id == "a1" })
        assertTrue(trimmed.any { it.id == "u2" })
        assertTrue(trimmed.any { it.id == "u4" })
    }

    @Test
    fun downloadControl_helpersWorkProperly() {
        val safe = com.example.data.download.DownloadControl.sanitizeGgufFileName("my model/v1")
        assertEquals("my_model_v1.gguf", safe)
        assertEquals("1m 30s left", com.example.data.download.DownloadControl.formatEta(90L * 2048L, 2048L))
        assertNull(com.example.data.download.DownloadControl.formatEta(1000L, 0L))

        com.example.data.download.DownloadControl.requestInterrupt(
            "test-id",
            com.example.data.download.DownloadInterrupt.PAUSE
        )
        assertEquals(
            com.example.data.download.DownloadInterrupt.PAUSE,
            com.example.data.download.DownloadControl.consumeInterrupt("test-id")
        )
        assertNull(com.example.data.download.DownloadControl.consumeInterrupt("test-id"))
    }

    @Test
    fun modelAdvancedSettingsCodec_roundTripsAllFields() {
        val original = mapOf(
            "smolvlm-500m-q8" to com.example.data.preferences.ModelAdvancedSettings(
                displayName = "My Vision Model",
                addBos = true,
                addEos = true,
                addGenerationPrompt = false,
                systemPrompt = "Describe images briefly.",
                chatTemplate = com.example.data.local.ChatTemplateType.CHATML.name,
                stopWords = listOf("<|stop|>", "END"),
                visionEnabled = true,
                selectedMmprojFileName = "mmproj-SmolVLM-500M-Instruct-f16.gguf"
            )
        )
        val encoded = com.example.data.preferences.ModelAdvancedSettingsCodec.encodeMap(original)
        val decoded = com.example.data.preferences.ModelAdvancedSettingsCodec.decodeMap(encoded)
        assertEquals(original, decoded)
        assertTrue(com.example.data.preferences.ModelAdvancedSettingsCodec.decodeMap("not-json").isEmpty())
    }

    @Test
    fun promptFormatter_appliesBosEosAndGenerationPromptFlags() {
        val history = listOf(
            ChatMessageEntity("u1", "s1", MessageRole.USER.name, "Hello")
        )
        val formatted = com.example.data.engine.PromptFormatter.formatFallbackPrompt(
            templateType = com.example.data.local.ChatTemplateType.GEMMA,
            architecture = "gemma",
            systemPrompt = "Be concise.",
            history = history,
            addGenerationPrompt = false,
            addBos = true,
            addEos = true
        )
        assertTrue(formatted.startsWith("<bos>"))
        assertTrue(formatted.endsWith("<eos>"))
        assertTrue(!formatted.contains("<start_of_turn>model\n"))
    }

    @Test
    fun curatedModelRegistry_exposesVisionAndHuggingFaceMetadata() {
        val models = com.example.data.download.CuratedModelRegistry.models
        assertTrue(models.isNotEmpty())
        models.forEach { model ->
            assertTrue(model.resolvedAuthor.isNotBlank())
            assertTrue(model.resolvedHuggingFaceUrl.startsWith("https://huggingface.co/"))
        }
        val visionModel = models.firstOrNull { it.supportsVision }
        assertNotNull(visionModel)
        assertTrue(visionModel!!.projectionModels.isNotEmpty())
        assertTrue(visionModel.projectionModels.first().downloadUrl.startsWith("https://huggingface.co/"))
    }
}
