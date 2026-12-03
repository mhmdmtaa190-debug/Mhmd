package com.example.llm

import com.example.data.local.ChatMessageEntity
import com.example.data.local.MessageRole
import com.example.search.AnalyzedQuery
import com.example.search.WebSearchResult

data class StructuredPrompt(
    val chatMlPrompt: String,
    val userQuery: String,
    val activeTopic: String,
    val isFollowUp: Boolean,
    val chosenAngleLabel: String,
    val coveredPoints: List<String>,
    val webSearchResult: WebSearchResult?,
    val recentHistory: List<ChatMessageEntity>,
    val estimatedTokens: Int
)

/**
 * Builds memory-budgeted ChatML prompts optimized for compact local GGUF models
 * (e.g. Qwen2.5-0.5B-Instruct Q4_0 / Q3_K_M) with small context windows (512-1024 tokens).
 */
object PromptBuilder {

    // Conservative ratio for Arabic UTF-8 tokens in Qwen2.5 BPE (~2.6 chars per token)
    private const val CHARS_PER_TOKEN_ESTIMATE = 2.6f

    fun build(
        analyzedQuery: AnalyzedQuery,
        coveredPoints: List<String>,
        webResult: WebSearchResult?,
        recentMessages: List<ChatMessageEntity>,
        contextSize: Int,
        maxResponseTokens: Int
    ): StructuredPrompt {
        val inputTokenBudget = (contextSize - maxResponseTokens - 32).coerceAtLeast(220)
        val inputCharBudget = (inputTokenBudget * CHARS_PER_TOKEN_ESTIMATE).toInt()

        val systemHeader = buildString {
            append("أنت مساعد ذكي عربي موجز ودقيق. أجب بلغة عربية طبيعية متماسكة وسلسة، بدون مقدمات مكررة أو قوالب ثابتة.")
            if (analyzedQuery.resolvedTopic.isNotBlank()) {
                append("\nالموضوع النشط: ${analyzedQuery.resolvedTopic}")
            }
            if (analyzedQuery.isFollowUp && coveredPoints.isNotEmpty()) {
                append("\nنقاط سبق شرحها (تجنب تكرارها وقدّم زوايا أو تفاصيل جديدة):")
                coveredPoints.takeLast(5).forEach { pt ->
                    append("\n- ${pt.take(90)}")
                }
            }
        }

        val webBlock = if (webResult != null && webResult.hasUsefulContent) {
            val remainingForWeb = (inputCharBudget * 0.45f).toInt().coerceIn(220, 950)
            "\n\nمعلومات حديثة من الويب (ادمجها بسلاسة في إجابتك):\n${webResult.combinedContext.take(remainingForWeb)}"
        } else ""

        val systemFull = (systemHeader + webBlock).take((inputCharBudget * 0.68f).toInt())

        val userBlock = if (analyzedQuery.isFollowUp && analyzedQuery.chosenAngleLabel.isNotBlank()) {
            "${analyzedQuery.userQueryOrFallback()} (توسّع في: ${analyzedQuery.chosenAngleLabel})"
        } else {
            analyzedQuery.userQueryOrFallback()
        }

        // Budget remaining chars for recent dialogue turns
        val fixedLength = systemFull.length + userBlock.length + 90
        var historyBudget = (inputCharBudget - fixedLength).coerceAtLeast(0)
        val selectedHistory = mutableListOf<ChatMessageEntity>()

        for (msg in recentMessages.asReversed()) {
            val snippet = msg.content.take(220)
            if (snippet.length + 30 <= historyBudget) {
                selectedHistory.add(0, msg.copy(content = snippet))
                historyBudget -= (snippet.length + 30)
            } else {
                break
            }
        }

        val chatMl = buildString {
            append("<|im_start|>system\n")
            append(systemFull)
            append("<|im_end|>\n")
            for (turn in selectedHistory) {
                val roleTag = if (turn.role == MessageRole.USER.name) "user" else "assistant"
                append("<|im_start|>$roleTag\n")
                append(turn.content)
                append("<|im_end|>\n")
            }
            append("<|im_start|>user\n")
            append(userBlock)
            append("<|im_end|>\n<|im_start|>assistant\n")
        }

        return StructuredPrompt(
            chatMlPrompt = chatMl,
            userQuery = analyzedQuery.searchQuery.ifBlank { analyzedQuery.resolvedTopic },
            activeTopic = analyzedQuery.resolvedTopic,
            isFollowUp = analyzedQuery.isFollowUp,
            chosenAngleLabel = analyzedQuery.chosenAngleLabel,
            coveredPoints = coveredPoints,
            webSearchResult = webResult,
            recentHistory = selectedHistory,
            estimatedTokens = (chatMl.length / CHARS_PER_TOKEN_ESTIMATE).toInt()
        )
    }

    private fun AnalyzedQuery.userQueryOrFallback(): String {
        return when {
            isFollowUp && chosenAngleLabel.isNotBlank() ->
                "أكمل الحديث حول $resolvedTopic مع التركيز على $chosenAngleLabel"
            resolvedTopic.isNotBlank() -> resolvedTopic
            else -> searchQuery
        }
    }
}
