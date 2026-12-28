package com.example.data

import kotlinx.coroutines.flow.Flow

class MemoryRepository(private val dao: MemoryDao) {
    val allMemories: Flow<List<MemoryItem>> = dao.observeAll()

    suspend fun getRecentMemories(limit: Int = 30): List<MemoryItem> = dao.getRecent(limit)

    /**
     * Saves a memory strictly after passing SensitiveInfoGuard.
     * Returns null if blocked for containing passwords, OTP, PIN, or private codes.
     */
    suspend fun saveSafeMemory(
        rawContent: String,
        category: MemoryCategory = MemoryCategory.PERSONAL
    ): MemoryItem? {
        val cleaned = rawContent.trim()
        if (cleaned.length < 2 || SensitiveInfoGuard.containsSensitiveInfo(cleaned)) {
            return null
        }
        val existing = dao.findByContent(cleaned)
        if (existing != null) {
            val updated = existing.copy(
                category = category.name,
                updatedAt = System.currentTimeMillis()
            )
            dao.update(updated)
            return updated
        }
        val item = MemoryItem(
            content = cleaned,
            category = category.name,
            createdAt = System.currentTimeMillis(),
            updatedAt = System.currentTimeMillis()
        )
        val id = dao.insert(item)
        return item.copy(id = id)
    }

    suspend fun updateSafeMemory(item: MemoryItem, newContent: String, category: MemoryCategory): Boolean {
        val cleaned = newContent.trim()
        if (cleaned.length < 2 || SensitiveInfoGuard.containsSensitiveInfo(cleaned)) {
            return false
        }
        dao.update(
            item.copy(
                content = cleaned,
                category = category.name,
                updatedAt = System.currentTimeMillis()
            )
        )
        return true
    }

    suspend fun delete(item: MemoryItem) = dao.delete(item)

    suspend fun clearAll() = dao.clearAll()
}
