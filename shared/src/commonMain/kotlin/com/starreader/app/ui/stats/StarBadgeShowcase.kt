package com.starreader.app.ui.stats

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
        label = "👑 星皇",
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

/**
 * 收藏级「星光勋章馆」：
 * - 顶部暗夜星空总览 Banner（总点亮数 + 总星级 Y/50 ★）
 * - 全部 / 已点亮 / 满级星皇 快捷筛选
 * - 2 列精致金属六边形勋章卡 + 5 星指示器 + 渐变进度条
 * - 点击弹出 5 阶星光晋升路线图 BottomSheet
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StarBadgeWallCard(badges: List<BadgeProgress>) {
    var selectedBadge by remember { mutableStateOf<BadgeProgress?>(null) }
    var filterTab by remember { mutableIntStateOf(0) } // 0=全部 1=已点亮 2=满级星皇

    val unlockedCount = badges.count { it.tier > 0 }
    val maxTierCount = badges.count { it.isMaxTier }
    val earnedStars = badges.sumOf { it.tier }
    val totalStars = badges.sumOf { it.maxTier }.coerceAtLeast(1)

    val displayed = remember(badges, filterTab) {
        when (filterTab) {
            1 -> badges.filter { it.tier > 0 }
            2 -> badges.filter { it.isMaxTier }
            else -> badges
        }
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
                        center = Offset(size.width * 0.88f, size.height * 0.28f),
                        radius = 8.dp.toPx(),
                        color = StarGold.copy(alpha = 0.65f)
                    )
                    drawFourPointStar(
                        center = Offset(size.width * 0.76f, size.height * 0.76f),
                        radius = 5.dp.toPx(),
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
                                text = "✦ 星光勋章馆",
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = "五阶长线典藏 · 伴读一年铸就满级星皇",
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
                                    text = "$earnedStars / $totalStars",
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
                            progress = { (earnedStars.toFloat() / totalStars.toFloat()).coerceIn(0f, 1f) },
                            modifier = Modifier
                                .weight(1f)
                                .height(5.dp)
                                .clip(RoundedCornerShape(3.dp)),
                            color = StarGold,
                            trackColor = Color.White.copy(alpha = 0.18f)
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = "已点亮 $unlockedCount/${badges.size}",
                            fontSize = 11.sp,
                            color = Color.White.copy(alpha = 0.85f)
                        )
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            // 2. 筛选小胶囊
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val tabs = listOf(
                    "全部 ${badges.size}",
                    "已点亮 $unlockedCount",
                    "满级星皇 $maxTierCount"
                )
                tabs.forEachIndexed { idx, label ->
                    val active = filterTab == idx
                    Surface(
                        onClick = { filterTab = idx },
                        shape = RoundedCornerShape(50),
                        color = if (active) StarTokens.PrimaryPurple else StarTokens.PageBg,
                        border = if (active) null else BorderStroke(0.8.dp, StarTokens.CardBorder)
                    ) {
                        Text(
                            text = label,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                            fontSize = 11.5.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (active) Color.White else StarTokens.TextSecondary
                        )
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            // 3. 2 列收藏级勋章网格
            if (displayed.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 26.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (filterTab == 2) "满级星皇需坚持陪伴一年，继续加油哦 ✨" else "还没有点亮的勋章，快去读一章吧 ✨",
                        fontSize = 12.5.sp,
                        color = StarTokens.TextMuted
                    )
                }
            } else {
                val rows = remember(displayed) { displayed.chunked(2) }
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    rows.forEach { pair ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            pair.forEach { badge ->
                                StarBadgeTile(
                                    badge = badge,
                                    onClick = { selectedBadge = badge },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            if (pair.size == 1) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
    }

    selectedBadge?.let { badge ->
        StarBadgeDetailSheet(
            badge = badge,
            onDismiss = { selectedBadge = null }
        )
    }
}

@Composable
private fun StarBadgeTile(
    badge: BadgeProgress,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val visual = tierVisualOf(badge.tier)
    val unlocked = badge.tier > 0
    val ratio = if (badge.isMaxTier) 1f
    else if (badge.nextTarget > 0L) (badge.value.toFloat() / badge.nextTarget.toFloat()).coerceIn(0f, 1f)
    else 0f

    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        color = if (badge.isMaxTier) StarTokens.BadgeGold else StarTokens.PageBg.copy(alpha = 0.65f),
        border = BorderStroke(
            width = if (badge.isMaxTier) 1.2.dp else 1.dp,
            color = visual.borderColor
        )
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // 立体六边形金属勋章
            StarMedalEmblem(
                badgeId = badge.def.id,
                tier = badge.tier,
                size = 58.dp
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = badge.def.name,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (unlocked) StarTokens.TextPrimary else StarTokens.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(4.dp))
            // 品级小铭牌
            Surface(
                shape = RoundedCornerShape(50),
                color = visual.badgeBg
            ) {
                Text(
                    text = visual.label,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = visual.badgeFg
                )
            }
            Spacer(Modifier.height(6.dp))
            // 5 颗星级指示点
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                repeat(badge.maxTier) { idx ->
                    val lit = idx < badge.tier
                    Icon(
                        imageVector = if (lit) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                        contentDescription = null,
                        tint = if (lit) {
                            if (badge.isMaxTier) StarGold else visual.accent
                        } else StarTokens.ChevronColor.copy(alpha = 0.6f),
                        modifier = Modifier.size(12.dp)
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = { ratio },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp)),
                color = if (unlocked) visual.accent else StarTokens.PrimaryPurple.copy(alpha = 0.45f),
                trackColor = StarTokens.CardBorder
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = if (badge.isMaxTier) {
                    "已满级 · ${badgeCount(badge.value)}${badge.def.unit}"
                } else {
                    "${badgeCount(badge.value)} / ${badgeCount(badge.nextTarget)} ${badge.def.unit}"
                },
                fontSize = 10.sp,
                color = StarTokens.TextMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Canvas 定制立体六边形金属勋章：
 * - 外圈光晕 / 虚线星环
 * - 双层倒角六边形金属底板 + 高光描边
 * - 满级星皇附带呼吸星光与四角星芒
 * - 中心为每枚勋章专属语义矢量图标
 */
@Composable
fun StarMedalEmblem(
    badgeId: String,
    tier: Int,
    size: Dp,
    modifier: Modifier = Modifier
) {
    val visual = tierVisualOf(tier)
    val unlocked = tier > 0
    val isMax = tier >= 5

    val pulse by if (isMax) {
        rememberInfiniteTransition(label = "medalPulse").animateFloat(
            initialValue = 0.55f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(1800, easing = LinearEasing), RepeatMode.Reverse),
            label = "glow"
        )
    } else {
        remember { mutableStateOf(0.8f) }
    }

    Box(
        modifier = modifier.size(size),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cx = this.size.width / 2f
            val cy = this.size.height / 2f
            val r = this.size.minDimension / 2f

            // 1. 满级星皇外层呼吸光晕 / 已解锁柔光外环
            if (isMax) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(StarGold.copy(alpha = 0.42f * pulse), Color.Transparent),
                        center = Offset(cx, cy),
                        radius = r
                    ),
                    radius = r,
                    center = Offset(cx, cy)
                )
            } else if (unlocked) {
                drawCircle(
                    color = visual.accent.copy(alpha = 0.18f),
                    radius = r * 0.96f,
                    center = Offset(cx, cy),
                    style = Stroke(width = 1.4.dp.toPx(), cap = StrokeCap.Round)
                )
            }

            // 2. 六边形金属主徽章底板
            val outerHex = hexagonPath(cx, cy, r * 0.86f)
            drawPath(
                path = outerHex,
                brush = Brush.linearGradient(
                    colors = visual.colors,
                    start = Offset(cx - r, cy - r),
                    end = Offset(cx + r, cy + r)
                )
            )

            // 3. 内圈高光描边（营造金属倒角质感）
            val innerHex = hexagonPath(cx, cy, r * 0.74f)
            drawPath(
                path = innerHex,
                color = if (unlocked) Color.White.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.30f),
                style = Stroke(width = 1.1.dp.toPx())
            )

            // 4. 满级星皇顶部点缀四角星芒
            if (isMax) {
                drawFourPointStar(
                    center = Offset(cx + r * 0.56f, cy - r * 0.58f),
                    radius = r * 0.22f * (0.85f + 0.15f * pulse),
                    color = StarGold
                )
            }
        }

        Icon(
            imageVector = if (unlocked) badgeIconFor(badgeId) else Icons.Rounded.Lock,
            contentDescription = null,
            tint = if (unlocked) Color.White else StarTokens.TextMuted.copy(alpha = 0.55f),
            modifier = Modifier.size(size * 0.42f)
        )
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
                size = 94.dp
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
                            "当前累计 ${badge.value} ${badge.def.unit}，感谢你一路星光相伴 ✨"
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
                                        fontSize = 10.sp,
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
