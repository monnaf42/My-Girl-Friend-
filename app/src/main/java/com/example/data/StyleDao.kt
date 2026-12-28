package com.example.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface StyleDao {
    @Query("SELECT * FROM style_notes ORDER BY category ASC, count DESC, updatedAt DESC")
    fun observeAll(): Flow<List<StyleNote>>

    @Query("SELECT * FROM style_notes ORDER BY count DESC, updatedAt DESC LIMIT :limit")
    suspend fun getTopNotes(limit: Int = 40): List<StyleNote>

    @Query("SELECT * FROM style_notes WHERE category = :category AND LOWER(note) = LOWER(:note) LIMIT 1")
    suspend fun findExact(category: String, note: String): StyleNote?

    @Query("SELECT * FROM style_notes WHERE category = :category")
    suspend fun getByCategory(category: String): List<StyleNote>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(note: StyleNote): Long

    @Update
    suspend fun update(note: StyleNote)

    @Delete
    suspend fun delete(note: StyleNote)

    @Query("DELETE FROM style_notes WHERE category = :category")
    suspend fun deleteByCategory(category: String)

    @Query("DELETE FROM style_notes")
    suspend fun clearAll()
}
