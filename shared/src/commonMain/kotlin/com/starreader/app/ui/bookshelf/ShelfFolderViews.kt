@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.starreader.app.ui.bookshelf

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.starreader.app.ui.theme.StarTokens
import com.starreader.app.ui.theme.bookCoverPalette
import com.starreader.app.ui.theme.drawFourPointStar
import com.starreader.app.data.model.ShelfBook

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ShelfFolderItem(
    folder: FolderView<ShelfBook>,
    grid: Boolean,
    onOpen: () -> Unit,
    onManage: () -> Unit
) {
    // A decorative icon label can mask the merged folder name on iOS.
    val description = buildString {
        append("分组，").append(folder.name)
        if (folder.isPinned) append("，已置顶")
        if (folder.matchCount != null) append("，符合 ").append(folder.matchCount).append(" 本")
        append("，共 ").append(folder.books.size).append(" 本")
    }
    val tap = Modifier.semantics { contentDescription = description }.shelfTap(onOpen, onManage)
    if (grid) {
        Column(tap) {
            FolderCover(folder, Modifier.fillMaxWidth().height(shelfCoverHeight()), compact = false)
            Spacer(Modifier.height(7.dp))
            FolderDescription(folder, grid = true)
        }
    } else {
        Surface(
            color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(14.dp), shadowElevation = 1.dp
        ) {
            Row(Modifier.fillMaxWidth().then(tap).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                FolderCover(folder, Modifier.size(50.dp, 68.dp))
                Spacer(Modifier.width(14.dp))
                FolderDescription(folder, grid = false, modifier = Modifier.weight(1f))
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = StarTokens.ChevronColor)
            }
        }
    }
}

@Composable
private fun FolderDescription(folder: FolderView<ShelfBook>, grid: Boolean, modifier: Modifier = Modifier) {
    val updates = remember(folder.books) { folder.books.count { it.newChapters > 0 } }
    val accent = folder.look.accent()
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (folder.isPinned) {
                Icon(Icons.Filled.PushPin, null, Modifier.size(15.dp).rotate(25f), tint = accent)
            }
            if (!folder.isPinned || folder.look.icon != 0) {
                Icon(folder.look.symbol(), null, Modifier.size(15.dp), tint = accent)
            }
            Text(
                folder.name, fontWeight = FontWeight.SemiBold, fontSize = if (grid) 12.sp else 14.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.height(5.dp))
        Text(
            buildAnnotatedString {
                if (folder.matchCount != null) append("符合 ${folder.matchCount} / ${folder.books.size} 本")
                else append("共 ${folder.books.size} 本")
                if (updates > 0 && folder.matchCount == null) withStyle(SpanStyle(color = accent, fontWeight = FontWeight.Medium)) {
                    append(" · $updates 本更新")
                }
            },
            color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = if (grid) 10.sp else 12.sp,
            maxLines = 2, overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
internal fun FolderCover(folder: FolderView<ShelfBook>, modifier: Modifier, compact: Boolean = true, preview: String? = null) {
    val books = folder.books
    val base = StarTokens.CardBg
    val accent = folder.look.accent()
    val tint = lerp(base, accent, .19f)
    val tab = if (compact) 3.dp else 5.dp
    val gap = if (compact) 2.dp else 5.dp
    val radius = if (compact) 6.dp else 10.dp
    val shape = RoundedCornerShape(topStart = tab, topEnd = radius, bottomStart = radius, bottomEnd = radius)
    Box(modifier) {
        Spacer(Modifier.fillMaxWidth(.46f).height(tab * 3).background(tint, RoundedCornerShape(tab)))
        if (folder.look.style != FolderStyle.MOSAIC) {
            FolderArtwork(folder, Modifier.fillMaxSize().padding(top = tab).clip(shape)
                .border(if (compact) 1.dp else 2.dp, tint, shape), compact, preview)
            return@Box
        }
        Column(
            Modifier.fillMaxSize().padding(top = tab)
                .background(Brush.linearGradient(listOf(tint, lerp(base, accent, .29f))), shape)
                .border(.7.dp, accent.copy(alpha = .14f), shape)
                .padding(if (compact) 4.dp else 8.dp),
            verticalArrangement = Arrangement.spacedBy(gap)
        ) {
            repeat(2) { row ->
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(gap)) {
                    repeat(2) { col ->
                        val cell = Modifier.weight(1f).fillMaxHeight()
                            .clip(RoundedCornerShape(if (compact) 2.dp else 4.dp))
                        val book = books.getOrNull(row * 2 + col)
                        if (book == null) Spacer(cell.background(base.copy(alpha = .46f)))
                        else MiniBookCover(book, cell)
                    }
                }
            }
        }
    }
}

/** 缩略图按平台 按实际尺寸异步解码，缺图时保留原书的典藏配色和书脊。 */
@Composable
internal fun MiniBookCover(book: ShelfBook, modifier: Modifier) {
    val palette = bookCoverPalette(book.coverSeed)
    Box(modifier.background(Brush.linearGradient(listOf(palette.top, palette.mid, palette.bottom)))
        .drawBehind {
            drawRect(Color.Black.copy(alpha = .17f), size = Size(size.width * .12f, size.height))
            drawFourPointStar(Offset(size.width * .55f, size.height * .42f), size.minDimension * .17f, palette.accent)
            drawRect(palette.accent.copy(alpha = .65f), Offset(size.width * .32f, size.height * .72f),
                Size(size.width * .46f, size.height * .035f))
        }
    ) {
        val path = book.displayCoverPath
        if (!path.isNullOrBlank()) {
            LocalBookImage.current(book, path, Modifier.matchParentSize()) {}
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MoveToFolderSheet(
    books: List<ShelfBook>,
    folders: List<FolderView<ShelfBook>>,
    recent: List<String>,
    onDismiss: () -> Unit,
    onMove: (name: String, create: Boolean) -> Unit
) {
    if (books.isEmpty()) {
        LaunchedEffect(Unit) { onDismiss() }
        return
    }
    val current = remember(books) {
        books.first().groupName.takeIf { name -> books.all { it.groupName == name } }
    }
    var query by rememberSaveable { mutableStateOf("") }
    var creating by rememberSaveable { mutableStateOf(false) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = StarTokens.CardBg
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth().imePadding().padding(horizontal = 18.dp)) {
            val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
            val compact = maxHeight < 335.dp * fontScale
            val showSummary = maxHeight >= 235.dp * fontScale
            Column(Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
                if (!compact || creating) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        if (creating) {
                            IconButton(onClick = { creating = false }) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回分组列表")
                            }
                        }
                        Text(
                            if (creating) "新建分组" else "移至分组",
                            Modifier.weight(1f).semantics { heading() },
                            fontSize = 18.sp, fontWeight = FontWeight.SemiBold
                        )
                        IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, "关闭") }
                    }
                }
                if (showSummary) MoveSummary(books, current)
                if (creating) {
                    CreateAndMove(query.trim(), folders) { onMove(it, true) }
                } else {
                    DestinationSearch(query, onChange = { query = it }, onCreate = { creating = true })
                    val matches = remember(folders, query, recent) {
                        folders.filter { it.name.contains(query.trim(), ignoreCase = true) }
                            .sortedBy { recent.indexOf(it.name).takeIf { n -> n >= 0 } ?: Int.MAX_VALUE }
                    }
                    val moveOut = { onMove("", false) }
                    LazyColumn(Modifier.weight(1f, fill = false).heightIn(max = 320.dp)) {
                        if (matches.isEmpty()) item {
                            Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(if (folders.isEmpty()) "还没有分组" else "未找到分组",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                                TextButton(onClick = { creating = true }) {
                                    Text("新建并移入", color = StarTokens.PrimaryDeep)
                                }
                            }
                        }
                        items(matches, key = { it.name }) { folder ->
                            MoveDestination(folder, current == folder.name, recent.indexOf(folder.name)) { onMove(folder.name, false) }
                        }
                        if (compact) item { MoveDestination(null, current == "", -1, moveOut) }
                    }
                    if (!compact) MoveDestination(null, current == "", -1, moveOut)
                }
            }
        }
    }
}

@Composable
private fun MoveSummary(books: List<ShelfBook>, current: String?) {
    val source = current?.ifEmpty { "未分组" } ?: "多个分组"
    val type = if (books.first().isComic) "漫画" else "小说"
    Row(Modifier.padding(top = 2.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(horizontalArrangement = Arrangement.spacedBy((-9).dp)) {
            books.take(3).forEach { book ->
                MiniBookCover(book, Modifier.size(32.dp, 43.dp).clip(RoundedCornerShape(4.dp))
                    .border(1.dp, StarTokens.CardBg, RoundedCornerShape(4.dp)))
            }
        }
        Spacer(Modifier.width(10.dp))
        Column {
            Text(books.singleOrNull()?.title ?: "已选 ${books.size} 本书",
                fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("$type / $source", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun DestinationSearch(query: String, onChange: (String) -> Unit, onCreate: () -> Unit) {
    val focus = LocalFocusManager.current
    val background = StarTokens.PageBg
    Row(Modifier.padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        TextField(
            value = query, onValueChange = onChange, modifier = Modifier.weight(1f),
            singleLine = true, shape = RoundedCornerShape(14.dp),
            textStyle = MaterialTheme.typography.bodyMedium,
            placeholder = { Text("搜索已有分组", fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            leadingIcon = { Icon(Icons.Filled.Search, null, Modifier.size(20.dp)) },
            trailingIcon = if (query.isEmpty()) null else ({
                IconButton(onClick = { onChange("") }) { Icon(Icons.Filled.Close, "清空搜索") }
            }),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = background, unfocusedContainerColor = background,
                focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent
            ),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() })
        )
        TextButton(onClick = onCreate) {
            Icon(Icons.Filled.Add, null, Modifier.size(18.dp))
            Text("新建", fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
private fun MoveDestination(folder: FolderView<ShelfBook>?, current: Boolean, recentIndex: Int, onClick: () -> Unit) {
    val label = folder?.name ?: if (current) "未分组" else "移出分组"
    val accent = folder?.look?.accent() ?: StarTokens.PrimaryDeep
    HorizontalDivider(color = StarTokens.DividerColor)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 66.dp)
            .clickable(enabled = !current, role = Role.Button, onClick = onClick)
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val thumbnail = Modifier.size(43.dp, 48.dp)
        if (folder == null) {
            Box(thumbnail.background(StarTokens.TintPurple.background, RoundedCornerShape(9.dp)),
                contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.ArrowUpward, null, tint = accent)
            }
        } else {
            FolderCover(folder, thumbnail)
        }
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (folder?.isPinned == true) {
                    Icon(Icons.Filled.PushPin, "已置顶", Modifier.padding(end = 4.dp).size(14.dp).rotate(25f), tint = accent)
                }
                if (folder != null && folder.look.icon != 0) {
                    Icon(folder.look.symbol(), null, Modifier.padding(end = 4.dp).size(14.dp), tint = accent)
                }
                Text(label, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Text(
                if (folder == null) "保留在书架首页" else "${folder.books.size} 本" +
                    if (recentIndex >= 0) " · 最近使用" else "",
                fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (current) {
            Row(
                Modifier.background(StarTokens.TintPurple.background, CircleShape).padding(horizontal = 9.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Filled.Check, null, Modifier.size(15.dp), tint = accent)
                Text("当前", fontSize = 12.sp, color = accent)
            }
        } else {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(20.dp), tint = StarTokens.ChevronColor)
        }
    }
}

@Composable
private fun CreateAndMove(initial: String, folders: List<FolderView<ShelfBook>>, onCreate: (String) -> Unit) {
    var draft by rememberSaveable { mutableStateOf(initial) }
    val name = draft.trim()
    val error = when {
        name.isEmpty() -> "请输入分组名称"
        name.length > 24 -> "分组名称最多 24 个字符"
        folders.any { it.name == name } -> "该分组已存在"
        else -> null
    }
    val requester = remember { FocusRequester() }
    val submit = { if (error == null) onCreate(name) }
    Column(Modifier.verticalScroll(rememberScrollState())) {
        OutlinedTextField(
            value = draft, onValueChange = { draft = it }, singleLine = true,
            modifier = Modifier.fillMaxWidth().focusRequester(requester),
            label = { Text("分组名称") }, shape = RoundedCornerShape(14.dp),
            isError = error != null && draft.isNotEmpty(),
            supportingText = { Text(error ?: "${name.length} / 24") },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { submit() })
        )
        Button(onClick = submit, enabled = error == null, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
            Text("新建并移入")
        }
    }
    LaunchedEffect(requester) { requester.requestFocus() }
}
