@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.starreader.app.ui.bookshelf

import androidx.compose.foundation.border
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.starreader.app.ui.theme.StarTokens
import com.starreader.app.ui.theme.drawFourPointStar
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.starreader.app.data.model.ShelfBook
import androidx.compose.runtime.staticCompositionLocalOf

internal val LocalPickPhoto = staticCompositionLocalOf<@Composable ((String) -> Unit) -> () -> Unit> {
    error("缺少系统相册")
}
internal val LocalSavePhoto = staticCompositionLocalOf<suspend (String) -> String> {
    error("缺少分组封面存储")
}

private val tones = listOf(Color(0xFF7454D6), Color(0xFF346DC1), Color(0xFF128275),
    Color(0xFFAE641B), Color(0xFFC04077), Color(0xFF586181))
private val toneNames = listOf("星紫", "海蓝", "松绿", "琥珀", "蔷薇", "暮蓝")
private val symbols = listOf(Icons.Outlined.Folder, Icons.Filled.AutoAwesome, Icons.Filled.Favorite,
    Icons.Filled.NightsStay, Icons.Filled.Spa, Icons.Filled.Explore)
private val symbolNames = listOf("文件夹", "星光", "爱心", "月亮", "花朵", "探索")

internal fun ShelfLook.symbol() = symbols[icon]

@Composable
internal fun ShelfLook.accent(): Color = when {
    color == 0 -> StarTokens.PrimaryDeep
    MaterialTheme.colorScheme.surface.luminance() < .4f -> lerp(tones[color], Color.White, .42f)
    else -> tones[color]
}

@Composable
internal fun FolderArtwork(folder: FolderView<ShelfBook>, modifier: Modifier, compact: Boolean, preview: String?) {
    val look = folder.look
    val tone = tones[look.color]
    Box(modifier.background(Brush.linearGradient(listOf(lerp(tone, Color.Black, .57f), tone,
        lerp(tone, Color(0xFFFFC596), .56f)))).drawBehind {
        val light = Color.White.copy(alpha = .13f)
        drawCircle(light, size.width * .56f, Offset(size.width * .85f, size.height))
        drawCircle(light, size.width * .32f, Offset(size.width * .09f, 0f))
        drawFourPointStar(Offset(size.width * .25f, size.height * .31f), size.width * .05f, Color.White)
        drawFourPointStar(Offset(size.width * .76f, size.height * .24f), size.width * .08f, Color(0xFFFFE5AB))
        drawFourPointStar(Offset(size.width * .68f, size.height * .72f), size.width * .04f, Color.White)
    }) {
        Icon(look.symbol(), null, Modifier.align(Alignment.Center).fillMaxSize(.4f), tint = Color.White)
        if (look.style == FolderStyle.LEAD) {
            folder.books.firstOrNull()?.let { MiniBookCover(it, Modifier.matchParentSize()) }
        } else if (look.style == FolderStyle.PHOTO) {
            LocalFolderPhoto.current(look.photo, preview, Modifier.matchParentSize())
        }
        if (!compact && look.style != FolderStyle.STARS) {
            Icon(look.symbol(), null, Modifier.align(Alignment.BottomEnd).padding(6.dp)
                .background(tone, CircleShape).padding(5.dp).size(14.dp), tint = Color.White)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FolderAppearance(folder: FolderView<ShelfBook>, onDismiss: () -> Unit, save: (ShelfLook) -> Unit) {
    val saveFile = LocalSavePhoto.current
    val scope = rememberCoroutineScope()
    var style by rememberSaveable { mutableStateOf(folder.look.style) }
    var tone by rememberSaveable { mutableIntStateOf(folder.look.color) }
    var icon by rememberSaveable { mutableIntStateOf(folder.look.icon) }
    var photo by rememberSaveable { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val pick = LocalPickPhoto.current { uri -> photo = uri; style = FolderStyle.PHOTO; failed = false }
    val look = ShelfLook(style, tone, icon, if (style == FolderStyle.PHOTO) folder.look.photo else "")
    val accent = look.accent()
    ModalBottomSheet(onDismissRequest = { if (!saving) onDismiss() }, containerColor = StarTokens.CardBg,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true,
            confirmValueChange = { !saving || it != SheetValue.Hidden })) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(start = 22.dp, end = 22.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("装扮分组", Modifier.weight(1f), fontSize = 20.sp, fontWeight = FontWeight.Bold)
                TextButton(enabled = !saving, onClick = {
                    style = FolderStyle.MOSAIC; tone = 0; icon = 0; photo = null; failed = false
                }) { Text("恢复默认") }
            }
            Row(Modifier.fillMaxWidth().background(accent.copy(alpha = .09f), RoundedCornerShape(20.dp))
                .padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Crossfade(look to photo, label = "封面预览") { (face, image) ->
                    FolderCover(folder.copy(look = face), Modifier.size(82.dp, 106.dp), false, image)
                }
                Column(Modifier.weight(1f).padding(start = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(look.symbol(), null, tint = accent)
                    Text(folder.name, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 2,
                        overflow = TextOverflow.Ellipsis)
                    Text("${folder.books.size} 本 · ${toneNames[tone]}", color = accent, fontSize = 12.sp)
                }
            }
            Text("封面样式", fontWeight = FontWeight.Medium)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FolderStyle.entries.forEach { choice ->
                    val selected = choice == style
                    Box(Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                        .background(accent.copy(alpha = if (selected) .15f else .05f))
                        .selectable(selected, enabled = !saving, role = Role.RadioButton) {
                            failed = false
                            if (choice == FolderStyle.PHOTO) pick()
                            else style = choice
                        }.heightIn(min = 44.dp), contentAlignment = Alignment.Center) {
                        Text(choice.label, color = if (selected) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 14.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal)
                    }
                }
            }
            Text("主题色", fontWeight = FontWeight.Medium)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                tones.forEachIndexed { i, color ->
                    Box(Modifier.weight(1f).height(48.dp).clip(CircleShape).semantics { contentDescription = toneNames[i] }
                        .selectable(i == tone, enabled = !saving, role = Role.RadioButton) { tone = i },
                        contentAlignment = Alignment.Center) {
                        Box(Modifier.size(36.dp).background(color, CircleShape)
                            .border(if (tone == i) 2.dp else .8.dp, if (tone == i) MaterialTheme.colorScheme.onSurface
                                else MaterialTheme.colorScheme.outlineVariant, CircleShape), contentAlignment = Alignment.Center) {
                            if (tone == i) Icon(Icons.Filled.Check, null, Modifier.size(20.dp), tint = Color.White)
                        }
                    }
                }
            }
            Text("分组图标", fontWeight = FontWeight.Medium)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                symbols.forEachIndexed { i, symbol ->
                    Icon(symbol, symbolNames[i], Modifier.weight(1f).height(48.dp).clip(RoundedCornerShape(12.dp))
                        .background(accent.copy(alpha = if (i == icon) .16f else .04f))
                        .then(if (i == icon) Modifier.border(1.dp, accent, RoundedCornerShape(12.dp)) else Modifier)
                        .selectable(i == icon, enabled = !saving, role = Role.RadioButton) { icon = i }
                        .padding(11.dp), tint = if (i == icon) accent else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (failed) Text("图片保存失败，请换一张图片或检查可用空间", color = MaterialTheme.colorScheme.error)
            Button(enabled = !saving, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), onClick = {
                val uri = photo
                if (uri == null || style != FolderStyle.PHOTO) save(look)
                else {
                    saving = true
                    scope.launch {
                        try {
                            save(look.copy(photo = saveFile(uri)))
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            failed = true
                        } finally { saving = false }
                    }
                }
            }) { Text(if (saving) "正在保存…" else "保存装扮") }
        }
    }
}
