package com.example.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.chat.ChatUiState
import com.example.chat.ChatViewModel
import com.example.chat.GenerationStage
import com.example.data.local.MessageRole
import com.example.ui.components.AmbientNeuralBackground
import com.example.ui.components.ChatMessageBubble
import com.example.ui.components.FrostedGlassContainer
import com.example.ui.components.ModelStatusPill
import com.example.ui.components.SettingsBottomSheet
import com.example.ui.theme.AmberFallback
import com.example.ui.theme.CyanGlow
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.GlassHighlight
import com.example.ui.theme.GlassSurfaceDark
import com.example.ui.theme.GlassSurfaceElevated
import com.example.ui.theme.IndigoGlow
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.RoseError
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TextTertiary

@Composable
fun ChatScreen(
    viewModel: ChatViewModel,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var inputText by rememberSaveable { mutableStateOf("") }
    var showSettingsSheet by remember { mutableStateOf(false) }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.onModelFileSelected(uri)
        }
    }

    val openGgufPicker: () -> Unit = {
        filePickerLauncher.launch(arrayOf("*/*"))
    }

    val listState = rememberLazyListState()
    LaunchedEffect(uiState.messages.size, uiState.generationStage, uiState.streamingAssistantText.length) {
        val totalItems = uiState.messages.size + if (uiState.generationStage != GenerationStage.IDLE) 1 else 0
        if (totalItems > 0) {
            listState.animateScrollToItem((totalItems - 1).coerceAtLeast(0))
        }
    }

    AmbientNeuralBackground(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp)
                .align(Alignment.Center)
        ) {
            TopFrostedHeader(
                uiState = uiState,
                onPickModelClick = openGgufPicker,
                onOpenSettingsClick = {
                    viewModel.refreshHardwareInfo()
                    showSettingsSheet = true
                },
                onClearActiveTopic = { viewModel.resetActiveTopic() }
            )

            // Transient error or memory guard banner
            AnimatedVisibility(
                visible = uiState.transientBannerMessage != null,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                uiState.transientBannerMessage?.let { msg ->
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        shape = RoundedCornerShape(14.dp),
                        color = RoseError.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, RoseError.copy(alpha = 0.4f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.WarningAmber,
                                contentDescription = null,
                                tint = RoseError,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = msg,
                                style = MaterialTheme.typography.bodySmall,
                                color = TextPrimary,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = { viewModel.dismissBanner() },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "إغلاق التنبيه",
                                    tint = TextSecondary,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Messages area
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                if (uiState.messages.isEmpty() && uiState.generationStage == GenerationStage.IDLE) {
                    WelcomeEmptyState(
                        uiState = uiState,
                        onPickModelClick = openGgufPicker,
                        onOpenSettingsClick = { showSettingsSheet = true },
                        onStarterPromptClick = { starter ->
                            viewModel.sendMessage(starter)
                        }
                    )
                } else {
                    val lastAssistantIndex = uiState.messages.indexOfLast {
                        it.role == MessageRole.ASSISTANT.name
                    }

                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(top = 8.dp, bottom = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        itemsIndexed(
                            items = uiState.messages,
                            key = { _, msg -> msg.id }
                        ) { index, message ->
                            ChatMessageBubble(
                                message = message,
                                isLatestAssistant = index == lastAssistantIndex,
                                isGenerating = uiState.generationStage != GenerationStage.IDLE,
                                onExpandTopicClick = {
                                    viewModel.sendMessage("تحدث عنها أكثر بتفاصيل وزوايا جديدة")
                                }
                            )
                        }

                        if (uiState.generationStage != GenerationStage.IDLE) {
                            item(key = "streaming_status_bubble") {
                                LiveProgressBubble(
                                    stage = uiState.generationStage,
                                    searchQuery = uiState.activeSearchQuery,
                                    streamingText = uiState.streamingAssistantText
                                )
                            }
                        }
                    }
                }
            }

            // Bottom Frosted Input Dock
            BottomInputDock(
                inputText = inputText,
                onInputChanged = { inputText = it },
                isBusy = uiState.generationStage != GenerationStage.IDLE,
                webSearchEnabled = uiState.settings.webSearchEnabled,
                contextSize = uiState.settings.contextSize,
                onToggleWebSearch = { viewModel.toggleWebSearch() },
                onSendClick = {
                    val toSend = inputText.trim()
                    if (toSend.isNotEmpty()) {
                        inputText = ""
                        viewModel.sendMessage(toSend)
                    }
                },
                onStopClick = { viewModel.stopGeneration() }
            )
        }
    }

    if (showSettingsSheet) {
        SettingsBottomSheet(
            uiState = uiState,
            onDismiss = { showSettingsSheet = false },
            onPickModelClick = openGgufPicker,
            onUnloadModelClick = { viewModel.unloadModel() },
            onContextSizeSelected = { viewModel.updateContextSize(it) },
            onMaxTokensSelected = { viewModel.updateMaxTokens(it) },
            onThreadsSelected = { viewModel.updateThreads(it) },
            onToggleLowMemoryGuard = { viewModel.updateLowMemoryGuard(it) },
            onToggleWebSearch = { viewModel.toggleWebSearch() },
            onSearchTimeoutSelected = { viewModel.updateSearchTimeout(it) },
            onDeleteTopicMemory = { viewModel.deleteTopicMemory(it) },
            onClearAllHistory = { viewModel.clearAllHistory() }
        )
    }
}

@Composable
private fun TopFrostedHeader(
    uiState: ChatUiState,
    onPickModelClick: () -> Unit,
    onOpenSettingsClick: () -> Unit,
    onClearActiveTopic: () -> Unit
) {
    val borderBrush = Brush.linearGradient(listOf(GlassHighlight, GlassBorder))

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xCC0A101F))
            .border(width = 0.75.dp, brush = borderBrush, shape = RoundedCornerShape(bottomStart = 20.dp, bottomEnd = 20.dp))
            .statusBarsPadding()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            Brush.linearGradient(listOf(CyanGlow.copy(alpha = 0.25f), IndigoGlow.copy(alpha = 0.25f)))
                        )
                        .border(1.dp, CyanGlow.copy(alpha = 0.45f), RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = CyanGlow,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.titleLarge,
                    color = TextPrimary
                )
            }

            ModelStatusPill(
                engineState = uiState.engineState,
                onClick = onOpenSettingsClick,
                modifier = Modifier.weight(1f)
            )

            IconButton(
                onClick = onPickModelClick,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("pick_model_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.FolderOpen,
                    contentDescription = stringResource(R.string.pick_model_cd),
                    tint = CyanGlow
                )
            }

            IconButton(
                onClick = onOpenSettingsClick,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("settings_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Tune,
                    contentDescription = stringResource(R.string.open_settings_cd),
                    tint = TextPrimary
                )
            }
        }

        // Active Topic Indicator
        AnimatedVisibility(
            visible = uiState.settings.lastTopic.isNotBlank(),
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically()
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = IndigoGlow.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, IndigoGlow.copy(alpha = 0.35f))
                ) {
                    Row(
                        modifier = Modifier.padding(start = 10.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "الموضوع النشط: ${uiState.settings.lastTopic}",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 240.dp)
                        )
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .clip(CircleShape)
                                .clickable(onClick = onClearActiveTopic)
                                .testTag("clear_topic_button"),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.new_topic_cd),
                                tint = TextSecondary,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WelcomeEmptyState(
    uiState: ChatUiState,
    onPickModelClick: () -> Unit,
    onOpenSettingsClick: () -> Unit,
    onStarterPromptClick: (String) -> Unit
) {
    val hw = uiState.hardwareProfile
    val starters = listOf(
        "ما هي الحوسبة الكمية؟",
        "نبذة عن نماذج GGUF المضغوطة",
        "تاريخ علم البصريات عند ابن الهيثم"
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 18.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        FrostedGlassContainer(
            modifier = Modifier.fillMaxWidth(),
            backgroundColor = GlassSurfaceElevated,
            shape = RoundedCornerShape(24.dp)
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Memory,
                        contentDescription = null,
                        tint = CyanGlow,
                        modifier = Modifier.size(26.dp)
                    )
                    Column {
                        Text(
                            text = "مساعدك المحلي المتصل بالويب",
                            style = MaterialTheme.typography.titleLarge,
                            color = TextPrimary
                        )
                        Text(
                            text = "مُحسّن لـ 2GB RAM ومعماريتي armeabi-v7a و arm64",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                }

                if (hw != null) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = Color(0x660B1120),
                        border = BorderStroke(1.dp, GlassBorder)
                    ) {
                        Text(
                            text = "الذاكرة المتاحة: ${hw.availableRamMb} MB / ${hw.totalRamMb} MB  •  ${hw.abiBadgeLabel}",
                            style = MaterialTheme.typography.labelSmall,
                            color = CyanGlow,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 7.dp)
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable(onClick = onPickModelClick),
                        shape = RoundedCornerShape(14.dp),
                        color = CyanGlow.copy(alpha = 0.18f),
                        border = BorderStroke(1.dp, CyanGlow.copy(alpha = 0.45f))
                    ) {
                        Row(
                            modifier = Modifier.padding(vertical = 10.dp, horizontal = 12.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.FolderOpen,
                                contentDescription = null,
                                tint = CyanGlow,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.size(6.dp))
                            Text(
                                text = "اختيار GGUF",
                                style = MaterialTheme.typography.labelMedium,
                                color = TextPrimary
                            )
                        }
                    }

                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable(onClick = onOpenSettingsClick),
                        shape = RoundedCornerShape(14.dp),
                        color = IndigoGlow.copy(alpha = 0.16f),
                        border = BorderStroke(1.dp, IndigoGlow.copy(alpha = 0.40f))
                    ) {
                        Row(
                            modifier = Modifier.padding(vertical = 10.dp, horizontal = 12.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Tune,
                                contentDescription = null,
                                tint = IndigoGlow,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.size(6.dp))
                            Text(
                                text = "إعدادات السياق",
                                style = MaterialTheme.typography.labelMedium,
                                color = TextPrimary
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        Text(
            text = "جرّب البدء بأحد هذه المواضيع:",
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary
        )
        Spacer(modifier = Modifier.height(8.dp))

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            starters.forEach { prompt ->
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { onStarterPromptClick(prompt) },
                    shape = RoundedCornerShape(14.dp),
                    color = GlassSurfaceDark,
                    border = BorderStroke(1.dp, GlassBorder)
                ) {
                    Text(
                        text = prompt,
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextPrimary,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun LiveProgressBubble(
    stage: GenerationStage,
    searchQuery: String,
    streamingText: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.End
    ) {
        FrostedGlassContainer(
            modifier = Modifier.widthIn(min = 180.dp, max = 340.dp),
            shape = RoundedCornerShape(
                topStart = 6.dp,
                topEnd = 20.dp,
                bottomStart = 20.dp,
                bottomEnd = 20.dp
            ),
            backgroundColor = GlassSurfaceElevated
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        strokeWidth = 2.dp,
                        color = if (stage == GenerationStage.SEARCHING_WEB) CyanGlow else IndigoGlow
                    )
                    val label = when (stage) {
                        GenerationStage.ANALYZING -> "جارٍ تحليل النية والسياق..."
                        GenerationStage.SEARCHING_WEB -> "جارٍ البحث في الويب: ${searchQuery.take(32)}"
                        GenerationStage.GENERATING -> "جارٍ توليد الإجابة..."
                        GenerationStage.IDLE -> ""
                    }
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium,
                        color = CyanGlow
                    )
                }

                if (streamingText.isNotBlank()) {
                    Text(
                        text = "$streamingText ▌",
                        style = MaterialTheme.typography.bodyLarge,
                        color = TextPrimary
                    )
                }
            }
        }
    }
}

@Composable
private fun BottomInputDock(
    inputText: String,
    onInputChanged: (String) -> Unit,
    isBusy: Boolean,
    webSearchEnabled: Boolean,
    contextSize: Int,
    onToggleWebSearch: () -> Unit,
    onSendClick: () -> Unit,
    onStopClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xD90A101F))
            .border(
                width = 0.75.dp,
                color = GlassBorder,
                shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)
            )
            .imePadding()
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Quick lightweight indicators & toggles above text input
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                modifier = Modifier
                    .testTag("toggle_web_search")
                    .clip(RoundedCornerShape(50))
                    .clickable(onClick = onToggleWebSearch),
                shape = RoundedCornerShape(50),
                color = if (webSearchEnabled) CyanGlow.copy(alpha = 0.16f) else Color(0x441E293B),
                border = BorderStroke(
                    1.dp,
                    if (webSearchEnabled) CyanGlow.copy(alpha = 0.45f) else GlassBorder
                )
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Language,
                        contentDescription = stringResource(R.string.toggle_web_search_cd),
                        tint = if (webSearchEnabled) CyanGlow else TextTertiary,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = if (webSearchEnabled) "بحث الويب: مفعّل" else "بحث الويب: متوقف",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (webSearchEnabled) CyanGlow else TextSecondary
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(50),
                color = Color(0x441E293B),
                border = BorderStroke(1.dp, GlassBorder)
            ) {
                Text(
                    text = "سياق: $contextSize",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TextField(
                value = inputText,
                onValueChange = onInputChanged,
                modifier = Modifier
                    .weight(1f)
                    .testTag("chat_input_field")
                    .clip(RoundedCornerShape(22.dp))
                    .border(1.dp, GlassBorder, RoundedCornerShape(22.dp)),
                placeholder = {
                    Text(
                        text = stringResource(R.string.input_placeholder),
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextTertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                maxLines = 4,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = TextPrimary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(
                    onSend = {
                        if (!isBusy && inputText.isNotBlank()) onSendClick()
                    }
                ),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = GlassSurfaceElevated,
                    unfocusedContainerColor = GlassSurfaceDark,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    cursorColor = CyanGlow
                )
            )

            Surface(
                modifier = Modifier
                    .size(48.dp)
                    .testTag("send_button")
                    .clip(CircleShape)
                    .clickable(enabled = isBusy || inputText.isNotBlank()) {
                        if (isBusy) onStopClick() else onSendClick()
                    },
                shape = CircleShape,
                color = when {
                    isBusy -> AmberFallback
                    inputText.isNotBlank() -> CyanGlow
                    else -> Color(0x44334155)
                }
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (isBusy) Icons.Rounded.Stop else Icons.AutoMirrored.Rounded.Send,
                        contentDescription = if (isBusy) {
                            stringResource(R.string.stop_generation_cd)
                        } else {
                            stringResource(R.string.send_message_cd)
                        },
                        tint = if (isBusy || inputText.isNotBlank()) ObsidianBg else TextTertiary,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }
    }
}
