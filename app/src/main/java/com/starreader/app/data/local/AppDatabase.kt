package com.starreader.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        BookEntity::class, ShelfGroupEntity::class, BrowsingHistoryEntity::class,
        OpdsCatalogEntity::class,
        ChapterEntity::class, ChapterVisit::class,
        BookmarkEntity::class,
        RegexRuleEntity::class,
        ReadingStatEntity::class,
        AiSessionEntity::class,
        AiMessageEntity::class,
        WebRuleEntity::class,
        CharacterCardEntity::class, CharacterEvent::class, CharacterProgress::class,
        StoryClue::class, StoryLink::class,
        ReplaceRuleEntity::class,
        LegadoSourceEntity::class,
        ReadingLogEntity::class,
        HighlightNoteEntity::class,
        BookReviewEntity::class,
        AchievementEntity::class,
        AiReportEntity::class
    ],
    version = 17,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun opdsCatalogDao(): OpdsCatalogDao

    abstract fun shelfDao(): ShelfDao
    abstract fun bookDao(): BookDao
    abstract fun chapterDao(): ChapterDao
    abstract fun bookmarkDao(): BookmarkDao
    abstract fun regexRuleDao(): RegexRuleDao
    abstract fun readingStatDao(): ReadingStatDao
    abstract fun aiSessionDao(): AiSessionDao
    abstract fun aiMessageDao(): AiMessageDao
    abstract fun webRuleDao(): WebRuleDao
    abstract fun characterCardDao(): CharacterCardDao
    abstract fun storyDao(): StoryDao
    abstract fun replaceRuleDao(): ReplaceRuleDao
    abstract fun legadoSourceDao(): LegadoSourceDao
    abstract fun readingLogDao(): ReadingLogDao
    abstract fun highlightNoteDao(): HighlightNoteDao
    abstract fun bookReviewDao(): BookReviewDao
    abstract fun achievementDao(): AchievementDao
    abstract fun aiReportDao(): AiReportDao

    companion object {
        private const val DB_NAME = "star_reader.db"

        @Volatile
        private var instance: AppDatabase? = null

        /** v1 → v2：书籍表加规则绑定列，新建分章规则表 */
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `books` ADD COLUMN `customRegexRuleId` INTEGER")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `regex_rules` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`name` TEXT NOT NULL, " +
                        "`pattern` TEXT NOT NULL, " +
                        "`maxTitleLength` INTEGER NOT NULL, " +
                        "`isBuiltIn` INTEGER NOT NULL, " +
                        "`isEnabled` INTEGER NOT NULL, " +
                        "`sortOrder` INTEGER NOT NULL)"
                )
            }
        }

        /** v2 → v3：每日阅读时长表 */
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `reading_stats` (" +
                        "`day` TEXT NOT NULL, " +
                        "`seconds` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`day`))"
                )
            }
        }

        /** v3 → v4：作者、分组、封面 */
        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `books` ADD COLUMN `author` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `books` ADD COLUMN `groupName` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `books` ADD COLUMN `coverPath` TEXT")
            }
        }

        /** v4 → v5：刷新内置分章正则 */
        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "UPDATE `regex_rules` SET `pattern` = '^\\s*第\\s*[零一二三四五六七八九十百千万两〇0-9]+\\s*[章回节卷集部篇话].*', `maxTitleLength` = 45 " +
                        "WHERE `isBuiltIn` = 1 AND `sortOrder` = 0"
                )
                db.execSQL(
                    "UPDATE `regex_rules` SET `name` = '轻小说 / 特殊章节', `pattern` = '^\\s*(序章|楔子|引子|幕间|间章|番外|后记|终章|尾声)(\\s|$|[:：\\-—·]).*', `maxTitleLength` = 45 " +
                        "WHERE `isBuiltIn` = 1 AND `sortOrder` = 1"
                )
                db.execSQL(
                    "UPDATE `regex_rules` SET `pattern` = '^\\s*(Chapter\\s+\\d+|Prologue|Epilogue|\\d{1,4}[\\.、]\\s*\\S+).*', `maxTitleLength` = 45 " +
                        "WHERE `isBuiltIn` = 1 AND `sortOrder` = 2"
                )
            }
        }

        /** v5 → v6：AI / 网页追更 / 净化 / 人物卡 */
        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `books` ADD COLUMN `sourceType` TEXT NOT NULL DEFAULT 'LOCAL_TXT'")
                db.execSQL("ALTER TABLE `books` ADD COLUMN `tocUrl` TEXT")
                db.execSQL("ALTER TABLE `books` ADD COLUMN `hostDomain` TEXT")
                db.execSQL("ALTER TABLE `books` ADD COLUMN `lastUpdateCheckTime` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `books` ADD COLUMN `coverImagePath` TEXT")
                db.execSQL("ALTER TABLE `books` ADD COLUMN `customFontPath` TEXT")

                db.execSQL("ALTER TABLE `chapters` ADD COLUMN `chapterUrl` TEXT")
                db.execSQL("ALTER TABLE `chapters` ADD COLUMN `cachedContent` TEXT")
                db.execSQL("ALTER TABLE `chapters` ADD COLUMN `polishedContent` TEXT")
                db.execSQL("ALTER TABLE `chapters` ADD COLUMN `imagePathsJson` TEXT")

                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `ai_sessions` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`bookId` INTEGER, " +
                        "`title` TEXT NOT NULL, " +
                        "`createdAt` INTEGER NOT NULL, " +
                        "`updatedAt` INTEGER NOT NULL)"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `ai_messages` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`sessionId` INTEGER NOT NULL, " +
                        "`role` TEXT NOT NULL, " +
                        "`content` TEXT NOT NULL, " +
                        "`reasoning` TEXT, " +
                        "`createdAt` INTEGER NOT NULL, " +
                        "FOREIGN KEY(`sessionId`) REFERENCES `ai_sessions`(`id`) " +
                        "ON UPDATE NO ACTION ON DELETE CASCADE )"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_ai_messages_sessionId` ON `ai_messages` (`sessionId`)")

                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `web_rules` (" +
                        "`domain` TEXT NOT NULL, " +
                        "`name` TEXT NOT NULL, " +
                        "`tocSelector` TEXT NOT NULL, " +
                        "`contentSelector` TEXT NOT NULL, " +
                        "`removeSelectors` TEXT NOT NULL, " +
                        "`nextPageSelector` TEXT NOT NULL, " +
                        "`useWebView` INTEGER NOT NULL, " +
                        "`updatedAt` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`domain`))"
                )

                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `character_cards` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`bookId` INTEGER NOT NULL, " +
                        "`name` TEXT NOT NULL, " +
                        "`aliases` TEXT NOT NULL, " +
                        "`summary` TEXT NOT NULL, " +
                        "`firstAppearChapterIndex` INTEGER NOT NULL, " +
                        "`lastUpdatedChapterIndex` INTEGER NOT NULL, " +
                        "`updatedAt` INTEGER NOT NULL)"
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_character_cards_bookId_name` " +
                        "ON `character_cards` (`bookId`, `name`)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_character_cards_bookId` ON `character_cards` (`bookId`)")

                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `replace_rules` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`name` TEXT NOT NULL, " +
                        "`pattern` TEXT NOT NULL, " +
                        "`replacement` TEXT NOT NULL, " +
                        "`isRegex` INTEGER NOT NULL, " +
                        "`scopeBookId` INTEGER, " +
                        "`isEnabled` INTEGER NOT NULL, " +
                        "`sortOrder` INTEGER NOT NULL)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_replace_rules_scopeBookId` ON `replace_rules` (`scopeBookId`)")
            }
        }

        /**
         * v6 → v7：书源 / 阅读手账 / 金句 / 书评 / 成就 / AI 报告。
         * 全部 ADD COLUMN + 建新表，书籍与进度零损失；书源表不与书籍建外键。
         */
        private val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // --- books 扩展 ---
                db.execSQL("ALTER TABLE `books` ADD COLUMN `originSourceUrl` TEXT")
                db.execSQL("ALTER TABLE `books` ADD COLUMN `originSourceName` TEXT")
                db.execSQL("ALTER TABLE `books` ADD COLUMN `bookInfoUrl` TEXT")
                db.execSQL("ALTER TABLE `books` ADD COLUMN `intro` TEXT")

                // --- chapters 扩展 ---
                db.execSQL("ALTER TABLE `chapters` ADD COLUMN `downloadStatus` INTEGER NOT NULL DEFAULT 0")

                // --- 书源 ---
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `legado_sources` (" +
                        "`bookSourceUrl` TEXT NOT NULL, " +
                        "`bookSourceName` TEXT NOT NULL, " +
                        "`bookSourceGroup` TEXT NOT NULL, " +
                        "`bookSourceType` INTEGER NOT NULL, " +
                        "`enabled` INTEGER NOT NULL, " +
                        "`customOrder` INTEGER NOT NULL, " +
                        "`header` TEXT NOT NULL, " +
                        "`searchUrl` TEXT NOT NULL, " +
                        "`exploreUrl` TEXT NOT NULL, " +
                        "`ruleSearchJson` TEXT NOT NULL, " +
                        "`ruleBookInfoJson` TEXT NOT NULL, " +
                        "`ruleTocJson` TEXT NOT NULL, " +
                        "`ruleContentJson` TEXT NOT NULL, " +
                        "`respondTimeMs` INTEGER NOT NULL, " +
                        "`isValid` INTEGER NOT NULL, " +
                        "`rawJson` TEXT NOT NULL, " +
                        "`updatedAt` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`bookSourceUrl`))"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_legado_sources_enabled` ON `legado_sources` (`enabled`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_legado_sources_bookSourceGroup` ON `legado_sources` (`bookSourceGroup`)")

                // --- 阅读时长明细 ---
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `reading_logs` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`bookId` INTEGER NOT NULL, " +
                        "`bookTitle` TEXT NOT NULL, " +
                        "`dateKey` TEXT NOT NULL, " +
                        "`hourOfDay` INTEGER NOT NULL, " +
                        "`readDurationSec` INTEGER NOT NULL, " +
                        "`listenDurationSec` INTEGER NOT NULL, " +
                        "`wordCountRead` INTEGER NOT NULL, " +
                        "`timestamp` INTEGER NOT NULL, " +
                        "`source` INTEGER NOT NULL)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_reading_logs_bookId` ON `reading_logs` (`bookId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_reading_logs_dateKey` ON `reading_logs` (`dateKey`)")
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_reading_logs_dateKey_hourOfDay_bookId` " +
                        "ON `reading_logs` (`dateKey`, `hourOfDay`, `bookId`)"
                )

                // --- 金句笔记 ---
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `highlight_notes` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`bookId` INTEGER NOT NULL, " +
                        "`bookTitle` TEXT NOT NULL, " +
                        "`chapterIndex` INTEGER NOT NULL, " +
                        "`chapterTitle` TEXT NOT NULL, " +
                        "`paragraphOffset` INTEGER NOT NULL, " +
                        "`quoteText` TEXT NOT NULL, " +
                        "`noteText` TEXT NOT NULL, " +
                        "`colorTag` TEXT NOT NULL, " +
                        "`createdAt` INTEGER NOT NULL)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_highlight_notes_bookId` ON `highlight_notes` (`bookId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_highlight_notes_colorTag` ON `highlight_notes` (`colorTag`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_highlight_notes_createdAt` ON `highlight_notes` (`createdAt`)")

                // --- 完读评分 ---
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `book_reviews` (" +
                        "`bookId` INTEGER NOT NULL, " +
                        "`bookTitle` TEXT NOT NULL, " +
                        "`rating` INTEGER NOT NULL, " +
                        "`shortReview` TEXT NOT NULL, " +
                        "`finishYear` INTEGER NOT NULL, " +
                        "`finishedAt` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`bookId`))"
                )

                // --- 成就 ---
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `achievements` (" +
                        "`badgeId` TEXT NOT NULL, " +
                        "`currentTier` INTEGER NOT NULL, " +
                        "`progressValue` INTEGER NOT NULL, " +
                        "`nextTargetValue` INTEGER NOT NULL, " +
                        "`unlockedAt` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`badgeId`))"
                )

                // --- AI 报告 ---
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `ai_reports` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`periodType` TEXT NOT NULL, " +
                        "`periodLabel` TEXT NOT NULL, " +
                        "`tasteTagsJson` TEXT NOT NULL, " +
                        "`reportContent` TEXT NOT NULL, " +
                        "`createdAt` INTEGER NOT NULL)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_ai_reports_createdAt` ON `ai_reports` (`createdAt`)")
            }
        }

        /** v7 → v8：书源表新增登录页 URL、持久化 Cookie、登录 UA 与更新时间 */
        private val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `legado_sources` ADD COLUMN `loginUrl` TEXT")
                db.execSQL("ALTER TABLE `legado_sources` ADD COLUMN `savedCookie` TEXT")
                db.execSQL("ALTER TABLE `legado_sources` ADD COLUMN `savedUserAgent` TEXT")
                db.execSQL("ALTER TABLE `legado_sources` ADD COLUMN `cookieUpdatedAt` INTEGER NOT NULL DEFAULT 0")
            }
        }

        private val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE books ADD COLUMN publisher TEXT")
                db.execSQL("ALTER TABLE books ADD COLUMN epubArchivePath TEXT")
                db.execSQL("UPDATE books SET sourceType = 'LOCAL_EPUB' WHERE sourceType = 'LOCAL_TXT' AND lower(fileName) LIKE '%.epub' AND filePath LIKE '%.txt'")
                db.execSQL("ALTER TABLE chapters ADD COLUMN tocLevel INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE chapters ADD COLUMN richBlocksJson TEXT")
                db.execSQL("ALTER TABLE chapters ADD COLUMN href TEXT")
                db.execSQL("CREATE TABLE IF NOT EXISTS opds_catalogs (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, name TEXT NOT NULL, baseUrl TEXT NOT NULL, username TEXT NOT NULL, isBuiltIn INTEGER NOT NULL, createdAt INTEGER NOT NULL)")
            }
        }

        private val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE ai_messages ADD COLUMN attachmentsJson TEXT")
                db.execSQL("ALTER TABLE ai_messages ADD COLUMN modelName TEXT")
                for (column in listOf("promptTokens", "completionTokens", "cachedTokens")) {
                    db.execSQL("ALTER TABLE ai_messages ADD COLUMN $column INTEGER NOT NULL DEFAULT 0")
                }
            }
        }

        private val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE chapters ADD COLUMN contentRevision INTEGER NOT NULL DEFAULT 0")
            }
        }

        internal val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE books ADD COLUMN markedFinished INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE books ADD COLUMN unreadFrom INTEGER NOT NULL DEFAULT -1")
                db.execSQL("ALTER TABLE books ADD COLUMN latestTitle TEXT NOT NULL DEFAULT ''")
                db.execSQL("CREATE TABLE shelf_groups (name TEXT NOT NULL PRIMARY KEY)")
                db.execSQL("INSERT OR IGNORE INTO shelf_groups(name) SELECT DISTINCT groupName FROM books WHERE groupName <> ''")
                db.execSQL("CREATE TABLE browsing_history (entryKey TEXT NOT NULL PRIMARY KEY, title TEXT NOT NULL, author TEXT NOT NULL, cover TEXT, source TEXT NOT NULL, sourceUrl TEXT NOT NULL, url TEXT NOT NULL, catalogId INTEGER, summary TEXT NOT NULL, visited INTEGER NOT NULL, chapter INTEGER NOT NULL, chapterTitle TEXT NOT NULL)")
            }
        }

        /** 分组按书籍类型独立。保留原书的 groupName，避免改动进度和其他书籍数据。 */
        internal val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE shelf_groups RENAME TO shelf_groups_v12")
                db.execSQL("CREATE TABLE shelf_groups (name TEXT NOT NULL, isComic INTEGER NOT NULL, isPinned INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(name, isComic))")
                // 旧备份可能只有 books.groupName，没有对应的分组记录。
                db.execSQL("""
                    INSERT INTO shelf_groups(name, isComic)
                    SELECT DISTINCT groupName, $BOOK_IS_COMIC FROM books WHERE groupName <> ''
                """)
                // 旧空组无法推断类型，在两种书架各保留一份。
                db.execSQL("""
                    INSERT INTO shelf_groups(name, isComic)
                    SELECT name, kind FROM shelf_groups_v12 CROSS JOIN (SELECT 0 AS kind UNION ALL SELECT 1)
                    WHERE name <> '' AND name NOT IN (SELECT groupName FROM books WHERE groupName <> '')
                """)
                db.execSQL("DROP TABLE shelf_groups_v12")
            }
        }

        internal val MIGRATION_13_14 = object : Migration(13, 14) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE ai_messages ADD COLUMN readingJson TEXT")
                db.execSQL("ALTER TABLE ai_messages ADD COLUMN starred INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE character_cards ADD COLUMN importance INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE character_cards ADD COLUMN roleOverride INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE character_cards ADD COLUMN appearances INTEGER NOT NULL DEFAULT 0")
                db.execSQL("""CREATE TABLE character_events (
                    id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, cardId INTEGER NOT NULL,
                    chapterIndex INTEGER NOT NULL, chapterTitle TEXT NOT NULL,
                    startOffset INTEGER NOT NULL, endOffset INTEGER NOT NULL, detail TEXT NOT NULL,
                    FOREIGN KEY(cardId) REFERENCES character_cards(id) ON UPDATE NO ACTION ON DELETE CASCADE)""")
                db.execSQL("CREATE INDEX index_character_events_cardId ON character_events(cardId)")
                // A legacy summary spans an unknown range. Keep it without claiming chapter coverage.
                db.execSQL("""INSERT INTO character_events(cardId,chapterIndex,chapterTitle,startOffset,endOffset,detail)
                    SELECT id,lastUpdatedChapterIndex,'旧版概况',-1,-1,summary FROM character_cards WHERE summary <> ''""")
                db.execSQL("""CREATE TABLE character_progress (bookId INTEGER NOT NULL, chapterIndex INTEGER NOT NULL,
                    chapterTitle TEXT NOT NULL, through INTEGER NOT NULL, complete INTEGER NOT NULL,
                    PRIMARY KEY(bookId,chapterIndex))""")
            }
        }

        internal val MIGRATION_14_15 = object : Migration(14, 15) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""CREATE TABLE story_links (
                    id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, source INTEGER NOT NULL, target INTEGER NOT NULL,
                    chapterIndex INTEGER NOT NULL, startOffset INTEGER NOT NULL, endOffset INTEGER NOT NULL,
                    label TEXT NOT NULL, evidence TEXT NOT NULL,
                    FOREIGN KEY(source) REFERENCES character_cards(id) ON UPDATE NO ACTION ON DELETE CASCADE,
                    FOREIGN KEY(target) REFERENCES character_cards(id) ON UPDATE NO ACTION ON DELETE CASCADE)""")
                db.execSQL("CREATE INDEX index_story_links_source ON story_links(source)")
                db.execSQL("CREATE INDEX index_story_links_target ON story_links(target)")
                db.execSQL("""CREATE TABLE story_clues (
                    id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, bookId INTEGER NOT NULL, chapterIndex INTEGER NOT NULL,
                    startOffset INTEGER NOT NULL, title TEXT NOT NULL, keyword TEXT NOT NULL, setup TEXT NOT NULL,
                    quote TEXT NOT NULL, answerChapter INTEGER NOT NULL, answerOffset INTEGER NOT NULL,
                    answer TEXT NOT NULL, proof TEXT NOT NULL, seen INTEGER NOT NULL, mutedChapter INTEGER NOT NULL,
                    FOREIGN KEY(bookId) REFERENCES books(id) ON UPDATE NO ACTION ON DELETE CASCADE)""")
                db.execSQL("CREATE INDEX index_story_clues_bookId ON story_clues(bookId)")
            }
        }

        internal val MIGRATION_15_16 = object : Migration(15, 16) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // Keep the original text until we can rebuild this book from its saved material.
                db.execSQL("ALTER TABLE character_cards ADD COLUMN overviewReady INTEGER NOT NULL DEFAULT 0")
            }
        }

        internal val MIGRATION_16_17 = object : Migration(16, 17) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // The last open page gives no evidence that preceding chapters were read.
                db.execSQL("""CREATE TABLE IF NOT EXISTS chapter_visits (
                    bookId INTEGER NOT NULL, chapterRef TEXT NOT NULL,
                    PRIMARY KEY(bookId, chapterRef),
                    FOREIGN KEY(bookId) REFERENCES books(id) ON DELETE CASCADE
                )""")
            }
        }

        fun get(context: Context): AppDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    DB_NAME
                )
                    .addMigrations(
                        MIGRATION_1_2,
                        MIGRATION_2_3,
                        MIGRATION_3_4,
                        MIGRATION_4_5,
                        MIGRATION_5_6,
                        MIGRATION_6_7,
                        MIGRATION_7_8,
                        MIGRATION_8_9,
                        MIGRATION_9_10,
                        MIGRATION_10_11, MIGRATION_11_12, MIGRATION_12_13, MIGRATION_13_14, MIGRATION_14_15,
                        MIGRATION_15_16, MIGRATION_16_17
                    )
                    .build()
                    .also { instance = it }
            }
        }
    }
}
