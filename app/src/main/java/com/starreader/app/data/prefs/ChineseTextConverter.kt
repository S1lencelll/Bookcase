package com.starreader.app.data.prefs

import com.github.liuyueyi.quick.transfer.ChineseUtils
import com.github.liuyueyi.quick.transfer.constants.TransType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class InlineSpan(
    val start: Int,
    val end: Int,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val note: String? = null
)

object ChineseTextConverter {
    suspend fun warmUp(mode: ChineseConvertMode, useTaiwanPhrases: Boolean = true) {
        if (mode == ChineseConvertMode.NONE) return
        withContext(Dispatchers.IO) {
            runCatching { ChineseUtils.preLoad(false, type(mode, useTaiwanPhrases)) }
        }
    }

    private fun type(mode: ChineseConvertMode, taiwan: Boolean): TransType = when (mode) {
        ChineseConvertMode.T2S -> if (taiwan) TransType.TAIWAN_PHRASE_TO_SIMPLE else TransType.TRADITIONAL_TO_SIMPLE
        ChineseConvertMode.S2T -> if (taiwan) TransType.SIMPLE_TO_TAIWAN_PHRASE else TransType.SIMPLE_TO_TRADITIONAL
        ChineseConvertMode.NONE -> TransType.TRADITIONAL_TO_SIMPLE
    }

    fun convert(text: String, mode: ChineseConvertMode, useTaiwanPhrases: Boolean): String {
        if (mode == ChineseConvertMode.NONE || text.isBlank()) return text
        return runCatching {
            if (mode == ChineseConvertMode.T2S && text.contains("不相容")) {
                text.split("不相容").joinToString("不相容") {
                    ChineseUtils.transfer(it, type(mode, useTaiwanPhrases))
                }
            } else ChineseUtils.transfer(text, type(mode, useTaiwanPhrases))
        }.getOrDefault(text)
    }

    private val readerToken = Regex("""\[\[img:[^\]]+]]|⟦g:[^⟧]+⟧""")
    fun convertReaderText(text: String, mode: ChineseConvertMode, taiwan: Boolean): String {
        if (mode == ChineseConvertMode.NONE) return text
        val out = StringBuilder(text.length)
        var cursor = 0
        for (match in readerToken.findAll(text)) {
            out.append(convert(text.substring(cursor, match.range.first), mode, taiwan))
            out.append(match.value)
            cursor = match.range.last + 1
        }
        out.append(convert(text.substring(cursor), mode, taiwan))
        return out.toString()
    }

    fun convertRichBlocksJson(json: String?, mode: ChineseConvertMode, taiwan: Boolean): String? {
        if (json == null || mode == ChineseConvertMode.NONE) return json
        return runCatching {
            val root = org.json.JSONObject(json)
            val blocks = root.optJSONArray("blocks") ?: return@runCatching json
            for (i in 0 until blocks.length()) {
                val block = blocks.optJSONObject(i) ?: continue
                val original = block.optString("text")
                val sourceSpans = block.optJSONArray("spans")
                val spans = mutableListOf<InlineSpan>()
                if (sourceSpans != null) for (j in 0 until sourceSpans.length()) {
                    val span = sourceSpans.optJSONObject(j) ?: continue
                    spans += InlineSpan(span.optInt("start"), span.optInt("end"),
                        span.optBoolean("bold"), span.optBoolean("italic"), span.optString("note").ifBlank { null })
                }
                val (converted, mapped) = convertSpannedText(original, spans, mode, taiwan)
                block.put("text", converted)
                val convertedSpans = org.json.JSONArray()
                mapped.forEach { span -> convertedSpans.put(org.json.JSONObject()
                    .put("start", span.start).put("end", span.end).put("bold", span.bold)
                    .put("italic", span.italic).put("note", span.note)) }
                block.put("spans", convertedSpans)
            }
            val notes = root.optJSONObject("footnotes")
            if (notes != null) {
                val keys = notes.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    notes.put(key, convert(notes.optString(key), mode, taiwan))
                }
            }
            root.toString()
        }.getOrDefault(json)
    }

    fun convertSpannedText(
        text: String, spans: List<InlineSpan>, mode: ChineseConvertMode, useTaiwanPhrases: Boolean
    ): Pair<String, List<InlineSpan>> {
        if (mode == ChineseConvertMode.NONE || text.isBlank()) return text to spans
        val valid = spans.filter { it.start in 0..text.length && it.end in it.start..text.length }
        val boundaries = (listOf(0, text.length) + valid.flatMap { listOf(it.start, it.end) }).distinct().sorted()
        val mapped = IntArray(text.length + 1)
        val out = StringBuilder(text.length)
        for (i in 0 until boundaries.lastIndex) {
            val start = boundaries[i]
            val end = boundaries[i + 1]
            val converted = convert(text.substring(start, end), mode, useTaiwanPhrases)
            mapped[start] = out.length
            out.append(converted)
            mapped[end] = out.length
        }
        if (boundaries.size == 1) mapped[0] = 0
        val newSpans = valid.map { it.copy(start = mapped[it.start], end = mapped[it.end],
            note = it.note?.let { note -> convert(note, mode, useTaiwanPhrases) }) }
        return out.toString() to newSpans
    }
}
