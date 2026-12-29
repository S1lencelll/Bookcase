@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.starreader.app.ui.bookshelf

import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import com.starreader.app.ui.theme.StarTokens
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material3.pulltorefresh.*
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.starreader.app.ui.theme.StarGradient
import com.starreader.app.ui.theme.StarGradientHorizontal
import com.starreader.app.ui.theme.bookCoverPalette
import com.starreader.app.ui.theme.drawFourPointStar
import kotlin.math.abs
import kotlin.math.roundToLong

import com.starreader.app.data.model.ScanFile

/** 扫描结果：支持单选勾选与全选，按需导入本地 TXT / EPUB */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun <Id : Any> ScanResultSheet(
    files: List<ScanFile<Id>>,
    onDismiss: () -> Unit,
    onImportSelected: (List<ScanFile<Id>>) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedPaths by remember(files) { mutableStateOf(files.map { it.uri }.toSet()) }
    val allSelected = files.isNotEmpty() && selectedPaths.size == files.size

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "找到 ${files.size} 个书籍文件",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    onClick = {
                        selectedPaths = if (allSelected) emptySet()
                        else files.map { it.uri }.toSet()
                    }
                ) {
                    Text(if (allSelected) "取消全选" else "全选")
                }
            }
            Text(
                "仅扫描已选择的目录和子目录，可勾选需要导入的文件",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(10.dp))
            LazyColumn(modifier = Modifier.weight(1f, fill = false).heightIn(max = 320.dp)) {
                items(count = files.size, key = { files[it].uri }) { index ->
                    val file = files[index]
                    val checked = file.uri in selectedPaths
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (checked) StarTokens.PrimaryDeep.copy(alpha = .09f) else StarTokens.CardBg)
                            .toggleable(checked, role = Role.Checkbox) {
                                selectedPaths = if (checked) selectedPaths - file.uri
                                else selectedPaths + file.uri
                            }
                            .padding(vertical = 10.dp, horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CheckCircle,
                            contentDescription = null,
                            tint = if (checked) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.outline,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                file.name,
                                fontSize = 14.sp,
                                fontWeight = if (checked) FontWeight.Medium else FontWeight.Normal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                file.parent.ifBlank { "所选目录" },
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (file.size < 0) "大小未知" else formatSize(file.size),
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("取消")
                }
                val canImport = selectedPaths.isNotEmpty()
                Surface(
                    onClick = {
                        if (canImport) {
                            onImportSelected(files.filter { it.uri in selectedPaths })
                        }
                    },
                    enabled = canImport,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(50),
                    color = Color.Transparent
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (canImport) Modifier.background(StarTokens.AccentGradient, RoundedCornerShape(50))
                                else Modifier.background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(50))
                            )
                            .padding(vertical = 11.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            "导入所选（${selectedPaths.size}）",
                            color = if (canImport) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

internal fun formatSize(bytes: Long): String = when {
    bytes >= 1024L * 1024L -> {
        val tenths = (bytes.toDouble() / 104857.6).roundToLong()
        "${tenths / 10}.${tenths % 10} MB"
    }
    bytes >= 1024L -> "${(bytes / 1024.0).roundToLong()} KB"
    else -> "$bytes B"
}
