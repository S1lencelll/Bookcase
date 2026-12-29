package com.starreader.app.ui.components

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.starreader.app.ui.theme.LocalStarDarkTheme
import com.starreader.app.ui.theme.StarIconTint
import com.starreader.app.ui.theme.StarTokens
import com.starreader.app.ui.theme.LocalBrand
import com.starreader.app.ui.theme.drawFourPointStar

/** Coordinates in the local 2 × 2 transparent sprite sheet. Callers choose by state, never by copy. */
internal enum class StarEmptyArt(val column: Int, val row: Int) {
    SHELF(0, 0), SEARCH(1, 0), MESSAGE(0, 1), OFFLINE(1, 1)
}

@Composable
private fun EmptyArtwork(art: StarEmptyArt, compact: Boolean, fallback: ImageVector) {
    val sheet = emptySprites()
    val side = when {
        compact -> 76.dp
        art == StarEmptyArt.SHELF -> 138.dp
        else -> 108.dp
    }
    Box(Modifier.size(side), contentAlignment = Alignment.Center) {
        if (sheet == null || sheet.width < 2 || sheet.height < 2) {
            Icon(fallback, null, Modifier.size(32.dp), tint = StarTokens.PrimaryDeep)
        } else Canvas(Modifier.matchParentSize()) {
            val width = sheet.width / 2
            val height = sheet.height / 2
            val edge = size.minDimension.toInt()
            if (edge > 0) drawImage(
                sheet, srcOffset = IntOffset(art.column * width, art.row * height),
                srcSize = IntSize(width, height),
                dstOffset = IntOffset((size.width.toInt() - edge) / 2, (size.height.toInt() - edge) / 2),
                dstSize = IntSize(edge, edge)
            )
        }
    }
}

@Composable
internal fun StarEmptyState(
    icon: ImageVector,
    title: String,
    detail: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    art: StarEmptyArt? = null,
    compact: Boolean = false
) {
    val colors = MaterialTheme.colorScheme
    val accent = StarTokens.PrimaryDeep
    Column(
        modifier.fillMaxWidth().padding(horizontal = if (compact) 10.dp else 16.dp, vertical = if (compact) 10.dp else 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (art != null) {
            EmptyArtwork(art, compact, icon)
            Spacer(Modifier.height(if (compact) 5.dp else 10.dp))
        } else Box(Modifier.size(124.dp, 72.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.size(58.dp).background(accent.copy(alpha = .1f), CircleShape))
            Canvas(Modifier.matchParentSize()) {
                rotate(-16f) {
                    drawOval(accent.copy(alpha = .28f),
                        topLeft = Offset(size.width * .12f, size.height * .27f),
                        size = Size(size.width * .76f, size.height * .46f),
                        style = Stroke(1.dp.toPx()))
                }
                drawFourPointStar(Offset(size.width * .84f, size.height * .25f), 6.dp.toPx(), accent)
                drawFourPointStar(Offset(size.width * .20f, size.height * .69f), 4.dp.toPx(), colors.secondary)
                drawCircle(accent.copy(alpha = .48f), 2.dp.toPx(), Offset(size.width * .24f, size.height * .2f))
            }
            Box(Modifier.size(42.dp).background(colors.surface, CircleShape),contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = accent, modifier = Modifier.size(23.dp))
            }
        }
        Text(title, style = if (art == StarEmptyArt.SHELF && !compact) MaterialTheme.typography.titleLarge
            else MaterialTheme.typography.titleMedium, color = colors.onSurface,
            fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        Spacer(Modifier.height(5.dp))
        Text(detail, style = if (compact) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium,
            color = colors.onSurfaceVariant,
            textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 300.dp))
        if (onAction != null && actionLabel != null) {
            Spacer(Modifier.height(12.dp))
            FilledTonalButton(onClick = onAction) { Text(actionLabel) }
        }
    }
}

@Composable
fun StarSectionCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(StarTokens.CardRadius),
        color = StarTokens.CardBg,
        border = BorderStroke(StarTokens.BorderWidth, StarTokens.CardBorder),
        shadowElevation = StarTokens.CardElevation
    ) {
        Column(content = content)
    }
}

@Composable
fun StarSettingRow(
    icon: ImageVector,
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    tint: StarIconTint = StarTokens.TintPurple,
    enabled: Boolean = true,
    trailing: (@Composable () -> Unit)? = null
) {
    val dark = LocalStarDarkTheme.current
    val colors = MaterialTheme.colorScheme
    val foreground = colors.onSurface
    val secondary = colors.onSurfaceVariant
    val contentAlpha = if (enabled) 1f else 0.38f
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Row(
        modifier = modifier.fillMaxWidth()
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = StarTokens.RowHorizontalPadding, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier.size(StarTokens.RowIconSize)
                .clip(RoundedCornerShape(StarTokens.RowIconRadius))
                .background(Brush.linearGradient(listOf(
                    lerp(tint.background, colors.surface, .28f), lerp(tint.background, tint.foreground, .08f)
                ))),
            contentAlignment = Alignment.Center
        ) {
            val iconColor = if (dark) lerp(tint.foreground, Color.White, 0.3f) else tint.foreground
            Icon(icon, contentDescription = null, modifier = Modifier.size(21.dp),
                tint = iconColor.copy(alpha = contentAlpha))
        }
        Spacer(Modifier.width(StarTokens.RowIconGap))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = StarTokens.RowTitleSize, fontWeight = FontWeight.Medium,
                color = foreground.copy(alpha = contentAlpha))
            if (!subtitle.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = secondary.copy(alpha = contentAlpha))
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(8.dp))
            trailing()
        }
        if (trailing == null) {
            Spacer(Modifier.width(8.dp))
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                modifier = Modifier.size(StarTokens.RowChevronSize)
                    .then(if (rtl) Modifier.scale(scaleX = -1f, scaleY = 1f) else Modifier),
                tint = secondary.copy(alpha = .72f * contentAlpha)
            )
        }
    }
}

@Composable
fun StarIndentedDivider(modifier: Modifier = Modifier) {
    HorizontalDivider(
        modifier = modifier.padding(start = StarTokens.DividerIndent, end = StarTokens.RowHorizontalPadding),
        thickness = StarTokens.DividerThickness,
        color = if (LocalStarDarkTheme.current) MaterialTheme.colorScheme.outlineVariant else StarTokens.DividerColor
    )
}

/** Keep four shortcuts on one row when they fit, and give large labels two columns
 * with the icon to their side. All items retain the full label for accessibility. */
@Composable
internal fun <T> StarQuickActions(
    items: List<T>, title: (T) -> String, onOpen: (T) -> Unit, icon: @Composable (T) -> Unit
) {
    if (items.isEmpty()) return
    BoxWithConstraints(Modifier.fillMaxWidth().padding(6.dp)) {
        val density = LocalDensity.current
        val labelWidth = with(density) { (items.maxOf { title(it).length } * 13).sp.toDp() }
        val compact = maxWidth / items.size < labelWidth + 14.dp
        val columns = if (compact) 2 else items.size
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            for (row in items.chunked(columns)) {
                Row(Modifier.fillMaxWidth()) {
                    for (item in row) {
                        val target = Modifier.weight(1f).clip(RoundedCornerShape(15.dp))
                            .clickable(role = Role.Button) { onOpen(item) }
                        if (compact) {
                            Row(target.heightIn(min = 56.dp).padding(horizontal = 4.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                icon(item)
                                Spacer(Modifier.width(7.dp))
                                Text(title(item), Modifier.weight(1f), style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.SemiBold)
                            }
                        } else {
                            Column(target.padding(vertical = 9.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                icon(item)
                                Spacer(Modifier.height(6.dp))
                                Text(title(item), style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center,
                                    color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                    if (row.size < columns) Spacer(Modifier.weight((columns - row.size).toFloat()))
                }
            }
        }
    }
}

/** The selection belongs to the caller. A pending selection may use an out-of-range index. */
@Composable
fun StarSegmentedPill(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    dark: Boolean = LocalStarDarkTheme.current
) {
    if (options.isEmpty()) return
    val colors = MaterialTheme.colorScheme
    val track = RoundedCornerShape(StarTokens.SegmentRadius)
    val thumb = RoundedCornerShape(StarTokens.SegmentRadius - 3.dp)
    BoxWithConstraints(
        modifier = modifier.fillMaxWidth()
            .clip(track)
            .background(if (dark || LocalBrand.current != null) colors.surfaceVariant else StarTokens.SegmentBg)
            .padding(3.dp)
    ) {
        val width = maxWidth / options.size
        val typeSize = if (options.size > 4) 12.sp else 13.sp
        val density = LocalDensity.current
        val wrap = with(density) { typeSize.toDp() * options.maxOf { it.length } + 8.dp > width }
        val height = with(density) {
            maxOf(StarTokens.SegmentHeight - 6.dp, 18.sp.toDp() * (if (wrap) 2 else 1) + 12.dp)
        }
        val offset = animateDpAsState(
            targetValue = width * selectedIndex.coerceIn(options.indices),
            animationSpec = spring(dampingRatio = 0.85f, stiffness = 500f),
            label = "StarSegmentedPill"
        )
        if (selectedIndex in options.indices) {
            Surface(
                modifier = Modifier.offset { androidx.compose.ui.unit.IntOffset(offset.value.roundToPx(), 0) }.width(width).height(height),
                shape = thumb,
                color = if (dark) lerp(colors.surface, colors.primary, .24f) else StarTokens.CardBg,
                border = BorderStroke(.8.dp, colors.primary.copy(alpha = if (dark) .24f else .09f)),
                shadowElevation = 1.dp
            ) {}
        }
        Row(Modifier.fillMaxWidth().height(height).selectableGroup()) {
            options.forEachIndexed { index, label ->
                val selected = index == selectedIndex
                Box(
                    Modifier.weight(1f).fillMaxHeight().clip(thumb).starHover(!selected)
                        .selectable(selected = selected, role = Role.Tab, onClick = { onSelect(index) }),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        modifier = Modifier.padding(horizontal = 3.dp),
                        fontSize = typeSize,
                        lineHeight = 18.sp,
                        textAlign = TextAlign.Center,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (selected) {
                            if (dark) colors.onSurface else StarTokens.PrimaryDeep
                        } else if (dark) colors.onSurfaceVariant else StarTokens.TextSecondary,
                        maxLines = if (wrap) 2 else 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
fun StarSafeTopBar(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = if (LocalStarDarkTheme.current) MaterialTheme.colorScheme.background else StarTokens.PageBg,
    contentColor: Color = if (LocalStarDarkTheme.current) MaterialTheme.colorScheme.onBackground else StarTokens.TextPrimary,
    titleAccessory: (@Composable () -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {}
) {
    Surface(modifier = modifier.fillMaxWidth(), color = containerColor, contentColor = contentColor) {
        Row(
            modifier = Modifier.fillMaxWidth().statusBarsPadding().heightIn(min = StarTokens.TopBarHeight)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack, modifier = Modifier.padding(2.dp).background(MaterialTheme.colorScheme.surface, CircleShape)) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
            }
            Column(
                modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge,
                    textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                titleAccessory?.invoke()
            }
            Row(Modifier.widthIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically, content = actions)
        }
    }
}
