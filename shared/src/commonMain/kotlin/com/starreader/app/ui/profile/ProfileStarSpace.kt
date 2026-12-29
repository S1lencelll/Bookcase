package com.starreader.app.ui.profile

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.remember
import com.starreader.app.ui.theme.starPressScale
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Collections
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import com.starreader.app.ui.theme.LocalStarDarkTheme
import com.starreader.app.ui.theme.StarIconTint
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.starreader.app.ui.components.StarSectionCard
import com.starreader.app.ui.starlight.Place
import com.starreader.app.ui.theme.StarTokens

private enum class SpaceLink(val title: String, val icon: ImageVector, val aliases: String = "") {
    HOME(Place.HOME.title, Place.HOME.icon, "星光伴读阁 专注 番茄钟 白噪音"),
    MUSIC(Place.MUSIC.title, Place.MUSIC.icon, "听歌 播放器"),
    FRIEND(Place.FRIEND.title, Place.FRIEND.icon, "伙伴"),
    THEME(Place.THEME.title, Place.THEME.icon, "皮肤 自定义配色"),
    BEAT("星光音律", Icons.Rounded.GraphicEq, "星光音游 StarBeat 节奏游戏"),
    WATCH("放映厅", Icons.Rounded.Movie, "星光放映室 一起看 动漫馆 番剧"),
    ART("每日一图", Icons.Rounded.Collections, "星光画册 壁纸 插画"),
    AI("AI 伴读", Icons.Rounded.Forum, "星光 AI 伴读对话 AI伴读 聊天 聊剧情 推荐好书 图片与文档");

    fun matches(term: String, watchTitle: String) = "星光空间".contains(term) ||
        (if (this == WATCH) watchTitle else title).contains(term, ignoreCase = true) || aliases.contains(term, ignoreCase = true)

    @Composable
    fun tint(): StarIconTint {
        val dark = LocalStarDarkTheme.current
        val pair = when (this) {
            HOME -> StarTokens.TintMint
            MUSIC -> StarTokens.TintPink
            FRIEND -> StarTokens.TintPurple
            THEME -> StarTokens.TintAmber
            BEAT -> StarIconTint(Color(0xFFE0F5FF), if (dark) Color(0xFF8ADCF9) else Color(0xFF11658C))
            WATCH -> StarTokens.TintBlue
            ART -> StarIconTint(Color(0xFFFFEBE2), if (dark) Color(0xFFFFB69B) else Color(0xFFAF4B29))
            AI -> StarTokens.TintIndigo
        }
        return if (dark) pair.copy(background = lerp(pair.foreground, Color(0xFFAAA6C4), .22f).copy(alpha = .18f))
            else pair
    }
}

internal fun hasStarSpaceResult(term: String, watchTitle: String) = SpaceLink.entries.any { it.matches(term, watchTitle) }

@Composable
internal fun ProfileStarSpace(
    visit: (Place) -> Unit,
    action: (String) -> Unit,
    onStarBeat: () -> Unit,
    onChat: () -> Unit,
    query: String = "",
    watchTitle: String = "放映厅"
) {
    val links = SpaceLink.entries.filter { it.matches(query, watchTitle) }
    if (links.isEmpty()) return
    GroupTitle("星光空间")
    StarSectionCard {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(6.dp)) {
            val columns = minOf(4, links.size)
            val available = maxWidth / columns - 8.dp
            val labelSize = with(LocalDensity.current) {
                (available.toSp().value / 4.1f).coerceIn(10.5f, 13f).sp
            }
            val dark = LocalStarDarkTheme.current
            Column {
                links.chunked(columns).forEachIndexed { index, row ->
                    if (index > 0) HorizontalDivider(Modifier.padding(horizontal = 12.dp),
                        color = StarTokens.DividerColor, thickness = StarTokens.DividerThickness)
                    Row(Modifier.fillMaxWidth()) {
                        row.forEach { link ->
                            val tint = link.tint()
                            val tileInteraction = remember { MutableInteractionSource() }
                            Column(
                                Modifier.weight(1f)
                                    .starPressScale(tileInteraction, pressedScale = 0.93f)
                                    .clip(RoundedCornerShape(15.dp))
                                    .clickable(
                                        interactionSource = tileInteraction,
                                        indication = LocalIndication.current,
                                        role = Role.Button
                                    ) {
                                    when (link) {
                                        SpaceLink.HOME -> visit(Place.HOME)
                                        SpaceLink.MUSIC -> visit(Place.MUSIC)
                                        SpaceLink.FRIEND -> visit(Place.FRIEND)
                                        SpaceLink.THEME -> visit(Place.THEME)
                                        SpaceLink.BEAT -> onStarBeat()
                                        SpaceLink.WATCH -> action("watch")
                                        SpaceLink.ART -> action("art")
                                        SpaceLink.AI -> onChat()
                                    }
                                }.padding(vertical = 10.dp, horizontal = 3.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                val tile = if (dark) Modifier.background(tint.background, RoundedCornerShape(15.dp))
                                    else Modifier.background(Brush.linearGradient(listOf(
                                        tint.background, lerp(tint.background, tint.foreground, .075f)
                                    )), RoundedCornerShape(15.dp))
                                Box(Modifier.size(42.dp).then(tile), contentAlignment = Alignment.Center) {
                                    Icon(link.icon, null, Modifier.size(24.dp), tint.foreground)
                                }
                                Text(if (link == SpaceLink.WATCH) watchTitle else link.title, color = StarTokens.TextPrimary,
                                    fontSize = labelSize, style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                            }
                        }
                        repeat(columns - row.size) { androidx.compose.foundation.layout.Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}
