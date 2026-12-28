package com.example.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ChatDao {
    @Query("SELECT * FROM chat_messages WHERE personaId = :personaId ORDER BY timestamp ASC, id ASC")
    fun observeMessages(personaId: String): Flow<List<ChatMessage>>

    @Query("SELECT * FROM chat_messages WHERE personaId = :personaId AND isError = 0 ORDER BY timestamp DESC, id DESC LIMIT :limit")
    suspend fun getRecentValidMessages(personaId: String, limit: Int = 20): List<ChatMessage>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMessage(message: ChatMessage): Long

    @Query("DELETE FROM chat_messages WHERE personaId = :personaId")
    suspend fun clearPersonaMessages(personaId: String)

    @Query("DELETE FROM chat_messages")
    suspend fun clearAllMessages()
}
