@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.starreader.app.ui.bookshelf

import androidx.compose.foundation.background
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.starreader.app.ui.theme.StarTokens
import com.starreader.app.data.model.ShelfBook

internal class ShelfActions(
    val closeGroup: () -> Unit,
    val toggleSearch: () -> Unit,
    val toggleViewMode: () -> Unit,
    val setGrouped: (Boolean) -> Unit,
    val setFilter: (ShelfFilter) -> Unit,
    val setSort: (ShelfSort) -> Unit,
    val toggleBatchMode: (Boolean) -> Unit,
    val editGroup: (String, String) -> Unit,
    val decorate: (String, ShelfLook) -> Unit,
    val setGroupPinned: (String, Boolean) -> Unit,
    val undoLastMove: () -> Unit,
    val undoCount: Int
)

@Composable
internal fun FolderTitleBar(
    state: ShelfViewState<*>, count: Int, vm: ShelfActions, onManage: () -> Unit
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = vm.closeGroup) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回书架")
        }
        Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
            Text(state.smart?.label ?: state.selectedGroup, maxLines = 1, overflow = TextOverflow.Ellipsis,
                fontSize = 19.sp, fontWeight = FontWeight.Bold)
            Text("${state.medium.label} · $count 本" + (state.smart?.let { " · ${it.rule}" } ?: ""), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        IconButton(onClick = vm.toggleSearch) {
            Icon(if (state.isSearching) Icons.Filled.Close else Icons.Filled.Search,
                if (state.isSearching) "关闭搜索" else "搜索组内书籍")
        }
        IconButton(onClick = vm.toggleViewMode) {
            Icon(if (state.isGridView) Icons.AutoMirrored.Filled.List else Icons.Filled.GridView, "切换视图")
        }
        if (state.smart == null) IconButton(onClick = onManage) { Icon(Icons.Filled.MoreVert, "管理分组") }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ShelfFilters(
    state: ShelfViewState<*>, vm: ShelfActions, onCreate: () -> Unit, onAdd: () -> Unit,
    catalog: ShelfIndex<*>, onOpenSmart: (SmartShelf) -> Unit
) {
    val inside = state.inside
    val home = !inside && !state.isSearching
    var views by remember { mutableStateOf(false) }
    var sorting by remember { mutableStateOf(false) }
    var filters by remember { mutableStateOf(false) }
    val accent = StarTokens.PrimaryDeep
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val compact = androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.1f
    val small = PaddingValues(horizontal = if (compact) 2.dp else 4.dp)
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Box {
            TextButton(onClick = { filters = true }, contentPadding = small) {
                Text(if (home && state.filter == ShelfFilter.ALL) "全部分类" else state.filter.label,
                    fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                    color = if (state.filter == ShelfFilter.ALL) StarTokens.TextPrimary else accent)
                Icon(Icons.Filled.ArrowDropDown, null, Modifier.size(16.dp), tint = muted)
            }
            if (filters && home) {
                ShelfCategorySheet(catalog, state.filter, onDismiss = { filters = false },
                    select = { filters = false; vm.setFilter(it) },
                    open = { filters = false; onOpenSmart(it) })
            } else {
                DropdownMenu(expanded = filters, onDismissRequest = { filters = false }) {
                    ShelfFilter.entries.filterNot { inside && it == ShelfFilter.LOOSE }.forEach { filter ->
                        DropdownMenuItem(text = { Text(filter.label) },
                            trailingIcon = { if (filter == state.filter) Icon(Icons.Filled.Check, null, tint = accent) },
                            onClick = { filters = false; vm.setFilter(filter) })
                    }
                }
            }
        }
        if (!inside && !state.isSearching) {
            Box {
                TextButton(onClick = { views = true }, contentPadding = small) {
                    Text(if (state.grouped) "分组视图" else "平铺视图", fontSize = 12.sp, color = muted)
                    Icon(Icons.Filled.ArrowDropDown, null, Modifier.size(16.dp), tint = muted)
                }
                DropdownMenu(expanded = views, onDismissRequest = { views = false }) {
                    listOf(true, false).forEach { grouped ->
                        DropdownMenuItem(text = { Text(if (grouped) "分组视图" else "平铺视图") },
                            trailingIcon = { if (state.grouped == grouped) Icon(Icons.Filled.Check, null, tint = accent) },
                            onClick = { views = false; vm.setGrouped(grouped) })
                    }
                    HorizontalDivider()
                    DropdownMenuItem(text = { Text(if (state.isGridView) "切换列表" else "切换网格") },
                        onClick = { views = false; vm.toggleViewMode() })
                    DropdownMenuItem(text = { Text("新建分组") }, onClick = { views = false; onCreate() })

                }
            }
        }
        Box {
            TextButton(onClick = { sorting = true }, contentPadding = small) {
                Icon(Icons.Filled.SwapVert, "切换排序", Modifier.size(16.dp), tint = muted)
                Text(if (state.sort == ShelfSort.RECENT) "最近" else state.sort.label, color = muted, fontSize = 12.sp)
            }
            DropdownMenu(expanded = sorting, onDismissRequest = { sorting = false }) {
                ShelfSort.entries.forEach { sort ->
                    DropdownMenuItem(text = { Text(if (sort == ShelfSort.MANUAL) "手动排序" else sort.label) },
                        trailingIcon = { if (state.sort == sort) Icon(Icons.Filled.Check, null, tint = accent) },
                        onClick = { sorting = false; vm.setSort(sort) })
                }
            }
        }
        if (inside || state.isSearching) {
            TextButton(onClick = { vm.toggleBatchMode(true) }, contentPadding = small) {
                Text(if (compact) "批量" else "批量管理", fontSize = 12.sp, color = accent)
            }
        }
        if (inside && !state.isSearching && state.smart == null) {
            TextButton(onClick = onAdd, contentPadding = small) {
                Icon(Icons.Filled.Add, null, Modifier.size(16.dp), tint = accent)
                Text(if (compact) "添加" else "添加书籍", color = accent, fontSize = 12.sp)
            }
        }
    }
}

/** Updated, unread and finished are already normal filters. Only offer the distinct smart shelves here. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ShelfCategorySheet(
    catalog: ShelfIndex<*>, current: ShelfFilter, onDismiss: () -> Unit,
    select: (ShelfFilter) -> Unit, open: (SmartShelf) -> Unit
) {
    val counts = remember(catalog.books) {
        val facts = catalog.books.map { it.facts() }
        ShelfFilter.entries.associateWith { item -> facts.count { item.matches(it) } }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Text("书架分类", style = MaterialTheme.typography.titleLarge)
            ShelfFilter.entries.chunked(3).forEach { filters ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (filter in filters) {
                        val active = current == filter
                        Surface(onClick = { select(filter) }, modifier = Modifier.weight(1f),
                            color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                            shape = RoundedCornerShape(14.dp)) {
                            Column(Modifier.padding(horizontal = 10.dp, vertical = 11.dp),
                                horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(filter.label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                                Text("${counts.getValue(filter)} 本", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
            HorizontalDivider(Modifier.padding(top = 6.dp))
            for (category in listOf(SmartShelf.RECENT, SmartShelf.WAITING, SmartShelf.OFFLINE)) {
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { open(category) }.padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(category.label, style = MaterialTheme.typography.titleSmall)
                        Text(category.rule, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text("${catalog.smart[category].orEmpty().size} 本", color = StarTokens.PrimaryDeep)
                    Icon(Icons.Filled.ChevronRight, null)
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FolderActions(
    name: String, catalog: ShelfIndex<*>, vm: ShelfActions, onDismiss: () -> Unit
) {
    val folder = catalog.folders.find { it.name == name }
    var editing by rememberSaveable(name) { mutableStateOf(name.isEmpty()) }
    var decorating by rememberSaveable(name) { mutableStateOf(false) }
    var dissolving by rememberSaveable(name) { mutableStateOf(false) }
    if (editing) {
        var draft by rememberSaveable(name) { mutableStateOf(name) }
        val trimmed = draft.trim()
        val duplicate = trimmed != name && catalog.folders.any { it.name == trimmed }
        val error = when {
            duplicate -> "该分组已存在"
            trimmed.length > 24 -> "最多 24 个字符"
            else -> null
        }
        AlertDialog(onDismissRequest = onDismiss,
            title = { Text(if (name.isEmpty()) "新建分组" else "重命名分组") },
            text = {
                OutlinedTextField(value = draft, onValueChange = { draft = it },
                    label = { Text("分组名称") }, singleLine = true, isError = error != null,
                    supportingText = { Text(error ?: "${trimmed.length} / 24") },
                    shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()))
            },
            confirmButton = {
                TextButton(enabled = trimmed.isNotEmpty() && trimmed != name && error == null, onClick = {
                    vm.editGroup(name, trimmed)
                    onDismiss()
                }) { Text(if (name.isEmpty()) "创建" else "保存") }
            },
            dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
        )
    } else if (folder == null) {
        LaunchedEffect(Unit) { onDismiss() }
    } else if (decorating) {
        FolderAppearance(folder, onDismiss) { look ->
            vm.decorate(name, look)
            onDismiss()
        }
    } else if (dissolving) {
        AlertDialog(onDismissRequest = onDismiss,
            title = { Text("解散分组？") },
            text = { Text("「$name」中的 ${folder.books.size} 本书将回到未分组，书籍和阅读进度都会保留。",
                Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = {
                TextButton(onClick = { vm.editGroup(name, ""); onDismiss() }) {
                    Text("解散分组", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
        )
    } else {
        ModalBottomSheet(onDismissRequest = onDismiss, containerColor = StarTokens.CardBg,
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, bottom = 16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    FolderCover(folder, Modifier.size(44.dp, 56.dp))
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        Text(name, fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text("${folder.books.size} 本书", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 12.dp))
                ActionRow(Icons.Filled.PushPin, if (folder.isPinned) "取消置顶" else "置顶分组", {
                    vm.setGroupPinned(name, !folder.isPinned)
                    onDismiss()
                })
                if (vm.undoCount > 0) {
                    ActionRow(Icons.Filled.Restore, "撤销上次移书（本类书架）", { onDismiss(); vm.undoLastMove() })
                }
                ActionRow(Icons.Filled.Palette, "装扮分组", { decorating = true })
                ActionRow(Icons.Filled.Edit, "重命名分组", { editing = true })
                ActionRow(Icons.Filled.FolderOpen, "解散分组", { dissolving = true }, danger = true)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun <B : ShelfBook> AddToFolderSheet(
    name: String, books: List<B>, onDismiss: () -> Unit, onMove: (List<B>) -> Unit
) {
    var query by rememberSaveable { mutableStateOf("") }
    var chosen by remember { mutableStateOf(emptySet<Long>()) }
    var loose by rememberSaveable { mutableStateOf(false) }
    val candidates = remember(books, name) { books.filter { it.groupName != name } }
    val visible = remember(candidates, query, loose) {
        val term = query.trim()
        candidates.filter { (!loose || it.groupName.isEmpty()) && (it.title.contains(term, true) || it.author.contains(term, true)) }
    }
    val selected = remember(candidates, chosen) { candidates.filter { it.id in chosen } }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = StarTokens.CardBg,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().imePadding().padding(start = 18.dp, end = 18.dp, bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("移入「$name」", Modifier.weight(1f), fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, "关闭") }
            }
            if (candidates.isEmpty()) {
                Text("书架中没有其他可移入的书籍", Modifier.padding(vertical = 24.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                OutlinedTextField(query, { query = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp), placeholder = { Text("搜索书名或作者") },
                    leadingIcon = { Icon(Icons.Filled.Search, null) })
                val visibleIds = remember(visible) { visible.mapTo(hashSetOf()) { it.id } }
                val all = visibleIds.isNotEmpty() && chosen.containsAll(visibleIds)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    FilterChip(selected = loose, onClick = { loose = !loose }, label = { Text("仅未分组") })
                    Spacer(Modifier.weight(1f))
                    TextButton(enabled = visibleIds.isNotEmpty(), onClick = {
                        chosen = if (all) chosen - visibleIds else chosen + visibleIds
                    }) { Text(if (all) "取消全选" else "全选结果（${visibleIds.size}）") }
                }
                LazyColumn(Modifier.weight(1f, fill = false).heightIn(max = 400.dp), contentPadding = PaddingValues(vertical = 8.dp)) {
                    if (visible.isEmpty()) item { Text("没有匹配的书籍", Modifier.padding(16.dp)) }
                    items(visible, key = { it.id }) { book ->
                        val checked = book.id in chosen
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                            .background(if (checked) StarTokens.PrimaryDeep.copy(alpha = .09f) else StarTokens.CardBg)
                            .toggleable(checked, role = Role.Checkbox) { chosen = if (checked) chosen - book.id else chosen + book.id }
                            .padding(vertical = 7.dp, horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            MiniBookCover(book, Modifier.size(36.dp, 48.dp).clip(RoundedCornerShape(5.dp)))
                            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                                Text(book.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(book.groupName.ifEmpty { "未分组" }, fontSize = 12.sp, maxLines = 1,
                                    overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Checkbox(checked = checked, onCheckedChange = null, modifier = Modifier.padding(end = 10.dp))
                        }
                    }
                }
                Button(onClick = { onMove(selected) }, enabled = selected.isNotEmpty(), modifier = Modifier.fillMaxWidth()) {
                    if (selected.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy((-6).dp)) {
                        selected.take(3).forEach { book ->
                            MiniBookCover(book, Modifier.size(19.dp, 25.dp).clip(RoundedCornerShape(3.dp)))
                        }
                    }
                    val hidden = selected.count { it.id !in visibleIds }
                    Text(if (selected.isEmpty()) "选择要移入的书籍" else "  移入 ${selected.size} 本" +
                        if (hidden == 0) "" else "（含其他结果 $hidden 本）")
                }
            }
        }
    }
}
