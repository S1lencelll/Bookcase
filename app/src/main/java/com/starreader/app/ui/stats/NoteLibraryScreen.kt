package com.starreader.app.ui.stats

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FormatQuote
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Image
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.starreader.app.data.local.HighlightNoteEntity
import com.starreader.app.ui.theme.StarGold
import com.starreader.app.ui.theme.StarViolet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun highlightTagColor(colorTag: String): Color = when (colorTag) {
    HighlightNoteEntity.COLOR_PINK -> Color(0xFFE8A0BF)
    HighlightNoteEntity.COLOR_AMBER -> StarGold
    HighlightNoteEntity.COLOR_CYAN -> Color(0xFF7FD1C4)
    else -> StarViolet
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun NoteLibraryRoute(
    onBack: () -> Unit,
    onJumpToReader: (bookId: Long, chapterIndex: Int, charOffset: Int) -> Unit
) {
    val application = LocalContext.current.applicationContext as com.starreader.app.StarReaderApp
    val viewModel: NoteLibraryViewModel = viewModel(
        factory = viewModelFactory { initializer { NoteLibraryViewModel(application) } }
    )
    val notes by viewModel.notes.collectAsStateWithLifecycle()
    val filter by viewModel.filter.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var deleteTarget by remember { mutableStateOf<HighlightNoteEntity?>(null) }
    var posterTarget by remember { mutableStateOf<HighlightNoteEntity?>(null) }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/markdown")
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val markdown = viewModel.buildMarkdown()
                val ok = runCatching {
                    context.contentResolver.openOutputStream(uri)?.use {
                        it.write(markdown.toByteArray(Charsets.UTF_8))
                    } != null
                }.getOrDefault(false)
                Toast.makeText(
                    context,
                    if (ok) "已导出 Markdown 笔记" else "导出失败",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(horizontal = 16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
            }
            Text("金句笔记", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.width(6.dp))
            Text("${notes.size} 条", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { exportLauncher.launch("星阅金句.md") }, enabled = notes.isNotEmpty()) {
                Text("导出 MD", fontSize = 12.sp)
            }
        }

        OutlinedTextField(
            value = filter.keyword,
            onValueChange = viewModel::setKeyword,
            placeholder = { Text("搜书名 / 引文 / 批注", fontSize = 12.sp) },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp)
        )

        // 颜色筛选 chips（选中态用对应颜色描边）
        val chips = listOf(
            null to "全部",
            HighlightNoteEntity.COLOR_PURPLE to HighlightNoteEntity.colorLabel(HighlightNoteEntity.COLOR_PURPLE),
            HighlightNoteEntity.COLOR_PINK to HighlightNoteEntity.colorLabel(HighlightNoteEntity.COLOR_PINK),
            HighlightNoteEntity.COLOR_AMBER to HighlightNoteEntity.colorLabel(HighlightNoteEntity.COLOR_AMBER),
            HighlightNoteEntity.COLOR_CYAN to HighlightNoteEntity.colorLabel(HighlightNoteEntity.COLOR_CYAN)
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(chips) { (tag, label) ->
                val selected = filter.colorTag == tag
                val accent = if (tag == null) StarViolet else highlightTagColor(tag)
                Surface(
                    onClick = { viewModel.setColor(tag) },
                    shape = RoundedCornerShape(14.dp),
                    color = if (selected) accent.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surface,
                    modifier = if (selected) {
                        Modifier.border(1.dp, accent, RoundedCornerShape(14.dp))
                    } else {
                        Modifier
                    }
                ) {
                    Text(
                        label,
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                        fontSize = 11.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (selected) accent else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        if (notes.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                val filtered = filter.keyword.isNotBlank() || filter.bookId != null || filter.colorTag != null
                com.starreader.app.ui.components.StarEmptyState(Icons.Filled.FormatQuote,
                    if (filtered) "没有符合条件的笔记" else "还没有摘抄",
                    if (filtered) "换个关键词，或查看所有颜色的笔记。" else "阅读时选中文字并划线，就能保存喜欢的句子。",
                    Modifier.verticalScroll(rememberScrollState()),
                    actionLabel = if (filtered) "清除筛选" else null,
                    onAction = { viewModel.setBook(null); viewModel.setKeyword(""); viewModel.setColor(null) })
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(notes, key = { it.id }) { note ->
                    val tagColor = highlightTagColor(note.colorTag)
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .combinedClickable(
                                onClick = {
                                    onJumpToReader(note.bookId, note.chapterIndex, note.paragraphOffset)
                                },
                                onLongClick = { deleteTarget = note }
                            )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(IntrinsicSize.Min)
                                .padding(14.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(4.dp)
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(tagColor)
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = note.quoteText,
                                    fontSize = 14.sp,
                                    lineHeight = 24.sp,
                                    maxLines = 5,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (note.noteText.isNotBlank()) {
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        text = "批注 · ${note.noteText}",
                                        fontSize = 11.sp,
                                        lineHeight = 17.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Spacer(Modifier.height(8.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "${note.bookTitle} · ${note.chapterTitle}",
                                        fontSize = 10.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(
                                        onClick = { posterTarget = note },
                                        modifier = Modifier.size(24.dp)
                                    ) {
                                        Icon(
                                            Icons.Filled.Image,
                                            contentDescription = "生成金句海报",
                                            tint = tagColor,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                item { Spacer(Modifier.height(80.dp)) }
            }
        }
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("删除这条笔记？", fontSize = 16.sp) },
            text = {
                Text(
                    target.quoteText.take(60),
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteNote(target.id)
                        deleteTarget = null
                    }
                ) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("取消") }
            }
        )
    }

    posterTarget?.let { note ->
        AlertDialog(
            onDismissRequest = { posterTarget = null },
            title = { Text("选择金句海报风格", fontSize = 16.sp) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PosterTemplate.entries.forEach { tpl ->
                        val colors = PosterRenderer.colorsFor(tpl)
                        Surface(
                            onClick = {
                                posterTarget = null
                                scope.launch {
                                    val ok = withContext(Dispatchers.IO) {
                                        val bmp = PosterRenderer.render(
                                            PosterSpec(
                                                quote = note.quoteText,
                                                bookTitle = note.bookTitle,
                                                chapterTitle = note.chapterTitle,
                                                noteText = note.noteText,
                                                showNote = note.noteText.isNotBlank(),
                                                dateLabel = StatsFormat.formatDateKey(note.createdAt),
                                                template = tpl
                                            )
                                        ) ?: return@withContext false
                                        saveBitmapToGallery(
                                            context,
                                            bmp,
                                            "StarReader_Quote_${System.currentTimeMillis()}.png"
                                        )
                                    }
                                    Toast.makeText(
                                        context,
                                        if (ok) "金句海报已保存到相册 Pictures/StarReader" else "海报生成失败",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            },
                            shape = RoundedCornerShape(12.dp),
                            color = Color(colors.backgroundStart),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = tpl.label,
                                color = Color(colors.quoteColor),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { posterTarget = null }) { Text("取消") }
            }
        )
    }
}
