package com.example.data

import kotlinx.coroutines.flow.Flow

class StyleRepository(private val dao: StyleDao) {
    val allStyleNotes: Flow<List<StyleNote>> = dao.observeAll()

    suspend fun getTopStyleNotes(limit: Int = 40): List<StyleNote> = dao.getTopNotes(limit)

    suspend fun upsertSafeObservation(
        category: StyleCategory,
        rawNote: String,
        replaceCategorySingleton: Boolean = false
    ): Boolean {
        val cleaned = rawNote.trim()
        if (cleaned.isEmpty() || SensitiveInfoGuard.containsSensitiveInfo(cleaned)) {
            return false
        }

        if (replaceCategorySingleton) {
            dao.deleteByCategory(category.name)
            dao.insert(
                StyleNote(
                    category = category.name,
                    note = cleaned,
                    count = 1,
                    updatedAt = System.currentTimeMillis()
                )
            )
            return true
        }

        val existing = dao.findExact(category.name, cleaned)
        if (existing != null) {
            dao.update(
                existing.copy(
                    count = existing.count + 1,
                    updatedAt = System.currentTimeMillis()
                )
            )
        } else {
            // Keep per-category list crisp and relevant (max 12 notes per category)
            val current = dao.getByCategory(category.name)
            if (current.size >= 12) {
                current.minByOrNull { it.count * 1_000_000L + (it.updatedAt % 1_000_000L) }?.let {
                    dao.delete(it)
                }
            }
            dao.insert(
                StyleNote(
                    category = category.name,
                    note = cleaned,
                    count = 1,
                    updatedAt = System.currentTimeMillis()
                )
            )
        }
        return true
    }

    suspend fun updateSafeNote(item: StyleNote, newNote: String, category: StyleCategory): Boolean {
        val cleaned = newNote.trim()
        if (cleaned.isEmpty() || SensitiveInfoGuard.containsSensitiveInfo(cleaned)) {
            return false
        }
        dao.update(
            item.copy(
                note = cleaned,
                category = category.name,
                updatedAt = System.currentTimeMillis()
            )
        )
        return true
    }

    suspend fun delete(note: StyleNote) = dao.delete(note)

    suspend fun clearAll() = dao.clearAll()
}
