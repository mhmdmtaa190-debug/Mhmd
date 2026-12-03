package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.chat.ChatUiState
import com.example.llm.LlmEngineState
import com.example.ui.theme.AmberFallback
import com.example.ui.theme.CyanGlow
import com.example.ui.theme.EmeraldReady
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.GlassSurfaceElevated
import com.example.ui.theme.IndigoGlow
import com.example.ui.theme.MidnightSurface
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.RoseError
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TextTertiary

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsBottomSheet(
    uiState: ChatUiState,
    onDismiss: () -> Unit,
    onPickModelClick: () -> Unit,
    onUnloadModelClick: () -> Unit,
    onContextSizeSelected: (Int) -> Unit,
    onMaxTokensSelected: (Int) -> Unit,
    onThreadsSelected: (Int) -> Unit,
    onToggleLowMemoryGuard: (Boolean) -> Unit,
    onToggleWebSearch: (Boolean) -> Unit,
    onSearchTimeoutSelected: (Int) -> Unit,
    onDeleteTopicMemory: (String) -> Unit,
    onClearAllHistory: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val hw = uiState.hardwareProfile

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MidnightSurface,
        contentColor = TextPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                text = "إعدادات النموذج والذاكرة",
                style = MaterialTheme.typography.titleLarge,
                color = TextPrimary
            )

            // 1. Hardware & 2GB RAM / 32-bit diagnostics
            if (hw != null) {
                FrostedGlassContainer(
                    modifier = Modifier.fillMaxWidth(),
                    backgroundColor = GlassSurfaceElevated
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Memory,
                                contentDescription = null,
                                tint = CyanGlow,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "موارد الجهاز المستهدف",
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary
                            )
                        }
                        Text(
                            text = "الذاكرة: ${hw.availableRamMb} MB متاحة من أصل ${hw.totalRamMb} MB  •  الأنوية: ${hw.cpuCores}",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                        Text(
                            text = "المعمارية: ${hw.abiBadgeLabel}  •  السياق الموصى به: ${hw.recommendedContextSize}",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (hw.isLowRamDevice) AmberFallback else EmeraldReady
                        )
                    }
                }
            }

            // 2. GGUF Model Selection & Status Card
            FrostedGlassContainer(
                modifier = Modifier.fillMaxWidth(),
                backgroundColor = GlassSurfaceElevated
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Psychology,
                            contentDescription = null,
                            tint = IndigoGlow,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "نموذج GGUF المحلي",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary
                        )
                    }

                    when (val state = uiState.engineState) {
                        is LlmEngineState.Ready -> {
                            val info = state.modelInfo
                            Text(
                                text = "${info.modelName} (${info.quantization}) • ${info.fileSizeMb} MB",
                                style = MaterialTheme.typography.bodyMedium,
                                color = EmeraldReady
                            )
                            Text(
                                text = "المعمارية: ${info.architecture}  •  الطبقات: ${info.blockCount}  •  أقصى سياق: ${info.maxContextLength}",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary
                            )
                            if (state.memoryNote != null) {
                                Text(
                                    text = state.memoryNote,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = AmberFallback
                                )
                            }
                        }
                        is LlmEngineState.Loading -> {
                            Text(
                                text = state.stageMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = CyanGlow
                            )
                        }
                        is LlmEngineState.Error -> {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.WarningAmber,
                                    contentDescription = null,
                                    tint = RoseError,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = state.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = RoseError
                                )
                            }
                        }
                        is LlmEngineState.FallbackActive -> {
                            Text(
                                text = state.reason,
                                style = MaterialTheme.typography.bodySmall,
                                color = AmberFallback
                            )
                            Text(
                                text = "النماذج الموصى بها للأجهزة الاقتصادية: Qwen2.5-0.5B-Instruct (Q4_0 أو Q3_K_M).",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextTertiary
                            )
                        }
                        LlmEngineState.Unloaded -> {
                            Text(
                                text = "لم يتم اختيار ملف GGUF بعد.",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = onPickModelClick,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("sheet_pick_model_button"),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = CyanGlow,
                                contentColor = ObsidianBg
                            )
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.FolderOpen,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.size(6.dp))
                            Text(
                                text = "اختيار ملف GGUF",
                                style = MaterialTheme.typography.labelMedium
                            )
                        }

                        if (uiState.settings.modelUri.isNotBlank()) {
                            OutlinedButton(
                                onClick = onUnloadModelClick,
                                border = BorderStroke(1.dp, RoseError.copy(alpha = 0.5f)),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = RoseError)
                            ) {
                                Text("إلغاء", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            }

            // 3. Conservative Inference Controls
            Text(
                text = "ضبط الاستدلال المحافظ على الذاكرة",
                style = MaterialTheme.typography.titleMedium,
                color = TextPrimary
            )

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "حجم السياق (Context Window)",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(512, 768, 1024, 1536, 2048).forEach { size ->
                        FilterChip(
                            selected = uiState.settings.contextSize == size,
                            onClick = { onContextSizeSelected(size) },
                            label = { Text("$size") },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = CyanGlow.copy(alpha = 0.22f),
                                selectedLabelColor = CyanGlow
                            )
                        )
                    }
                }

                Text(
                    text = "الحد الأقصى لطول الرد (Max Tokens)",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(128, 256, 384, 512).forEach { tok ->
                        FilterChip(
                            selected = uiState.settings.maxTokens == tok,
                            onClick = { onMaxTokensSelected(tok) },
                            label = { Text("$tok") },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = IndigoGlow.copy(alpha = 0.22f),
                                selectedLabelColor = IndigoGlow
                            )
                        )
                    }
                }

                Text(
                    text = "أنوية المعالجة (Threads)",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(1, 2, 3, 4).forEach { th ->
                        FilterChip(
                            selected = uiState.settings.threads == th,
                            onClick = { onThreadsSelected(th) },
                            label = { Text("$th") },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = CyanGlow.copy(alpha = 0.22f),
                                selectedLabelColor = CyanGlow
                            )
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Shield,
                            contentDescription = null,
                            tint = EmeraldReady,
                            modifier = Modifier.size(18.dp)
                        )
                        Column {
                            Text(
                                text = "حماية الذاكرة المنخفضة (OOM Guard)",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextPrimary
                            )
                            Text(
                                text = "منع تحميل النماذج الثقيلة على أجهزة 2GB / 32-bit",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextTertiary
                            )
                        }
                    }
                    Switch(
                        checked = uiState.settings.lowMemoryGuardEnabled,
                        onCheckedChange = onToggleLowMemoryGuard,
                        colors = SwitchDefaults.colors(checkedThumbColor = EmeraldReady)
                    )
                }
            }

            HorizontalDivider(color = GlassBorder)

            // 4. Web Search Controls
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Language,
                        contentDescription = null,
                        tint = CyanGlow,
                        modifier = Modifier.size(18.dp)
                    )
                    Column {
                        Text(
                            text = "البحث الذكي على الإنترنت",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextPrimary
                        )
                        Text(
                            text = "جلب حقائق مختصرة بمهلة قصيرة ودمجها مع السياق",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextTertiary
                        )
                    }
                }
                Switch(
                    checked = uiState.settings.webSearchEnabled,
                    onCheckedChange = onToggleWebSearch,
                    colors = SwitchDefaults.colors(checkedThumbColor = CyanGlow)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "مهلة الشبكة:",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                listOf(4, 6, 8, 10).forEach { sec ->
                    FilterChip(
                        selected = uiState.settings.searchTimeoutSeconds == sec,
                        onClick = { onSearchTimeoutSelected(sec) },
                        label = { Text("${sec}ث") }
                    )
                }
            }

            HorizontalDivider(color = GlassBorder)

            // 5. Local Topic Memory Inspector & Clear
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "ذاكرة المواضيع (${uiState.topicMemories.size})",
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary
                )
                OutlinedButton(
                    onClick = onClearAllHistory,
                    border = BorderStroke(1.dp, RoseError.copy(alpha = 0.4f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = RoseError)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.size(4.dp))
                    Text("مسح الكل", style = MaterialTheme.typography.labelMedium)
                }
            }

            if (uiState.topicMemories.isEmpty()) {
                Text(
                    text = "لا توجد مواضيع محفوظة حالياً. ستُسجل المواضيع تلقائياً لتجنب التكرار عند التوسع.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextTertiary
                )
            } else {
                uiState.topicMemories.take(5).forEach { mem ->
                    FrostedGlassContainer(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        backgroundColor = Color(0x660F172A)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = mem.topic,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = CyanGlow
                                )
                                val pointCount = mem.summaryPoints.lines().count { it.isNotBlank() }
                                Text(
                                    text = "نقاط مغطاة: $pointCount  •  جولات: ${mem.turnCount}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                            }
                            IconButton(onClick = { onDeleteTopicMemory(mem.topic) }) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = "حذف الموضوع",
                                    tint = TextSecondary
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))
        }
    }
}
