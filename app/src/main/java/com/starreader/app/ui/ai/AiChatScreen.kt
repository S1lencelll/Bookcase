package com.starreader.app.ui.ai

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PersonOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Tune
import androidx.compose.ui.graphics.vector.ImageVector
import com.starreader.app.ui.components.StarLightPage
import com.starreader.app.ui.components.StarSafeTopBar
import com.starreader.app.ui.components.StarSectionCard
import com.starreader.app.ui.theme.StarTokens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.material3.*
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import kotlinx.coroutines.launch
import java.io.File
import com.starreader.app.data.local.AiMessageEntity
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.starreader.app.ui.theme.AccentRed
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiChatScreen(viewModel: AiChatViewModel, onBack: () -> Unit) {
    StarLightPage { AiChatContent(viewModel, onBack) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AiChatContent(viewModel: AiChatViewModel, onBack: () -> Unit) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val sessions by viewModel.sessions.collectAsStateWithLifecycle()
    val messages by viewModel.messages.collectAsStateWithLifecycle()
    val streaming by viewModel.streaming.collectAsStateWithLifecycle()
    val reasoning by viewModel.reasoning.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val webSearchEnabled by viewModel.webSearchEnabled.collectAsStateWithLifecycle()
    val searchStatus by viewModel.searchStatus.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()

    var input by remember { mutableStateOf("") }
    var showSessions by remember { mutableStateOf(false) }
    val books by viewModel.books.collectAsStateWithLifecycle()
    val book by viewModel.book.collectAsStateWithLifecycle()
    val chapters by viewModel.chapters.collectAsStateWithLifecycle()
    val selection by viewModel.chapterSelection.collectAsStateWithLifecycle()
    val outline by viewModel.attachOutline.collectAsStateWithLifecycle()
    val shelfTool by viewModel.bookshelfTool.collectAsStateWithLifecycle()
    val showUsage by viewModel.showUsage.collectAsStateWithLifecycle()
    val expandReasoning by viewModel.expandReasoning.collectAsStateWithLifecycle()
    val thinking by viewModel.thinking.collectAsStateWithLifecycle()
    val temperature by viewModel.temperature.collectAsStateWithLifecycle()
    val maxTokens by viewModel.maxTokens.collectAsStateWithLifecycle()
    val persona by viewModel.persona.collectAsStateWithLifecycle()
    var panel by remember { mutableStateOf<String?>(null) }
    var modelMenu by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf(emptyList<ChatAttachment>()) }
    var preview by remember { mutableStateOf<ChatAttachment?>(null) }
    var editMessage by remember { mutableStateOf<AiMessageEntity?>(null) }
    var attachmentError by remember { mutableStateOf<String?>(null) }
    var importing by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val listState = rememberLazyListState()
    fun resetDraft() {
        val discarded = pending
        pending = emptyList()
        editMessage = null
        input = ""
        attachmentError = null
        scope.launch(kotlinx.coroutines.Dispatchers.IO) { discarded.forEach { File(it.localPath).delete() } }
    }
    fun importAttachments(uris: List<android.net.Uri>, image: Boolean) {
        importing = true
        scope.launch {
            try {
                for (uri in uris.take((4 - pending.size).coerceAtLeast(0))) {
                    val attachment = ChatAttachments.import(context.applicationContext, uri, image)
                    pending = pending + attachment
                    if (attachment.truncated) attachmentError = "文档超过 60,000 字，已提取前段"
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                attachmentError = e.message ?: "无法导入附件"
            } finally { importing = false }
        }
    }
    val pickImages = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(4)) {
        importAttachments(it, true)
    }
    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) importAttachments(listOf(it), false)
    }
    val showStream = streaming.isNotEmpty() || reasoning.isNotEmpty() || searchStatus != null
    LaunchedEffect(messages.size, showStream) {
        val total = messages.size + if (showStream) 1 else 0
        if (total > 0) listState.scrollToItem(total - 1)
    }

    Scaffold(
        containerColor = StarTokens.PageBg,
        topBar = {
            StarSafeTopBar(
                title = "AI 对话",
                onBack = onBack,
                titleAccessory = {
                    Box {
                        ChatContextPill(
                            label = (settings.activeProfile?.modelId ?: "未配置模型") + " ▾",
                            onClick = { modelMenu = true },
                            enabled = !busy,
                            height = 26.dp
                        )
                        DropdownMenu(expanded = modelMenu, onDismissRequest = { modelMenu = false },
                            shape = RoundedCornerShape(16.dp), containerColor = StarTokens.CardBg) {
                            settings.profiles.forEach { profile ->
                                DropdownMenuItem(text = { Text(profile.modelId) }, onClick = {
                                    viewModel.selectModel(profile.id)
                                    modelMenu = false
                                })
                            }
                        }
                    }
                }
            ) {
                IconButton(onClick = { showSessions = true }) {
                    Icon(Icons.Filled.History, contentDescription = "历史会话")
                }
                IconButton(enabled = !importing, onClick = { resetDraft(); viewModel.newSession() }) {
                    Icon(Icons.Filled.Add, contentDescription = "新对话")
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .consumeWindowInsets(padding)
                .imePadding()
        ) {
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ChatContextPill("📖 " + (book?.title ?: "选择书籍") + " ▾", { panel = "书籍" }, Modifier.weight(1.3f))
                ChatContextPill("章节 ▾ [${selection.size}]", { panel = "章节" }, Modifier.weight(1f), book != null)
                ChatContextPill("大纲 ▾ [${if (outline && selection.isNotEmpty()) 1 else 0}]", { panel = "大纲" },
                    Modifier.weight(1f), book != null)
            }
            if (messages.isEmpty() && !showStream) {
                EmptyChatHint(modifier = Modifier.weight(1f))
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(messages, key = { it.id }) { message ->
                        var collapsed by remember(message.id) { mutableStateOf(false) }
                        Column {
                            if (!collapsed) {
                                ChatBubble(message.role, message.content, message.reasoning, expandReasoning)
                                AttachmentStrip(ChatAttachments.decode(message.attachmentsJson), onPreview = { preview = it })
                            }
                            if (showUsage && message.modelName != null) {
                                val hit = if (message.promptTokens > 0)
                                    (100L * message.cachedTokens / message.promptTokens).coerceIn(0, 100) else 0L
                                Text("${message.modelName} · 输入 ${message.promptTokens} / 输出 ${message.completionTokens} · 缓存 $hit%",
                                    fontSize = 11.sp, color = StarTokens.TextMuted)
                            }
                            Row(Modifier.horizontalScroll(rememberScrollState())) {
                                ChatIcon(if (collapsed) Icons.Filled.ExpandMore else Icons.Filled.ExpandLess,
                                    if (collapsed) "展开" else "折叠", { collapsed = !collapsed })
                                ChatIcon(Icons.Filled.ContentCopy, "复制", {
                                    clipboard.setText(AnnotatedString(message.content))
                                })
                                if (message.role == "user") {
                                    ChatIcon(Icons.Filled.Edit, "编辑重发", {
                                        input = message.content
                                        editMessage = message
                                    }, enabled = !busy)
                                } else if (message.id == messages.lastOrNull()?.id) {
                                    ChatIcon(Icons.Filled.Refresh, "重新生成", {
                                        viewModel.send("", regenerate = message)
                                    }, enabled = !busy)
                                }
                                ChatIcon(Icons.Filled.DeleteOutline, "删除", {
                                    viewModel.deleteMessage(message)
                                }, enabled = !busy)
                            }
                        }
                    }
                    if (showStream) {
                        item {
                            Column {
                                searchStatus?.let { hint ->
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(bottom = 6.dp)
                                    ) {
                                        Icon(
                                            Icons.Filled.Language,
                                            contentDescription = null,
                                            modifier = Modifier.size(13.dp),
                                            tint = AccentRed
                                        )
                                        Spacer(Modifier.width(5.dp))
                                        Text(
                                            hint,
                                            fontSize = 11.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                if (streaming.isNotEmpty() || reasoning.isNotEmpty()) {
                                    ChatBubble(
                                        role = "assistant",
                                        content = streaming,
                                        reasoning = reasoning.ifBlank { null },
                                        initiallyExpanded = expandReasoning,
                                        thinking = streaming.isEmpty()
                                    )
                                }
                            }
                        }
                    }
                }
            }

            error?.let { message ->
                Surface(
                    color = MaterialTheme.colorScheme.error.copy(alpha = 0.10f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            message,
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = viewModel::dismissError,
                            modifier = Modifier.size(22.dp)
                        ) {
                            Icon(
                                Icons.Filled.Close,
                                contentDescription = null,
                                modifier = Modifier.size(13.dp),
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }

            if (editMessage != null) {
                TextButton(onClick = { editMessage = null; input = "" }) { Text("取消编辑重发") }
            }
            attachmentError?.let { Text(it, Modifier.padding(horizontal = 14.dp), fontSize = 11.sp) }
            AttachmentStrip(pending, onPreview = { preview = it }, onRemove = {
                pending = pending - it
                val path = it.localPath
                scope.launch(kotlinx.coroutines.Dispatchers.IO) { File(path).delete() }
            })
            val toolCount = listOf(webSearchEnabled, shelfTool).count { it }
            val canAttach = !importing && !busy && pending.size < 4
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                ChatIcon(Icons.Filled.Tune, "参数", { panel = "参数" })
                ChatIcon(Icons.Filled.PersonOutline, "人设", { panel = "人设" })
                ChatIcon(Icons.Filled.Build, "工具，已开启 ${toolCount} 项", { panel = "工具" }, badge = toolCount)
                ChatIcon(Icons.Filled.Image, "发图片", {
                    pickImages.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }, enabled = canAttach)
                ChatIcon(Icons.Filled.AttachFile, "发文件", { pickFile.launch(arrayOf("*/*")) }, enabled = canAttach)
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.Bottom
            ) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    placeholder = { Text("聊聊剧情，或让它推荐一本书…", fontSize = 13.sp) },
                    modifier = Modifier.weight(1f),
                    maxLines = 4,
                    shape = RoundedCornerShape(28.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = StarTokens.CardBg, unfocusedContainerColor = StarTokens.CardBg,
                        focusedBorderColor = StarTokens.PrimaryPurple, unfocusedBorderColor = StarTokens.CardBorder
                    )
                )
                Spacer(Modifier.width(8.dp))
                if (busy) {
                    FilledIconButton(onClick = { viewModel.stop() },
                        colors = IconButtonDefaults.filledIconButtonColors(containerColor = StarTokens.PrimaryDeep)) {
                        Icon(Icons.Filled.Stop, contentDescription = "停止")
                    }
                } else {
                    FilledIconButton(
                        colors = IconButtonDefaults.filledIconButtonColors(containerColor = StarTokens.PrimaryDeep),
                        onClick = {
                            if (viewModel.send(input, pending, editing = editMessage)) {
                                input = ""
                                pending = emptyList()
                                editMessage = null
                                attachmentError = null
                            }
                        },
                        enabled = !importing && (input.isNotBlank() || pending.isNotEmpty())
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "发送")
                    }
                }
            }
        }
    }

    panel?.let { name ->
        AlertDialog(onDismissRequest = { panel = null }, title = { Text(name) }, text = {
            Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState())) {
                when (name) {
                    "书籍" -> {
                        TextButton(onClick = { viewModel.selectBook(null); panel = null }) { Text("取消挂载") }
                        books.forEach { item ->
                            TextButton(onClick = { viewModel.selectBook(item); panel = null }) { Text(item.title) }
                        }
                    }
                    "章节" -> chapters.forEach { chapter ->
                        Row(Modifier.clickable { viewModel.toggleChapter(chapter.chapterIndex) },
                            verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(chapter.chapterIndex in selection, { viewModel.toggleChapter(chapter.chapterIndex) })
                            Text(chapter.title)
                        }
                    }
                    "大纲" -> {
                        Text("挂载已有提要与所选章节范围内的人物卡")
                        Switch(outline, { viewModel.attachOutline.value = it }, enabled = selection.isNotEmpty())
                    }
                    "工具" -> {
                        ChatToggle("联网搜索", webSearchEnabled) { viewModel.toggleWebSearch() }
                        ChatToggle("读取已挂载章节", shelfTool) { viewModel.bookshelfTool.value = it }
                    }
                    "参数" -> {
                        Text("温度 " + (temperature ?: settings.activeProfile?.temperature ?: 0.7f))
                        Slider(temperature ?: settings.activeProfile?.temperature ?: 0.7f,
                            { viewModel.temperature.value = it }, valueRange = 0f..2f)
                        var limit by remember { mutableStateOf(maxTokens?.toString().orEmpty()) }
                        OutlinedTextField(limit, {
                            limit = it.filter(Char::isDigit).take(5)
                            viewModel.maxTokens.value = limit.toIntOrNull()?.coerceIn(1, 32768)
                        }, label = { Text("最大输出 Tokens") }, singleLine = true)
                        if (settings.activeProfile?.supportsThinkingToggle == true) {
                            Row(Modifier.horizontalScroll(rememberScrollState())) {
                                listOf(null to "模型默认", true to "开启思考", false to "关闭思考").forEach { (mode, label) ->
                                    FilterChip(selected = thinking == mode,
                                        onClick = { viewModel.thinking.value = mode }, label = { Text(label) })
                                }
                            }
                        }
                        ChatToggle("默认展开思考", expandReasoning) { viewModel.expandReasoning.value = it }
                        ChatToggle("显示 Token 与缓存统计", showUsage) { viewModel.showUsage.value = it }
                    }
                    "人设" -> {
                        listOf("伴读助手", "推书专家", "剧情分析").forEach { p ->
                            TextButton(onClick = { viewModel.persona.value = "请以" + p + "的角色回答。" }) { Text(p) }
                        }
                        OutlinedTextField(persona, { viewModel.persona.value = it }, label = { Text("自定义提示词") })
                    }
                }
            }
        }, confirmButton = { TextButton(onClick = { panel = null }) { Text("完成") } })
    }
    preview?.let { item ->
        if (item.type == ChatAttachment.Type.IMAGE) {
            androidx.compose.ui.window.Dialog(onDismissRequest = { preview = null },
                properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
                coil.compose.AsyncImage(File(item.localPath), item.displayName,
                    Modifier.fillMaxSize().background(Color.Black).clickable { preview = null })
            }
        } else AlertDialog(onDismissRequest = { preview = null }, title = { Text(item.displayName) },
            text = { Text(item.extractedText.orEmpty(), Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) },
            confirmButton = { TextButton(onClick = { preview = null }) { Text("关闭") } })
    }

    if (showSessions) {
        SessionListSheet(
            sessions = sessions,
            onDismiss = { showSessions = false },
            onSelect = {
                if (!importing) {
                    resetDraft()
                    viewModel.openSession(it)
                    showSessions = false
                }
            },
            onDelete = viewModel::deleteSession
        )
    }
}

@Composable
private fun EmptyChatHint(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(CircleShape)
                .background(AccentRed.copy(alpha = 0.10f)),
            contentAlignment = Alignment.Center
        ) {
            Text("AI", color = AccentRed, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(14.dp))
        Text("随便聊点什么", fontSize = 15.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(6.dp))
        Text(
            "可以问剧情、聊人物、让它荐书，或者把网页小说链接发进来讨论",
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun ChatBubble(
    role: String,
    content: String,
    reasoning: String?,
    initiallyExpanded: Boolean = false,
    thinking: Boolean = false
) {
    var expanded by remember(initiallyExpanded) { mutableStateOf(initiallyExpanded) }
    if (role == "user") {
        if (content.isNotBlank()) Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
            Surface(shape = RoundedCornerShape(18.dp), color = StarTokens.PrimaryDeep) {
                SelectionContainer {
                    Text(content, Modifier.padding(horizontal = 12.dp, vertical = 9.dp), fontSize = 13.sp, color = Color.White)
                }
            }
        }
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (!reasoning.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp), color = Color(0xFFF2EEFA)
                ) {
                    Column {
                        Row(Modifier.clickable { expanded = !expanded }.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(if (thinking) "✨ 正在思考…" else "✨ 已完成思考", fontSize = 12.sp,
                                color = StarTokens.PrimaryDeep)
                            Spacer(Modifier.width(4.dp))
                            Icon(if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                if (expanded) "收起思考" else "展开思考", modifier = Modifier.size(16.dp), tint = StarTokens.PrimaryDeep)
                        }
                        AnimatedVisibility(expanded) {
                            SelectionContainer {
                                Text(reasoning, Modifier.padding(start = 12.dp, end = 12.dp, bottom = 10.dp),
                                    fontSize = 12.sp, color = StarTokens.TextSecondary)
                            }
                        }
                    }
                }
            }
            if (content.isNotBlank()) StarSectionCard {
                SelectionContainer {
                    Box(Modifier.padding(horizontal = 14.dp, vertical = 11.dp)) { ChatMarkdown(content) }
                }
            }
        }
    }
}

@Composable
private fun ChatContextPill(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    height: androidx.compose.ui.unit.Dp = 34.dp
) {
    Surface(onClick = onClick, enabled = enabled, modifier = modifier.height(height),
        color = StarTokens.TintPurple.background, shape = RoundedCornerShape(50)) {
        Box(Modifier.padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
            Text(label, color = if (enabled) StarTokens.PrimaryDeep else StarTokens.TextMuted,
                fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun ChatIcon(icon: ImageVector, label: String, onClick: () -> Unit, enabled: Boolean = true, badge: Int = 0) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(44.dp)) {
        BadgedBox(badge = { if (badge > 0) Badge { Text(badge.toString()) } }) {
            Icon(icon, label, modifier = Modifier.size(19.dp),
                tint = if (enabled) StarTokens.TextSecondary else StarTokens.TextMuted)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SessionListSheet(
    sessions: List<com.starreader.app.data.local.AiSessionEntity>,
    onDismiss: () -> Unit,
    onSelect: (Long) -> Unit,
    onDelete: (Long) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.7f)
                .padding(horizontal = 18.dp)
        ) {
            Text("历史对话", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            HorizontalDivider()

            if (sessions.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "还没有历史对话",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(modifier = Modifier.weight(1f)) {
                    items(sessions, key = { it.id }) { session ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelect(session.id) }
                                .padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    session.title,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    SimpleDateFormat("M/d HH:mm", Locale.CHINA)
                                        .format(Date(session.updatedAt)),
                                    fontSize = 10.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(
                                onClick = { onDelete(session.id) },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(
                                    Icons.Filled.Close,
                                    contentDescription = "删除",
                                    modifier = Modifier.size(14.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun ChatToggle(label: String, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(checked = enabled, onCheckedChange = onChange)
    }
}

@Composable
private fun AttachmentStrip(items: List<ChatAttachment>, onPreview: (ChatAttachment) -> Unit,
                            onRemove: ((ChatAttachment) -> Unit)? = null) {
    if (items.isEmpty()) return
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items.forEach { item ->
            Box {
                if (item.type == ChatAttachment.Type.IMAGE) {
                    coil.compose.AsyncImage(File(item.localPath), item.displayName,
                        Modifier.size(56.dp).clip(RoundedCornerShape(10.dp)).clickable { onPreview(item) },
                        contentScale = androidx.compose.ui.layout.ContentScale.Crop)
                } else Surface(onClick = { onPreview(item) }, shape = RoundedCornerShape(16.dp),
                    color = StarTokens.TintPurple.background, border = BorderStroke(1.dp, StarTokens.CardBorder)) {
                    Row(Modifier.padding(start = 9.dp, end = if (onRemove == null) 9.dp else 28.dp, top = 9.dp, bottom = 9.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Filled.AttachFile, null, Modifier.size(16.dp), tint = StarTokens.PrimaryDeep)
                        val size = android.text.format.Formatter.formatShortFileSize(LocalContext.current, item.fileSizeBytes)
                        Text(item.displayName + " · " + size, Modifier.widthIn(max = 190.dp),
                            fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (onRemove != null) Surface(onClick = { onRemove(item) },
                    modifier = Modifier.align(Alignment.TopEnd), shape = CircleShape, color = StarTokens.CardBg) {
                    Icon(Icons.Filled.Close, "移除附件", Modifier.size(20.dp).padding(3.dp), tint = StarTokens.TextSecondary)
                }
            }
        }
    }
}
