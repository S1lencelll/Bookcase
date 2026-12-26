package com.starreader.app.ui.reader

import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.imePadding
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.automirrored.filled.Rule
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.starreader.app.data.local.RegexRuleEntity
import com.starreader.app.data.repo.RebuildResult
import com.starreader.app.ui.theme.StarGradientHorizontal

/**
 * 分章规则管理面板：列表 → 编辑/预览 → 应用到本书。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RuleSheet(
    viewModel: RuleViewModel,
    onDismiss: () -> Unit,
    onRebuilt: (RebuildResult) -> Unit = {}
) {
    val rules by viewModel.rules.collectAsStateWithLifecycle()
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val context = LocalContext.current

    LaunchedEffect(state.message) {
        state.message?.let {
            Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
            viewModel.consumeMessage()
        }
    }

    LaunchedEffect(state.rebuiltResult) {
        state.rebuiltResult?.let { res ->
            onRebuilt(res)
            viewModel.consumeRebuilt()
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding().imePadding()
                .fillMaxHeight(0.9f)
        ) {
            if (state.inEditor) {
                RuleEditor(viewModel = viewModel, state = state)
            } else {
                RuleList(
                    rules = rules,
                    applyingRuleId = state.applyingRuleId,
                    onEdit = { viewModel.startEdit(it) },
                    onToggle = { rule, enabled -> viewModel.toggleEnabled(rule, enabled) },
                    onApplyEnabled = { viewModel.applyEnabledToBook() },
                    onCreate = { viewModel.startCreate() }
                )
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun RuleList(
    rules: List<RegexRuleEntity>,
    applyingRuleId: Long?,
    onEdit: (RegexRuleEntity) -> Unit,
    onToggle: (RegexRuleEntity, Boolean) -> Unit,
    onApplyEnabled: () -> Unit,
    onCreate: () -> Unit
) {
    Column(modifier = Modifier.padding(horizontal = 18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.AutoMirrored.Filled.Rule,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                "分章规则",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.weight(1f))
            Text(
                "${rules.count { it.isEnabled }} 条启用",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        LazyColumn(modifier = Modifier.weight(1f)) {
            item(key = "apply_rules") {
                Column(Modifier.fillMaxWidth()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "开启需要的规则后，点击下方按钮即可按新规则重新切分当前书籍目录。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(10.dp))
                    Surface(
                        onClick = onApplyEnabled,
                        enabled = applyingRuleId == null,
                        shape = RoundedCornerShape(12.dp),
                        color = Color.Transparent,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(StarGradientHorizontal, RoundedCornerShape(12.dp))
                                .padding(vertical = 11.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            if (applyingRuleId == -1L) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = Color.White
                                )
                            } else {
                                Text(
                                    "按当前启用规则重新分章",
                                    color = Color.White,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    HorizontalDivider()
                }
            }
            items(rules, key = { it.id }) { rule ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onEdit(rule) }
                        .padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                rule.name,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (rule.isBuiltIn) {
                                Spacer(Modifier.width(6.dp))
                                Surface(
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                                    shape = RoundedCornerShape(4.dp)
                                ) {
                                    Text(
                                        "内置",
                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                                        fontSize = 10.sp,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                            if (applyingRuleId == rule.id) {
                                Spacer(Modifier.width(8.dp))
                                CircularProgressIndicator(
                                    modifier = Modifier.size(12.dp),
                                    strokeWidth = 1.5.dp
                                )
                            }
                        }
                        Spacer(Modifier.height(3.dp))
                        Text(
                            rule.pattern,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Switch(
                        checked = rule.isEnabled,
                        onCheckedChange = { enabled -> onToggle(rule, enabled) }
                    )
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
            }
        }

        Spacer(Modifier.height(10.dp))
        OutlinedButton(onClick = onCreate, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("新增自定义规则")
        }
    }
}

@Composable
private fun RuleEditor(viewModel: RuleViewModel, state: RuleUiState) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp)
            .verticalScroll(rememberScrollState())
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { viewModel.cancelEdit() }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回规则列表")
            }
            Text(
                if (state.isNew) "新增规则" else "编辑规则",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.weight(1f))
            if (!state.isNew && state.editing?.isBuiltIn != true) {
                IconButton(onClick = { state.editing?.let(viewModel::delete) }) {
                    Icon(
                        Icons.Filled.DeleteOutline,
                        contentDescription = "删除规则",
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }
        }

        Spacer(Modifier.height(4.dp))
        OutlinedTextField(
            value = state.nameInput,
            onValueChange = viewModel::updateName,
            label = { Text("规则名称") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = state.patternInput,
            onValueChange = viewModel::updatePattern,
            label = { Text("正则表达式（逐行匹配）") },
            isError = state.validationError != null,
            minLines = 3,
            maxLines = 6,
            textStyle = MaterialTheme.typography.bodyMedium.copy(
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp
            ),
            modifier = Modifier.fillMaxWidth()
        )
        if (state.validationError != null) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = state.validationError,
                color = MaterialTheme.colorScheme.error,
                fontSize = 12.sp
            )
        }

        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = state.maxTitleInput,
                onValueChange = viewModel::updateMaxTitle,
                label = { Text("标题最大字数") },
                singleLine = true,
                modifier = Modifier.width(150.dp)
            )
            Spacer(Modifier.width(12.dp))
            Text(
                "超过该长度的行不会被当作章节标题",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(
                onClick = { viewModel.preview() },
                enabled = !state.previewing,
                modifier = Modifier.weight(1f)
            ) {
                if (state.previewing) {
                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 1.5.dp)
                } else {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                }
                Spacer(Modifier.width(6.dp))
                Text("预览前 300KB")
            }
            Surface(
                onClick = { viewModel.save() },
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("保存规则", color = Color.White, fontWeight = FontWeight.Medium)
                }
            }
        }

        val editingRule = state.editing
        if (editingRule != null && !state.isNew) {
            Spacer(Modifier.height(10.dp))
            OutlinedButton(
                onClick = { viewModel.applyToBook(editingRule) },
                enabled = state.applyingRuleId == null,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("应用到本书并重新分章")
            }
        }

        val preview = state.preview
        if (preview != null) {
            Spacer(Modifier.height(14.dp))
            HorizontalDivider()
            Spacer(Modifier.height(10.dp))
            Text(
                "预览结果",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(4.dp))
            if (preview.error != null) {
                Text(preview.error, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
            } else {
                Text(
                    "前 300KB 内匹配到 ${preview.matchCount} 章",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(6.dp))
                preview.titles.forEachIndexed { index, title ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 3.dp)
                    ) {
                        Text(
                            (index + 1).toString().padStart(2, ' '),
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.width(24.dp)
                        )
                        Text(title, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (preview.matchCount > preview.titles.size) {
                    Text(
                        "… 其余 ${preview.matchCount - preview.titles.size} 章未列出",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}
