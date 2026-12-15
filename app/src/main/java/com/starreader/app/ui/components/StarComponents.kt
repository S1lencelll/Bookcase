package com.starreader.app.ui.components

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.starreader.app.ui.theme.LocalStarDarkTheme
import com.starreader.app.ui.theme.StarIconTint
import com.starreader.app.ui.theme.StarTokens
import com.starreader.app.ui.theme.StarReaderTheme

@Composable
fun StarSectionCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val dark = LocalStarDarkTheme.current
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(StarTokens.CardRadius),
        color = if (dark) MaterialTheme.colorScheme.surface else StarTokens.CardBg,
        border = BorderStroke(StarTokens.BorderWidth,
            if (dark) MaterialTheme.colorScheme.outlineVariant else StarTokens.CardBorder),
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
    val foreground = if (dark) colors.onSurface else StarTokens.TextPrimary
    val secondary = if (dark) colors.onSurfaceVariant else StarTokens.TextSecondary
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
                .background(if (dark) tint.foreground.copy(alpha = 0.18f) else tint.background),
            contentAlignment = Alignment.Center
        ) {
            val iconColor = if (dark) lerp(tint.foreground, Color.White, 0.3f) else tint.foreground
            Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp),
                tint = iconColor.copy(alpha = contentAlpha))
        }
        Spacer(Modifier.width(StarTokens.RowIconGap))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = StarTokens.RowTitleSize, fontWeight = FontWeight.Medium,
                color = foreground.copy(alpha = contentAlpha))
            if (!subtitle.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(subtitle, fontSize = StarTokens.RowSubtitleSize, color = secondary.copy(alpha = contentAlpha),
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(8.dp))
            trailing()
        }
        Spacer(Modifier.width(8.dp))
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            modifier = Modifier.size(StarTokens.RowChevronSize)
                .then(if (rtl) Modifier.scale(scaleX = -1f, scaleY = 1f) else Modifier),
            tint = if (dark) secondary else StarTokens.ChevronColor
        )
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
        modifier = modifier.fillMaxWidth().height(StarTokens.SegmentHeight)
            .clip(track)
            .background(if (dark) colors.surfaceVariant else StarTokens.SegmentBg)
            .padding(3.dp)
    ) {
        val width = maxWidth / options.size
        val offset by animateDpAsState(
            targetValue = width * selectedIndex.coerceIn(options.indices),
            animationSpec = spring(dampingRatio = 0.85f, stiffness = 500f),
            label = "StarSegmentedPill"
        )
        if (selectedIndex in options.indices) {
            Surface(
                modifier = Modifier.offset(x = offset).width(width).fillMaxHeight(),
                shape = thumb,
                color = if (dark) colors.surfaceContainerHigh else StarTokens.CardBg,
                shadowElevation = 1.dp
            ) {}
        }
        Row(Modifier.fillMaxWidth().fillMaxHeight().selectableGroup()) {
            options.forEachIndexed { index, label ->
                val selected = index == selectedIndex
                Box(
                    Modifier.weight(1f).fillMaxHeight().clip(thumb)
                        .selectable(selected = selected, role = Role.Tab, onClick = { onSelect(index) }),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        modifier = Modifier.padding(horizontal = 6.dp),
                        fontSize = 13.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (selected) {
                            if (dark) colors.primary else StarTokens.PrimaryDeep
                        } else if (dark) colors.onSurfaceVariant else StarTokens.TextSecondary,
                        maxLines = 1,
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
            modifier = Modifier.fillMaxWidth().statusBarsPadding().height(StarTokens.TopBarHeight)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
            }
            Column(
                modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                titleAccessory?.invoke()
            }
            Row(Modifier.widthIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically, content = actions)
        }
    }
}

/** Applies the light palette and dark status icons for the lifetime of a light page. */
@Composable
fun StarLightPage(dark: Boolean = LocalStarDarkTheme.current, content: @Composable () -> Unit) {
    val view = LocalView.current
    DisposableEffect(view,dark) {
        val activity = generateSequence(view.context) { (it as? android.content.ContextWrapper)?.baseContext }
            .filterIsInstance<android.app.Activity>().firstOrNull()
        val controller = activity?.window?.let { androidx.core.view.WindowCompat.getInsetsController(it, view) }
        val previous = controller?.isAppearanceLightStatusBars
        controller?.isAppearanceLightStatusBars = !dark
        onDispose { if (previous != null) controller.isAppearanceLightStatusBars = previous }
    }
    StarReaderTheme(darkTheme = dark, content = content)
}
