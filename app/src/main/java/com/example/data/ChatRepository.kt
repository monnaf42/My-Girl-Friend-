package com.example.data

import kotlinx.coroutines.flow.Flow

class ChatRepository(private val chatDao: ChatDao) {
    fun observeMessages(personaId: String): Flow<List<ChatMessage>> =
        chatDao.observeMessages(personaId)

    suspend fun getRecentHistory(personaId: String, limit: Int = 20): List<ChatMessage> =
        chatDao.getRecentValidMessages(personaId, limit).reversed()

    suspend fun addMessage(
        personaId: String,
        sender: MessageSender,
        content: String,
        isError: Boolean = false
    ): Long {
        return chatDao.insertMessage(
            ChatMessage(
                personaId = personaId,
                sender = sender.name,
                content = content,
                timestamp = System.currentTimeMillis(),
                isError = isError
            )
        )
    }

    suspend fun clearPersona(personaId: String) {
        chatDao.clearPersonaMessages(personaId)
    }

    suspend fun clearAll() {
        chatDao.clearAllMessages()
    }
}
