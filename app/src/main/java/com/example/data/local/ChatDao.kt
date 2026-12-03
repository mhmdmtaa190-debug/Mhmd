package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ChatDao {
    @Query("SELECT * FROM chat_messages ORDER BY timestamp ASC, id ASC")
    fun observeMessages(): Flow<List<ChatMessageEntity>>

    @Query("SELECT * FROM chat_messages ORDER BY timestamp DESC, id DESC LIMIT :limit")
    suspend fun getRecentMessages(limit: Int): List<ChatMessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMessage(message: ChatMessageEntity): Long

    @Query("DELETE FROM chat_messages")
    suspend fun clearAllMessages()

    @Query("SELECT * FROM topic_memories ORDER BY lastUpdated DESC")
    fun observeTopicMemories(): Flow<List<TopicMemoryEntity>>

    @Query("SELECT * FROM topic_memories WHERE topic = :topic LIMIT 1")
    suspend fun getTopicMemory(topic: String): TopicMemoryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTopicMemory(memory: TopicMemoryEntity)

    @Query("DELETE FROM topic_memories WHERE topic = :topic")
    suspend fun deleteTopicMemory(topic: String)

    @Query("DELETE FROM topic_memories")
    suspend fun clearAllTopicMemories()
}
