package com.starreader.app.data.repo

import com.starreader.app.data.local.AiMessageEntity
import com.starreader.app.data.local.AiSessionEntity
import com.starreader.app.data.local.AppDatabase
import com.starreader.app.data.local.CharacterCardEntity
import com.starreader.app.data.local.CharacterEvent
import com.starreader.app.data.local.CharacterProgress
import com.starreader.app.data.local.characterOrder
import androidx.room.withTransaction
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

/**
 * AI 会话、消息、人物卡的持久化。
 * 真正的网络请求在 [com.starreader.app.net.AiClient]，这里只管数据。
 */
class AiRepository(private val database: AppDatabase) {

    private val sessionDao = database.aiSessionDao()
    private val messageDao = database.aiMessageDao()
    private val characterDao = database.characterCardDao()
    val stories = StoryRepository(database)

    fun observeSessions(bookId: Long?): Flow<List<AiSessionEntity>> =
        if (bookId == null) sessionDao.observeGlobalSessions() else sessionDao.observeBookSessions(bookId)

    fun observeMessages(sessionId: Long): Flow<List<AiMessageEntity>> =
        messageDao.observeBySession(sessionId)

    fun searchMessages(query: String, starsOnly: Boolean) = messageDao.search(query, starsOnly)
    suspend fun toggleStar(id: Long) = messageDao.toggleStar(id)
    suspend fun lastReading(sessionId: Long) = messageDao.lastReading(sessionId)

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
        usage: com.starreader.app.net.ChatUsage = com.starreader.app.net.ChatUsage(),
        readingJson: String? = null
    ): Long = withContext(Dispatchers.IO) {
        val id = messageDao.insert(
            AiMessageEntity(
                sessionId = sessionId,
                role = role,
                content = content,
                reasoning = reasoning,
                attachmentsJson = attachmentsJson,
                modelName = modelName,
                readingJson = readingJson,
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
        characterDao.observeByBook(bookId).onStart { stories.refreshOverviews(bookId) }
            .map { it.sortedWith(characterOrder) }.flowOn(Dispatchers.Default)

    suspend fun getCharacters(bookId: Long): List<CharacterCardEntity> = withContext(Dispatchers.IO) {
        stories.refreshOverviews(bookId)
        characterDao.findByBook(bookId).sortedWith(characterOrder)
    }

    internal suspend fun roster(bookId: Long, text: String, chapter: Int) =
        CharacterArchive.roster(characterDao.findByBook(bookId), text, chapter)

    fun timeline(id: Long) = characterDao.timeline(id)
    fun characterProgress(bookId: Long) = characterDao.progress(bookId)
    suspend fun setCharacterRole(id: Long, role: Int) = characterDao.setRole(id, role.coerceIn(0, 2))

    /** An archive segment and its resume cursor either both commit or neither does. */
    internal suspend fun saveSegment(progress: CharacterProgress, start: Int, analysis: StoryAnalysis) =
        database.withTransaction {
            val cards = CharacterIndex(characterDao.findByBook(progress.bookId), analysis)
            for (fact in analysis.characters) {
                val old = cards.known(fact)
                val ambiguous = old == null && cards.ambiguous(fact.name)
                val card = CharacterArchive.merge(old, fact, progress).let {
                    if (ambiguous) it.copy(name = "${fact.name}【待辨认】",
                        aliases = (CharacterArchive.aliases(it.aliases) + fact.name).distinct().joinToString("/")) else it
                }
                val id = old?.id ?: characterDao.insert(card)
                val details = listOf(fact.profile, fact.detail).filter(String::isNotBlank).distinct().joinToString("\n")
                val previous = if (old == null) emptyList() else characterDao.chapterDetails(id, progress.chapterIndex)
                val changed = details !in previous
                if (changed) {
                    characterDao.insertEvent(CharacterEvent(cardId = id, chapterIndex = progress.chapterIndex,
                        chapterTitle = progress.chapterTitle, startOffset = start, endOffset = progress.through, detail = details))
                }
                val saved = card.copy(id = id, appearances = card.appearances + if (previous.isEmpty()) 1 else 0,
                    overviewReady = !changed && card.overviewReady)
                characterDao.update(saved)
                cards.include(saved)
            }
            stories.recordRelations(progress, start, analysis.relations, cards)
            characterDao.recordProgress(progress)
        }

    suspend fun castForChat(bookId: Long, through: Int): String = withContext(Dispatchers.IO) {
        val cards = getCharacters(bookId).filter { it.firstAppearChapterIndex <= through }
        buildString {
            for (card in cards.take(12)) {
                val events = characterDao.recentEvents(card.id, through)
                if (events.isNotEmpty()) {
                    append("\n人物 ").append(card.name).append("\n")
                    // Budget only the chat request. The stored entries are never shortened.
                    append(events.reversed().joinToString("\n") { "第 ${it.chapterIndex + 1} 章 · ${it.detail}" }.takeLast(1200))
                }
            }
        }
    }

    suspend fun deleteCharacter(id: Long) = withContext(Dispatchers.IO) {
        characterDao.delete(id)
    }

    suspend fun clearCharacters(bookId: Long) = withContext(Dispatchers.IO) {
        characterDao.deleteByBook(bookId)
    }
}
