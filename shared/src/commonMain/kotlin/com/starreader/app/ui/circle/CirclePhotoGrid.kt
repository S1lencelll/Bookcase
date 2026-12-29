package com.starreader.app.ui.circle

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.starreader.app.data.circle.PostPhoto
import com.starreader.app.ui.circle.CircleUiTokens as T

internal fun previewRatio(width: Int, height: Int) =
    if (width <= 0 || height <= 0) 1.5f else (width.toFloat() / height).coerceIn(.8f, 2.25f)

/** One image follows its aspect ratio. In a triptych the lead image spans both rows. */
@Composable
internal fun CirclePhotoGrid(
    photos: List<PostPhoto>, open: (Int) -> Unit,
    photo: @Composable (source: PostPhoto, reportSize: (Int, Int) -> Unit) -> Unit
) {
    if (photos.isEmpty()) return
    var ratio by rememberSaveable(photos.first().original) { mutableFloatStateOf(1.5f) }
    val single = photos.size == 1
    val gap = 4.dp

    @Composable fun tile(index: Int, frame: Modifier) {
        val source = photos[index]
        key(source.original) {
            Box(frame.clip(if (single) T.inner else RoundedCornerShape(4.dp)).background(T.inset)
                .clickable(role = Role.Button, onClickLabel = "查看原图") { open(index) }
                .semantics { contentDescription = "配图 ${index + 1}，共 ${photos.size} 张" }) {
                photo(source) { width, height -> if (single) ratio = previewRatio(width, height) }
            }
        }
    }

    if (single) {
        tile(0, Modifier.widthIn(max = 560.dp).fillMaxWidth().aspectRatio(ratio))
    } else {
        Row(Modifier.fillMaxWidth().aspectRatio(if (photos.size == 2) 1.72f else 1.48f).clip(T.inner),
            horizontalArrangement = Arrangement.spacedBy(gap)) {
            tile(0, Modifier.weight(if (photos.size == 2) 1.15f else 1.55f).fillMaxHeight())
            if (photos.size == 2) tile(1, Modifier.weight(1f).fillMaxHeight())
            else Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(gap)) {
                tile(1, Modifier.weight(1f).fillMaxWidth())
                tile(2, Modifier.weight(1f).fillMaxWidth())
            }
        }
    }
}
