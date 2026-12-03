package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.chat.ChatRepository
import com.example.data.local.ChatMessageEntity
import com.example.data.local.MessageRole
import com.example.ui.theme.AmberFallback
import com.example.ui.theme.CyanGlow
import com.example.ui.theme.EmeraldReady
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.GlassHighlight
import com.example.ui.theme.GlassSurfaceDark
import com.example.ui.theme.GlassUserBubbleEnd
import com.example.ui.theme.GlassUserBubbleStart
import com.example.ui.theme.IndigoGlow
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TextTertiary

@Composable
fun ChatMessageBubble(
    message: ChatMessageEntity,
    isLatestAssistant: Boolean,
    isGenerating: Boolean,
    onExpandTopicClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isUser = message.role == MessageRole.USER.name
    val uriHandler = LocalUriHandler.current

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = if (isUser) Arrangement.Start else Arrangement.End
    ) {
        if (isUser) {
            val bubbleShape = RoundedCornerShape(
                topStart = 20.dp,
                topEnd = 6.dp,
                bottomStart = 20.dp,
                bottomEnd = 20.dp
            )
            Box(
                modifier = Modifier
                    .widthIn(max = 310.dp)
                    .clip(bubbleShape)
                    .background(
                        Brush.linearGradient(
                            colors = listOf(GlassUserBubbleStart, GlassUserBubbleEnd)
                        )
                    )
                    .border(
                        width = 1.dp,
                        color = CyanGlow.copy(alpha = 0.28f),
                        shape = bubbleShape
                    )
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                Text(
                    text = message.content,
                    style = MaterialTheme.typography.bodyLarge,
                    color = TextPrimary
                )
            }
        } else {
            val bubbleShape = RoundedCornerShape(
                topStart = 6.dp,
                topEnd = 20.dp,
                bottomStart = 20.dp,
                bottomEnd = 20.dp
            )
            val sources = ChatRepository.deserializeSources(message.webSourcesSerialized)

            Box(
                modifier = Modifier
                    .widthIn(max = 340.dp)
                    .clip(bubbleShape)
                    .background(GlassSurfaceDark)
                    .border(
                        width = 1.dp,
                        brush = Brush.linearGradient(listOf(GlassHighlight, GlassBorder)),
                        shape = bubbleShape
                    )
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    // Metadata header row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val engineLabel = if (message.usedFallbackEngine) "محرك احتياطي" else "GGUF محلي"
                        val engineColor = if (message.usedFallbackEngine) AmberFallback else EmeraldReady

                        MetadataTagChip(
                            icon = {
                                Icon(
                                    imageVector = Icons.Rounded.Memory,
                                    contentDescription = null,
                                    tint = engineColor,
                                    modifier = Modifier.size(12.dp)
                                )
                            },
                            text = engineLabel,
                            tint = engineColor
                        )

                        if (message.usedWebSearch) {
                            MetadataTagChip(
                                icon = {
                                    Icon(
                                        imageVector = Icons.Rounded.Language,
                                        contentDescription = null,
                                        tint = CyanGlow,
                                        modifier = Modifier.size(12.dp)
                                    )
                                },
                                text = "ويب",
                                tint = CyanGlow
                            )
                        }

                        if (message.inferenceDurationMs > 0L) {
                            Spacer(modifier = Modifier.weight(1f))
                            Text(
                                text = "${(message.inferenceDurationMs / 1000.0).let { "%.1f".format(it) }}ث",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextTertiary
                            )
                        }
                    }

                    Text(
                        text = message.content,
                        style = MaterialTheme.typography.bodyLarge,
                        color = TextPrimary
                    )

                    if (sources.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            sources.forEach { src ->
                                Surface(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable {
                                            try {
                                                uriHandler.openUri(src.url)
                                            } catch (_: Exception) {
                                            }
                                        },
                                    shape = RoundedCornerShape(10.dp),
                                    color = Color(0x660F172A),
                                    border = BorderStroke(1.dp, CyanGlow.copy(alpha = 0.25f))
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Language,
                                            contentDescription = null,
                                            tint = CyanGlow,
                                            modifier = Modifier.size(12.dp)
                                        )
                                        Text(
                                            text = src.title,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = TextSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.widthIn(max = 160.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (isLatestAssistant && !isGenerating && message.topic.isNotBlank()) {
                        Spacer(modifier = Modifier.height(2.dp))
                        Surface(
                            modifier = Modifier
                                .testTag("expand_topic_button")
                                .clip(RoundedCornerShape(50))
                                .clickable(onClick = onExpandTopicClick),
                            shape = RoundedCornerShape(50),
                            color = IndigoGlow.copy(alpha = 0.16f),
                            border = BorderStroke(1.dp, IndigoGlow.copy(alpha = 0.4f))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    tint = IndigoGlow,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = "تحدّث عنها أكثر (زاوية جديدة)",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = IndigoGlow
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MetadataTagChip(
    icon: @Composable () -> Unit,
    text: String,
    tint: Color
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(tint.copy(alpha = 0.12f))
            .padding(horizontal = 7.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        icon()
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = tint
        )
    }
}
