package com.starreader.app.ui.anime

import android.content.Context
import android.os.SystemClock
import android.util.LruCache
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.ImageRequest
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit

/** Only repair saved, visible entries, using their own enabled providers. Never query for local files. */
private object SavedArtwork {
    private val slots = Semaphore(2)
    private val locks = Array(16) { Mutex() }
    private val recent = LruCache<String, Pair<Long, List<String>>>(100)
    private var loader: ImageLoader? = null
    private var preferMirrorUntil = 0L

    fun choices(urls: List<String>): List<String> {
        val mirrorFirst = SystemClock.elapsedRealtime() < preferMirrorUntil
        return urls.flatMap { url ->
            val alternate = AnimeArtwork.mirror(url)
            if (alternate == null) listOf(url)
            else if (mirrorFirst) listOf(alternate, url) else listOf(url, alternate)
        }.distinct()
    }

    fun succeeded(url: String) {
        if (url.startsWith("https://bgmimg.anibt.net/")) preferMirrorUntil = SystemClock.elapsedRealtime() + 300_000
    }

    fun loader(ctx: Context): ImageLoader = loader ?: ctx.applicationContext.imageLoader.newBuilder()
        .okHttpClient { RuleHttp.artworkClient }.build().also { loader = it }

    suspend fun recover(ctx: Context, item: Series): List<String> = withContext(Dispatchers.IO) {
        if (item.hits.isEmpty()) return@withContext emptyList()
        val prefs = ctx.animePrefs()
        if (!prefs.contains("seen:" + item.id) && !prefs.contains("fav:" + item.id)) return@withContext emptyList()
        val key = item.id + ":" + item.hits.map { it.rule to it.source }.hashCode()
        locks[key.hashCode() and 15].withLock {
            val cached = recent.get(key)
            if (cached != null && SystemClock.elapsedRealtime() - cached.first < 300_000) return@withLock cached.second
            val lib = RuleLibrary(ctx)
            val urls = slots.withPermit {
                item.hits.asSequence().filter { lib.enabled(it.rule) }.take(2).mapNotNull { hit ->
                    ensureActive()
                    runCatching { lib.get(hit.rule)?.savedCover(hit) }.getOrNull()
                }.distinct().toList()
            }
            recent.put(key, SystemClock.elapsedRealtime() to urls)
            urls
        }
    }

    fun update(ctx: Context, item: Series, url: String) {
        if (item.hits.isEmpty()) return
        val prefs = ctx.animePrefs()
        for (key in listOf("seen:" + item.id, "fav:" + item.id)) {
            val saved = Series.decode(prefs.getString(key, null)) ?: continue
            if (saved.cover != url && saved.hits.any { old ->
                item.hits.any { it.rule == old.rule && it.source == old.source }
            }) prefs.edit().putString(key, saved.copy(cover = url).encode()).apply()
        }
    }
}

@Composable
internal fun AnimeCover(item: Series, modifier: Modifier, decorative: Boolean = false) {
    val ctx = LocalContext.current.applicationContext
    val posters = remember(item.id, item.cover, item.hits) { SavedArtwork.choices(AnimeArtwork.candidates(item)) }
    var extra by remember(item.id, posters, item.hits) { mutableStateOf<List<String>?>(null) }
    var index by remember(item.id, posters, item.hits) { mutableIntStateOf(0) }
    val url = posters.getOrNull(index) ?: extra?.getOrNull(index - posters.size)
    if (url == null) {
        if (extra == null && item.hits.isNotEmpty()) LaunchedEffect(item.id, posters, item.hits) {
            delay(200)
            extra = SavedArtwork.choices(SavedArtwork.recover(ctx, item)) - posters.toSet()
        }
        return
    }
    val model = remember(url) {
        ImageRequest.Builder(ctx).data(url)
            .addHeader("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/130.0 Mobile Safari/537.36")
            .build()
    }
    key(url) {
        AsyncImage(model, if (decorative) null else "《${item.name}》封面", modifier = modifier,
            imageLoader = SavedArtwork.loader(ctx), contentScale = ContentScale.Crop,
            onError = { index++ },
            onSuccess = {
                SavedArtwork.succeeded(url)
                val original = (listOf(item.cover) + item.hits.map { it.cover }).firstOrNull {
                    AnimeArtwork.mirror(it) == url
                } ?: url
                if (item.cover != original) SavedArtwork.update(ctx, item, original)
            })
    }
}
