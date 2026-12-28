package com.example.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

enum class MessageSender {
    USER,
    ASSISTANT
}

enum class LanguagePreference(val code: String, val label: String) {
    AUTO("auto", "Auto (Bangla & English)"),
    BANGLA("bn", "বাংলা (Bangla)"),
    ENGLISH("en", "English");

    companion object {
        fun fromCode(code: String): LanguagePreference =
            entries.firstOrNull { it.code == code } ?: AUTO
    }
}

@Entity(
    tableName = "chat_messages",
    indices = [Index(value = ["personaId", "timestamp"])]
)
data class ChatMessage(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val personaId: String,
    val sender: String, // MessageSender.name
    val content: String,
    val timestamp: Long = System.currentTimeMillis(),
    val isError: Boolean = false
) {
    val isUser: Boolean get() = sender == MessageSender.USER.name
}
