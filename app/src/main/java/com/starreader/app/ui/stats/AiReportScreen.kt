package com.starreader.app.ui.stats

import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AiReportRoute(onBack: () -> Unit) {
    val context = LocalContext.current
    val application = context.applicationContext as com.starreader.app.StarReaderApp
    val viewModel: AiReportViewModel = viewModel(
        factory = viewModelFactory { initializer { AiReportViewModel(application) } }
    )
    val reports by viewModel.reports.collectAsStateWithLifecycle()
    val generating by viewModel.generating.collectAsStateWithLifecycle()
    val streamText by viewModel.streamText.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()

    val scope = rememberCoroutineScope()
    val entries = remember(reports) {
        reports.map { ReportEntry(it.id, it.periodType, it.periodLabel, it.reportContent,
            parseTasteTags(it.tasteTagsJson), StatsFormat.formatDateKey(it.createdAt)) }
    }
    ReportJournal(entries, generating, streamText, error, onBack, { viewModel.generate(it) },
        viewModel::consumeError, { viewModel.deleteReport(it) }) { report ->
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                val bmp = PosterRenderer.render(
                    PosterSpec(
                        quote = report.reportContent.take(360),
                        bookTitle = "星阅 · AI 阅读${if (report.periodType == "MONTHLY") "月报" else "周报"}",
                        chapterTitle = report.periodLabel,
                        noteText = report.tags.joinToString(" · "),
                        showNote = true,
                        dateLabel = report.dateLabel,
                        template = PosterTemplate.STAR_PURPLE
                    )
                ) ?: return@withContext false
                saveBitmapToGallery(
                    context,
                    bmp,
                    "StarReader_Report_${report.id}_${System.currentTimeMillis()}.png"
                )
            }
            Toast.makeText(
                context,
                if (ok) "报告长图已保存到相册 Pictures/StarReader" else "生成长图失败",
                Toast.LENGTH_SHORT
            ).show()
        }
    }
}

private fun parseTasteTags(json: String): List<String> = runCatching {
    val arr = JSONArray(json)
    buildList {
        for (i in 0 until arr.length()) {
            val s = arr.optString(i, "").trim()
            if (s.isNotEmpty()) add(s)
        }
    }
}.getOrDefault(emptyList())
