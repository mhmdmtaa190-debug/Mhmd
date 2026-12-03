package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

enum class MessageRole {
    USER,
    ASSISTANT
}

@Entity(tableName = "chat_messages")
data class ChatMessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val role: String,
    val content: String,
    val topic: String = "",
    val webSourcesSerialized: String = "",
    val usedWebSearch: Boolean = false,
    val usedFallbackEngine: Boolean = false,
    val inferenceDurationMs: Long = 0L,
    val timestamp: Long = System.currentTimeMillis()
)

@Entity(tableName = "topic_memories")
data class TopicMemoryEntity(
    @PrimaryKey val topic: String,
    val summaryPoints: String,
    val exploredAngles: String = "",
    val turnCount: Int = 1,
    val lastUpdated: Long = System.currentTimeMillis()
)
