package com.starreader.app.data.local

import androidx.room.*
import kotlinx.coroutines.flow.Flow

/** One relationship observation. Keep its direction, source passage and earlier states. */
@Entity(tableName = "story_links", indices = [Index("source"), Index("target")],
    foreignKeys = [
        ForeignKey(entity = CharacterCardEntity::class, parentColumns = ["id"], childColumns = ["source"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = CharacterCardEntity::class, parentColumns = ["id"], childColumns = ["target"], onDelete = ForeignKey.CASCADE)
    ])
data class StoryLink(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val source: Long, val target: Long, val chapterIndex: Int, val startOffset: Int,
    val endOffset: Int, val label: String, val evidence: String
)

data class Appearance(val cardId: Long, val chapterIndex: Int, val startOffset: Int, val endOffset: Int)

// Keep existing records in place for upgrades. Character scans no longer read or write this table.
@Entity(tableName = "story_clues", indices = [Index("bookId")],
    foreignKeys = [ForeignKey(entity = BookEntity::class, parentColumns = ["id"], childColumns = ["bookId"],
        onDelete = ForeignKey.CASCADE)])
data class StoryClue(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val bookId: Long, val chapterIndex: Int, val startOffset: Int,
    val title: String, val keyword: String, val setup: String, val quote: String,
    val answerChapter: Int = -1, val answerOffset: Int = -1,
    val answer: String = "", val proof: String = "",
    val seen: Boolean = false, val mutedChapter: Int = -1
)

@Dao
interface StoryDao {
    @Query("""SELECT l.* FROM story_links l JOIN character_cards c ON c.id=l.source
        WHERE c.bookId=:bookId ORDER BY l.chapterIndex DESC,l.startOffset DESC,l.id DESC""")
    fun links(bookId: Long): Flow<List<StoryLink>>

    @Query("""SELECT e.cardId, e.chapterIndex, e.startOffset, e.endOffset FROM character_events e
        JOIN character_cards c ON c.id=e.cardId WHERE c.bookId=:bookId AND e.startOffset>=0""")
    fun appearances(bookId: Long): Flow<List<Appearance>>

    @Insert suspend fun insertLink(link: StoryLink)
    @Update suspend fun updateLink(link: StoryLink)
    @Query("SELECT * FROM story_links WHERE source=:id OR target=:id")
    suspend fun forPerson(id: Long): List<StoryLink>
    @Query("DELETE FROM story_links WHERE id=:id")
    suspend fun deleteLink(id: Long)

    @Query("SELECT * FROM character_events WHERE cardId=:id ORDER BY chapterIndex, startOffset, id")
    suspend fun records(id: Long): List<CharacterEvent>
    @Query("SELECT * FROM character_events WHERE cardId IN (:ids) ORDER BY cardId, chapterIndex, startOffset, id")
    suspend fun overviewRecords(ids: List<Long>): List<CharacterEvent>

    @Update suspend fun updateEvents(events: List<CharacterEvent>)

    @Query("SELECT * FROM story_clues WHERE bookId=:bookId ORDER BY chapterIndex DESC,startOffset DESC,id DESC")
    fun clues(bookId: Long): Flow<List<StoryClue>>
}
