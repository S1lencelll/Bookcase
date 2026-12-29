package com.starreader.mobile

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.starreader.app.ui.components.StarAction
import com.starreader.app.ui.starlight.StarMascot
import kotlinx.coroutines.*

internal fun StarMascot.loungePrompt(): String =
    com.starreader.app.ui.starlight.CompanionDialogues.aiPersonaCore(this) +
        " 简短自然地回应，不剧透。你看不到用户的书架或阅读内容，不要猜测。"

/** Only send the selected character's conversation to the configured endpoint. Reading context stays on device. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PocketLoungeChat(a: LibraryState, who: StarMascot, close: () -> Unit, mood: (Int) -> Unit) {
    val endpoint = a.prefs.aiEndpoint
    val model = a.prefs.model
    val ready = https(endpoint) && model.isNotBlank()
    val chat = a.data.chats.firstOrNull { it.mascot == who.name && it.endpoint == endpoint }
    val scope = rememberCoroutineScope()
    val scroll = rememberLazyListState()
    var draft by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf<Job?>(null) }
    var pending by remember { mutableStateOf("") }
    LaunchedEffect(chat?.messages?.lastOrNull(), pending, error) {
        if (chat != null || pending.isNotEmpty() || error.isNotEmpty()) scroll.scrollToItem(0)
    }

    fun send() {
        val text = draft.trim()
        if (!ready || text.isEmpty() || sending != null) return
        val turns = chat?.messages.orEmpty() + ChatLine(false, text)
        pending = text
        error = ""
        sending = scope.launch {
            try {
                val answer = a.bridge.complete(endpoint, model, who.loungePrompt(), turns)
                ensureActive()
                if (endpoint != a.prefs.aiEndpoint || model != a.prefs.model) return@launch
                val conversation = chat ?: BookChat(title = "${who.title} · 伴读阁", endpoint = endpoint,
                    messages = emptyList(), mascot = who.name)
                val updated = conversation.copy(messages = (turns + ChatLine(true, answer)).takeLast(120))
                a.edit { lib -> lib.copy(chats = (listOf(updated) + lib.chats.filterNot { it.id == updated.id }).take(40)) }
                if (draft.trim() == text) draft = ""
                mood(when {
                    "害羞" in answer || "脸红" in answer -> 2
                    "晚安" in answer || "闭眼" in answer -> 1
                    else -> 3
                })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.notice()
            } finally {
                pending = ""
                sending = null
            }
        }
    }

    ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.surface.copy(alpha = .97f), tonalElevation = 0.dp) {
        val keyboard = WindowInsets.ime.getBottom(LocalDensity.current) > 0
        Column(Modifier.fillMaxWidth().navigationBarsPadding().imePadding().fillMaxHeight(if (keyboard) .95f else .54f)
            .padding(horizontal = 16.dp, vertical = 6.dp)) {
            SheetHeading(who.title, close) {
                StarAction(Icons.Rounded.History, "查看历史对话") { close(); a.panel(Panel.CHAT) }
                StarAction(Icons.Rounded.Tune, "AI 模型与工具") { close(); a.panel(Panel.AI) }
            }
            LazyColumn(Modifier.fillMaxWidth().weight(1f), state = scroll, reverseLayout = true,
                contentPadding = PaddingValues(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (error.isNotBlank()) item { PocketMessage(Icons.Rounded.ErrorOutline, error, error = true) }
                if (pending.isNotBlank()) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                items(chat?.messages.orEmpty().asReversed()) { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (row.answer) Arrangement.Start else Arrangement.End) {
                        Surface(Modifier.fillMaxWidth(.9f), shape = RoundedCornerShape(16.dp),
                            color = if (row.answer) colors.surfaceVariant else colors.primaryContainer) {
                            SelectionContainer { Text(row.text, Modifier.padding(12.dp), style = type.bodyMedium) }
                        }
                    }
                }
                if (chat == null) item {
                    val greeting = if (who.cat) "想聊点什么喵？本喵在听。" else "窗边的位置还留着，想聊聊今天读到的故事吗？"
                    Text(greeting, style = type.bodyLarge)
                }
            }
            if (!ready) {
                ItemRow(Icons.Rounded.Tune, "配置 AI 模型", "配置后可以和${who.title}对话") { close(); a.panel(Panel.AI) }
            } else {
                Text("发送至 ${endpoint.substringAfter("://").substringBefore('/')} · 附此对话最近 12 条消息",
                    style = type.labelSmall, color = colors.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(draft, { draft = it.take(6000) }, Modifier.weight(1f), maxLines = 2,
                        shape = RoundedCornerShape(18.dp), colors = pocketFieldColors(), placeholder = { Text("聊两句") })
                    if (sending == null) StarAction(Icons.AutoMirrored.Rounded.Send, "发送", enabled = draft.isNotBlank()) { send() }
                    else StarAction(Icons.Rounded.Stop, "停止生成") { sending?.cancel() }
                }
            }
        }
    }
}
