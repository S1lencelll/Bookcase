package com.starreader.app.ui.ai

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material3.AlertDialog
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.starreader.app.data.local.ReplaceRuleEntity
import com.starreader.app.data.repo.LibraryRepository
import com.starreader.app.data.repo.TextPurifyProcessor
import com.starreader.app.ui.theme.AccentRed
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class ReplaceRuleViewModel(private val repository: LibraryRepository) : ViewModel() {

    val rules: StateFlow<List<ReplaceRuleEntity>> = repository.observeReplaceRules()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun save(rule: ReplaceRuleEntity) {
        viewModelScope.launch { repository.saveReplaceRule(rule) }
    }

    fun delete(id: Long) {
        viewModelScope.launch { repository.deleteReplaceRule(id) }
    }

    fun toggle(rule: ReplaceRuleEntity, enabled: Boolean) {
        viewModelScope.launch { repository.setReplaceRuleEnabled(rule.id, enabled) }
    }
}

/**
 * 正文净化 / 译名统一规则管理。
 * 规则只在渲染前作用于内存文本，关闭即恢复原文。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReplaceRuleSheet(
    viewModel: ReplaceRuleViewModel,
    onDismiss: () -> Unit
) {
    val rules by viewModel.rules.collectAsStateWithLifecycle()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var editing by remember { mutableStateOf<ReplaceRuleEntity?>(null) }
    var showEditor by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var pattern by remember { mutableStateOf("") }
    var replacement by remember { mutableStateOf("") }
    var isRegex by remember { mutableStateOf(false) }
    var sample by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var preview by remember { mutableStateOf<String?>(null) }

    fun openEditor(rule: ReplaceRuleEntity?) {
        editing = rule
        name = rule?.name ?: ""
        pattern = rule?.pattern ?: ""
        replacement = rule?.replacement ?: ""
        isRegex = rule?.isRegex ?: false
        sample = ""
        error = null
        preview = null
        showEditor = true
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.88f)
                .padding(horizontal = 18.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Filled.AutoFixHigh,
                    contentDescription = null,
                    tint = AccentRed,
                    modifier = Modifier.size(19.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text("正文净化规则", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.width(8.dp))
                Text(
                    "${rules.count { it.isEnabled }} 条启用",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                "清除广告水印、统一译名；非破坏性，关闭即恢复原文",
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            HorizontalDivider()

            LazyColumn(modifier = Modifier.weight(1f)) {
                items(rules, key = { it.id }) { rule ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    rule.name.ifBlank { "未命名规则" },
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (rule.isRegex) {
                                    Spacer(Modifier.width(6.dp))
                                    Surface(
                                        color = AccentRed.copy(alpha = 0.12f),
                                        shape = RoundedCornerShape(4.dp)
                                    ) {
                                        Text(
                                            "正则",
                                            fontSize = 9.sp,
                                            color = AccentRed,
                                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                        )
                                    }
                                }
                            }
                            Text(
                                "${rule.pattern} → ${rule.replacement.ifBlank { "（删除）" }}",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = { viewModel.delete(rule.id) }, modifier = Modifier.size(30.dp)) {
                            Icon(
                                Icons.Filled.DeleteOutline,
                                contentDescription = "删除",
                                modifier = Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = rule.isEnabled,
                            onCheckedChange = { viewModel.toggle(rule, it) }
                        )
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
                }
            }

            if (rules.isEmpty()) {
                Text(
                    "还没有规则，点下面新增一条",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 24.dp)
                )
            }

            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = { openEditor(null) }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(8.dp))
                Text("新增净化规则")
            }
            Spacer(Modifier.height(20.dp))
        }
    }

    if (showEditor) {
        AlertDialog(
            onDismissRequest = { showEditor = false },
            title = { Text(if (editing == null) "新增规则" else "编辑规则") },
            text = {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("规则名称") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = pattern,
                        onValueChange = { pattern = it; error = null },
                        label = { Text("查找内容") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = replacement,
                        onValueChange = { replacement = it },
                        label = { Text("替换为（留空表示删除）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("使用正则表达式", fontSize = 12.sp, modifier = Modifier.weight(1f))
                        Switch(checked = isRegex, onCheckedChange = { isRegex = it })
                    }
                    Spacer(Modifier.height(4.dp))
                    OutlinedTextField(
                        value = sample,
                        onValueChange = { sample = it; preview = null },
                        label = { Text("测试样本文本") },
                        minLines = 2,
                        maxLines = 3,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(6.dp))
                    TextButton(
                        onClick = {
                            val err = TextPurifyProcessor.validatePattern(pattern, isRegex)
                            error = err
                            if (err == null) {
                                preview = TextPurifyProcessor.testPreview(
                                    sample, pattern, replacement, isRegex
                                )
                            }
                        },
                        enabled = pattern.isNotBlank()
                    ) { Text("测试一下", fontSize = 12.sp) }

                    error?.let {
                        Text(it, color = MaterialTheme.colorScheme.error, fontSize = 11.sp)
                    }
                    preview?.let {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                "替换后：$it",
                                fontSize = 11.sp,
                                modifier = Modifier.padding(8.dp),
                                maxLines = 4,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val err = TextPurifyProcessor.validatePattern(pattern, isRegex)
                        if (err != null) {
                            error = err
                            return@TextButton
                        }
                        val base = editing
                        viewModel.save(
                            ReplaceRuleEntity(
                                id = base?.id ?: 0L,
                                name = name.ifBlank { "未命名规则" },
                                pattern = pattern,
                                replacement = replacement,
                                isRegex = isRegex,
                                scopeBookId = base?.scopeBookId,
                                isEnabled = base?.isEnabled ?: true,
                                sortOrder = base?.sortOrder ?: 0
                            )
                        )
                        showEditor = false
                    }
                ) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { showEditor = false }) { Text("取消") }
            }
        )
    }
}
