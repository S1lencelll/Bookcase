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
    edit:()->Unit,open:()->Unit,avatar:@Composable ()->Unit,footer:@Composable ColumnScope.()->Unit={}
) {
    NightCard(Modifier.fillMaxWidth(),stars=42,seed=66) {
        Column(Modifier.padding(16.dp)){
            Row(Modifier.heightIn(min=66.dp), verticalAlignment=Alignment.CenterVertically){
                Row(Modifier.weight(1f).clickable(onClickLabel=if(joined) "编辑书圈名片" else null, onClick=edit),
                    verticalAlignment=Alignment.CenterVertically) {
                    // The adjacent nickname already identifies the reader. An image label would
                    // otherwise replace the entire card's text for VoiceOver after the photo loads.
                    if (joined) Box(Modifier.clearAndSetSemantics { }) { avatar() }
                    else Box(Modifier.size(56.dp).clip(RoundedCornerShape(16.dp)).background(StarTokens.AccentGradient),
                        contentAlignment=Alignment.Center) { Icon(Icons.AutoMirrored.Rounded.MenuBook,null,tint=Color.White) }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(5.dp)){
                        Text(if(joined)name else "星阅 ✨",fontSize=18.sp,fontWeight=FontWeight.Bold,
                            color=Color.White,maxLines=1,overflow=TextOverflow.Ellipsis)
                        Text(if(joined)bio.ifBlank{"轻触编辑书圈名片"} else "和书友分享好书",
                            style=MaterialTheme.typography.bodySmall,color=Color.White.copy(.88f),maxLines=1,overflow=TextOverflow.Ellipsis)
                        if(joined && !summary.isNullOrBlank())Text(summary,style=MaterialTheme.typography.labelSmall,color=Color.White.copy(.88f),maxLines=1,overflow=TextOverflow.Ellipsis)
                    }
                }
                Spacer(Modifier.width(6.dp))
                Text(if(joined)"去书圈 ›" else "加入书圈 ›",
                    Modifier.clip(CircleShape).background(Color.Black.copy(.25f)).clickable(onClick=open)
                        .padding(horizontal=12.dp,vertical=12.dp),
                    color=Color.White,style=MaterialTheme.typography.labelMedium,fontWeight=FontWeight.SemiBold)
            }
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                listOf("书架" to "$books 本","阅读" to "${hours}h","连续" to "$streak 天").forEach { (label,value)->
                    Column(Modifier.weight(1f).heightIn(min=60.dp).clip(RoundedCornerShape(14.dp)).background(Color.Black.copy(.22f)).padding(8.dp),
                        horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(3.dp, Alignment.CenterVertically)){
                        Text(value,color=Color.White,fontWeight=FontWeight.SemiBold,style=MaterialTheme.typography.titleSmall,maxLines=1)
                        Text(label,color=Color.White.copy(.88f),style=MaterialTheme.typography.labelSmall)
                    }
                }
            }
            footer()
        }
    }
}

@Composable
internal fun ProfileTitle(search:()->Unit){
    Row(Modifier.fillMaxWidth().heightIn(min=56.dp),verticalAlignment=Alignment.CenterVertically) {
        androidx.compose.foundation.Canvas(Modifier.size(16.dp)) {
            drawFourPointStar(center, size.minDimension * .5f, StarGold)
        }
        Spacer(Modifier.width(7.dp))
        StarTitle("我的",Modifier.weight(1f))
        Surface(onClick=search,shape=CircleShape,color=StarTokens.CardBg,contentColor=StarTokens.PrimaryDeep){
            Row(Modifier.heightIn(min=36.dp).padding(horizontal=12.dp),verticalAlignment=Alignment.CenterVertically){
                Icon(Icons.Rounded.Search,null,Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("搜索设置",style=MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable
internal fun LookPicker(mode:Int,select:(Int)->Unit){
    StarSegmentedPill(listOf("跟随系统","星光浅色","深空暗夜"),mode,select)
}
