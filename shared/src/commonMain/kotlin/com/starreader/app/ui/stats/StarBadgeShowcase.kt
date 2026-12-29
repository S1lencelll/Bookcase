package com.starreader.app.ui.stats

import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.draw.drawBehind
import com.starreader.app.ui.profile.OwnerCrown
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material.icons.rounded.RateReview
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.starreader.app.data.repo.BadgeCatalog
import com.starreader.app.data.repo.BadgeProgress
import com.starreader.app.ui.theme.StarGold
import com.starreader.app.ui.theme.StarTokens
import com.starreader.app.ui.theme.drawFourPointStar
import com.starreader.app.ui.theme.holoTilt
import com.starreader.app.ui.theme.starPressScale
import androidx.compose.foundation.interaction.MutableInteractionSource
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private data class TierVisual(
    val label: String,
    val colors: List<Color>,
    val accent: Color,
    val badgeBg: Color,
    val badgeFg: Color,
    val borderColor: Color
)

@Composable
private fun tierVisualOf(tier: Int): TierVisual = when (tier) {
    1 -> TierVisual(
        label = "青铜",
        colors = listOf(Color(0xFFD79A63), Color(0xFF9E5D2B)),
        accent = Color(0xFFB87333),
        badgeBg = Color(0xFFFFF3E6),
        badgeFg = Color(0xFF9E5D2B),
        borderColor = Color(0xFFEDD6BE)
    )
    2 -> TierVisual(
        label = "白银",
        colors = listOf(Color(0xFFC8D2E3), Color(0xFF7B879E)),
        accent = Color(0xFF7B879E),
        badgeBg = Color(0xFFF0F4FA),
        badgeFg = Color(0xFF56637A),
        borderColor = Color(0xFFD6DFED)
    )
    3 -> TierVisual(
        label = "黄金",
        colors = listOf(Color(0xFFFFDE7D), Color(0xFFE0A025)),
        accent = Color(0xFFD99616),
        badgeBg = Color(0xFFFFF8E1),
        badgeFg = Color(0xFFB87B0E),
        borderColor = Color(0xFFF5DF9D)
    )
    4 -> TierVisual(
        label = "星辉",
        colors = listOf(Color(0xFF9C7BFF), Color(0xFF6B4FE8), Color(0xFFEC79B8)),
        accent = StarTokens.PrimaryPurple,
        badgeBg = StarTokens.TintPurple.background,
        badgeFg = StarTokens.PrimaryDeep,
        borderColor = Color(0xFFD8CEFA)
    )
    5 -> TierVisual(
        label = "星皇",
        colors = listOf(Color(0xFFFFD86B), Color(0xFFFF7CB8), Color(0xFF7B61FF)),
        accent = Color(0xFFFFB74D),
        badgeBg = Color(0xFFFFF4DC),
        badgeFg = Color(0xFF9E5A00),
        borderColor = Color(0xFFF3C97A)
    )
    else -> TierVisual(
        label = "未解锁",
        colors = listOf(Color(0xFFE5E1F0), Color(0xFFD2CCE0)),
        accent = StarTokens.TextMuted,
        badgeBg = Color(0xFFF3F0FA),
        badgeFg = StarTokens.TextMuted,
        borderColor = StarTokens.CardBorder
    )
}

private fun badgeIconFor(id: String): ImageVector = when (id) {
    "streak" -> Icons.Rounded.LocalFireDepartment
    "listen" -> Icons.Rounded.Headphones
    "night" -> Icons.Rounded.NightsStay
    "morning" -> Icons.Rounded.WbSunny
    "daily_words" -> Icons.Rounded.Bolt
    "total_words" -> Icons.Rounded.AutoStories
    "finished" -> Icons.Rounded.EmojiEvents
    "notes" -> Icons.Rounded.EditNote
    "double_track" -> Icons.Rounded.GraphicEq
    "reviews" -> Icons.Rounded.RateReview
    else -> Icons.Rounded.AutoAwesome
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StarBadgeWallCard(badges: List<BadgeProgress>) {
    var selected by remember { mutableStateOf<BadgeProgress?>(null) }
    var filter by remember { mutableIntStateOf(0) }
    val unlocked = badges.count { it.tier > 0 }
    val masters = badges.count { it.isMaxTier }
    val earned = badges.sumOf { it.tier }
    val total = badges.sumOf { it.maxTier }.coerceAtLeast(1)
    val colors = MaterialTheme.colorScheme
    val card = StarTokens.CardBg
    val inset = lerp(card, colors.primary, .075f)
    val goldInk = if (com.starreader.app.ui.theme.LocalStarDarkTheme.current) StarGold else Color(0xFF835119)
    val displayed = when (filter) {
        1 -> badges.filter { it.tier > 0 }
        2 -> badges.filter { it.isMaxTier }
        else -> badges
    }
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = StarTokens.CardBg,
        border = BorderStroke(1.dp, StarTokens.CardBorder),
        shadowElevation = 0.8.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            // 1. 顶部深空星夜总览 Banner
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(StarTokens.HeroGradient)
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            ) {
                Canvas(modifier = Modifier.matchParentSize()) {
                    drawFourPointStar(
                        center = Offset(size.width - 11.dp.toPx(), 11.dp.toPx()),
                        radius = 5.dp.toPx(),
                        color = StarGold.copy(alpha = 0.65f)
                    )
                    drawFourPointStar(
                        center = Offset(size.width - 23.dp.toPx(), 7.dp.toPx()),
                        radius = 2.5.dp.toPx(),
                        color = Color.White.copy(alpha = 0.35f)
                    )
                    drawCircle(
                        color = Color(0xFFB86BFF).copy(alpha = 0.16f),
                        radius = size.height * 0.9f,
                        center = Offset(size.width * 0.92f, size.height * 0.15f)
                    )
                }
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "星光勋章馆",
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = "五阶典藏 · 伴读一年铸就星皇",
                                fontSize = 11.sp,
                                color = Color.White.copy(alpha = 0.74f)
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = Color.White.copy(alpha = 0.14f),
                            border = BorderStroke(0.8.dp, Color.White.copy(alpha = 0.25f))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Star,
                                    contentDescription = null,
                                    tint = StarGold,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = "$earned / $total",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        LinearProgressIndicator(
                            progress = { (earned.toFloat() / total.toFloat()).coerceIn(0f, 1f) },
                            modifier = Modifier
                                .weight(1f)
                                .height(5.dp)
                                .clip(RoundedCornerShape(3.dp)),
                            color = StarGold,
                            trackColor = Color.White.copy(alpha = 0.18f)
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = "已点亮 $unlocked/${badges.size}",
                            fontSize = 11.sp,
                            color = Color.White.copy(alpha = 0.85f)
                        )
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("全部 ${badges.size}", "已点亮 $unlocked", "星皇 $masters").forEachIndexed { i, text ->
                    val active = filter == i
                    Row(Modifier.heightIn(min = 40.dp).selectable(active, role = androidx.compose.ui.semantics.Role.Tab) { filter = i },
                        verticalAlignment = Alignment.CenterVertically) {
                        Row(Modifier.background(if (active) colors.primaryContainer else inset, RoundedCornerShape(50))
                            .padding(horizontal = 11.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (i == 2) OwnerCrown(Modifier.padding(end = 3.dp).size(14.dp), false, goldInk)
                            Text(text, fontSize = 12.sp, color = if (active) colors.onPrimaryContainer else colors.onSurfaceVariant)
                        }
                    }
                }
            }
            if (displayed.isEmpty()) Text(if (filter == 2) "还没有满级勋章" else "还没有点亮的勋章",
                fontSize = 13.sp, color = colors.onSurfaceVariant)
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                for (pair in displayed.chunked(2)) {
                    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                        pair.forEach { badge ->
                            val active = badge.tier > 0
                            val master = badge.isMaxTier
                            val progress = (badge.value.toFloat() / badge.nextTarget.coerceAtLeast(1L)).coerceIn(0f, 1f)
                            val shape = RoundedCornerShape(16.dp)
                            val detail = if (active) "${badge.tier} 星" else "未点亮，${badge.value} / ${badge.nextTarget}"
                            Surface(modifier = Modifier.weight(1f).fillMaxHeight().semantics { stateDescription = detail },
                                shape = shape, color = inset, onClick = { selected = badge },
                                border = if (master) BorderStroke(1.5.dp, StarGold) else null) {
                                Column(Modifier.drawBehind {
                                    if (master) drawRect(Brush.linearGradient(0f to Color.Transparent, .33f to Color.Transparent,
                                        .45f to Color(0x4CF984B9), .51f to Color(0x58FFDC85), .58f to Color(0x4273F3FF),
                                        .73f to Color.Transparent, start = Offset.Zero, end = Offset(size.width, size.height*1.24f)))
                                }.padding(horizontal = 5.dp, vertical = 13.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                    StarMedalEmblem(badge.def.id, badge.tier, 68.dp)
                                    Box(Modifier.height(25.dp), contentAlignment = Alignment.Center) {
                                        if (active) Row {
                                            repeat(badge.maxTier) { i ->
                                                Icon(Icons.Rounded.Star, null, Modifier.size(14.dp),
                                                    tint = if (i < badge.tier) Color(0xFFE5AD53) else colors.onSurface.copy(.16f))
                                            }
                                        } else {
                                            Box(Modifier.width(64.dp).height(4.dp).background(colors.onSurface.copy(.12f), RoundedCornerShape(50))) {
                                                Box(Modifier.fillMaxWidth(progress).height(4.dp).background(colors.onSurface.copy(.42f), RoundedCornerShape(50)))
                                            }
                                        }
                                    }
                                    Text(badge.def.name, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
                                        color = if (active) colors.onSurface else colors.onSurfaceVariant, maxLines = 2)
                                }
                            }
                        }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
    selected?.let { StarBadgeDetailSheet(it) { selected = null } }
}

@Composable
fun StarMedalEmblem(badgeId: String, tier: Int, size: Dp, modifier: Modifier = Modifier) {
    val visual = tierVisualOf(tier)
    val gold = tier >= 5 || (tier == 3)
    val base = when {
        tier <= 0 -> Color(0xFF525263)
        gold -> Color(0xFFE7B763)
        tier == 4 -> Color(0xFFABA5D2)
        else -> visual.colors.first()
    }
    val shine = lerp(base, Color.White, if (tier > 0) .72f else .23f)
    val shadow = lerp(base, Color.Black, .56f)
    val face = lerp(base, Color.Black, if (tier > 0) .17f else .42f)
    val symbol = if (tier == 0) Icons.Rounded.Lock else badgeIconFor(badgeId)
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val radius = this.size.minDimension * .46f
            val outer = hexagonPath(center.x, center.y, radius)
            val inner = hexagonPath(center.x, center.y, radius*.84f)
            val stroke = Stroke(radius * .13f, pathEffect = PathEffect.cornerPathEffect(radius * .16f))
            val goldTint = if (tier > 0) shine else base
            drawCircle(Brush.radialGradient(listOf(base.copy(.54f), Color.Transparent)), radius * 1.15f)
            drawPath(outer, Brush.linearGradient(listOf(shine, base, shadow)))
            drawPath(outer, Brush.linearGradient(listOf(shine, goldTint, face, goldTint, shadow)), style = stroke)
            drawPath(inner, Brush.linearGradient(listOf(base, face, shadow, face)))
            drawPath(inner, Brush.linearGradient(listOf(shadow, base, goldTint)), style = Stroke(radius * .045f))
            if (tier >= 5) drawFourPointStar(Offset(center.x + radius * .72f, center.y - radius * .61f),
                radius * .15f, Color.White)
        }
        for (i in 1 downTo 0) {
            val m = Modifier.offset(y = size * (.028f*i)).size(size * .45f)
            val color = if (i == 1) shadow else if (tier > 0) shine else lerp(base, Color.White, .25f)
            if (tier >= 5 && badgeId == "streak") OwnerCrown(m, false, color) else Icon(symbol, null, m, tint = color)
        }
    }
}

private fun hexagonPath(cx: Float, cy: Float, radius: Float): Path {
    return Path().apply {
        for (i in 0 until 6) {
            val angle = (60.0 * i - 90.0) * PI / 180.0
            val x = cx + (radius * cos(angle)).toFloat()
            val y = cy + (radius * sin(angle)).toFloat()
            if (i == 0) moveTo(x, y) else lineTo(x, y)
        }
        close()
    }
}

/**
 * 收藏级勋章详情弹窗：大号立体勋章 + 当前进度 + 完整 5 阶星光晋升路线图。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StarBadgeDetailSheet(
    badge: BadgeProgress,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val visual = tierVisualOf(badge.tier)
    val progress = if (badge.isMaxTier) 1f
    else if (badge.nextTarget > 0L) (badge.value.toFloat() / badge.nextTarget.toFloat()).coerceIn(0f, 1f)
    else 0f

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = StarTokens.PageBg,
        shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            StarMedalEmblem(
                badgeId = badge.def.id,
                tier = badge.tier,
                size = 94.dp,
                modifier = Modifier.holoTilt(
                    shape = CircleShape,
                    intensity = if (badge.isMaxTier) 0.36f else 0.24f,
                    goldAccent = badge.tier >= 3,
                    enabled = badge.tier > 0
                )
            )
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = badge.def.name,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                    color = StarTokens.TextPrimary
                )
                Spacer(Modifier.width(8.dp))
                Surface(shape = RoundedCornerShape(50), color = visual.badgeBg) {
                    Text(
                        text = visual.label,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = visual.badgeFg
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = badge.def.description,
                fontSize = 13.sp,
                color = StarTokens.TextSecondary
            )

            Spacer(Modifier.height(14.dp))

            // 当前进度概览卡
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = StarTokens.CardBg,
                border = BorderStroke(1.dp, StarTokens.CardBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (badge.isMaxTier) "已达成最高阶「星皇」" else "距离下一阶「${BadgeCatalog.tierNames.getOrElse(badge.tier) { "星皇" }}」",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = StarTokens.TextPrimary
                        )
                        Spacer(Modifier.weight(1f))
                        Text(
                            text = "${(progress * 100).toInt()}%",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = visual.accent
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(7.dp)
                            .clip(RoundedCornerShape(4.dp)),
                        color = if (badge.tier > 0) visual.accent else StarTokens.PrimaryPurple,
                        trackColor = StarTokens.SegmentBg
                    )
                    Spacer(Modifier.height(6.dp))
                    val remain = (badge.nextTarget - badge.value).coerceAtLeast(0L)
                    Text(
                        text = if (badge.isMaxTier) {
                            "当前累计 ${badge.value} ${badge.def.unit}，感谢你一路星光相伴"
                        } else {
                            "当前 ${badge.value} ${badge.def.unit} · 还差 $remain ${badge.def.unit} 晋级"
                        },
                        fontSize = 11.5.sp,
                        color = StarTokens.TextSecondary
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            // 完整 5 阶星光晋升路线图
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = StarTokens.CardBg,
                border = BorderStroke(1.dp, StarTokens.CardBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                    Text(
                        text = "五阶星光晋升路线",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = StarTokens.TextPrimary
                    )
                    Spacer(Modifier.height(8.dp))
                    badge.def.tiers.forEachIndexed { idx, threshold ->
                        val stepTier = idx + 1
                        val reached = badge.tier >= stepTier
                        val isNext = !badge.isMaxTier && stepTier == badge.tier + 1
                        val stepVis = tierVisualOf(stepTier)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    when {
                                        isNext -> StarTokens.TintPurple.background.copy(alpha = 0.6f)
                                        else -> Color.Transparent
                                    }
                                )
                                .padding(horizontal = 8.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(22.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (reached) Brush.linearGradient(stepVis.colors)
                                        else Brush.linearGradient(listOf(StarTokens.SegmentBg, StarTokens.SegmentBg))
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                if (reached) {
                                    Icon(
                                        imageVector = Icons.Rounded.CheckCircle,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(14.dp)
                                    )
                                } else {
                                    Text(
                                        text = "$stepTier",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = StarTokens.TextMuted
                                    )
                                }
                            }
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = stepVis.label,
                                fontSize = 13.sp,
                                fontWeight = if (reached || isNext) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (reached || isNext) StarTokens.TextPrimary else StarTokens.TextMuted
                            )
                            if (isNext) {
                                Spacer(Modifier.width(6.dp))
                                Surface(shape = RoundedCornerShape(6.dp), color = StarTokens.PrimaryPurple) {
                                    Text(
                                        text = "冲击中",
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                                        fontSize = 9.5.sp,
                                        color = Color.White
                                    )
                                }
                            }
                            Spacer(Modifier.weight(1f))
                            Text(
                                text = "${badgeCount(threshold)} ${badge.def.unit}",
                                fontSize = 12.5.sp,
                                fontWeight = if (reached) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (reached) stepVis.badgeFg else StarTokens.TextSecondary
                            )
                        }
                    }
                }
            }
        }
    }
}

internal fun badgeCount(count: Long): String {
    if (count < 10000L) return count.toString()
    val unit = if (count >= 100000000L) 100000000L else 10000L
    val tenths = count / (unit / 10) + if (count % (unit / 10) >= unit / 20) 1 else 0
    return "${tenths / 10}.${tenths % 10}" + if (unit == 10000L) "万" else "亿"
}
