package com.starreader.app.data.repo

import com.starreader.app.data.model.ChapterRule
import java.io.File
import java.util.regex.PatternSyntaxException

/**
 * 章节切分引擎（规则驱动）。
 *
 * 安全约束：
 * 1. 逐行匹配 —— 正则永远只面对单行字符串，不存在跨行回溯；
 * 2. 行长度先按字节粗筛（`maxTitleLength * 4`，UTF-8 每字符最多 4 字节），
 *    再按字符数二次筛，正文长句根本不会进正则引擎；
 * 3. 用户正则用 [validatePattern] 预校验，非法语法直接给中文提示，不会走到扫描阶段。
 */
object ChapterParser {

    data class ChapterRange(
        val title: String,
        val startOffset: Long,
        val endOffset: Long,
        val charCount: Long,
        val ruleName: String? = null
    )

    data class ParseResult(
        val chapters: List<ChapterRange>,
        val totalChars: Long
    )

    private const val FALLBACK_CHARS_PER_SECTION = 4000

    /** 没有自定义规则时的默认规则（与内置预设保持一致） */
    val DEFAULT_RULES: List<ChapterRule> = listOf(
        ChapterRule(
            name = "常规网文（第X章）",
            pattern = "^[\\s\\u3000]*第[\\s\\u3000]*[零一二三四五六七八九十百千万两〇0-9]+[\\s\\u3000]*[章回节卷集部篇话].*",
            maxTitleLength = 45
        ),
        ChapterRule(
            name = "轻小说 / 特殊章节",
            pattern = "^[\\s\\u3000]*(序章|楔子|引子|幕间|间章|番外|后记|终章|尾声)([\\s\\u3000]|$|[:：\\-—·]).*",
            maxTitleLength = 45
        ),
        ChapterRule(
            name = "英文 / 数字序号",
            pattern = "^[\\s\\u3000]*(Chapter[\\s\\u3000]+\\d+|Prologue|Epilogue|\\d{1,4}[\\.、][\\s\\u3000]*\\S+).*",
            maxTitleLength = 45
        ),
        ChapterRule(
            name = "Markdown / 符号分割",
            pattern = "^[\\s\\u3000]*(#{1,3}[\\s\\u3000]+\\S+|===+.*===+).*",
            maxTitleLength = 45
        )
    )

    /** 返回 null 表示合法；否则返回给用户看的中文错误 */
    fun validatePattern(pattern: String): String? {
        if (pattern.isBlank()) return "正则表达式不能为空"
        return try {
            Regex(pattern)
            null
        } catch (e: PatternSyntaxException) {
            val index = if (e.index >= 0) "（第 ${e.index} 个字符附近）" else ""
            "正则语法错误$index：${e.description ?: "无法解析"}"
        } catch (e: Exception) {
            "正则无法编译：${e.message ?: "未知错误"}"
        }
    }

    fun parse(file: File): ParseResult = parse(file, DEFAULT_RULES)

    fun parse(file: File, rules: List<ChapterRule>): ParseResult {
        val totalLength = file.length()
        if (totalLength <= 0L) return ParseResult(emptyList(), 0L)

        val compiled = rules.mapNotNull { rule ->
            runCatching { CompiledRule(rule, Regex(rule.pattern)) }.getOrNull()
        }

        if (compiled.isEmpty()) {
            // 没有可用规则，直接按字数切
            return ParseResult(fallbackSplit(file, totalLength), countTotalChars(file))
        }

        val maxTitleBytes = compiled.maxOf { it.rule.maxTitleLength.coerceIn(4, 200) } * 4
        val titleStarts = ArrayList<Pair<Long, ChapterRange>>(512)
        val ruleHitCounts = HashMap<String, Int>()
        var totalChars = 0L

        LineScanner(file).forEachLine { line ->
            totalChars += countChars(line.bytes, line.length)

            if (line.truncated || line.length == 0 || line.length > maxTitleBytes) return@forEachLine

            val text = String(line.bytes, 0, line.length, Charsets.UTF_8).trim()
            if (text.isEmpty()) return@forEachLine

            val hit = compiled.firstOrNull { candidate ->
                text.length <= candidate.rule.maxTitleLength.coerceIn(4, 200) &&
                    candidate.regex.containsMatchIn(text)
            } ?: return@forEachLine

            ruleHitCounts[hit.rule.name] = (ruleHitCounts[hit.rule.name] ?: 0) + 1
            titleStarts.add(
                line.startOffset to ChapterRange(
                    title = cutTitle(text, hit.rule.maxTitleLength),
                    startOffset = line.startOffset,
                    endOffset = line.startOffset,
                    charCount = 0L,
                    ruleName = hit.rule.name
                )
            )
        }

        // 若主规则（第一条，如「常规网文（第X章）」）已稳定命中 >= 3 章，
        // 则仅保留主规则与明确的特殊章节（序章/番外/后记/终章等），过滤掉正文里易误判的数字序号或符号行
        val filteredStarts = if (compiled.size > 1) {
            val primaryName = compiled.first().rule.name
            val primaryHits = ruleHitCounts[primaryName] ?: 0
            if (primaryHits >= 3) {
                titleStarts.filter { (_, range) ->
                    range.ruleName == primaryName ||
                        range.ruleName == "轻小说 / 特殊章节"
                }
            } else {
                titleStarts
            }
        } else {
            titleStarts
        }

        if (filteredStarts.size >= 2) {
            return ParseResult(buildRanges(filteredStarts, totalLength), totalChars)
        }

        return ParseResult(fallbackSplit(file, totalLength), totalChars)
    }

    private class CompiledRule(val rule: ChapterRule, val regex: Regex)

    private fun buildRanges(
        starts: List<Pair<Long, ChapterRange>>,
        fileLength: Long
    ): List<ChapterRange> {
        val result = ArrayList<ChapterRange>(starts.size + 1)
        val firstStart = starts.first().first
        if (firstStart > 0L) {
            result.add(ChapterRange("开篇", 0L, firstStart, 0L, null))
        }
        for (i in starts.indices) {
            val (start, template) = starts[i]
            val end = if (i + 1 < starts.size) starts[i + 1].first else fileLength
            result.add(template.copy(startOffset = start, endOffset = end))
        }
        return result
    }

    private fun fallbackSplit(file: File, fileLength: Long): List<ChapterRange> {
        val result = ArrayList<ChapterRange>()
        var segmentStart = 0L
        var segmentChars = 0
        var index = 1

        LineScanner(file).forEachLine { line ->
            val chars = countChars(line.bytes, line.length)
            if (segmentChars >= FALLBACK_CHARS_PER_SECTION && line.startOffset > segmentStart) {
                result.add(
                    ChapterRange(
                        title = "第 $index 节",
                        startOffset = segmentStart,
                        endOffset = line.startOffset,
                        charCount = segmentChars.toLong()
                    )
                )
                index++
                segmentStart = line.startOffset
                segmentChars = 0
            }
            segmentChars += chars
        }

        if (segmentChars > 0 || result.isEmpty()) {
            result.add(
                ChapterRange(
                    title = "第 $index 节",
                    startOffset = segmentStart,
                    endOffset = fileLength,
                    charCount = segmentChars.toLong()
                )
            )
        }
        if (result.isNotEmpty()) {
            val last = result.removeAt(result.size - 1)
            result.add(last.copy(endOffset = fileLength))
        }
        return result
    }

    private fun countTotalChars(file: File): Long {
        var total = 0L
        LineScanner(file).forEachLine { line ->
            total += countChars(line.bytes, line.length)
        }
        return total
    }

    private fun cutTitle(text: String, limit: Int): String {
        val safeLimit = limit.coerceIn(4, 200)
        return if (text.length <= safeLimit) text else text.substring(0, safeLimit) + "…"
    }

    /** UTF-8 字符数 = 非续字节（非 0b10xxxxxx）的个数 */
    private fun countChars(bytes: ByteArray, length: Int): Int {
        var count = 0
        for (i in 0 until length) {
            if ((bytes[i].toInt() and 0xC0) != 0x80) count++
        }
        return count
    }
}
