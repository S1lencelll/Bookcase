package com.starreader.app.ui.starlight

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.starreader.app.ui.components.StarSegmentedPill
import com.starreader.app.ui.theme.StarTokens
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

internal enum class StarMascot(val title: String, val duty: String, val story: String) {
    DRAGON("银星白龙娘", "藏书阁守夜人", "她用银色的绳结记住每一次翻页。夜深时，她会替你把书签夹好，在窗前留一盏灯。"),
    CAT("星光猫娘", "星光唱片收藏家", "她把流星的声音收进唱片，喜欢在小屋里试奏新谱。听见熟悉的脚步，耳尖的星星就亮了。");

    val cat get() = this == CAT
    val atlas get() = if (cat) "@starlight_cat" else "@starlight_dragon"
}

@Composable
internal fun MascotChoice(selected: StarMascot, select: (StarMascot) -> Unit) {
    StarSegmentedPill(StarMascot.entries.map { it.title }, selected.ordinal, { select(StarMascot.entries[it]) })
}

@Composable
internal fun MascotProfile(initial: StarMascot, picture: @Composable (StarMascot) -> ImageBitmap?, close: () -> Unit) {
    var preview by remember(initial) { mutableStateOf(initial) }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(StarTokens.HeroGradient).safeDrawingPadding(), contentAlignment = Alignment.Center) {
            Column(Modifier.widthIn(max = 860.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("星阅  ·  角色图鉴", Modifier.weight(1f), color = Color.White,
                        style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    IconButton(close) { Icon(Icons.Rounded.Close, "关闭图鉴", tint = Color.White) }
                }
                MascotChoice(preview) { preview = it }
                Box(Modifier.fillMaxWidth().padding(vertical = 20.dp), contentAlignment = Alignment.Center) {
                    val sheet = key(preview) { picture(preview) }
                    if (sheet == null) CircularProgressIndicator(color = Color.White)
                    else Column(horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        MascotSprite(sheet, preview, 0, Modifier.size(172.dp), portrait = true)
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            repeat(4) { MascotSprite(sheet, preview, it, Modifier.size(44.dp), portrait = true) }
                        }
                    }
                }
                Text(preview.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = Color.White)
                Text("" + preview.duty, color = Color(0xFFFFD68E), style = MaterialTheme.typography.titleMedium)
                Text(preview.story, color = Color.White, style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

// Coordinates are in the artist's 1024 × 1536 master. Eye centres register each
// alternate expression to the same body, including the fringe above the lashes.
private class FaceLayout(
    val center: Int, val eyeY: Int, val portraitX: Int, val portraitY: IntArray, val radius: Int,
    val width: Int, val faceScale: Float
)
private val catLayout = FaceLayout(340, 222, 830, intArrayOf(0, 291, 717, 1142), 92, 644, .90f)
private val dragonLayout = FaceLayout(326, 192, 835, intArrayOf(0, 292, 716, 1146), 80, 684, .89f)

internal val RoomPeriod.ambient get() = when (this) {
    RoomPeriod.DAWN -> Color(0x14FFD6B8)
    RoomPeriod.DAY -> Color(0x0EC8E6FF)
    RoomPeriod.SUNSET -> Color(0x18FF9B7A)
    RoomPeriod.NIGHT -> Color(0x1A6C5CE7)
}

private fun DrawScope.paintActor(sheet: ImageBitmap, face: FaceLayout, mood: Int, light: ColorFilter?) {
    val ratio = sheet.width / 1024f
    fun part(x: Int, y: Int, w: Int, h: Int, left: Int, top: Int, width: Int, height: Int) {
        drawImage(sheet, srcOffset = IntOffset((x * ratio).roundToInt(), (y * ratio).roundToInt()),
            srcSize = IntSize((w * ratio).roundToInt(), (h * ratio).roundToInt()),
            dstOffset = IntOffset(left, top), dstSize = IntSize(width, height),
            filterQuality = FilterQuality.High, colorFilter = light)
    }
    part(0, 0, face.width, 1536, 0, 0, face.width, 1536)
    if (mood !in 1..3) return
    val r = face.radius
    val anchor = Offset(face.center.toFloat(), face.eyeY + 7f)
    val sample = (r / face.faceScale).roundToInt()
    val area = Rect(anchor, r.toFloat())
    // Only feather the outside of the painted detail. No simulated eyelid or gaze geometry.
    drawContext.canvas.saveLayer(area, Paint())
    try {
        part(face.portraitX - sample, face.portraitY[mood] + 8 - sample, sample * 2, sample * 2,
            face.center - r, face.eyeY + 7 - r, r * 2, r * 2)
        drawRect(Brush.radialGradient(0f to Color.White, .77f to Color.White, 1f to Color.Transparent,
            center = anchor, radius = r.toFloat()), area.topLeft, area.size, blendMode = BlendMode.DstIn)
    } finally {
        drawContext.canvas.restore()
    }
}

/** A single atlas supplies the body, local expressions and the round shelf portraits. */
@Composable
internal fun MascotSprite(sheet: ImageBitmap, mascot: StarMascot, mood: Int, modifier: Modifier,
                          portrait: Boolean = false, room: RoomPeriod? = null, animate: Boolean = false, halfBody: Boolean = false) {
    val light = remember(room) { room?.let { ColorFilter.tint(it.ambient, BlendMode.SrcAtop) } }
    val face = if (mascot.cat) catLayout else dragonLayout
    var blink by remember(mascot, mood, animate) { mutableStateOf(false) }
    LaunchedEffect(animate, mascot, mood) {
        if (!animate || portrait || mood == 1 || mood == 3) return@LaunchedEffect
        while (true) {
            delay(kotlin.random.Random.nextLong(3500, 5501))
            blink = true
            delay(110)
            blink = false
        }
    }
    val clipped = if (portrait) modifier.clip(CircleShape).background(StarTokens.TintPurple.background) else modifier
    Canvas(clipped.semantics { contentDescription = mascot.title }) {
        if (size.minDimension <= 0) return@Canvas
        val k = when {
            portrait -> size.minDimension / 368f
            // Leave room for the shoulders and limit magnification of the face on tall phones.
            halfBody -> minOf(size.height * 1.26f / 1536f, size.width * 1.25f / 684f)
            else -> minOf(size.width / 684f, size.height / 1536f)
        }
        val x = center.x - face.center * k
        val y = when {
            portrait -> center.y - (face.eyeY - 38) * k
            halfBody -> size.height * .315f - face.eyeY * k
            else -> (size.height - 1536f * k) * .5f
        }
        clipRect {
            translate(x, y) {
                scale(k, k, Offset.Zero) {
                    paintActor(sheet, face, if (blink) 1 else mood, light)
                }
            }
        }
    }
}
