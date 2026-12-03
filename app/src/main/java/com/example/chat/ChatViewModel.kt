package com.example.chat

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.AppSettingsRepository
import com.example.data.local.ChatMessageEntity
import com.example.data.local.InferenceSettings
import com.example.data.local.MidadDatabase
import com.example.data.local.TopicMemoryEntity
import com.example.hardware.DeviceHardwareProfile
import com.example.hardware.DeviceMemoryInspector
import com.example.llm.LlmEngineState
import com.example.llm.LocalLlmEngine
import com.example.llm.MidadLocalLlmEngine
import com.example.search.WebSearchEngine
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class GenerationStage {
    IDLE,
    ANALYZING,
    SEARCHING_WEB,
    GENERATING
}

data class ChatUiState(
    val messages: List<ChatMessageEntity> = emptyList(),
    val topicMemories: List<TopicMemoryEntity> = emptyList(),
    val settings: InferenceSettings = InferenceSettings(),
    val engineState: LlmEngineState = LlmEngineState.Unloaded,
    val hardwareProfile: DeviceHardwareProfile? = null,
    val generationStage: GenerationStage = GenerationStage.IDLE,
    val streamingAssistantText: String = "",
    val activeSearchQuery: String = "",
    val transientBannerMessage: String? = null
)

class ChatViewModel(application: Application) : AndroidViewModel(application) {

    private val context = application.applicationContext
    private val memoryInspector = DeviceMemoryInspector(context)
    private val settingsRepository = AppSettingsRepository(context)
    private val database = MidadDatabase.getInstance(context)
    private val webSearchEngine = WebSearchEngine()
    private val llmEngine: LocalLlmEngine = MidadLocalLlmEngine(context, memoryInspector)
    private val chatRepository = ChatRepository(
        chatDao = database.chatDao(),
        settingsRepository = settingsRepository,
        webSearchEngine = webSearchEngine,
        llmEngine = llmEngine
    )

    private val _generationStage = MutableStateFlow(GenerationStage.IDLE)
    private val _streamingText = MutableStateFlow("")
    private val _activeSearchQuery = MutableStateFlow("")
    private val _bannerMessage = MutableStateFlow<String?>(null)
    private val _hardwareProfile = MutableStateFlow(memoryInspector.inspect())

    private var activeGenerationJob: Job? = null

    private data class EphemeralChatState(
        val stage: GenerationStage,
        val streamingText: String,
        val searchQuery: String,
        val banner: String?,
        val hardware: DeviceHardwareProfile
    )

    private val ephemeralFlow = combine(
        _generationStage,
        _streamingText,
        _activeSearchQuery,
        _bannerMessage,
        _hardwareProfile
    ) { stage, stream, query, banner, hw ->
        EphemeralChatState(stage, stream, query, banner, hw)
    }

    val uiState: StateFlow<ChatUiState> = combine(
        chatRepository.messagesFlow,
        chatRepository.topicMemoriesFlow,
        chatRepository.settingsFlow,
        llmEngine.engineState,
        ephemeralFlow
    ) { messages, topics, settings, engine, eph ->
        ChatUiState(
            messages = messages,
            topicMemories = topics,
            settings = settings,
            engineState = engine,
            hardwareProfile = eph.hardware,
            generationStage = eph.stage,
            streamingAssistantText = eph.streamingText,
            activeSearchQuery = eph.searchQuery,
            transientBannerMessage = eph.banner
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = ChatUiState(hardwareProfile = memoryInspector.inspect())
    )

    init {
        restoreSavedModelIfAny()
    }

    private fun restoreSavedModelIfAny() {
        viewModelScope.launch {
            val hw = memoryInspector.inspect()
            _hardwareProfile.value = hw
            val saved = settingsRepository.settingsFlow.first()
            if (saved.modelUri.isNotBlank()) {
                val res = llmEngine.loadModel(saved.modelUri, saved)
                if (res.isFailure) {
                    _bannerMessage.value = res.exceptionOrNull()?.message
                }
            }
        }
    }

    fun onModelFileSelected(uri: Uri) {
        viewModelScope.launch {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: SecurityException) {
                // Some providers don't support persistable grants; continue for active session
            }

            val displayName = resolveDisplayName(uri)
            if (!displayName.lowercase().endsWith(".gguf")) {
                _bannerMessage.value = "الرجاء اختيار ملف نموذج بصيغة .gguf فقط."
                return@launch
            }

            settingsRepository.saveModelSelection(uri.toString(), displayName)
            val currentSettings = uiState.value.settings.copy(
                modelUri = uri.toString(),
                modelDisplayName = displayName
            )
            val result = llmEngine.loadModel(uri.toString(), currentSettings)
            if (result.isFailure) {
                _bannerMessage.value = result.exceptionOrNull()?.message ?: "تعذّر تحميل ملف GGUF."
            } else {
                _bannerMessage.value = null
            }
            _hardwareProfile.value = memoryInspector.inspect()
        }
    }

    fun reloadCurrentModel() {
        viewModelScope.launch {
            val current = uiState.value.settings
            if (current.modelUri.isNotBlank()) {
                val res = llmEngine.loadModel(current.modelUri, current)
                if (res.isFailure) {
                    _bannerMessage.value = res.exceptionOrNull()?.message
                }
            }
        }
    }

    fun unloadModel() {
        viewModelScope.launch {
            llmEngine.unloadModel()
            settingsRepository.clearModelSelection()
            _hardwareProfile.value = memoryInspector.inspect()
        }
    }

    fun sendMessage(text: String) {
        if (text.isBlank() || _generationStage.value != GenerationStage.IDLE) return

        activeGenerationJob?.cancel()
        activeGenerationJob = viewModelScope.launch {
            _bannerMessage.value = null
            _streamingText.value = ""
            val settings = uiState.value.settings

            try {
                chatRepository.processUserMessage(text, settings).collect { progress ->
                    when (progress) {
                        is ChatTurnProgress.AnalyzingIntent -> {
                            _generationStage.value = GenerationStage.ANALYZING
                        }
                        is ChatTurnProgress.SearchingWeb -> {
                            _activeSearchQuery.value = progress.query
                            _generationStage.value = GenerationStage.SEARCHING_WEB
                        }
                        is ChatTurnProgress.GeneratingResponse -> {
                            _activeSearchQuery.value = ""
                            _generationStage.value = GenerationStage.GENERATING
                        }
                        is ChatTurnProgress.StreamingToken -> {
                            _generationStage.value = GenerationStage.GENERATING
                            _streamingText.value = progress.partialText
                        }
                        is ChatTurnProgress.Completed -> {
                            _generationStage.value = GenerationStage.IDLE
                            _streamingText.value = ""
                            _activeSearchQuery.value = ""
                        }
                        is ChatTurnProgress.Failed -> {
                            _generationStage.value = GenerationStage.IDLE
                            _streamingText.value = ""
                            _bannerMessage.value = progress.errorMessage
                        }
                    }
                }
            } finally {
                _generationStage.value = GenerationStage.IDLE
                _streamingText.value = ""
                _activeSearchQuery.value = ""
                _hardwareProfile.value = memoryInspector.inspect()
            }
        }
    }

    fun stopGeneration() {
        llmEngine.cancelGeneration()
        activeGenerationJob?.cancel()
        _generationStage.value = GenerationStage.IDLE
        _streamingText.value = ""
        _activeSearchQuery.value = ""
    }

    fun toggleWebSearch() {
        viewModelScope.launch {
            settingsRepository.updateWebSearchEnabled(!uiState.value.settings.webSearchEnabled)
        }
    }

    fun updateContextSize(size: Int) {
        viewModelScope.launch {
            settingsRepository.updateContextSize(size)
            if (uiState.value.settings.modelUri.isNotBlank()) {
                val updated = uiState.value.settings.copy(contextSize = size)
                llmEngine.loadModel(updated.modelUri, updated)
            }
        }
    }

    fun updateMaxTokens(tokens: Int) {
        viewModelScope.launch {
            settingsRepository.updateMaxTokens(tokens)
        }
    }

    fun updateThreads(threads: Int) {
        viewModelScope.launch {
            settingsRepository.updateThreads(threads)
        }
    }

    fun updateLowMemoryGuard(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.updateLowMemoryGuard(enabled)
        }
    }

    fun updateSearchTimeout(seconds: Int) {
        viewModelScope.launch {
            settingsRepository.updateSearchTimeout(seconds)
        }
    }

    fun resetActiveTopic() {
        viewModelScope.launch {
            chatRepository.resetActiveTopic()
        }
    }

    fun deleteTopicMemory(topic: String) {
        viewModelScope.launch {
            chatRepository.deleteTopicMemory(topic)
        }
    }

    fun clearAllHistory() {
        viewModelScope.launch {
            chatRepository.clearAllChatAndMemory()
        }
    }

    fun dismissBanner() {
        _bannerMessage.value = null
    }

    fun refreshHardwareInfo() {
        _hardwareProfile.value = memoryInspector.inspect()
    }

    private fun resolveDisplayName(uri: Uri): String {
        var result = uri.lastPathSegment?.substringAfterLast('/') ?: "model.gguf"
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) result = cursor.getString(idx) ?: result
            }
        }
        return result
    }

    override fun onCleared() {
        super.onCleared()
        llmEngine.cancelGeneration()
    }
}
