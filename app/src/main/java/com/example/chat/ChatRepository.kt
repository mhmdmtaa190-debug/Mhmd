package com.example.chat

import com.example.data.local.AppSettingsRepository
import com.example.data.local.ChatDao
import com.example.data.local.ChatMessageEntity
import com.example.data.local.InferenceSettings
import com.example.data.local.MessageRole
import com.example.data.local.TopicMemoryEntity
import com.example.llm.GenerationEvent
import com.example.llm.LocalLlmEngine
import com.example.llm.PromptBuilder
import com.example.search.IntentAndTopicAnalyzer
import com.example.search.WebSearchEngine
import com.example.search.WebSource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

sealed class ChatTurnProgress {
    data object AnalyzingIntent : ChatTurnProgress()
    data class SearchingWeb(val query: String) : ChatTurnProgress()
    data object GeneratingResponse : ChatTurnProgress()
    data class StreamingToken(val partialText: String) : ChatTurnProgress()
    data class Completed(val message: ChatMessageEntity) : ChatTurnProgress()
    data class Failed(val errorMessage: String) : ChatTurnProgress()
}

class ChatRepository(
    private val chatDao: ChatDao,
    private val settingsRepository: AppSettingsRepository,
    private val webSearchEngine: WebSearchEngine,
    private val llmEngine: LocalLlmEngine
) {
    val messagesFlow: Flow<List<ChatMessageEntity>> = chatDao.observeMessages()
    val topicMemoriesFlow: Flow<List<TopicMemoryEntity>> = chatDao.observeTopicMemories()
    val settingsFlow: Flow<InferenceSettings> = settingsRepository.settingsFlow

    fun processUserMessage(
        rawUserInput: String,
        settings: InferenceSettings
    ): Flow<ChatTurnProgress> = flow {
        val cleanInput = rawUserInput.trim()
        if (cleanInput.isBlank()) return@flow

        emit(ChatTurnProgress.AnalyzingIntent)

        // 1. Analyze intent, follow-up continuity, and active topic
        val priorTopicMemory = if (settings.lastTopic.isNotBlank()) {
            chatDao.getTopicMemory(settings.lastTopic)
        } else null

        val analyzed = IntentAndTopicAnalyzer.analyze(
            userInput = cleanInput,
            lastTopic = settings.lastTopic,
            topicMemory = priorTopicMemory,
            webSearchEnabled = settings.webSearchEnabled
        )

        // Persist user message immediately
        chatDao.insertMessage(
            ChatMessageEntity(
                role = MessageRole.USER.name,
                content = cleanInput,
                topic = analyzed.resolvedTopic
            )
        )

        if (analyzed.resolvedTopic.isNotBlank() && analyzed.resolvedTopic != settings.lastTopic) {
            settingsRepository.updateLastTopic(analyzed.resolvedTopic)
        }

        val activeTopicMemory = if (analyzed.resolvedTopic.isNotBlank()) {
            chatDao.getTopicMemory(analyzed.resolvedTopic)
        } else null

        val coveredPoints = activeTopicMemory?.summaryPoints
            ?.split("\n")
            ?.map { it.trim() }
            ?.filter { it.isNotBlank() } ?: emptyList()

        // 2. Smart Web Search with short timeout & anti-repetition filtering
        val webResult = if (analyzed.shouldUseWebSearch && analyzed.searchQuery.isNotBlank()) {
            emit(ChatTurnProgress.SearchingWeb(analyzed.searchQuery))
            webSearchEngine.search(
                query = analyzed.searchQuery,
                timeoutSeconds = settings.searchTimeoutSeconds,
                isFollowUpExpansion = analyzed.isFollowUp,
                coveredPoints = coveredPoints,
                searchOffset = if (analyzed.isFollowUp) (activeTopicMemory?.turnCount ?: 1) else 0
            )
        } else null

        // 3. Build structured memory-budgeted prompt
        val recentHistory = chatDao.getRecentMessages(limit = 6).reversed()
        val structuredPrompt = PromptBuilder.build(
            analyzedQuery = analyzed,
            coveredPoints = coveredPoints,
            webResult = webResult,
            recentMessages = recentHistory,
            contextSize = settings.contextSize,
            maxResponseTokens = settings.maxTokens
        )

        // 4. Stream from LocalLlmEngine (native GGUF or Web-Grounded Safe Fallback)
        emit(ChatTurnProgress.GeneratingResponse)
        val buffer = StringBuilder()
        var finalUsedFallback = false
        var finalDuration = 0L
        var failedMessage: String? = null

        llmEngine.generateStream(
            prompt = structuredPrompt,
            rawUserInput = cleanInput,
            settings = settings
        ).collect { event ->
            when (event) {
                is GenerationEvent.Token -> {
                    buffer.append(event.text)
                    emit(ChatTurnProgress.StreamingToken(buffer.toString()))
                }
                is GenerationEvent.Completed -> {
                    if (buffer.isEmpty() && event.fullText.isNotBlank()) {
                        buffer.append(event.fullText)
                    }
                    finalUsedFallback = event.usedFallback
                    finalDuration = event.durationMs
                }
                is GenerationEvent.Failed -> {
                    failedMessage = event.errorMessage
                }
            }
        }

        if (failedMessage != null && buffer.isBlank()) {
            emit(ChatTurnProgress.Failed(failedMessage!!))
            return@flow
        }

        val finalContent = buffer.toString().trim().ifBlank {
            "لم أتمكن من صياغة رد مناسب في هذه اللحظة."
        }

        val serializedSources = serializeSources(webResult?.sources.orEmpty())
        val assistantMsg = ChatMessageEntity(
            role = MessageRole.ASSISTANT.name,
            content = finalContent,
            topic = analyzed.resolvedTopic,
            webSourcesSerialized = serializedSources,
            usedWebSearch = webResult?.hasUsefulContent == true,
            usedFallbackEngine = finalUsedFallback,
            inferenceDurationMs = finalDuration
        )
        chatDao.insertMessage(assistantMsg)

        // 5. Update lightweight TopicMemory to avoid repeating points in future follow-ups
        if (analyzed.resolvedTopic.isNotBlank()) {
            val updatedPoints = IntentAndTopicAnalyzer.extractKeyPoints(
                responseText = finalContent,
                existingPoints = coveredPoints
            )
            val prevAngles = activeTopicMemory?.exploredAngles
                ?.split("|")
                ?.filter { it.isNotBlank() }
                ?.toMutableList() ?: mutableListOf()
            if (analyzed.chosenAngleLabel.isNotBlank() && analyzed.chosenAngleLabel !in prevAngles) {
                prevAngles.add(analyzed.chosenAngleLabel)
            }

            chatDao.upsertTopicMemory(
                TopicMemoryEntity(
                    topic = analyzed.resolvedTopic,
                    summaryPoints = updatedPoints.joinToString("\n"),
                    exploredAngles = prevAngles.joinToString("|"),
                    turnCount = (activeTopicMemory?.turnCount ?: 0) + 1,
                    lastUpdated = System.currentTimeMillis()
                )
            )
        }

        emit(ChatTurnProgress.Completed(assistantMsg))
    }

    suspend fun resetActiveTopic() {
        settingsRepository.updateLastTopic("")
    }

    suspend fun clearAllChatAndMemory() {
        chatDao.clearAllMessages()
        chatDao.clearAllTopicMemories()
        settingsRepository.updateLastTopic("")
    }

    suspend fun deleteTopicMemory(topic: String) {
        chatDao.deleteTopicMemory(topic)
        val current = settingsRepository
        // If deleted topic was active, clear lastTopic
        current.updateLastTopic("")
    }

    companion object {
        fun serializeSources(sources: List<WebSource>): String {
            return sources.joinToString("\n") { "${it.title}||${it.url}" }
        }

        fun deserializeSources(raw: String): List<WebSource> {
            if (raw.isBlank()) return emptyList()
            return raw.split("\n").mapNotNull { line ->
                val parts = line.split("||")
                if (parts.size >= 2) {
                    WebSource(title = parts[0], url = parts[1], snippet = "")
                } else null
            }
        }
    }
}
