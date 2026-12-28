package com.example.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface MemoryDao {
    @Query("SELECT * FROM memory_items ORDER BY updatedAt DESC, id DESC")
    fun observeAll(): Flow<List<MemoryItem>>

    @Query("SELECT * FROM memory_items ORDER BY updatedAt DESC, id DESC LIMIT :limit")
    suspend fun getRecent(limit: Int = 30): List<MemoryItem>

    @Query("SELECT * FROM memory_items WHERE LOWER(content) = LOWER(:content) LIMIT 1")
    suspend fun findByContent(content: String): MemoryItem?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: MemoryItem): Long

    @Update
    suspend fun update(item: MemoryItem)

    @Delete
    suspend fun delete(item: MemoryItem)

    @Query("DELETE FROM memory_items")
    suspend fun clearAll()
}
