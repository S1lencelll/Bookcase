@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.starreader.app.ui.starlight

import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import com.starreader.app.ui.theme.*
import kotlinx.coroutines.*
import kotlin.math.roundToInt
import androidx.compose.ui.window.Dialog
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.text.style.TextOverflow

@Composable
internal fun Panel(title:String,back:()->Unit,scroll:Boolean=true,content:@Composable ColumnScope.()->Unit) {
    StudioDialog(back) {
        Surface(Modifier.fillMaxSize(),color=MaterialTheme.colorScheme.background) {
            Box(Modifier.fillMaxSize().safeDrawingPadding().imePadding(),contentAlignment=Alignment.TopCenter) {
                Column(Modifier.widthIn(max=780.dp).fillMaxSize()) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 58.dp).padding(horizontal=6.dp),
                        verticalAlignment=Alignment.CenterVertically) {
                        ActionGlyph(Icons.AutoMirrored.Rounded.ArrowBack,"返回",click=back)
                        Text(title, Modifier.weight(1f).semantics { heading() }, fontWeight = FontWeight.Bold, fontSize = 21.sp, maxLines = 1,
                            overflow=TextOverflow.Ellipsis)
                    }
                    HorizontalDivider(color = StarTokens.DividerColor)
                    // Keep a bounded viewport for lazy lists. On simple pages the bottom spacing scrolls with the content.
                    val body = Modifier.fillMaxWidth().weight(1f)
                    val viewport = if(scroll) body.verticalScroll(rememberScrollState()) else body
                    Column(viewport.padding(start=16.dp, end=16.dp, top = 14.dp, bottom = if (scroll) 28.dp else 6.dp),
                        verticalArrangement=Arrangement.spacedBy(11.dp),content=content)
                }
            }
        }
    }
}
