@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.starreader.app.ui.profile

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import com.starreader.app.ui.components.*
import com.starreader.app.ui.theme.*



/** Both hosts supply identity and reading stats. No platform store is accessed while drawing. */
@Composable
internal fun ReaderProfile(
    name:String,bio:String,summary:String?,joined:Boolean,books:Int,hours:String,streak:Int,
    edit:()->Unit,open:()->Unit,avatar:@Composable ()->Unit,owner:Boolean=false,footer:@Composable ColumnScope.()->Unit={}
) {
    NightCard(Modifier.fillMaxWidth(),stars=24, seed=66) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val density = LocalDensity.current
            val compact = maxWidth < 316.dp || density.fontScale > 1.2f
            val stackAction = maxWidth < 130.dp + with(density) { 20.sp.toDp() * 5 + 12.sp.toDp() * 6 }
            val about = if (joined) bio.ifBlank { "轻触编辑书圈名片" } else "和书友分享好书"
            val circleAction: @Composable () -> Unit = {
                Box(Modifier.clip(CircleShape).background(Color.White).clickable(onClick = open, role = Role.Button)
                    .heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
                    Text(if (joined) "进入书圈 ›" else "加入书圈 ›", color = StarTokens.PrimaryPurple,
                        style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                }
            }
            Column(Modifier.padding(if (compact) 14.dp else 18.dp)) {
                Row(Modifier.heightIn(min=66.dp), verticalAlignment=Alignment.CenterVertically){
                    Row(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = if (joined) "编辑书圈名片" else "加入书圈", onClick = edit),
                        verticalAlignment=Alignment.CenterVertically) {
                        // The adjacent nickname already identifies the reader. An image label would
                        // otherwise replace the entire card's text for VoiceOver after the photo loads.
                        Box(Modifier.size(60.dp).clearAndSetSemantics { }, contentAlignment = Alignment.Center) {
                            Box(Modifier.size(56.dp).clip(CircleShape).background(StarTokens.TintPurple.background)
                                .border(1.5.dp, Color.White.copy(.85f), CircleShape)) { avatar() }
                            if (joined && owner) OwnerCrown(Modifier.align(Alignment.TopEnd))
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(5.dp)){
                            Text(if(joined)name.ifBlank { "书友" } else "星阅",fontSize=20.sp,fontWeight=FontWeight.Bold,
                                color=Color.White,maxLines=1,overflow=TextOverflow.Ellipsis)
                            if (!compact) Text(about,
                                style=MaterialTheme.typography.bodySmall,color=Color.White.copy(.92f),maxLines=2,overflow=TextOverflow.Ellipsis)
                            if (!compact && joined && !summary.isNullOrBlank()) Text(summary, style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(.9f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    if (!stackAction) {
                        Spacer(Modifier.width(6.dp))
                        circleAction()
                    }
                }
                if (compact) {
                    Spacer(Modifier.height(8.dp))
                    Text(about, style = MaterialTheme.typography.bodySmall, color = Color.White,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (joined && !summary.isNullOrBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(summary, style = MaterialTheme.typography.labelSmall, color = Color.White.copy(.86f))
                    }
                }
                if (stackAction) {
                    Spacer(Modifier.height(10.dp))
                    circleAction()
                }
                Spacer(Modifier.height(14.dp))
                val panel = RoundedCornerShape(14.dp)
                Row(Modifier.fillMaxWidth().background(Color(0xFF211A3F).copy(.62f), panel)
                    .border(.8.dp, Color.White.copy(.16f), panel).padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    listOf("书架" to "$books 本", "阅读" to "${hours}h", "连续" to "$streak 天").forEachIndexed { index, (label, value) ->
                        if (index > 0) Spacer(Modifier.size(1.dp, 24.dp).background(Color.White.copy(.22f)))
                        Column(Modifier.weight(1f).padding(horizontal = 3.dp).semantics(mergeDescendants = true) {},
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(value, color = Color.White, fontWeight = FontWeight.SemiBold,
                                style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                            Text(label, color = Color.White.copy(.9f), style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
                footer()
            }
        }
    }
}

@Composable
internal fun OwnerCrown(modifier: Modifier = Modifier, disc: Boolean = true, gold: Color = Color(0xFFFFDA83)) {
    val shape = if (disc) modifier.size(22.dp).background(Color(0xFF403064), CircleShape).padding(3.dp) else modifier
    Canvas(shape) {
        val w = size.width
        val h = size.height
        val crown = androidx.compose.ui.graphics.Path().apply {
            moveTo(w * .05f, h * .28f)
            lineTo(w * .30f, h * .48f)
            lineTo(w * .50f, h * .12f)
            lineTo(w * .70f, h * .48f)
            lineTo(w * .95f, h * .28f)
            lineTo(w * .84f, h * .72f)
            lineTo(w * .16f, h * .72f)
            close()
        }
        drawPath(crown, gold)
        drawLine(gold, androidx.compose.ui.geometry.Offset(w * .2f, h * .86f),
            androidx.compose.ui.geometry.Offset(w * .8f, h * .86f), h * .09f)
    }
}

@Composable
internal fun ProfileTitle(search:()->Unit){
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val iconOnly = maxWidth < 85.dp + with(LocalDensity.current) { 28.sp.toDp() * 2 + 12.sp.toDp() * 5 }
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
            Canvas(Modifier.size(16.dp)) {
                drawFourPointStar(center, size.minDimension * .5f, StarGold)
            }
            Spacer(Modifier.width(7.dp))
            StarTitle("我的", Modifier.weight(1f))
            Surface(onClick = search, shape = CircleShape, color = StarTokens.CardBg, contentColor = StarTokens.PrimaryDeep,
                border = BorderStroke(StarTokens.BorderWidth, StarTokens.CardBorder)) {
                Row(Modifier.heightIn(min = 48.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Search, if (iconOnly) "搜索设置" else null, Modifier.size(if (iconOnly) 24.dp else 18.dp))
                    if (!iconOnly) {
                        Spacer(Modifier.width(6.dp))
                        Text("搜索设置", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
}

@Composable
internal fun LookPicker(mode:Int,select:(Int)->Unit){
    StarSegmentedPill(listOf("跟随系统","星光浅色","深空暗夜"),mode,select)
}
