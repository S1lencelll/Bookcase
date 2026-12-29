@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.starreader.app.ui.discover

import com.starreader.app.ui.components.StarSegmentedPill
import androidx.compose.material.icons.rounded.Newspaper
import androidx.compose.material.icons.rounded.LocalLibrary
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Source
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.rounded.AutoAwesome
import com.starreader.app.ui.circle.CircleUiTokens

@Composable
internal fun DiscoveryHeader(
    discoverTab: Int, enabledCount: Int, catalogCount: Int,
    select: (Int) -> Unit, onStarBeat: () -> Unit, onOpenDailyArt: () -> Unit, openNews: () -> Unit,
    manage: () -> Unit, addCatalog: () -> Unit, joined: Boolean = false, memberCount: Int = 0,
    members: @Composable () -> Unit = {}, circleActions: @Composable RowScope.() -> Unit = {}
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val scale = androidx.compose.ui.platform.LocalDensity.current.fontScale
        val compactHeader = maxWidth < 368.dp || scale > 1.1f || enabledCount > 999
        val scrollTools = maxWidth < (224f + 60f * scale).dp
        Column(Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                com.starreader.app.ui.components.StarTitle(when (discoverTab) {
                    2 -> "书圈"
                    1 -> "OPDS"
                    else -> "发现"
                }, compact = compactHeader)
                Spacer(Modifier.width(8.dp))
                val joinedCircle = discoverTab == 2 && joined
                if (joinedCircle) {
                    Box(Modifier.weight(1f)) {
                        members()
                    }
                } else if (!compactHeader || discoverTab !in listOf(0,3,4)) StarCountBadge(
                    when (discoverTab) {
                        0 -> "$enabledCount 源"
                        3 -> "$enabledCount 图源"
                        4 -> "番剧"
                        1 -> "${catalogCount} 库"
                        else -> if (joined && memberCount > 0) {
                            "${memberCount} 友"
                        } else "未登录"
                    }
                )
                if (!joinedCircle) Spacer(Modifier.weight(1f))
                Row(if (scrollTools && !joinedCircle) Modifier.horizontalScroll(rememberScrollState()) else Modifier,
                    verticalAlignment = Alignment.CenterVertically) {
                    if (discoverTab in listOf(0,3,4)) {
                        com.starreader.app.ui.starbeat.StarBeatShortcut(onStarBeat)
                        DailyArtButton(onOpenDailyArt, Modifier.size(42.dp))
                        IconButton(onClick = openNews, modifier = Modifier.size(42.dp)) {
                            Icon(Icons.Rounded.Newspaper, "资讯", tint = StarPalette.PrimaryDeep)
                        }
                    }
                    when (discoverTab) {
                        4 -> IconButton(onClick = { manage() }, modifier = Modifier.background(
                            StarPalette.SoftPurple, RoundedCornerShape(14.dp)).size(42.dp)) {
                            Icon(Icons.Rounded.Tune, "片源管理", tint = StarPalette.PrimaryDeep)
                        }
                        0, 3 -> {
                            if (discoverTab == 0) {
                                if (compactHeader) IconButton(onClick = { select(1) }, modifier = Modifier.size(42.dp)) {
                                    Icon(Icons.Rounded.LocalLibrary, "OPDS 书库", tint = StarPalette.PrimaryDeep)
                                } else TextButton(onClick={ select(1) }) { Text("OPDS", color = StarPalette.PrimaryDeep) }
                            }
                            Box(
                                modifier = Modifier
                                    .size(42.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(StarPalette.SoftPurple)
                                    .clickable { manage() },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Filled.Source,
                                    contentDescription = "书源管理",
                                    tint = StarPalette.PrimaryDeep,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        1 -> {
                            Row(
                                modifier = Modifier
                                    .heightIn(min = 42.dp)
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(StarPalette.Primary)
                                    .clickable { addCatalog() }
                                    .padding(start = 10.dp, end = 14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Filled.Add, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("添加书库", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                        else -> {
                            if (joined) {
                                circleActions()
                            } else {
                                Spacer(Modifier.size(40.dp))
                            }
                        }
                    }
                }
            }

            if (discoverTab == 1) androidx.compose.material3.TextButton(onClick={ select(0) }) { Text("‹  返回小说") }
            val sections = remember { listOf(0, 3, 4) }
            if (discoverTab in sections) {
                StarSegmentedPill(
                    options = listOf("小说", "漫画", "动漫"),
                    selectedIndex = sections.indexOf(discoverTab),
                    onSelect = { select(sections[it]) },
                    modifier = Modifier.padding(top = 4.dp).fillMaxWidth(),
                    dark = CircleUiTokens.dark
                )
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
internal fun DailyArtButton(onClick: () -> Unit, modifier: Modifier) {
    com.starreader.app.ui.components.StarAction(Icons.Rounded.AutoAwesome,"每日一图",modifier,onClick=onClick)
}
