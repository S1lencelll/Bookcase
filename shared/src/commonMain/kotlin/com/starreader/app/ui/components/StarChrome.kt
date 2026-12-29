package com.starreader.app.ui.components

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import com.starreader.app.ui.theme.LocalStarDarkTheme
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import com.starreader.app.ui.theme.LocalBrand
import com.starreader.app.ui.theme.LocalCardTintOverride
import com.starreader.app.ui.theme.StarTokens
import com.starreader.app.ui.theme.Starfield
import com.starreader.app.ui.theme.drawFourPointStar
import com.starreader.app.ui.theme.holoTilt

/** Use the Android title metrics on every host. */
@Composable
internal fun StarTitle(text: String, modifier: Modifier = Modifier, compact: Boolean = false) {
    val c = MaterialTheme.colorScheme
    Row(modifier.semantics(mergeDescendants = true) { heading() },verticalAlignment=Alignment.CenterVertically) {
        Text(text,style=if (compact) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.headlineMedium,
            color=c.onBackground, fontWeight=FontWeight.Bold, maxLines=1,overflow=TextOverflow.Ellipsis,
            modifier=Modifier.weight(1f,fill=false))
    }
}

@Composable
internal fun StarAction(icon: ImageVector, label: String, modifier: Modifier = Modifier, enabled: Boolean = true,
                        onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Box(modifier.size(48.dp).clip(CircleShape).clickable(enabled=enabled, role=Role.Button,onClick=onClick),
        contentAlignment = Alignment.Center) {
        Icon(icon, label, tint=c.primary.copy(alpha=if (enabled) 1f else .38f), modifier=Modifier.size(24.dp))
    }
}

@Composable
internal fun StarCaption(text: String, modifier: Modifier = Modifier, action: (@Composable ()->Unit)? = null) {
    val c = MaterialTheme.colorScheme
    Row(modifier.fillMaxWidth().heightIn(min=32.dp),verticalAlignment=Alignment.CenterVertically) {
        Box(Modifier.size(3.dp,13.dp).background(Brush.verticalGradient(listOf(c.primary,c.secondary)),CircleShape))
        Spacer(Modifier.width(8.dp))
        Text(text,Modifier.weight(1f).semantics { heading() },color=c.onBackground,
            style=MaterialTheme.typography.titleSmall, fontWeight=FontWeight.SemiBold,maxLines=2,overflow=TextOverflow.Ellipsis)
        action?.invoke()
    }
}

/** Draw the highlight behind the content, leaving text on a solid high-contrast part of the sky. */
@Composable
internal fun NightCard(modifier: Modifier = Modifier, stars: Int = 34, seed: Int = 7,
                       content: @Composable BoxScope.() -> Unit) {
    val night = LocalStarDarkTheme.current
    val shape = RoundedCornerShape(StarTokens.CardRadius)
    val line = Color.White.copy(alpha = if (night) .25f else .16f)
    val tintOverride = LocalCardTintOverride.current?.takeIf { it.size >= 3 && LocalBrand.current == null }
    val heroBrush = if (tintOverride != null) {
        val c0 by animateColorAsState(tintOverride[0], tween(420), label = "hero0")
        val c1 by animateColorAsState(tintOverride[1], tween(420), label = "hero1")
        val c2 by animateColorAsState(tintOverride[2], tween(420), label = "hero2")
        Brush.linearGradient(listOf(c0, c1, c2))
    } else {
        StarTokens.HeroGradient
    }
    Box(
        modifier
            .holoTilt(shape, intensity = if (night) 0.22f else 0.16f)
            .background(heroBrush)
            .border(.85.dp, line, shape)
    ) {
        Spacer(Modifier.matchParentSize().drawWithCache {
            val p = Offset(size.width * .94f, size.height * .34f)
            val glow = Brush.radialGradient(listOf(Color(0x468C98FF), Color.Transparent), p,
                (size.width * .42f).coerceAtLeast(1f))
            val stroke = Stroke(.8.dp.toPx())
            val width = size.width * .90f
            val height = size.height * .52f
            onDrawBehind {
                if (night) drawRect(glow)
                rotate(-26f, p) {
                    repeat(2) { index ->
                        val pad = index * 15.dp.toPx()
                        drawOval(line, p - Offset(width / 2f + pad, height / 2f + pad),
                            Size(width + pad * 2f, height + pad * 2f), style = stroke)
                    }
                }
            }
        })
        Starfield(Modifier.matchParentSize(), starCount = if (night) stars else stars / 3,
            seed = seed, density = .76f, twinkle = false)
        CompositionLocalProvider(LocalContentColor provides Color.White) { content() }
    }
}

@Composable
internal fun InfoPill(label: String, modifier: Modifier = Modifier, live: Boolean = false) {
    val c = MaterialTheme.colorScheme
    Row(modifier.clip(CircleShape).background(c.primary.copy(alpha=.09f))
        .padding(horizontal=10.dp,vertical=5.dp),verticalAlignment=Alignment.CenterVertically) {
        if (live) {
            Box(Modifier.size(6.dp).background(c.primary,CircleShape))
            Spacer(Modifier.width(5.dp))
        }
        Text(label,style=MaterialTheme.typography.labelMedium,color=c.primary,
            maxLines=1,overflow=TextOverflow.Ellipsis,fontSize=12.sp)
    }
}
