package com.starreader.app.ui.bookshelf

import android.content.Intent
import android.content.SharedPreferences
import android.widget.Toast
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.starreader.app.ui.anime.*
import kotlinx.coroutines.*

@Composable
internal fun rememberShows(favoritesOnly: Boolean = false): List<Series> {
    val prefs = LocalContext.current.animePrefs()
    var revision by remember { mutableIntStateOf(0) }
    DisposableEffect(prefs) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == "history" || key?.startsWith("fav:") == true || key?.startsWith("seenAt:") == true) revision++
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return remember(revision, favoritesOnly) {
        (prefs.recentShows() + prefs.all.filterKeys { it.startsWith("fav:") }.values.mapNotNull {
            Series.decode(it as? String)
        }).distinctBy { it.id }.filter { !favoritesOnly || prefs.contains("fav:" + it.id) }
    }
}

@Composable
internal fun PulseCover() {
    val alpha by rememberInfiniteTransition(label="cover").animateFloat(.22f,.52f,
        infiniteRepeatable(tween(850),RepeatMode.Reverse),label="pulse")
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.primary.copy(alpha)))
}

@Composable
internal fun ShowTile(item: Series, banner: Boolean, grid: Boolean = false) {
    val context = LocalContext.current
    val prefs = context.animePrefs()
    val scope = rememberCoroutineScope()
    var busy by remember(item.id) { mutableStateOf(false) }
    val index = prefs.getInt("index:"+item.id,0)
    val duration = prefs.getLong("duration:"+item.id,0)
    val percent = if(duration>0) " · "+(prefs.getLong("pos:"+item.id,0)*100/duration).coerceIn(0,100)+"%" else ""
    val subtitle = if (busy) "加载中…" else (item.episodes.getOrNull(index)?.name ?: "查看番剧")+percent
    val open = Modifier.clickable(enabled=!busy) {
        scope.launch {
            busy=true
            try {
                val full=if(item.episodes.isEmpty()) withContext(Dispatchers.IO) { AnimeCatalog.details(item) } else item
                check(full.episodes.isNotEmpty())
                prefs.edit().putString("last",full.encode()).apply()
                context.startActivity(Intent(context,AnimePlayerActivity::class.java))
            } catch(e:CancellationException) { throw e }
            catch(_:Exception) { Toast.makeText(context,"分集加载失败，请到发现页重新选源",Toast.LENGTH_SHORT).show() }
            finally { busy=false }
        }
    }
    @Composable fun Cover(modifier:Modifier) {
        Box(modifier.clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
            Text(item.name.take(8), Modifier.align(Alignment.Center).padding(6.dp),
                maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall)
            AnimeCover(item, Modifier.fillMaxSize())
            if(!banner) BookFormatBadge("番剧",Modifier.align(Alignment.BottomEnd).padding(5.dp))
        }
    }
    @Composable fun Info(modifier:Modifier) {
        Column(modifier) {
            Text(item.name,maxLines=1,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.titleSmall)
            Text(subtitle,maxLines=1,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.bodySmall,
                color=MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if(grid) Column(open) {
        Cover(Modifier.fillMaxWidth().aspectRatio(.68f))
        Info(Modifier.padding(top=8.dp))
    } else Row(Modifier.fillMaxWidth().height(if(banner) 76.dp else 108.dp).clip(RoundedCornerShape(18.dp))
        .background(if(banner) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface)
        .then(open).padding(8.dp),verticalAlignment=Alignment.CenterVertically) {
        Cover(Modifier.fillMaxHeight().aspectRatio(.7f))
        Info(Modifier.weight(1f).padding(horizontal=12.dp))
        if(banner) Text("继续看  ▶",color=MaterialTheme.colorScheme.primary,fontSize=13.sp,modifier=Modifier.padding(end=8.dp))
    }
}
