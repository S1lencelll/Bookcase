package com.starreader.app.ui.starbeat

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Share
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalConfiguration
import coil.imageLoader
import coil.request.ImageRequest
import kotlin.math.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.starreader.app.data.circle.CircleDraft
import com.starreader.app.data.starbeat.*
import kotlinx.coroutines.*
import java.io.File

private fun Context.output(name: String) = File(File(cacheDir, "starbeat").apply { mkdirs() }, name)

private fun Context.uri(file: File): Uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)

private fun Context.share(uri: Uri, mime: String) {
    val intent = Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    startActivity(Intent.createChooser(intent, "分享星光音律"))
}

internal fun shareChart(ctx: Context, chart: Chart, base: String) {
    runCatching {
        val file = ctx.output("${chart.hash}.starbeat")
        file.writeText(chart.json().put("base", base).removePaths())
        ctx.share(ctx.uri(file), "application/octet-stream")
    }.onFailure { Toast.makeText(ctx, "无法分享谱面", Toast.LENGTH_SHORT).show() }
}

private fun org.json.JSONObject.removePaths(): String {
    remove("audio")
    remove("cover")
    return toString()
}


private class TimingPlot(private val bins: IntArray) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val max = bins.max().coerceAtLeast(1)
    private val dash = android.graphics.DashPathEffect(floatArrayOf(5f, 5f), 0f)

    fun draw(c: android.graphics.Canvas, w: Float, h: Float) {
        val step = w / bins.size
        for (i in bins.indices) {
            val height = (h - 5f) * bins[i] / max
            paint.color = when { i < bins.size / 2 -> Ice; i == bins.size / 2 -> Gold; else -> Color(0xffff779f) }.toArgb()
            c.drawRoundRect(step * (i + .14f), h - maxOf(2f, height), step * (i + .86f), h, 5f, 5f, paint)
        }
        paint.color = Gold.toArgb()
        paint.strokeWidth = maxOf(2f, w / 400)
        paint.pathEffect = dash
        c.drawLine(w / 2, 0f, w / 2, h, paint)
        paint.pathEffect = null
    }
}

private suspend fun poster(ctx: Context, song: Song, chart: Chart, cover: Uri?, r: BeatResult, rate: Float): Uri {
    val file = ctx.output("score-${chart.hash.take(16)}-${r.score}-$rate.png")
    val bmp = Bitmap.createBitmap(1080, 1560, Bitmap.Config.ARGB_8888)
    val artwork = cover?.let {
        val request = ImageRequest.Builder(ctx).data(it).size(1080, 600).allowHardware(false).build()
        ctx.imageLoader.execute(request).drawable
    }
    try {
        renderPoster(android.graphics.Canvas(bmp), song, chart, r, artwork, rate)
        file.outputStream().use { check(bmp.compress(Bitmap.CompressFormat.PNG, 100, it)) }
    } finally { bmp.recycle() }
    return ctx.uri(file)
}

internal fun renderPoster(c: android.graphics.Canvas, song: Song, chart: Chart, r: BeatResult, art: android.graphics.drawable.Drawable?, rate: Float = 1f) {
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    val accent = chart.tier.accent.toArgb()
    val muted = Muted.toArgb()
    val gold = Gold.toArgb()
    val clamp = Shader.TileMode.CLAMP
    val bold = android.graphics.Typeface.create("sans-serif-black", android.graphics.Typeface.NORMAL)
    val medium = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
    fun label(s: String, x: Int, y: Int, size: Int, color: Int, width: Int = 930, right: Boolean = false, heavy: Boolean = false) {
        p.color = color
        p.textAlign = if (right) Paint.Align.RIGHT else Paint.Align.LEFT
        p.typeface = if (heavy) bold else medium
        p.textSize = size.toFloat()
        val length = p.measureText(s)
        if (length > width) p.textSize *= width / length
        c.drawText(s, x.toFloat(), y.toFloat(), p)
    }
    p.shader = LinearGradient(0f, 0f, 840f, 1560f,
        intArrayOf(chart.tier.shade.toArgb(), 0xff1b1d42.toInt(), Night.toArgb()), null, clamp)
    c.drawPaint(p)
    p.shader = null
    c.save()
    val cut = android.graphics.Path().apply {
        moveTo(0f, 0f); lineTo(1080f, 0f); lineTo(1080f, 380f); lineTo(0f, 472f); close()
    }
    c.clipPath(cut)
    if (art != null && art.intrinsicWidth > 0 && art.intrinsicHeight > 0) {
        val scale = max(1080f / art.intrinsicWidth, 480f / art.intrinsicHeight)
        val dx = (art.intrinsicWidth * scale / 2).roundToInt()
        val dy = (art.intrinsicHeight * scale / 2).roundToInt()
        art.setBounds(540-dx, 240-dy, 540+dx, 240+dy)
        art.draw(c)
    } else {
        c.save()
        c.translate(466f, -130f)
        c.scale(1.7f, 1.7f)
        DawnJacket(accent).draw(c, .19f)
        c.restore()
        p.shader = LinearGradient(466f, 0f, 750f, 0f, Night.toArgb(), 0x000c0d21, clamp)
        c.drawRect(0f, 0f, 1080f, 480f, p)
    }
    p.shader = LinearGradient(100f, 400f, 960f, 0f,
        intArrayOf(0xff0c0d21.toInt(), 0xc013163c.toInt(), 0x44151243, 0x99151243.toInt()), null, clamp)
    c.drawPaint(p)
    p.shader = null
    c.restore()
    p.color = accent
    p.strokeWidth = 5f
    c.drawLine(0f, 472f, 1080f, 380f, p)
    label("✦   S T A R B E A T    /    星光音律" + if (rate != 1f) "    ·    $rate× 练习" else "", 70, 100, 34, accent)
    label(song.title, 70, 248, 78, -1, 890, heavy = true)
    label(song.artist, 70, 311, 36, -1, 880)
    label("${chart.badge}    /    ${chart.bpm} BPM    /    ${chart.notes.size} NOTES", 70, 379, 30, accent)
    c.save()
    c.translate(47f, 478f)
    c.scale(1.41f, 1.41f)
    RankArt(r.grade).draw(c, .79f)
    c.restore()
    label(if (r.ap) "ALL PERFECT" else if (r.fc) "FULL COMBO" else "FINAL SCORE", 390, 545, 35, gold)
    label(r.score.paddedScore(), 374, 696, 151, -1, 635, heavy = true)
    val mean = r.meanMs?.roundToInt()?.let(::signedMs) ?: "—"
    label("准度   %.2f%%".format(r.accuracy), 70, 827, 35, -1, 280)
    label("连击   ${r.maxCombo} / ${chart.maxCombo}", 394, 827, 35, -1, 305)
    label("偏移   $mean", 1005, 827, 35, -1, 280, right = true)
    p.color = 0x55131632
    c.drawRoundRect(56f, 878f, 1024f, 1457f, 42f, 42f, p)
    for (j in Judge.entries) {
        val y = 944 + j.ordinal * 58
        val count = r.counts[j.ordinal]
        val tint = JudgementColors[j.ordinal].toArgb()
        label(j.label, 97, y, 30, tint)
        p.color = 0x28ffffff
        c.drawRoundRect(315f, y-19f, 854f, y-6f, 7f, 7f, p)
        p.color = tint
        c.drawRoundRect(315f, y-19f, 315f + 539f * count / chart.notes.size, y-6f, 7f, 7f, p)
        label(count.toString(), 975, y, 32, -1, 110, right = true)
    }
    c.save()
    c.translate(95f, 1226f)
    TimingPlot(r.offsets).draw(c, 890f, 127f)
    c.restore()
    label("EARLY", 96, 1406, 27, Ice.toArgb())
    label("0 ms", 509, 1406, 27, gold)
    label("LATE", 982, 1406, 27, 0xffff779f.toInt(), right = true)
    label("STAR READER    /    4K", 72, 1521, 25, muted)
    label("✦", 1008, 1521, 39, accent, right = true)
}

@Composable
internal fun StarBeatResultScreen(song: Song, chart: Chart, cover: Uri?, result: BeatResult, best: Int?,
    cloud: StarBeatCloud?, room: RoomState?, casual: Boolean, draft: ((CircleDraft) -> Unit)?,
    back: () -> Unit, retry: () -> Unit, offset: Int, rate: Float = 1f, calibrate: (Int) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var sharing by remember { mutableStateOf(false) }
    fun share(circle: Boolean) {
        if (sharing) return
        sharing = true
        scope.launch {
            try {
                val uri = withContext(Dispatchers.IO) { poster(ctx, song, chart, cover, result, rate) }
                if (circle) draft?.invoke(CircleDraft("", "", "", "", "", artworkUri = uri.toString(),
                    initialText = (if (rate == 1f) "" else "$rate× 练习 · ") + "星光音律 · ${song.title}（${chart.name}）\n${result.grade}  ${result.score} 分  准度 " +
                        "%.2f%%".format(result.accuracy)))
                else ctx.share(uri, "image/png")
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { Toast.makeText(ctx, "海报分享失败", Toast.LENGTH_SHORT).show() }
            finally { sharing = false }
        }
    }
    val compact = LocalConfiguration.current.screenWidthDp < 365
    val accent = chart.tier.accent
    val inset = if (compact) 12.dp else 18.dp
    StarBeatBackdrop(cover, accent)
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))) {
        Column(Modifier.weight(1f).fillMaxWidth().statusBarsPadding().verticalScroll(rememberScrollState())
            .padding(horizontal = inset, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            ResultBanner(song, chart, cover, result, casual)
            if (rate != 1f) Text("$rate× 练习  ·  本局不计入个人最佳与排行榜", color = Gold, fontSize = 13.sp)
            ScoreReveal(result, best, compact)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Metric("准度", "%.2f%%".format(result.accuracy))
                Metric("最高连击", "${result.maxCombo} / ${chart.maxCombo}")
                Metric("平均偏移", result.meanMs?.roundToInt()?.let(::signedMs) ?: "—")
            }
            Analysis(result, chart.notes.size, offset, rate, calibrate)
            if (room != null) {
                Text(when (room.phase) { "results" -> "多人颁奖台"; "closed" -> "房间已断开"; else -> "等待其他玩家完成" }, color = Gold)
                room.players.forEachIndexed { index, p ->
                    Text("${index + 1}.  ${p.name}    ${p.score}   " + "%.2f%%".format(p.accuracy))
                }
            }
            Leaderboard(cloud, chart, result.takeUnless { casual || rate != 1f }, song)
        }
        Column(Modifier.fillMaxWidth().background(Color(0xf6171933)).navigationBarsPadding()) {
            HorizontalDivider(color = Edge)
            Row(Modifier.fillMaxWidth().padding(horizontal = inset, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FootIcon(Icons.AutoMirrored.Rounded.ArrowBack, "返回选歌", back)
                FootIcon(Icons.Rounded.Share, "分享海报", { share(false) }, !sharing)
                FootIcon(Icons.Rounded.Forum, "发书圈", { share(true) }, draft != null && !sharing)
                if (room == null) StarAction("再来一局", Icons.Rounded.Replay, accent, Modifier.weight(2.1f), retry)
            }
        }
    }
}

@Composable
private fun ResultBanner(song: Song, chart: Chart, cover: Uri?, result: BeatResult, casual: Boolean) {
    val shape = remember { GenericShape { size, _ ->
        moveTo(0f, 0f)
        lineTo(size.width, 0f)
        lineTo(size.width, size.height * .86f)
        lineTo(0f, size.height)
        close()
    } }
    val accent = chart.tier.accent
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).clip(shape).background(chart.tier.shade)) {
        if (cover != null) coil.compose.AsyncImage(cover, null, Modifier.matchParentSize(),
            contentScale = androidx.compose.ui.layout.ContentScale.Crop)
        else ProceduralCover(accent, Modifier.size(178.dp).align(Alignment.CenterEnd), true)
        Box(Modifier.matchParentSize().background(if (cover == null)
            Brush.horizontalGradient(0f to Night, .49f to Night, .78f to Night.copy(.29f), 1f to Night.copy(.12f))
            else Brush.horizontalGradient(listOf(Night, Night.copy(.76f), Night.copy(.22f)))))
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp, top = 17.dp, bottom = 28.dp)) {
            Text("STARBEAT    /    RESULT" + if (casual) "   ·   休闲" else "", color = accent,
                fontSize = 11.sp, letterSpacing = 2.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(11.dp))
            Text(song.title, fontWeight = FontWeight.Black, fontSize = 23.sp, lineHeight = 27.sp,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(song.artist, color = Color.White, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(9.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${chart.badge}  ·  ${chart.bpm} BPM", Modifier.background(accent, RoundedCornerShape(7.dp))
                    .padding(horizontal = 7.dp, vertical = 3.dp), color = Night, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                if (result.fc) Text(if (result.ap) "  ALL PERFECT" else "  FULL COMBO", color = Gold, fontSize = 12.sp,
                    fontWeight = FontWeight.Black)
            }
        }
    }
}

@Composable
private fun ScoreReveal(result: BeatResult, best: Int?, compact: Boolean) {
    val pop = remember { Animatable(1.35f) }
    val score = remember { Animatable(0f) }
    LaunchedEffect(result) {
        launch { pop.animateTo(1f, spring(.5f, 350f)) }
        score.animateTo(result.score.toFloat(), tween(700, easing = LinearOutSlowInEasing))
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        StarRankEmblem(result.grade, Modifier.size(if (compact) 92.dp else 112.dp).graphicsLayer {
            scaleX = pop.value
            scaleY = pop.value
        }, animated = true)
        Spacer(Modifier.width(if (compact) 12.dp else 22.dp))
        Column {
            Text("S C O R E", color = Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            Text(score.value.roundToInt().paddedScore(), fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Black,
                fontSize = if (compact) 36.sp else 40.sp, maxLines = 1)
            if (best != null) {
                val shine = cycle(1600)
                Text("✦ NEW RECORD   +$best", Modifier.graphicsLayer { alpha = .83f + .17f * cos(shine.value * 6.283f) },
                    color = Gold, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun RowScope.Metric(title: String, value: String) {
    Column(Modifier.weight(1f).background(Glass, RoundedCornerShape(14.dp)).padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, fontSize = 11.sp, color = Muted)
        Text(value, fontSize = if (value.length > 10) 12.sp else 15.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
private fun Analysis(result: BeatResult, total: Int, offset: Int, rate: Float, calibrate: (Int) -> Unit) {
    val plot = remember(result) { TimingPlot(result.offsets) }
    var applied by remember(result) { mutableStateOf(false) }
    val target = result.correctedOffset(offset, rate)
    Column(Modifier.fillMaxWidth().background(Glass, RoundedCornerShape(18.dp)).border(1.dp, Edge, RoundedCornerShape(18.dp))
        .padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Judge.entries.forEach { j ->
            val count = result.counts[j.ordinal]
            val color = JudgementColors[j.ordinal]
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("✦", color = color, fontSize = 14.sp)
                Text("  " + j.label, Modifier.width(99.dp), color = color, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                Box(Modifier.weight(1f).height(5.dp).background(Edge, CircleShape)) {
                    Box(Modifier.fillMaxWidth(count.toFloat() / total).fillMaxHeight().background(color, CircleShape))
                }
                Text(count.toString(), Modifier.width(48.dp), textAlign = androidx.compose.ui.text.style.TextAlign.End,
                    fontFamily = FontFamily.Monospace, fontSize = 13.sp)
            }
        }
        Spacer(Modifier.height(4.dp))
        Canvas(Modifier.fillMaxWidth().height(62.dp)) {
            plot.draw(drawContext.canvas.nativeCanvas, size.width, size.height)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("EARLY", color = Ice, fontSize = 11.sp)
            Text("0 ms", color = Gold, fontSize = 11.sp)
            Text("LATE", color = Color(0xffff779f), fontSize = 11.sp)
        }
        if (applied) Text("已调整至 ${signedMs(offset)}，下一局生效", color = Ice, fontSize = 13.sp)
        else if (target != null) {
            val mean = result.meanMs!!.roundToInt()
            Text("本局平均偏${if (mean > 0) "慢" else "快"} ${signedMs(mean)}，点此调整至 ${signedMs(target)}  ›",
                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Ice.copy(.1f))
                    .clickable { applied = true; calibrate(target) }.padding(10.dp), color = Ice, fontSize = 13.sp)
        }
    }
}

@Composable
private fun RowScope.FootIcon(icon: ImageVector, title: String, action: () -> Unit, enabled: Boolean = true) {
    Column(Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).clickable(enabled = enabled, onClick = action),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Icon(icon, title, Modifier.size(21.dp), tint = if (enabled) Color.White else Muted)
        Text(title, color = if (enabled) Color.White else Muted, fontSize = 11.sp, maxLines = 1,
            overflow = TextOverflow.Ellipsis)
    }
}
