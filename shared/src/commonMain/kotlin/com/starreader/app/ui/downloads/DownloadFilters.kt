@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.starreader.app.ui.downloads

import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun DownloadSearch(query: String, hint: String, change: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val shape = RoundedCornerShape(18.dp)
    Row(Modifier.fillMaxWidth().background(colors.surface, shape)
        .border(if (focused) 1.5.dp else .8.dp, if (focused) colors.primary else colors.outlineVariant, shape)
        .heightIn(min = 52.dp).padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.Search, null, Modifier.size(20.dp), tint = colors.onSurfaceVariant)
        BasicTextField(value = query, interactionSource = source, onValueChange = change, singleLine = true,
            textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.onSurface),
            cursorBrush = SolidColor(colors.primary),
            modifier = Modifier.weight(1f).semantics { contentDescription = hint }.padding(horizontal = 10.dp).padding(vertical = 12.dp),
            decorationBox = { field ->
                Box {
                    if (query.isEmpty()) Text(hint, style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    field()
                }
            })
        if (query.isNotEmpty()) IconButton(onClick = { change("") }) {
            Icon(Icons.Rounded.Cancel, "清空搜索", Modifier.size(18.dp), tint = colors.onSurfaceVariant)
        }
    }
}

@Composable
internal fun DownloadFilters(labels: List<String>, selected: Int, choose: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        labels.forEachIndexed { i, label ->
            FilterChip(selected = i == selected, onClick = { choose(i) }, shape = RoundedCornerShape(18.dp),
                border = if (i == selected) null else BorderStroke(.8.dp, MaterialTheme.colorScheme.outlineVariant),
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    selectedContainerColor = MaterialTheme.colorScheme.primary,
                    selectedLabelColor = MaterialTheme.colorScheme.onPrimary),
                label = { Text(label, maxLines = 1) })
        }
    }
}

@Composable
internal fun DownloadHint(text: String) {
    Column(Modifier.fillMaxWidth().padding(vertical = 28.dp, horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(Icons.Rounded.CloudQueue, null, Modifier.size(62.dp)
            .background(MaterialTheme.colorScheme.primary.copy(.09f), RoundedCornerShape(22.dp)).padding(14.dp),
            tint = MaterialTheme.colorScheme.primary)
        Text(text, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
