@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.starreader.app.ui.profile

import com.starreader.app.ui.components.StarSectionCard
import com.starreader.app.ui.components.StarSettingRow
import com.starreader.app.ui.components.StarIndentedDivider
import com.starreader.app.ui.theme.StarTokens
import com.starreader.app.ui.theme.StarIconTint
import com.starreader.app.ui.components.StarEmptyState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.IconButton
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

internal data class ProfileOption(
    val icon: ImageVector,
    val title: String,
    val subtitle: String,
    val tint: StarIconTint,
    val onClick: () -> Unit
)

@Composable
internal fun ProfileDashboard(
    sections: List<Pair<String, List<ProfileOption>>>,
    backHandler: @Composable (Boolean, () -> Unit) -> Unit,
    userCard: @Composable () -> Unit, studio: @Composable () -> Unit, musicGame: @Composable () -> Unit,
    appearancePicker: @Composable () -> Unit, intro: @Composable () -> Unit
) {
    var finding by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    fun stopSearch() { finding = false; query = "" }
    backHandler(finding) { stopSearch() }
    val pageScroll = rememberScrollState()
    val resultScroll = rememberScrollState()
    LaunchedEffect(query) { if (finding) resultScroll.scrollTo(0) }
    Column(Modifier.fillMaxSize().background(StarTokens.PageBg).statusBarsPadding()
        .navigationBarsPadding().imePadding().padding(horizontal = 16.dp)) {
        if (finding) {
            val focus = remember { FocusRequester() }
            LaunchedEffect(Unit) { focus.requestFocus() }
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = query, onValueChange = { query = it }, singleLine = true,
                    leadingIcon = { Icon(Icons.Rounded.Search, null) },
                    trailingIcon = if (query.isEmpty()) null else { {
                        IconButton({ query = "" }) { Icon(Icons.Rounded.Close, "清空搜索") }
                    } },
                    placeholder = { Text("搜索设置", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.weight(1f).focusRequester(focus)
                )
                TextButton(onClick = { stopSearch() }) { Text("取消") }
            }
        }
        Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(if (finding) resultScroll else pageScroll)) {
            if (!finding) {
                ProfileTitle { finding=true }
                Spacer(Modifier.height(8.dp))
                userCard()
                Spacer(Modifier.height(12.dp))
                studio()
                Spacer(Modifier.height(16.dp))
                musicGame()
            }
            val term = query.trim()
            val appearance = "外观主题 跟随系统 星光浅色 深空暗夜".contains(term)
            val matches = sections.mapNotNull { (group, entries) ->
                val rows = entries.filter { group.contains(term, true) || it.title.contains(term, true) || it.subtitle.contains(term, true) }
                if (rows.isEmpty()) null else group to rows
            }
            if (appearance) {
                Spacer(Modifier.height(16.dp))
                GroupTitle("外观主题")
                appearancePicker()
            }
            val tour = "星阅介绍 产品介绍 宣传片 播放视频 新手入门 应用与关于".contains(term)
            if (matches.isEmpty() && !appearance && !tour) {
                StarEmptyState(Icons.Rounded.Search, "没有找到相关设置", "可以试试「备份」「听书」或「主题」。",
                    actionLabel = "查看全部设置", onAction = { query = "" })
            }
            matches.forEach { (group, rows) ->
                Spacer(Modifier.height(16.dp))
                GroupTitle(group)
                StarSectionCard {
                    rows.forEachIndexed { i, row ->
                        if (i > 0) StarIndentedDivider()
                        StarSettingRow(row.icon, row.title, row.onClick, subtitle = row.subtitle, tint = row.tint)
                    }
                }
            }
            if (tour) {
                Spacer(Modifier.height(12.dp))
                intro()
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
internal fun GroupTitle(text: String) {
    Row(
        modifier = Modifier.padding(bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(width = 3.dp, height = 12.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(StarTokens.AccentGradient)
        )
        Spacer(Modifier.width(7.dp))
        Text(
            text,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = StarTokens.PrimaryDeep
        )
    }
}
