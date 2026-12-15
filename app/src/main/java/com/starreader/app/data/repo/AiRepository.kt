package com.starreader.app.data.repo

import com.starreader.app.data.local.AiMessageEntity
import com.starreader.app.data.local.AiSessionEntity
import com.starreader.app.data.local.AppDatabase
import com.starreader.app.data.local.CharacterCardEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

/**
 * AI 会话、消息、人物卡的持久化。
 * 真正的网络请求在 [com.starreader.app.net.AiClient]，这里只管数据。
 */
class AiRepository(database: AppDatabase) {

    private val sessionDao = database.aiSessionDao()
    private val messageDao = database.aiMessageDao()
    private val characterDao = database.characterCardDao()

    fun observeSessions(bookId: Long?): Flow<List<AiSessionEntity>> =
        if (bookId == null) sessionDao.observeGlobalSessions() else sessionDao.observeBookSessions(bookId)

    fun observeMessages(sessionId: Long): Flow<List<AiMessageEntity>> =
        messageDao.observeBySession(sessionId)

    suspend fun createSession(bookId: Long?, title: String): Long = withContext(Dispatchers.IO) {
        sessionDao.insert(AiSessionEntity(bookId = bookId, title = title.take(40)))
    }

    suspend fun getSession(id: Long): AiSessionEntity? = withContext(Dispatchers.IO) {
        sessionDao.find(id)
    }

    suspend fun renameSession(id: Long, title: String) = withContext(Dispatchers.IO) {
        sessionDao.rename(id, title.take(40))
    }

    suspend fun touchSession(id: Long) = withContext(Dispatchers.IO) {
        sessionDao.touch(id)
    }

    suspend fun deleteSession(id: Long) = withContext(Dispatchers.IO) {
        sessionDao.delete(id)
    }

    suspend fun deleteMessage(id: Long) = messageDao.delete(id)

    suspend fun appendMessage(
        sessionId: Long,
        role: String,
        content: String,
        reasoning: String? = null,
        attachmentsJson: String? = null,
        modelName: String? = null,
        usage: com.starreader.app.net.ChatUsage = com.starreader.app.net.ChatUsage()
    ): Long = withContext(Dispatchers.IO) {
        val id = messageDao.insert(
            AiMessageEntity(
                sessionId = sessionId,
                role = role,
                content = content,
                reasoning = reasoning,
                attachmentsJson = attachmentsJson,
                modelName = modelName,
                promptTokens = usage.prompt,
                completionTokens = usage.completion,
                cachedTokens = usage.cached
            )
        )
        sessionDao.touch(sessionId)
        id
    }

    suspend fun updateMessage(id: Long, content: String, reasoning: String?) =
        withContext(Dispatchers.IO) {
            messageDao.updateContent(id, content, reasoning)
        }

    suspend fun getMessages(sessionId: Long): List<AiMessageEntity> = withContext(Dispatchers.IO) {
        messageDao.findBySession(sessionId)
    }

    // ---- 人物卡 ----

    fun observeCharacters(bookId: Long): Flow<List<CharacterCardEntity>> =
        characterDao.observeByBook(bookId)

    suspend fun getCharacters(bookId: Long): List<CharacterCardEntity> = withContext(Dispatchers.IO) {
        characterDao.findByBook(bookId)
    }

    suspend fun upsertCharacters(cards: List<CharacterCardEntity>) = withContext(Dispatchers.IO) {
        if (cards.isEmpty()) return@withContext
        cards.forEach { card ->
            val existing = characterDao.find(card.bookId, card.name)
            val merged = if (existing == null) {
                card
            } else {
                existing.copy(
                    aliases = if (card.aliases.isBlank()) existing.aliases else card.aliases,
                    summary = if (card.summary.isBlank()) existing.summary else card.summary,
                    firstAppearChapterIndex = minOf(
                        existing.firstAppearChapterIndex,
                        card.firstAppearChapterIndex
                    ),
                    lastUpdatedChapterIndex = maxOf(
                        existing.lastUpdatedChapterIndex,
                        card.lastUpdatedChapterIndex
                    ),
                    updatedAt = System.currentTimeMillis()
                )
            }
            characterDao.upsert(merged)
        }
    }

    suspend fun deleteCharacter(id: Long) = withContext(Dispatchers.IO) {
        characterDao.delete(id)
    }

    suspend fun clearCharacters(bookId: Long) = withContext(Dispatchers.IO) {
        characterDao.deleteByBook(bookId)
    }
}
