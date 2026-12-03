package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [ChatMessageEntity::class, TopicMemoryEntity::class],
    version = 1,
    exportSchema = false
)
abstract class MidadDatabase : RoomDatabase() {
    abstract fun chatDao(): ChatDao

    companion object {
        @Volatile
        private var INSTANCE: MidadDatabase? = null

        fun getInstance(context: Context): MidadDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    MidadDatabase::class.java,
                    "midad_local_memory.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
