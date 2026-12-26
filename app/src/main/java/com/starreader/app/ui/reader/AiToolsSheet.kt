package com.starreader.app.ui.reader

import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.ChangeCircle
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Language
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.starreader.app.ui.theme.AccentRed

/**
 * 阅读页 AI 工具面板：伴读、前情提要、人物卡、整章润色。
 * 所有 AI 任务的输入都来自「已读章节」，不会把未读内容发给模型。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiToolsSheet(
    chapterLabel: String,
    hasPolished: Boolean,
    showingPolished: Boolean,
    summary: String?,
    summaryLoading: Boolean,
    summaryError: String?,
    polishing: Boolean,
    polishProgress: Float,
    polishError: String?,
    onDismiss: () -> Unit,
    onAskAi: () -> Unit,
    onGenerateSummary: () -> Unit,
    onClearSummary: () -> Unit,
    onOpenCharacters: () -> Unit,
    onPolish: () -> Unit,
    onTogglePolishView: () -> Unit,
    onDismissPolishError: () -> Unit,
    isWebNovel: Boolean = false,
    ruleAnalyzing: Boolean = false,
    onAnalyzeRule: () -> Unit = {}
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
                .padding(horizontal = 20.dp)
                .navigationBarsPadding().imePadding()
                .verticalScroll(rememberScrollState())
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Filled.AutoAwesome,
                    contentDescription = null,
                    tint = AccentRed,
                    modifier = Modifier.size(19.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text("AI 工具", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.width(8.dp))
                Text(
                    chapterLabel,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                    maxLines = 1
                )
            }
            Text(
                "伴读默认读到当前段落，可在发送前预览原文范围",
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 3.dp, bottom = 8.dp)
            )
            HorizontalDivider()

            ToolRow(
                icon = Icons.Filled.AutoAwesome,
                title = "问 AI 伴读",
                subtitle = "精读本段、梳理人物关系与故事时间线",
                onClick = {
                    onDismiss()
                    onAskAi()
                }
            )
            ToolRow(
                icon = Icons.Filled.History,
                title = "30 秒前情提要",
                subtitle = "回顾最近读过的几章",
                trailing = if (summaryLoading) "生成中…" else null,
                onClick = onGenerateSummary
            )
            ToolRow(
                icon = Icons.Filled.Groups,
                title = "人物卡",
                subtitle = "查看人物概况、别名与关系图",
                onClick = {
                    onDismiss()
                    onOpenCharacters()
                }
            )
            ToolRow(
                icon = Icons.Filled.Bookmark,
                title = if (hasPolished) "查看润色状态" else "AI 精校润色本章",
                subtitle = if (hasPolished) "已在润色版与原文之间切换" else "修正机翻语病，不改剧情",
                onClick = if (hasPolished) onTogglePolishView else onPolish
            )

            if (isWebNovel) {
                ToolRow(
                    icon = Icons.Filled.Language,
                    title = "排版异常？让 AI 分析此站",
                    subtitle = "抓 DOM 骨架生成 CSS 选择器，存为书源规则",
                    trailing = if (ruleAnalyzing) "分析中…" else null,
                    onClick = onAnalyzeRule
                )
            }

            if (hasPolished) {
                Spacer(Modifier.height(6.dp))
                Surface(
                    color = AccentRed.copy(alpha = 0.10f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onTogglePolishView)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Filled.ChangeCircle,
                            contentDescription = null,
                            tint = AccentRed,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (showingPolished) "当前：润色版 · 点此切回原文" else "当前：原文 · 点此查看润色版",
                            fontSize = 12.sp,
                            color = AccentRed
                        )
                    }
                }
            }

            if (polishing) {
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        strokeWidth = 1.5.dp,
                        color = AccentRed
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "正在润色…${(polishProgress * 100).toInt()}%",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { polishProgress.coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(RoundedCornerShape(2.dp)),
                    color = AccentRed
                )
            }

            polishError?.let { message ->
                Spacer(Modifier.height(10.dp))
                Surface(
                    color = MaterialTheme.colorScheme.error.copy(alpha = 0.10f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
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
                        TextButton(onClick = onDismissPolishError) { Text("知道了", fontSize = 11.sp) }
                    }
                }
            }

            summaryError?.let { message ->
                Spacer(Modifier.height(10.dp))
                Surface(
                    color = MaterialTheme.colorScheme.error.copy(alpha = 0.10f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        message,
                        modifier = Modifier.padding(10.dp),
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }

            summary?.let { text ->
                Spacer(Modifier.height(12.dp))
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Filled.CloudSync,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp),
                                tint = AccentRed
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("前情提要", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                            Spacer(Modifier.weight(1f))
                            TextButton(onClick = onClearSummary) {
                                Text("收起", fontSize = 11.sp)
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = text,
                            fontSize = 13.sp,
                            lineHeight = 21.sp,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun ToolRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    trailing: String? = null,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(AccentRed.copy(alpha = 0.10f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = AccentRed, modifier = Modifier.size(16.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            Text(
                subtitle,
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (trailing != null) {
            Text(trailing, fontSize = 11.sp, color = AccentRed)
        } else {
            Text(
                "›",
                fontSize = 18.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
}
