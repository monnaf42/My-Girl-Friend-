package com.example.data

import androidx.room.Entity
import androidx.room.PrimaryKey

enum class MemoryCategory(val label: String, val labelBn: String) {
    PERSONAL("Personal", "ব্যক্তিগত"),
    PREFERENCE("Preference", "পছন্দ"),
    ROUTINE("Routine", "অভ্যাস"),
    GOAL("Goal", "লক্ষ্য"),
    OTHER("Note", "নোট");

    companion object {
        fun fromName(name: String): MemoryCategory =
            entries.firstOrNull { it.name == name } ?: PERSONAL
    }
}

@Entity(tableName = "memory_items")
data class MemoryItem(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val content: String,
    val category: String = MemoryCategory.PERSONAL.name,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)
