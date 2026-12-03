package com.example

import com.example.data.local.TopicMemoryEntity
import com.example.llm.PromptBuilder
import com.example.search.IntentAndTopicAnalyzer
import com.example.search.QueryIntent
import com.example.search.WebSearchResult
import com.example.search.WebSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MidadCoreUnitTest {

    @Test
    fun `follow up query preserves active topic and picks new angle`() {
        val memory = TopicMemoryEntity(
            topic = "الحوسبة الكمية",
            summaryPoints = "تعتمد الحوسبة الكمية على الكيوبت في المعالجة.",
            exploredAngles = "التطبيقات والاستخدامات",
            turnCount = 1
        )

        val analyzed = IntentAndTopicAnalyzer.analyze(
            userInput = "تحدث عنها أكثر",
            lastTopic = "الحوسبة الكمية",
            topicMemory = memory,
            webSearchEnabled = true
        )

        assertEquals(QueryIntent.FOLLOW_UP_EXPANSION, analyzed.intent)
        assertTrue(analyzed.isFollowUp)
        assertEquals("الحوسبة الكمية", analyzed.resolvedTopic)
        assertEquals("التاريخ والتطور", analyzed.chosenAngleLabel)
        assertTrue(analyzed.searchQuery.contains("الحوسبة الكمية"))
    }

    @Test
    fun `redundant sentences overlapping with covered points are filtered out`() {
        val covered = listOf("تعتمد الحوسبة الكمية على مبادئ ميكانيكا الكم والكيوبت لمعالجة البيانات")
        val raw = "تعتمد الحوسبة الكمية على مبادئ ميكانيكا الكم والكيوبت لمعالجة البيانات المعقدة. " +
            "تُستخدم حالياً في محاكاة الجزيئات الكيميائية وتطوير البطاريات."

        val filtered = IntentAndTopicAnalyzer.filterRedundantText(raw, covered)

        assertFalse(filtered.contains("مبادئ ميكانيكا الكم"))
        assertTrue(filtered.contains("محاكاة الجزيئات الكيميائية"))
    }

    @Test
    fun `prompt builder respects small context budget and embeds anti repetition points`() {
        val analyzed = IntentAndTopicAnalyzer.analyze(
            userInput = "تفاصيل أكثر",
            lastTopic = "الذكاء الاصطناعي المحلي",
            topicMemory = null,
            webSearchEnabled = true
        )

        val webResult = WebSearchResult(
            queryUsed = "الذكاء الاصطناعي المحلي",
            sources = listOf(
                WebSource(
                    title = "نماذج GGUF",
                    url = "https://example.org",
                    snippet = "تسمح صيغة GGUF بتشغيل النماذج الكمية على المعالجات بذاكرة محدودة."
                )
            ),
            combinedContext = "[نماذج GGUF]: تسمح صيغة GGUF بتشغيل النماذج الكمية على المعالجات بذاكرة محدودة."
        )

        val prompt = PromptBuilder.build(
            analyzedQuery = analyzed,
            coveredPoints = listOf("يعمل محلياً دون اتصال دائم بالخوادم"),
            webResult = webResult,
            recentMessages = emptyList(),
            contextSize = 512,
            maxResponseTokens = 128
        )

        assertTrue(prompt.chatMlPrompt.contains("<|im_start|>system"))
        assertTrue(prompt.chatMlPrompt.contains("تجنب تكرارها"))
        assertTrue(prompt.chatMlPrompt.contains("GGUF"))
        assertTrue(prompt.estimatedTokens <= 512)
    }
}
