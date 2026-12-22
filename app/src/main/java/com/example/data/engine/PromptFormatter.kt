package com.example.data.engine

import com.example.data.local.ChatMessageEntity
import com.example.data.local.ChatTemplateType
import com.example.data.local.MessageRole

object PromptFormatter {

    fun defaultStopTokens(templateType: ChatTemplateType, architecture: String): List<String> {
        val resolved = resolveTemplate(templateType, architecture)
        return when (resolved) {
            ChatTemplateType.CHATML -> listOf("<|im_end|>", "<|endoftext|>")
            ChatTemplateType.LLAMA3 -> listOf("<|eot_id|>", "<|end_of_text|>")
            ChatTemplateType.GEMMA -> listOf("<end_of_turn>", "<eos>")
            ChatTemplateType.PHI3 -> listOf("<|end|>", "<|endoftext|>")
            ChatTemplateType.ALPACA -> listOf("</s>", "### Instruction:", "### Human:")
            ChatTemplateType.AUTO, ChatTemplateType.RAW -> listOf("</s>", "<|im_end|>", "<|eot_id|>", "<end_of_turn>", "<|end|>")
        }
    }

    fun resolveTemplate(templateType: ChatTemplateType, architecture: String): ChatTemplateType {
        if (templateType != ChatTemplateType.AUTO) return templateType
        val arch = architecture.lowercase()
        return when {
            arch.contains("llama") -> ChatTemplateType.LLAMA3
            arch.contains("gemma") -> ChatTemplateType.GEMMA
            arch.contains("phi") -> ChatTemplateType.PHI3
            arch.contains("qwen") || arch.contains("smol") -> ChatTemplateType.CHATML
            else -> ChatTemplateType.CHATML
        }
    }

    fun trimHistory(
        history: List<ChatMessageEntity>,
        systemPrompt: String,
        pastPromptLimit: Int,
        contextLength: Int,
        maxPredictTokens: Int = 512
    ): List<ChatMessageEntity> {
        val dialog = history.filter {
            (it.role == MessageRole.USER.name || it.role == MessageRole.ASSISTANT.name) &&
                it.content.isNotBlank()
        }
        if (dialog.isEmpty()) return emptyList()

        // Step 1: Apply past prompt memory limit (-1 = unlimited within context, 0 = current prompt only)
        val afterTurnLimit = if (pastPromptLimit >= 0) {
            val userIndices = dialog.indices.filter { dialog[it].role == MessageRole.USER.name }
            if (userIndices.isEmpty()) {
                emptyList()
            } else {
                // Keep current prompt (1) + up to `pastPromptLimit` previous user prompts and their replies
                val keepUserCount = pastPromptLimit + 1
                val startUserIdx = if (userIndices.size <= keepUserCount) {
                    userIndices.first()
                } else {
                    userIndices[userIndices.size - keepUserCount]
                }
                dialog.subList(startUserIdx, dialog.size)
            }
        } else {
            dialog
        }

        if (afterTurnLimit.isEmpty()) return emptyList()

        // Step 2: Fit safely inside n_ctx token budget (conservative ~3.2 chars per token + framing overhead)
        val reservedOutput = maxPredictTokens.coerceAtMost((contextLength * 0.45).toInt()).coerceAtLeast(128)
        val sysTokens = estimateTokens(systemPrompt) + 32
        val promptBudgetTokens = (contextLength - reservedOutput - sysTokens).coerceAtLeast(192)

        val keptReversed = ArrayList<ChatMessageEntity>(afterTurnLimit.size)
        var usedTokens = 0
        for (i in afterTurnLimit.indices.reversed()) {
            val msg = afterTurnLimit[i]
            val msgTokens = estimateTokens(msg.content) + 12
            val isLatestUser = i == afterTurnLimit.lastIndex && msg.role == MessageRole.USER.name
            if (isLatestUser || usedTokens + msgTokens <= promptBudgetTokens) {
                keptReversed.add(msg)
                usedTokens += msgTokens
            } else {
                break
            }
        }
        return keptReversed.asReversed()
    }

    fun estimateTokens(text: String): Int {
        if (text.isBlank()) return 0
        return ((text.length + 2) / 3).coerceAtLeast(1)
    }

    fun buildOpenAiMessages(
        systemPrompt: String,
        history: List<ChatMessageEntity>
    ): List<Map<String, String>> {
        val messages = mutableListOf<Map<String, String>>()
        if (systemPrompt.isNotBlank()) {
            messages.add(mapOf("role" to "system", "content" to systemPrompt.trim()))
        }
        history.forEach { msg ->
            val role = when (msg.role) {
                MessageRole.USER.name -> "user"
                MessageRole.ASSISTANT.name -> "assistant"
                else -> "system"
            }
            if (msg.content.isNotBlank()) {
                messages.add(mapOf("role" to role, "content" to msg.content))
            }
        }
        return messages
    }

    fun formatFallbackPrompt(
        templateType: ChatTemplateType,
        architecture: String,
        systemPrompt: String,
        history: List<ChatMessageEntity>,
        addGenerationPrompt: Boolean = true,
        addBos: Boolean = false,
        addEos: Boolean = false
    ): String {
        val resolved = resolveTemplate(templateType, architecture)
        val sb = StringBuilder()

        when (resolved) {
            ChatTemplateType.CHATML -> {
                if (addBos) sb.append("<|endoftext|>")
                if (systemPrompt.isNotBlank()) {
                    sb.append("<|im_start|>system\n").append(systemPrompt.trim()).append("<|im_end|>\n")
                }
                history.forEach { msg ->
                    val role = if (msg.role == MessageRole.USER.name) "user" else "assistant"
                    sb.append("<|im_start|>").append(role).append("\n")
                        .append(msg.content).append("<|im_end|>\n")
                }
                if (addGenerationPrompt) sb.append("<|im_start|>assistant\n")
                if (addEos && !addGenerationPrompt) sb.append("<|im_end|>")
            }

            ChatTemplateType.LLAMA3 -> {
                sb.append("<|begin_of_text|>")
                if (systemPrompt.isNotBlank()) {
                    sb.append("<|start_header_id|>system<|end_header_id|>\n\n")
                        .append(systemPrompt.trim()).append("<|eot_id|>")
                }
                history.forEach { msg ->
                    val role = if (msg.role == MessageRole.USER.name) "user" else "assistant"
                    sb.append("<|start_header_id|>").append(role).append("<|end_header_id|>\n\n")
                        .append(msg.content).append("<|eot_id|>")
                }
                if (addGenerationPrompt) sb.append("<|start_header_id|>assistant<|end_header_id|>\n\n")
                if (addEos && !addGenerationPrompt) sb.append("<|end_of_text|>")
            }

            ChatTemplateType.GEMMA -> {
                if (addBos) sb.append("<bos>")
                val sysPrefix = if (systemPrompt.isNotBlank()) "${systemPrompt.trim()}\n\n" else ""
                history.forEachIndexed { idx, msg ->
                    val role = if (msg.role == MessageRole.USER.name) "user" else "model"
                    sb.append("<start_of_turn>").append(role).append("\n")
                    if (idx == 0 && role == "user" && sysPrefix.isNotEmpty()) {
                        sb.append(sysPrefix)
                    }
                    sb.append(msg.content).append("<end_of_turn>\n")
                }
                if (addGenerationPrompt) sb.append("<start_of_turn>model\n")
                if (addEos && !addGenerationPrompt) sb.append("<eos>")
            }

            ChatTemplateType.PHI3 -> {
                if (addBos) sb.append("<s>")
                if (systemPrompt.isNotBlank()) {
                    sb.append("<|system|>\n").append(systemPrompt.trim()).append("<|end|>\n")
                }
                history.forEach { msg ->
                    val role = if (msg.role == MessageRole.USER.name) "user" else "assistant"
                    sb.append("<|").append(role).append("|>\n")
                        .append(msg.content).append("<|end|>\n")
                }
                if (addGenerationPrompt) sb.append("<|assistant|>\n")
                if (addEos && !addGenerationPrompt) sb.append("<|endoftext|>")
            }

            ChatTemplateType.ALPACA -> {
                if (addBos) sb.append("<s>")
                if (systemPrompt.isNotBlank()) {
                    sb.append(systemPrompt.trim()).append("\n\n")
                }
                history.forEach { msg ->
                    if (msg.role == MessageRole.USER.name) {
                        sb.append("### Instruction:\n").append(msg.content).append("\n\n")
                    } else {
                        sb.append("### Response:\n").append(msg.content).append("\n\n")
                    }
                }
                if (addGenerationPrompt) sb.append("### Response:\n")
                if (addEos && !addGenerationPrompt) sb.append("</s>")
            }

            ChatTemplateType.AUTO, ChatTemplateType.RAW -> {
                if (addBos) sb.append("<s>")
                if (systemPrompt.isNotBlank()) {
                    sb.append(systemPrompt.trim()).append("\n\n")
                }
                history.forEach { msg ->
                    val prefix = if (msg.role == MessageRole.USER.name) "User: " else "Assistant: "
                    sb.append(prefix).append(msg.content).append("\n")
                }
                if (addGenerationPrompt) sb.append("Assistant: ")
                if (addEos && !addGenerationPrompt) sb.append("</s>")
            }
        }
        return sb.toString()
    }
}
