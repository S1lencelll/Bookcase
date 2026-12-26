package com.starreader.app.ui.discover

import android.app.Application
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.net.ConnectivityManager
import android.os.SystemClock
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import coil.ImageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.starreader.app.data.artwork.*
import kotlinx.coroutines.*
import java.time.LocalDate

/** Both gallery entry points live under the main screen's ViewModelStore. */
class ArtworkViewModel(app: Application) : AndroidViewModel(app) {
    private val store = DailyArtworkStore(app)
    val loader = ImageLoader.Builder(app).okHttpClient(DailyArtworkClient.previewHttp).build()
    var filter by mutableStateOf(store.filter)
        private set
    private var saved by mutableStateOf(store.album)
    val album by derivedStateOf { saved.filter { it.allowedBy(filter) } }
    var art by mutableStateOf<DailyArtwork?>(null)
        private set
    var message by mutableStateOf<String?>(null)
        private set
    var waiting by mutableStateOf(false)
        private set
    private val queue = ArrayDeque<DailyArtwork>()
    private val history = mutableStateListOf<DailyArtwork>()
    val hasPrevious get() = history.isNotEmpty()
    private var work: Job? = null
    private var lastTap = 0L
    private var day: LocalDate? = null
    private var skipKey: String? = null
    private var warm: Deferred<Bitmap?>? = null
    private var warmKey: String? = null
    private var visibleKey: String? = null
    private var preferred = ArtworkMirror.AUTO

    fun route(): ArtworkMirror = if (filter.mirror == ArtworkMirror.AUTO) preferred else filter.mirror

    private suspend fun preview(item: DailyArtwork): Bitmap? {
        val context = getApplication<Application>()
        return fastestPreview(buildMirrorUrls(item.regularUrl,route().host)) { url ->
            val request = ImageRequest.Builder(context).data(url)
                .memoryCacheKey("art-preview/" + item.key).diskCacheKey("art-preview/" + item.key)
                .size(1200,1200).scale(coil.size.Scale.FIT).build()
            val result = loader.execute(request) as? SuccessResult
            val image = (result?.drawable as? BitmapDrawable)?.bitmap
            if (image != null && filter.mirror == ArtworkMirror.AUTO && result.dataSource == coil.decode.DataSource.NETWORK)
                preferred = ArtworkMirror.entries.firstOrNull { it.host != null && url.startsWith("https://${it.host}/") }
                    ?: ArtworkMirror.AUTO
            image
        }
    }

    suspend fun visiblePreview(item: DailyArtwork): Bitmap? {
        if (item.isWallpaper || item.regularUrl.isBlank()) return null
        // Transfer ownership of the in-progress request to the viewer.
        val pending = warm?.takeIf { warmKey == item.key }
        if (pending != null) {
            warm = null
            warmKey = null
            try { pending.await()?.let { return it } }
            finally { pending.cancel() }
        }
        return preview(item)
    }

    fun onVisible(item: DailyArtwork) {
        if (art?.key != item.key) return
        visibleKey = item.key
        warmNext()
    }

    private fun warmNext() {
        val next = queue.firstOrNull() ?: return
        if (visibleKey != art?.key || warmKey == next.key) return
        warm?.cancel()
        warmKey = next.key
        warm = viewModelScope.async {
            val context = getApplication<Application>()
            try {
                if (next.isWallpaper) {
                    // This source has no thumbnail. Only prefetch one file on unmetered networks.
                    if (context.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered == false) {
                        delay(250)
                        ArtworkSaver.downloadOriginalToCache(context,next,route())
                    }
                    null
                } else if (ArtworkSaver.cachedOriginal(context,next) != null) null else preview(next)
            } catch (e: CancellationException) { throw e }
              catch (_: Exception) { null }
        }
    }

    private var sessionId: String? = null
    fun enter(session: String) {
        if (session == sessionId && art != null && day == LocalDate.now()) {
            replenish()
            return
        }
        sessionId = session
        if (day != LocalDate.now()) {
            queue.clear()
            history.clear()
            day = LocalDate.now()
        }
        val first = store.today(filter)
        art = first
        if (first != null) {
            queue.removeAll { it.key == first.key }
            history.removeAll { it.key == first.key }
        }
        message = null
        skipKey = null
        if (first == null) advance() else replenish()
    }

    fun leave() {
        work?.cancel()
        work = null
        waiting = false
        warm?.cancel()
        warm = null
        warmKey = null
        visibleKey = null
    }

    fun applyFilter(value: ArtworkFilter, excluding: String? = null) {
        val mirrorChange = filter.mirror != value.mirror && filter.copy(mirror = value.mirror) == value
        val sourceChanged = filter.source != value.source
        leave()
        filter = value
        store.filter = value
        message = null
        if (mirrorChange && art != null) {
            replenish()
            return
        }
        queue.clear()
        rememberPrevious()
        history.removeAll { !it.allowedBy(value) }
        art = if (sourceChanged) store.today(value) else null
        skipKey = excluding
        if (art == null) advance() else replenish()
    }

    private fun rememberPrevious() {
        art?.let {
            history.removeAll { item -> item.key == it.key }
            history.add(it)
            if (history.size > 30) history.removeAt(0)
        }
    }

    fun previous() {
        if (history.isEmpty()) return
        waiting = false
        message = null
        visibleKey = null
        art = history.removeAt(history.lastIndex)
    }

    fun next() {
        val now = SystemClock.elapsedRealtime()
        if (waiting || now - lastTap < 600L) return
        lastTap = now
        advance()
    }

    private fun advance() {
        message = null
        waiting = true
        if (queue.isNotEmpty()) display()
        replenish()
    }

    private fun display() {
        if (waiting && queue.isNotEmpty()) {
            rememberPrevious()
            art = queue.removeFirst()
            visibleKey = null
            if (warmKey != art?.key) {
                warm?.cancel()
                warm = null
                warmKey = null
            }
            store.rememberFirst(filter,requireNotNull(art))
            skipKey = null
            waiting = false
        }
        if (visibleKey != null) warmNext()
    }

    private fun replenish() {
        if (queue.size > 1 || work?.isActive == true) return
        work = viewModelScope.launch {
            try {
                // LoliAPI is single-result. Show the first response immediately, then
                // refill in the background. Pixiv already returns a batch of three.
                val attempts = if (filter.source == ArtworkSource.LOLI) 3 else 1
                repeat(attempts) {
                    val batch = DailyArtworkClient.fetchRandom(filter)
                    ensureActive()
                    val fresh = batch.filter { candidate ->
                        candidate.key != skipKey && candidate.key != art?.key && queue.none { it.key == candidate.key }
                    }
                    queue.addAll(fresh.sortedBy { a -> history.any { it.key == a.key } })
                    display()
                    if (queue.size >= 2) return@launch
                }
                if (waiting) message = "当前筛选条件下暂时没找到符合条件的原图"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (waiting) message = (e as? ArtworkError)?.message ?: "画廊暂时连接不上，请检查网络后重试"
            } finally {
                if (isActive) waiting = false
            }
        }
    }

    fun toggle(item: DailyArtwork) {
        saved = if (saved.any { it.key == item.key }) saved.filterNot { it.key == item.key }
            else limitAlbum(listOf(item) + saved)
        store.album = saved
    }

    override fun onCleared() {
        leave()
        loader.shutdown()
    }
}
