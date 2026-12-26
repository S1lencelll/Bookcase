package com.starreader.app.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * 书架中的一本书。文件本体保存在 app 私有目录 files/books/ 下（统一转码为 UTF-8）。
 */
@Entity(tableName = "books")
data class BookEntity(
    @PrimaryKey(autoGenerate = true) override val id: Long = 0L,
    /** 显示用书名，可被用户重命名，默认取文件名（去扩展名） */
    override val title: String,
    /** 导入时的原始文件名，用于「查看文件信息」 */
    override val fileName: String,
    /** 私有目录中的 UTF-8 文件绝对路径 */
    val filePath: String,
    /** 文件字节数（UTF-8 转码后） */
    val fileSize: Long,
    /** 全文 Unicode 字符数，用于进度百分比与兜底分章 */
    override val charCount: Long,
    /** 章节总数 */
    override val chapterCount: Int,
    /** 上次读到的章节序号（0 基） */
    override val lastReadChapterIndex: Int = 0,
    /** 上次阅读位置在本章内的 Unicode 字符偏移，用于精确回到那一屏 */
    override val lastReadOffset: Int = 0,
    /** 全书阅读进度（0f..1f） */
    override val progressPercent: Float = 0f,
    /** 最后阅读时间，用于「最近阅读」置顶 */
    override val lastReadTimestamp: Long = System.currentTimeMillis(),
    /** 加入书架时间 */
    override val addedAt: Long = System.currentTimeMillis(),
    /** 手动置顶 */
    override val isPinned: Boolean = false,
    /** 置顶发生的时间，用于置顶区内部的排序 */
    val pinnedAt: Long = 0L,
    /** 封面渐变配色种子 */
    override val coverSeed: Int = 0,
    /** 本书专属的分章规则 id；为空表示使用全局启用的规则 */
    val customRegexRuleId: Long? = null,
    /** 作者（EPUB 自动解析，TXT 可留空） */
    override val author: String = "",
    /** 书架分组名称（为空表示未分组） */
    override val groupName: String = "",
    /** 提取到本地私有目录的封面图片路径（如 EPUB 封面） */
    val coverPath: String? = null,
    /** 书籍来源：LOCAL_TXT / LOCAL_EPUB / WEB_NOVEL */
    override val sourceType: String = SOURCE_LOCAL_TXT,
    /** 网页小说的目录页 URL */
    val tocUrl: String? = null,
    /** 网页小说的站点域名（用于匹配 WebRuleEntity） */
    val hostDomain: String? = null,
    /** 上次检查更新的时间戳 */
    val lastUpdateCheckTime: Long = 0L,
    /** 封面图片路径（优先于 [coverPath]，EPUB / 网页书用） */
    val coverImagePath: String? = null,
    /** 单书自定义字体路径（为空则用全局设置） */
    val customFontPath: String? = null,
    /** 来源书源的 bookSourceUrl（网页书 / Legado 源导入时记录，便于一键换源） */
    val originSourceUrl: String? = null,
    /** 来源书源名称 */
    val originSourceName: String? = null,
    /** 书籍详情页地址 */
    val bookInfoUrl: String? = null,
    /** 简介 */
    val intro: String? = null,
    val publisher: String? = null,
    val epubArchivePath: String? = null,
    @androidx.room.ColumnInfo(defaultValue = "0") override val markedFinished: Boolean = false,
    @androidx.room.ColumnInfo(defaultValue = "-1") val unreadFrom: Int = -1,
    @androidx.room.ColumnInfo(defaultValue = "''") override val latestTitle: String = ""
) : com.starreader.app.data.model.ShelfBook {
    override val newChapters: Int get() = if (unreadFrom < 0 || markedFinished) 0 else (chapterCount - unreadFrom).coerceAtLeast(0)
    override val finished: Boolean get() = markedFinished || (!isWebNovel && progressPercent >= .999f)
    /** 书架展示用的一句话进度，例如「读至第 18 章 · 12.5%」 */
    override val progressLabel: String
        get() = if (isComic) "第 ${lastReadChapterIndex+1} 话 · 第 ${lastReadOffset+1} 页" else "读至第 ${(lastReadChapterIndex + 1).coerceAtMost(chapterCount.coerceAtLeast(1))} 章 · ${"%.1f".format(progressPercent * 100f)}%"

    override val isComic get() = sourceType == SOURCE_LOCAL_COMIC || sourceType == SOURCE_WEB_COMIC
    override val isWebNovel: Boolean get() = sourceType == SOURCE_WEB_NOVEL
    override val isEpub: Boolean get() = sourceType == SOURCE_LOCAL_EPUB
    override val displayCoverPath: String? get() = coverImagePath ?: coverPath

    companion object {
        const val SOURCE_LOCAL_COMIC = "LOCAL_COMIC"
        const val SOURCE_WEB_COMIC = "WEB_COMIC"
        const val SOURCE_LOCAL_TXT = "LOCAL_TXT"
        const val SOURCE_LOCAL_EPUB = "LOCAL_EPUB"
        const val SOURCE_WEB_NOVEL = "WEB_NOVEL"
    }
}
