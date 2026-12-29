package com.starreader.app.ui.bookshelf

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.starreader.app.data.model.ShelfBook
import kotlinx.coroutines.delay

internal data class DragItem<B : ShelfBook>(val book: B? = null, val folder: FolderView<B>? = null) {
    val key: Any = book?.id ?: "folder:" + requireNotNull(folder).name
    val pinned = book?.isPinned ?: folder?.isPinned ?: false
    val label = book?.title ?: folder?.name.orEmpty()
}

internal class ShelfDrag<B : ShelfBook>(
    val state: ShelfViewState<B>,
    private val grid: LazyGridState,
    page: ShelfResults<B>
) {
    private val nodes = buildMap<Any, DragItem<B>> {
        page.books.forEach { put(it.id, DragItem<B>(book = it)) }
        page.folders.forEach { put("folder:" + it.name, DragItem<B>(folder = it)) }
    }
    var source by mutableStateOf<DragItem<B>?>(null)
    var target by mutableStateOf<DragItem<B>?>(null)
    var point by mutableStateOf(Offset.Zero)
    var drop by mutableStateOf(DropAction.NONE)
    var moving by mutableStateOf(false)
    val canMoveOut = state.selectedGroup.isNotEmpty()

    private fun hit(p: Offset) = grid.layoutInfo.visibleItemsInfo.firstOrNull {
        p.x >= it.offset.x && p.x < it.offset.x + it.size.width &&
            p.y >= it.offset.y && p.y < it.offset.y + it.size.height
    }
    fun node(p: Offset) = hit(p)?.let { nodes[it.key] }

    fun update(p: Offset, edge: Float) {
        val from = source ?: return
        point = p
        val layout = grid.layoutInfo
        val item = hit(p)
        val other = item?.let { nodes[it.key] }?.takeIf { it.key != from.key }
        val outside = p.y < 0 || p.x < 0 || p.x >= layout.viewportSize.width || p.y >= layout.viewportSize.height
        val out = canMoveOut && !outside && p.y in 0f..edge
        target = if (out || outside) null else other
        drop = when {
            out -> DropAction.OUT
            outside || item == null || other == null -> DropAction.NONE
            else -> shelfDrop(from.folder != null, other.folder != null, from.pinned == other.pinned,
                state.showFolders && from.book != null && other.book != null,
                if (state.isGridView) (p.x - item.offset.x) / item.size.width
                else (p.y - item.offset.y) / item.size.height)
        }
    }

    fun end() {
        source = null
        target = null
        moving = false
        drop = DropAction.NONE
    }
}

@Composable
internal fun <B : ShelfBook> Modifier.shelfGestures(
    drag: ShelfDrag<B>, grid: LazyGridState, onHold: (DragItem<B>) -> Unit,
    onDrop: (DragItem<B>, DragItem<B>?, DropAction) -> Unit
): Modifier = with(drag) {
    val haptics = LocalHapticFeedback.current
    val edge = with(LocalDensity.current) { 58.dp.toPx() }
    val hold by rememberUpdatedState(onHold)
    val commit by rememberUpdatedState(onDrop)
    LaunchedEffect(drag, moving) {
        if (!moving) return@LaunchedEffect
        while (moving) {
            val y = point.y
            val speed = when {
                y > grid.layoutInfo.viewportSize.height - edge -> edge * .13f
                y >= 0 && y < edge && !canMoveOut -> -edge * .13f
                canMoveOut && y in edge..(edge * 1.6f) -> -edge * .13f
                else -> 0f
            }
            if (speed != 0f && grid.scrollBy(speed) != 0f) update(point, edge)
            delay(16)
        }
    }
    LaunchedEffect(drag, target?.key, drop) {
        if (moving && drop != DropAction.NONE && drop != DropAction.PIN_MISMATCH)
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }
    this@shelfGestures.pointerInput(drag) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val start = node(down.position) ?: return@awaitEachGesture
            val press = awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture
            source = start
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            try {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (event.changes.size != 1) break
                    val change = event.changes.first()
                    if (change.id != press.id || change.isConsumed) break
                    change.consume()
                    if (!moving && (change.position - press.position).getDistance() >= viewConfiguration.touchSlop)
                        moving = true
                    if (moving) update(change.position, edge)
                    if (!change.pressed) {
                        if (moving) commit(start, target, drop) else hold(start)
                        break
                    }
                }
            } finally { end() }
        }
    }
}

internal fun Modifier.shelfTap(tap: () -> Unit, hold: () -> Unit) =
    semantics { onLongClick { hold(); true } }.clickable(onClick = tap)

@Composable
internal fun Modifier.dragHighlight(drag: ShelfDrag<*>?, key: Any, color: Color): Modifier {
    val selected = drag?.moving == true && drag.source?.key == key
    val action = if (drag?.moving == true && drag.target?.key == key) drag.drop else DropAction.NONE
    val scale by animateFloatAsState(when {
        selected -> .93f
        action == DropAction.INTO || action == DropAction.PAIR -> 1.035f
        else -> 1f
    }, label = "拖动书籍")
    val card = graphicsLayer { scaleX = scale; scaleY = scale; alpha = if (selected) .46f else 1f }
    return when (action) {
        DropAction.NONE -> card
        DropAction.BEFORE, DropAction.AFTER -> card.drawWithContent {
            drawContent()
            val after = action == DropAction.AFTER
            val vertical = drag?.state?.isGridView == true
            val start = if (vertical) Offset(if (after) size.width else 0f, 0f)
                else Offset(0f, if (after) size.height else 0f)
            val end = if (vertical) Offset(start.x, size.height) else Offset(size.width, start.y)
            drawLine(color, start, end, 3.dp.toPx())
        }
        else -> card.border(2.dp, if (action == DropAction.PIN_MISMATCH) MaterialTheme.colorScheme.outline else color, RoundedCornerShape(12.dp))
    }
}

@Composable
internal fun ShelfDrag<*>.Overlay() {
    val from = source ?: return
    if (!moving) return
    val hint = when (drop) {
        DropAction.OUT -> "松手移出分组"
        DropAction.INTO -> "移入「${target?.label}」"
        DropAction.PAIR -> "松手将两本书建为新组"
        DropAction.BEFORE -> "移至「${target?.label}」之前"
        DropAction.AFTER -> "移至「${target?.label}」之后"
        DropAction.PIN_MISMATCH -> "置顶项与普通项分别排序"
        DropAction.NONE -> if (canMoveOut) "拖到这里移出分组" else if (from.folder != null || !state.showFolders) "拖到同类项目上排序" else "拖到书上建组，拖到边缘排序"
    }
    Box(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Surface(Modifier.align(Alignment.TopCenter).padding(top = 6.dp), shape = RoundedCornerShape(18.dp),
            color = if (drop == DropAction.OUT) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.inverseSurface,
            shadowElevation = 4.dp) {
            Text(hint, Modifier.padding(horizontal = 16.dp, vertical = 10.dp), maxLines = 2,
                overflow = TextOverflow.Ellipsis, fontSize = 13.sp)
        }
        Surface(Modifier.offset { IntOffset(point.x.toInt() - 32.dp.roundToPx(),
            (point.y.toInt() - 102.dp.roundToPx()).coerceAtLeast(54.dp.roundToPx())) }
            .size(64.dp, 84.dp), shape = RoundedCornerShape(10.dp), shadowElevation = 12.dp) {
            val thumb = Modifier.padding(3.dp).fillMaxSize().clip(RoundedCornerShape(8.dp))
            from.book?.let { MiniBookCover(it, thumb) }
            from.folder?.let { FolderCover(it, thumb) }
        }
    }
}
