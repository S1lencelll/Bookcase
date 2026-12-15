package com.starreader.app.ui.reader

import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.ceil

/** 单行内嵌图片字位置快照（在 [PageLine.text] 中的字符索引与对应原图 URL） */
data class InlineGlyphRef(
    val charIndexInLine: Int,
    val url: String
)

/**
 * 单行排版快照：保存精确的 Y 偏移与原文字符区间，
 * 供 [PageBitmapPool] 直接在离屏 Canvas 上零测量绘制。
 */
data class FootnoteHit(val startChar: Int, val endChar: Int, val text: String)

data class PageLine(
    val text: String,
    val baselineY: Float,
    val topY: Float,
    val bottomY: Float,
    val startChar: Int,
    val endChar: Int,
    val inlineGlyphs: List<InlineGlyphRef> = emptyList(),
    val richKind: String = "paragraph",
    val bold: Boolean = false,
    val italic: Boolean = false,
    val footnotes: List<FootnoteHit> = emptyList()
)

/**
 * 单页静态分页结果。
 * [startChar] / [endChar] 严格对应章节正文偏移，确保切后台、切模式、听书高亮同步与书签跳转精确对齐。
 */
data class PageData(
    val pageIndex: Int,
    val totalPages: Int,
    val startChar: Int,
    val endChar: Int,
    val lines: List<PageLine>,
    /** 非空时表示该页为独立整页插画（支持本地 EPUB 路径或在线轻小说插画 URL） */
    val illustrationUrl: String? = null,
    val heading: ChapterHeading? = null
)

/**
 * 静态分页排版参数。仅当其中任意字段变化时才重新触发后台分页。
 */
data class PageLayoutConfig(
    val contentWidthPx: Int,
    val contentHeightPx: Int,
    val textSizePx: Float,
    val lineSpacingMultiplier: Float,
    val paragraphSpacingPx: Float,
    val firstLineIndent: Boolean,
    val typeface: Typeface,
    val chapterTitle: String = ""
)

/**
 * 后台精准静态分页引擎（基于 Android 原生 [StaticLayout.Builder]）。
 *
 * 在 [Dispatchers.Default] 协程中一次性将整章正文切分为 [List] of [PageData]：
 * - 按段落构建 [StaticLayout]，精确测量每一行行高、基线与字符范围；
 * - 自动应用首行缩进与段间距（默认 1.65 倍行距 + 14dp 段间距）；
 * - 翻页手势期间完全不执行文本测量或 Compose 重组。
 */
object PageLayoutEngine {
    private val paginationWorker = Dispatchers.Default.limitedParallelism(1)

    private const val INDENT = "\u3000\u3000"

    suspend fun paginate(
        rawText: String,
        config: PageLayoutConfig
    ): List<PageData> = withContext(paginationWorker) {
        paginateSync(rawText, config)
    }

    fun paginateSync(
        rawText: String,
        config: PageLayoutConfig
    ): List<PageData> {
        val width = config.contentWidthPx.coerceAtLeast(1)
        val maxHeight = config.contentHeightPx.coerceAtLeast(1)

        if (rawText.isEmpty()) {
            return listOf(
                PageData(
                    pageIndex = 0,
                    totalPages = 1,
                    startChar = 0,
                    endChar = 0,
                    lines = emptyList()
                )
            )
        }

        // 确保每个 `[[img:...]]` 独占一行（即使 Jsoup.text() 把多张插图折叠在同一行里）
        val normalizedText = if (rawText.contains("[[img:")) {
            InlineGlyphStore.ILLUSTRATION_REGEX.replace(rawText) { "\n${it.value}\n" }
        } else {
            rawText
        }

        val paint = TextPaint(TextPaint.ANTI_ALIAS_FLAG or TextPaint.SUBPIXEL_TEXT_FLAG).apply {
            textSize = config.textSizePx
            typeface = config.typeface
        }

        val fontMetrics = paint.fontMetrics
        val singleLineHeight = ceil((fontMetrics.descent - fontMetrics.ascent).toDouble()).toFloat()
            .coerceAtLeast(1f)
        val lineStepExtra = (singleLineHeight * (config.lineSpacingMultiplier - 1f)).coerceAtLeast(0f)

        val pages = ArrayList<MutablePageBuilder>(rawText.length / 450 + 2)
        var currentLines = ArrayList<PageLine>(24)
        var currentPageStart = -1
        var currentPageEnd = 0
        val heading = ChapterHeading.measure(config.chapterTitle, config)
        var cursorY = heading?.height ?: 0f

        fun flushPage() {
            if (currentLines.isNotEmpty()) {
                val start = if (currentPageStart >= 0) currentPageStart else 0
                pages.add(
                    MutablePageBuilder(
                        startChar = start,
                        endChar = currentPageEnd.coerceAtLeast(start),
                        lines = currentLines
                    )
                )
                currentLines = ArrayList(24)
                currentPageStart = -1
                cursorY = 0f
            }
        }

        var pos = 0
        if (heading != null) {
            val first = normalizedText.indexOfFirst { !it.isWhitespace() }
            if (first >= 0) {
                val end = normalizedText.indexOf('\n', first).let { if (it < 0) normalizedText.length else it }
                if (isHeadingLine(normalizedText.substring(first, end), config.chapterTitle)) pos = end
            }
        }
        val len = normalizedText.length
        while (pos < len) {
            val nlIndex = normalizedText.indexOf('\n', pos)
            val paraEnd = if (nlIndex == -1) len else nlIndex
            val rawPara = normalizedText.substring(pos, paraEnd)

            // 去除段首多余空白，再按配置决定是否添加两个全角空格缩进
            var trimLead = 0
            while (trimLead < rawPara.length && (rawPara[trimLead] == ' ' || rawPara[trimLead] == '\t' || rawPara[trimLead] == '\u3000')) {
                trimLead++
            }
            val trimmed = rawPara.substring(trimLead).trimEnd()
            val rawTrimStart = pos + trimLead

            if (trimmed.isNotEmpty()) {
                // 独立插画段落 `[[img:...]]`：单独占一整页精美展示（不吞字、不断图）
                val imgMatch = InlineGlyphStore.ILLUSTRATION_REGEX.matchEntire(trimmed)
                if (imgMatch != null) {
                    flushPage()
                    pages.add(
                        MutablePageBuilder(
                            startChar = rawTrimStart.coerceIn(0, len),
                            endChar = paraEnd.coerceIn(0, len),
                            lines = emptyList(),
                            illustrationUrl = imgMatch.groupValues[1].trim()
                        )
                    )
                    cursorY = 0f
                    pos = if (nlIndex == -1) len else nlIndex + 1
                    continue
                }

                // 把 ⟦g:URL⟧ 替换成 1 个全角占位符 \u3000 以获得精确 1em 字宽，同时记录图片字映射
                val indentLen = if (config.firstLineIndent) INDENT.length else 0
                val glyphMap = HashMap<Int, String>()
                val displayPara = if (trimmed.contains(InlineGlyphStore.TOKEN_PREFIX)) {
                    val sb = StringBuilder(trimmed.length + indentLen)
                    if (config.firstLineIndent) sb.append(INDENT)
                    var scan = 0
                    for (m in InlineGlyphStore.TOKEN_REGEX.findAll(trimmed)) {
                        if (m.range.first > scan) {
                            sb.append(trimmed, scan, m.range.first)
                        }
                        glyphMap[sb.length] = m.groupValues[1]
                        sb.append('\u3000')
                        scan = m.range.last + 1
                    }
                    if (scan < trimmed.length) {
                        sb.append(trimmed, scan, trimmed.length)
                    }
                    sb.toString()
                } else {
                    if (config.firstLineIndent) INDENT + trimmed else trimmed
                }

                val layout = StaticLayout.Builder
                    .obtain(displayPara, 0, displayPara.length, paint, width)
                    .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                    .setLineSpacing(0f, config.lineSpacingMultiplier)
                    .setIncludePad(false)
                    .build()

                val lineCount = layout.lineCount
                for (i in 0 until lineCount) {
                    val lineStartInDisplay = layout.getLineStart(i)
                    val lineEndInDisplay = layout.getLineEnd(i)
                    val lineText = displayPara.substring(lineStartInDisplay, lineEndInDisplay)
                    val lineTopInLayout = layout.getLineTop(i).toFloat()
                    val lineBottomInLayout = layout.getLineBottom(i).toFloat()
                    val lineHeight = (lineBottomInLayout - lineTopInLayout).coerceAtLeast(singleLineHeight)
                    val baselineOffset = layout.getLineBaseline(i).toFloat() - lineTopInLayout

                    // 如果当前页放不下这一行，则先结算当前页
                    if (currentLines.isNotEmpty() && cursorY + singleLineHeight > maxHeight) {
                        flushPage()
                    }

                    // 映射回原文偏移
                    val origStart = (rawTrimStart + (lineStartInDisplay - indentLen).coerceAtLeast(0))
                        .coerceIn(0, len)
                    val origEnd = (rawTrimStart + (lineEndInDisplay - indentLen).coerceAtLeast(0))
                        .coerceIn(origStart, len)

                    if (currentPageStart < 0) currentPageStart = origStart
                    currentPageEnd = origEnd

                    val lineGlyphs = if (glyphMap.isEmpty()) {
                        emptyList()
                    } else {
                        glyphMap.entries
                            .filter { (idx, _) -> idx in lineStartInDisplay until lineEndInDisplay }
                            .sortedBy { it.key }
                            .map { (idx, url) -> InlineGlyphRef(idx - lineStartInDisplay, url) }
                    }

                    currentLines.add(
                        PageLine(
                            text = lineText,
                            baselineY = cursorY + baselineOffset,
                            topY = cursorY,
                            bottomY = cursorY + singleLineHeight,
                            startChar = origStart,
                            endChar = origEnd,
                            inlineGlyphs = lineGlyphs
                        )
                    )

                    // 最后一行不需要多加行距尾白，避免段落末尾空隙过大
                    cursorY += if (i < lineCount - 1) lineHeight else (singleLineHeight + lineStepExtra * 0.35f)
                }

                // 段落间距
                if (currentLines.isNotEmpty()) {
                    cursorY += config.paragraphSpacingPx
                }
            }

            pos = if (nlIndex == -1) len else nlIndex + 1
        }

        flushPage()

        if (pages.isEmpty()) {
            return listOf(
                PageData(
                    pageIndex = 0,
                    totalPages = 1,
                    startChar = 0,
                    endChar = rawText.length,
                    lines = emptyList(),
                    heading = heading
                )
            )
        }

        val total = pages.size
        return pages.mapIndexed { index, builder ->
            PageData(
                pageIndex = index,
                totalPages = total,
                startChar = if (index == 0 && heading != null) 0 else builder.startChar,
                endChar = builder.endChar,
                lines = builder.lines,
                illustrationUrl = builder.illustrationUrl,
                heading = if (index == 0) heading else null
            )
        }
    }

    private class MutablePageBuilder(
        val startChar: Int,
        val endChar: Int,
        val lines: List<PageLine>,
        val illustrationUrl: String? = null
    )
}
