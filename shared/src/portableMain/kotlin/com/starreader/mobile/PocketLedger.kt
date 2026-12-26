@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.starreader.mobile

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import com.starreader.app.ui.components.*
import com.starreader.app.ui.theme.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*


import androidx.compose.ui.text.rememberTextMeasurer
import com.starreader.app.ui.stats.*
import kotlinx.datetime.LocalDate
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.number

@Composable
internal fun FinishedShelf(a: LibraryState) {
    val books = a.data.books
    val entries = remember(books) {
        books.filter { !it.playable && it.done }.map {
            WallEntry(it.id, it.title, it.stars, it.finishYear, it.cover)
        }
    }
    val text = rememberTextMeasurer()
    suspend fun load(row: WallEntry): ImageBitmap? {
        val v = a.data.book(row.bookId) ?: return null
        if (v.cover.isBlank()) return null
        return try { a.image(v, v.cover, false) }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { null }
    }
    FinishedWall(entries, moment().date.year, a::back, { load(it) }) { year, selected ->
        a.launch("正在生成年度书封拼图") {
            // Paging the export bounds bitmap memory even for very large libraries.
            val pages = selected.chunked(30)
            pages.forEachIndexed { i, rows ->
                val sheet = bookWallPoster(text, year, rows, i, pages.size) { load(it) }
                a.exportPicture(sheet, false)
            }
        }
    }
}

@Composable
internal fun Footprints(a: LibraryState) {
    val data = a.data
    val days = remember(data) {
        val titles = data.books.associate { it.id to it.title }
        data.diary.entries.filter { it.value.seconds > 0L }.sortedByDescending { it.key }.map { (key, day) ->
            Triple(key, day.seconds, day.byBook.entries.sortedByDescending { it.value.total }.take(5).map { (id, time) ->
                DayBookAgg(id, titles[id] ?: "已移出书架", time.total, 0)
            })
        }
    }
    FootprintTimeline(days, { key ->
        runCatching {
            val date = LocalDate.parse(key)
            "${date.month.number}月${date.day}日 周" + "一二三四五六日"[date.dayOfWeek.isoDayNumber - 1]
        }.getOrDefault(key)
    }, a::back) { id ->
        if (data.book(id) != null) a.open(id) else a.tell("这本书已移出书架")
    }
}

@Composable
internal fun ReadingReport(a: LibraryState) {
    val reports = remember(a.data.reports) {
        a.data.reports.map { ReportEntry(it.id, it.type, it.period, it.body, it.tags, it.date) }
    }
    val text = rememberTextMeasurer()
    var generating by remember { mutableStateOf(false) }
    var issue by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    ReportJournal(reports, generating, "", issue, a::back,
        generate = { period ->
            val endpoint = a.prefs.aiEndpoint
            val model = a.prefs.model
            if (endpoint.isBlank() || model.isBlank()) {
                a.panel(Panel.AI)
            } else if (!generating) {
                val date = moment().date
                val state = a.data.snapshot(date, if (period == "MONTHLY") StatsRange.MONTH else StatsRange.WEEK)
                val duration = state.rangeTotalSeconds
                if (duration == 0L) issue = "这个周期还没有阅读记录"
                else scope.launch {
                    generating = true
                    issue = null
                    try {
                        val label = state.heatmap.first().dateKey + " 至 " + date
                        val prompt = "阅读区间 $label，共阅读 ${state.rangeBooks} 本，眼读 ${state.rangeReadSeconds} 秒，" +
                            "听书 ${state.rangeListenSeconds} 秒，约 ${state.rangeWords} 字，" +
                            "活跃 ${state.heatmap.count { it.seconds > 0 }} 天，连续打卡 ${state.streakDays} 天。"
                        val reply = a.bridge.complete(endpoint, model,
                            "根据给出的汇总数据写一份温暖、具体的中文阅读${if (period=="MONTHLY") "月报" else "周报"}。" +
                                "以第二人称叙述，250 字以内，给一条可执行的建议，不能编造书名、经历或对比数据。", listOf(ChatLine(false, prompt)))
                        val summary = reply.trim().takeIf { it.isNotEmpty() } ?: problem("报告内容为空，请重试")
                        val item = PocketReport(freshId(), period, label, summary, date.toString(),
                            listOf(state.persona).filter { state.hours.any { h -> h.readSeconds + h.listenSeconds > 0 } })
                        a.edit { it.copy(reports = listOf(item) + it.reports) }
                    } catch (e: CancellationException) { throw e }
                    catch (e: Exception) { issue = e.notice() }
                    finally { generating = false }
                }
            }
        },
        consumeError = { issue = null },
        remove = { id -> a.edit { it.copy(reports = it.reports.filterNot { report -> report.id == id }) } },
        export = { row -> a.launch("正在生成报告长图") { a.exportPicture(reportPoster(text, row), false) } }
    )
}
