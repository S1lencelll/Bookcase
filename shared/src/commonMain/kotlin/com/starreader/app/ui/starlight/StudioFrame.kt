@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.starreader.app.ui.starlight

import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.lazy.LazyRow
import com.starreader.app.ui.theme.*
import kotlinx.coroutines.*
import kotlin.math.roundToInt
import androidx.compose.foundation.lazy.items

@Composable
internal fun StudioFrame(page: Place, close: () -> Unit, actions: @Composable RowScope.() -> Unit = {},
                        body: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxSize(), color=MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
            Row(Modifier.fillMaxWidth().heightIn(min = 58.dp).padding(horizontal = 6.dp),verticalAlignment=Alignment.CenterVertically) {
                IconButton(onClick=close) { Icon(Icons.AutoMirrored.Rounded.ArrowBack,"返回") }
                Text(page.title, Modifier.weight(1f).semantics { heading() }, fontWeight = FontWeight.Bold, fontSize = 21.sp,
                    maxLines=1,overflow=TextOverflow.Ellipsis)
                actions()
            }
            HorizontalDivider(color = StarTokens.DividerColor)
            body()
        }
    }
}

@Composable
internal fun Tile(modifier: Modifier=Modifier, content: @Composable ColumnScope.() -> Unit) {
    val style=com.starreader.app.ui.theme.LocalSkin.current?.style
    val shape = RoundedCornerShape(StarTokens.CardRadius)
    Column(modifier.fillMaxWidth().then(if(style!=null) Modifier.graphicsLayer {
        shadowElevation=style.depth.dp.toPx();this.shape=shape
    } else Modifier).clip(shape).background(MaterialTheme.colorScheme.surface.copy((style?.glass ?: 100)/100f))
        .then(when {
            style == null -> Modifier.border(StarTokens.BorderWidth, StarTokens.CardBorder, shape)
            style.edge > 0 -> Modifier.border(style.edge.dp, MaterialTheme.colorScheme.primary.copy(.28f), shape)
            else -> Modifier
        })
        .padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp), content=content)
}

@Composable
internal fun Choices(names:List<String>,current:Int,pick:(Int)->Unit) {
    val c = MaterialTheme.colorScheme
    val list = androidx.compose.foundation.lazy.rememberLazyListState()
    LaunchedEffect(current) {
        if (current in names.indices && list.layoutInfo.visibleItemsInfo.none { it.index == current })
            list.scrollToItem(current)
    }
    LazyRow(state = list, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        items(names.size) { i ->
            val active = i == current
            FilterChip(active, { pick(i) },
                { Text(names[i], maxLines = 1, fontWeight = if (active) FontWeight.Bold else FontWeight.Medium) },
                shape = CircleShape,
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = c.surfaceVariant.copy(.65f), labelColor = c.onSurfaceVariant,
                    selectedContainerColor = c.primary, selectedLabelColor = c.onPrimary
                ), border = if (active) null else BorderStroke(StarTokens.BorderWidth, StarTokens.CardBorder))
        }
    }
}

@Composable
internal fun Option(title:String,on:Boolean,change:(Boolean)->Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).toggleable(on,role=androidx.compose.ui.semantics.Role.Switch,onValueChange=change)
        .heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically) {
        Text(title,Modifier.weight(1f).padding(end=10.dp))
        Switch(on,null)
    }
}

@Composable
internal fun Hint(text:String) {
    Text(text,color=MaterialTheme.colorScheme.onSurfaceVariant,fontSize = 13.sp, lineHeight = 20.sp)
}
