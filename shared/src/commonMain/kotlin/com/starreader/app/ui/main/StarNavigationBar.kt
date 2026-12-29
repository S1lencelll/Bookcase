package com.starreader.app.ui.main

import com.starreader.app.ui.components.starHover
import com.starreader.app.ui.components.StarIcons
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.border
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.starreader.app.ui.theme.LocalBrand

private data class TabItem(val label: String, val icon: StarIcons.Pairing)

private val tabs = listOf(
    TabItem("书架", StarIcons.shelf),
    TabItem("发现", StarIcons.discover),
    TabItem("书圈", StarIcons.circle),
    TabItem("阅历", StarIcons.stats),
    TabItem("我的", StarIcons.me)
)

/** Keep the skin's hue whenever possible. A white or black custom color can vanish on the pill. */
internal fun tabInk(color: Color, surface: Color, minimum: Float): Color {
    val base = surface.luminance() + .05f
    val end = if (base > .229f) Color.Black else Color.White
    var candidate = color
    repeat(16) {
        val value = candidate.luminance() + .05f
        if (maxOf(base, value) / minOf(base, value) >= minimum) return candidate
        candidate = lerp(candidate, end, .1f)
    }
    return end
}

internal data class StarTabVisual(val icon: ImageVector, val ink: Color, val pillColor: Color)

/** Keep the side rail and bottom navigation in sync, including custom theme contrast. */
@Composable
internal fun starTabVisual(
    index: Int, active: Boolean, activeText: Color = MaterialTheme.colorScheme.primary
): StarTabVisual {
    val colors = MaterialTheme.colorScheme
    val glint = if (LocalBrand.current == null) colors.tertiary else colors.secondary
    val pill = lerp(colors.primary, colors.secondary, .14f).copy(alpha = .14f)
    val text = if (active) activeText else colors.onSurfaceVariant
    val surface = colors.surface
    return remember(index, active, text, glint, pill, surface) {
        val fill = if (active) pill.compositeOver(surface) else surface
        val ink = tabInk(text, surface, 4.5f)
        val sparkle = if (active) glint else lerp(ink, glint, .72f)
        StarTabVisual(tabs[index].icon.vector(active, tabInk(ink, fill, 3f), tabInk(sparkle, fill, 3f)), ink, pill)
    }
}

@Composable
internal fun StarNavigationBar(
    selected: Int,
    onSelect: (Int) -> Unit,
    unread: Boolean = false,
    style: Int? = null,
    activeText: Color = MaterialTheme.colorScheme.primary,
    tabIcon: @Composable (Int, ImageVector, String) -> Unit = { _, icon, label ->
        Icon(icon, label, tint = Color.Unspecified)
    }
) {
    val colors = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    val reselect = LocalTabReselect.current
    Column {
        HorizontalDivider(color = colors.outlineVariant, thickness = .6.dp)
        Surface(modifier = Modifier.fillMaxWidth(), color=colors.surface, tonalElevation=0.dp) {
            Box(contentAlignment = Alignment.Center) {
                Row(
                    Modifier.widthIn(max = 720.dp).fillMaxWidth().windowInsetsPadding(NavigationBarDefaults.windowInsets)
                        .heightIn(min=72.dp).selectableGroup(),
                    horizontalArrangement=Arrangement.spacedBy(2.dp),
                    verticalAlignment=Alignment.CenterVertically
                ) {
                    tabs.forEachIndexed { index, tab ->
                        val active = selected == index
                        val showLabel = style != 1 && (style != 2 || active)
                        val description = if (index == 2 && unread) "书圈，有未读消息" else tab.label
                        Column(Modifier.weight(1f).testTag("star.tab.$index").clip(MaterialTheme.shapes.large).starHover()
                            .semantics { contentDescription = description }
                            .selectable(active, role=Role.Tab, onClick={
                                if (active && reselect != null) reselect.tap()
                                else {
                                    if (!active) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onSelect(index)
                                }
                            })
                            .heightIn(min=72.dp).padding(vertical=8.dp),
                            horizontalAlignment=Alignment.CenterHorizontally,
                            verticalArrangement=Arrangement.Center) {
                            val (icon, ink, pillColor) = starTabVisual(index, active, activeText)
                            val pill by animateDpAsState(
                                targetValue = if (active) 56.dp else 30.dp,
                                animationSpec = spring(dampingRatio = 0.68f, stiffness = 480f),
                                label = "Tab width"
                            )
                            val iconScale by animateFloatAsState(
                                targetValue = if (active) 1.10f else 0.96f,
                                animationSpec = spring(dampingRatio = 0.52f, stiffness = 460f),
                                label = "Tab scale"
                            )
                            val background by animateColorAsState(
                                if (active) pillColor else pillColor.copy(alpha = 0f), label = "Tab surface"
                            )
                            val ringColor by animateColorAsState(
                                if (active) colors.primary.copy(alpha = 0.22f) else Color.Transparent,
                                label = "Tab border"
                            )
                            Box(Modifier.width(pill).height(34.dp).clearAndSetSemantics { }
                                .background(background, CircleShape)
                                .border(0.7.dp, ringColor, CircleShape),
                                contentAlignment=Alignment.Center) {
                                Box(Modifier.graphicsLayer {
                                    scaleX = iconScale
                                    scaleY = iconScale
                                }) {
                                    BadgedBox(badge={ if (index == 2 && unread) Badge() }) {
                                        tabIcon(index, icon, description)
                                    }
                                }
                            }
                            if (showLabel) {
                                Spacer(Modifier.height(3.dp))
                                Text(tab.label, Modifier.clearAndSetSemantics { }, maxLines=1, fontWeight=if(active) FontWeight.SemiBold else FontWeight.Normal,
                                    style=MaterialTheme.typography.labelMedium, color=ink)
                            }
                        }
                    }
                }
            }
        }
    }
}
