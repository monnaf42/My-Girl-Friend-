package com.example.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

enum class StyleCategory(val label: String, val labelBn: String) {
    LANGUAGE_MIX("Language Mix", "ভাষার ধরন"),
    TONE("Sentence Style", "বাক্যের ধরন"),
    WORDS("Favorite Words", "প্রিয় শব্দ"),
    EMOJIS("Emojis", "ইমোজি"),
    TOPICS("Topics", "আগ্রহের বিষয়");

    companion object {
        fun fromName(name: String): StyleCategory =
            entries.firstOrNull { it.name == name } ?: WORDS
    }
}

@Entity(
    tableName = "style_notes",
    indices = [Index(value = ["category", "note"], unique = true)]
)
data class StyleNote(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val category: String,
    val note: String,
    val count: Int = 1,
    val updatedAt: Long = System.currentTimeMillis()
)
