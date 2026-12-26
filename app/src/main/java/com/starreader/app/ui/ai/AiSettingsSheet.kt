package com.starreader.app.ui.ai

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Science
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.starreader.app.data.prefs.AiProfile
import com.starreader.app.data.prefs.AiSettings
import com.starreader.app.ui.theme.AccentRed
import java.util.Locale

/**
 * AI 配置中心：多套 OpenAI 兼容配置的增删改、切换、连通性测试。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiSettingsSheet(
    viewModel: AiSettingsViewModel,
    onDismiss: () -> Unit
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.92f)
                .imePadding()
        ) {
            if (ui.inEditor) {
                ProfileEditor(viewModel = viewModel, ui = ui)
            } else {
                ProfileList(
                    settings = settings,
                    onCreate = viewModel::startCreate,
                    onEdit = viewModel::startEdit,
                    onActivate = viewModel::setActive
                )
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun ProfileList(
    settings: AiSettings,
    onCreate: () -> Unit,
    onEdit: (AiProfile) -> Unit,
    onActivate: (AiProfile) -> Unit
) {
    Column(modifier = Modifier.padding(horizontal = 20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Filled.Key,
                contentDescription = null,
                tint = AccentRed,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                "AI 配置",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.weight(1f))
            Text(
                "${settings.profiles.size} 套",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "支持任何 OpenAI 兼容接口（DeepSeek / OpenRouter / Gemini 兼容层 / 中转站）。",
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(12.dp))
        HorizontalDivider()

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
        ) {
            settings.profiles.forEach { profile ->
                val active = profile.id == settings.activeProfileId
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onEdit(profile) }
                        .padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(
                                if (active) AccentRed.copy(alpha = 0.14f)
                                else MaterialTheme.colorScheme.surfaceVariant
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        if (active) {
                            Icon(
                                Icons.Filled.Check,
                                contentDescription = null,
                                tint = AccentRed,
                                modifier = Modifier.size(17.dp)
                            )
                        } else {
                            Text("AI", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            profile.name,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            "${profile.modelId} · ${profile.normalizedBaseUrl}",
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (active) {
                        Text("使用中", fontSize = 11.sp, color = AccentRed)
                    } else {
                        TextButton(onClick = { onActivate(profile) }) { Text("切换", fontSize = 12.sp) }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
            }

            if (settings.profiles.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 40.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "还没有配置，先添加一套吧",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = onCreate, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("新建配置")
        }
    }
}

@Composable
private fun ProfileEditor(viewModel: AiSettingsViewModel, ui: AiSettingsUiState) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .verticalScroll(rememberScrollState())
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = viewModel::cancelEdit) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
            }
            Text(
                if (ui.isNew) "新建配置" else "编辑配置",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.weight(1f))
            if (!ui.isNew && ui.editing != null) {
                IconButton(onClick = { viewModel.delete(ui.editing) }) {
                    Icon(
                        Icons.Filled.DeleteOutline,
                        contentDescription = "删除",
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }
        }

        OutlinedTextField(
            value = ui.name,
            onValueChange = viewModel::updateName,
            label = { Text("配置名称") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = ui.baseUrl,
            onValueChange = viewModel::updateBaseUrl,
            label = { Text("接口地址 baseUrl") },
            placeholder = { Text("https://api.deepseek.com/v1") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(4.dp))
        Text(
            "末尾不必带 /，会自动拼 /chat/completions",
            fontSize = 10.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = ui.apiKey,
            onValueChange = viewModel::updateApiKey,
            label = { Text("API Key") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(10.dp))
        var showModelPicker by remember { mutableStateOf(false) }
        OutlinedTextField(
            value = ui.modelId,
            onValueChange = viewModel::updateModelId,
            label = { Text("模型 ID（填完 Key 后自动拉取）") },
            placeholder = { Text("deepseek-chat") },
            singleLine = true,
            trailingIcon = {
                if (ui.fetchingModels) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = AccentRed
                    )
                } else {
                    IconButton(onClick = { viewModel.fetchModels(silent = false) }) {
                        Icon(
                            Icons.Filled.Refresh,
                            contentDescription = "拉取模型列表",
                            tint = AccentRed
                        )
                    }
                }
            },
            modifier = Modifier.fillMaxWidth()
        )
        ui.modelFetchHint?.let { hint ->
            Spacer(Modifier.height(4.dp))
            Text(
                text = hint,
                fontSize = 11.sp,
                color = if (hint.startsWith("拉取模型失败")) MaterialTheme.colorScheme.error else AccentRed
            )
        }
        if (ui.availableModels.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LazyRow(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(ui.availableModels.take(12)) { model ->
                        val selected = model == ui.modelId
                        Surface(
                            onClick = { viewModel.updateModelId(model) },
                            shape = RoundedCornerShape(50),
                            color = if (selected) AccentRed else MaterialTheme.colorScheme.surfaceVariant
                        ) {
                            Text(
                                text = model,
                                fontSize = 11.sp,
                                color = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }
                }
                if (ui.availableModels.size > 6) {
                    TextButton(onClick = { showModelPicker = true }) {
                        Text("全部(${ui.availableModels.size})", fontSize = 11.sp)
                    }
                }
            }
        }
        if (showModelPicker) {
            var filter by remember { mutableStateOf("") }
            val filtered = remember(ui.availableModels, filter) {
                val q = filter.trim()
                if (q.isEmpty()) ui.availableModels
                else ui.availableModels.filter { it.contains(q, ignoreCase = true) }
            }
            AlertDialog(
                onDismissRequest = { showModelPicker = false },
                title = { Text("选择模型（共 ${ui.availableModels.size} 个）", fontSize = 16.sp) },
                text = {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        OutlinedTextField(
                            value = filter,
                            onValueChange = { filter = it },
                            placeholder = { Text("搜索模型名…", fontSize = 12.sp) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(8.dp))
                        LazyColumn(modifier = Modifier.heightIn(max = 280.dp)) {
                            items(filtered) { model ->
                                val selected = model == ui.modelId
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable {
                                            viewModel.updateModelId(model)
                                            showModelPicker = false
                                        }
                                        .padding(horizontal = 8.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = model,
                                        fontSize = 13.sp,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (selected) AccentRed else MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (selected) {
                                        Icon(
                                            Icons.Filled.Check,
                                            contentDescription = null,
                                            tint = AccentRed,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showModelPicker = false }) { Text("关闭") }
                }
            )
        }
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = ui.systemPrompt,
            onValueChange = viewModel::updateSystemPrompt,
            label = { Text("伴读人设 systemPrompt") },
            minLines = 3,
            maxLines = 6,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(10.dp))
        Text(
            "温度 ${String.format(Locale.US, "%.2f", ui.temperature)}（越高越发散）",
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Slider(
            value = ui.temperature,
            onValueChange = viewModel::updateTemperature,
            valueRange = 0f..1.5f
        )

        val testResult = ui.testResult
        if (testResult != null) {
            Spacer(Modifier.height(6.dp))
            Surface(
                color = if (testResult.startsWith("连接成功")) {
                    Color(0xFF2E7D32).copy(alpha = 0.10f)
                } else {
                    MaterialTheme.colorScheme.error.copy(alpha = 0.10f)
                },
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    testResult,
                    modifier = Modifier.padding(10.dp),
                    fontSize = 12.sp,
                    color = if (testResult.startsWith("连接成功")) Color(0xFF2E7D32)
                    else MaterialTheme.colorScheme.error
                )
            }
        }

        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(
                onClick = viewModel::test,
                enabled = !ui.testing,
                modifier = Modifier.weight(1f)
            ) {
                if (ui.testing) {
                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 1.5.dp)
                } else {
                    Icon(Icons.Filled.Science, contentDescription = null, modifier = Modifier.size(17.dp))
                }
                Spacer(Modifier.width(6.dp))
                Text("测试连接")
            }
            Surface(
                onClick = viewModel::save,
                shape = RoundedCornerShape(20.dp),
                color = AccentRed,
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("保存", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
        Spacer(Modifier.height(20.dp))
    }
}
