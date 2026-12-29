package com.starreader.app.ui.stats

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.starreader.app.ui.components.StarIcons
import com.starreader.app.ui.components.StarSectionCard
import com.starreader.app.ui.theme.StarTokens

@Composable
internal fun NoteFilters(
    query: String, onQuery: (String) -> Unit, count: Int, filters: List<Pair<String, Color?>>,
    selected: Int, onSelect: (Int) -> Unit
) {
    val c = MaterialTheme.colorScheme
    OutlinedTextField(
        value = query, onValueChange = onQuery, singleLine = true,
        modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(19.dp),
        leadingIcon = { Icon(StarIcons.search, null, Modifier.size(22.dp), tint = StarTokens.PrimaryDeep) },
        placeholder = { Text("搜索书名、章节、摘录或批注", style = MaterialTheme.typography.bodyMedium,
            maxLines = 1, overflow = TextOverflow.Ellipsis) },
        trailingIcon = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("$count 条", style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant,
                    modifier = Modifier.padding(end = if (query.isEmpty()) 14.dp else 0.dp))
                if (query.isNotEmpty()) IconButton({ onQuery("") }) { Icon(Icons.Rounded.Close, "清除搜索") }
            }
        },
        colors = OutlinedTextFieldDefaults.colors(
            unfocusedContainerColor = c.surface, focusedContainerColor = c.surface,
            unfocusedBorderColor = StarTokens.CardBorder
        )
    )
    Spacer(Modifier.height(8.dp))
    NoteTagRow(filters, selected, onSelect)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NoteTagRow(filters: List<Pair<String, Color?>>, selected: Int, onSelect: (Int) -> Unit) {
    val c = MaterialTheme.colorScheme
    FlowRow(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        filters.forEachIndexed { index, (label, color) ->
            val active = index == selected
            Box(Modifier.heightIn(min = 44.dp).clip(CircleShape)
                .selectable(active, role = Role.RadioButton, onClick = { onSelect(index) }),
                contentAlignment = Alignment.Center) {
                Row(Modifier.background(if (active) c.primary else c.surface, CircleShape)
                    .border(1.dp, if (active) c.primary else c.outlineVariant, CircleShape)
                    .padding(horizontal = 8.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (color != null) Spacer(Modifier.size(9.dp).background(color, CircleShape)
                        .border(.8.dp, if (active) c.onPrimary else c.outlineVariant, CircleShape))
                    Text(label, style = MaterialTheme.typography.labelMedium,
                        color = if (active) c.onPrimary else c.onSurface,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal)
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun NoteCard(
    title: String, chapter: String, excerpt: String, note: String, date: String, accent: Color,
    onRead: () -> Unit, onEdit: () -> Unit, onDelete: () -> Unit, onShare: (NoteCircleDraft) -> Unit,
    extraIcon: ImageVector, extraLabel: String, onExtra: () -> Unit,
    selectableText: Boolean = false
) {
    val c = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    var preview by remember { mutableStateOf(false) }
    val canShare = excerpt.isNotBlank() || note.isNotBlank()
    StarSectionCard {
        Column(Modifier.fillMaxWidth().combinedClickable(onClickLabel = "回到原文", onClick = onRead,
            onLongClickLabel = "删除笔记", onLongClick = onDelete).padding(16.dp, 14.dp, 16.dp, 10.dp),
            verticalArrangement = Arrangement.spacedBy(11.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(36.dp).background(accent.copy(alpha = .16f), RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center) {
                    Icon(if (excerpt.isBlank()) Icons.Rounded.Bookmark else StarIcons.quote,
                        null, Modifier.size(22.dp), tint = StarTokens.PrimaryDeep)
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(title.ifBlank { "未命名书籍" }, style = t.titleSmall, fontWeight = FontWeight.SemiBold,
                        color = c.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val source = listOf(chapter, date).filter { it.isNotBlank() }.joinToString("  ·  ")
                    if (source.isNotBlank()) Text(source, color = c.onSurfaceVariant, style = t.bodySmall,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Icon(Icons.AutoMirrored.Rounded.ArrowForward, "回到原文", Modifier.size(18.dp), tint = c.onSurfaceVariant)
            }
            if (excerpt.isNotBlank()) {
                val quote: @Composable () -> Unit = {
                    ExpandableNoteText(excerpt, 6, c.onSurface, true)
                }
                if (selectableText) SelectionContainer { quote() } else quote()
            }
            if (note.isNotBlank()) {
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                    .background(accent.copy(alpha = .1f)).padding(11.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.EditNote, null, Modifier.size(19.dp), tint = StarTokens.PrimaryDeep)
                    Column(Modifier.weight(1f)) { ExpandableNoteText(note, 4, c.onSurfaceVariant, false) }
                }
            }
        }
        HorizontalDivider(Modifier.padding(horizontal = 16.dp), thickness = .6.dp, color = StarTokens.CardBorder)
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 6.dp, top = 3.dp, bottom = 3.dp),
            verticalAlignment = Alignment.CenterVertically) {
            if (canShare) {
                Box(Modifier.weight(1f)) {
                    Row(Modifier.heightIn(min = 48.dp).clip(CircleShape)
                        .clickable(role = Role.Button) { preview = true }.padding(horizontal = 5.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Icon(StarIcons.circle.outline, null, Modifier.size(21.dp), tint = StarTokens.PrimaryDeep)
                        Spacer(Modifier.width(5.dp))
                        Text("分享到书圈", style = t.labelLarge, fontWeight = FontWeight.SemiBold, color = StarTokens.PrimaryDeep)
                    }
                }
            } else Spacer(Modifier.weight(1f))
            IconButton(onEdit) { Icon(Icons.Rounded.Edit, "编辑批注", Modifier.size(19.dp), tint = c.onSurfaceVariant) }
            IconButton(onExtra, enabled = canShare) {
                Icon(extraIcon, extraLabel, Modifier.size(21.dp), tint = if (canShare) c.onSurfaceVariant else c.outline)
            }
            IconButton(onDelete) { Icon(Icons.Rounded.DeleteOutline, "删除笔记", Modifier.size(21.dp), tint = c.onSurfaceVariant) }
        }
    }
    if (preview) {
        NoteSharePreview(title, chapter, excerpt, note, onDismiss = { preview = false }) {
            preview = false
            onShare(it)
        }
    }
}

@Composable
private fun ExpandableNoteText(text: String, lines: Int, color: Color, quote: Boolean) {
    var expanded by rememberSaveable(text) { mutableStateOf(false) }
    var overflow by remember(text) { mutableStateOf(false) }
    Text(text, style = if (quote) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.bodyMedium,
        lineHeight = if (quote) 27.sp else 22.sp, color = color, maxLines = if (expanded) Int.MAX_VALUE else lines,
        overflow = TextOverflow.Ellipsis, onTextLayout = { if (!expanded) overflow = it.hasVisualOverflow })
    if (overflow || expanded) {
        TextButton({ expanded = !expanded }) { Text(if (expanded) "收起" else "展开全文") }
    }
}

@Composable
internal fun NoteSharePreview(
    title: String, chapter: String, excerpt: String, note: String,
    onDismiss: () -> Unit, onConfirm: (NoteCircleDraft) -> Unit
) {
    val c = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    var include by remember(title, chapter, excerpt, note) { mutableStateOf(false) }
    val draft = remember(title, chapter, excerpt, note, include) {
        NoteCircleDraft.preview(title, chapter, excerpt, note, include)
    }
    AlertDialog(onDismissRequest = onDismiss, containerColor = c.surface,
        title = { Text("分享到书圈", style = t.titleLarge, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("下一步打开书圈草稿，确认发布后才对圈友可见。", style = t.bodySmall)
                if (note.isNotBlank()) {
                    Row(Modifier.fillMaxWidth().toggleable(include, role = Role.Checkbox) { include = it }.heightIn(min = 48.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(include, onCheckedChange = null)
                        Spacer(Modifier.width(10.dp))
                        Text("附上我的批注", style = t.bodyMedium, color = c.onSurface)
                    }
                }
                if (draft == null) {
                    Text("这条记录没有摘录。如需分享批注，请先勾选上方选项。", style = t.bodyMedium)
                } else {
                    if (draft.quote.isNotEmpty()) {
                        Column(Modifier.fillMaxWidth().background(c.primary.copy(alpha = .07f), RoundedCornerShape(14.dp))
                            .padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(StarIcons.quote, null, Modifier.size(22.dp), tint = StarTokens.PrimaryDeep)
                            Text(draft.quote, style = t.bodyLarge, color = c.onSurface)
                            if (draft.chapter.isNotBlank()) Text(draft.chapter, style = t.bodySmall)
                        }
                    }
                    if (draft.title.isNotBlank()) Text("《${draft.title}》", style = t.titleSmall, color = StarTokens.PrimaryDeep)
                    Text(draft.content, style = t.bodyMedium, color = c.onSurface)
                    if (draft.quote != excerpt.trim() || (include && draft.content != note.trim()) ||
                        draft.title != title.trim() || (draft.quote.isNotEmpty() && draft.chapter != chapter.trim())) {
                        Text("内容较长，已按预览截取。引文最多 200 字，批注最多 2000 字，原笔记保持完整。", style = t.bodySmall, color = c.error)
                    }
                }
            }
        },
        confirmButton = { Button(onClick = { draft?.let(onConfirm) }, enabled = draft != null) { Text("去写动态") } },
        dismissButton = { TextButton(onDismiss) { Text("取消") } })
}
