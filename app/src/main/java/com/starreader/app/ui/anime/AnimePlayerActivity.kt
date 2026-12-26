package com.starreader.app.ui.anime

import android.content.pm.ActivityInfo
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import com.starreader.app.ui.theme.StarTokens
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.starreader.app.ui.theme.StarReaderTheme
import com.starreader.app.ui.discover.StarPalette as P
import kotlinx.coroutines.delay
import androidx.lifecycle.repeatOnLifecycle
import androidx.activity.ComponentActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.MediaItem
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.common.MimeTypes
import android.net.Uri
import java.io.IOException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class AnimePlayerActivity : ComponentActivity() {
    private lateinit var series: Series
    private val rules by lazy {RuleLibrary(this)}
    private val usingRule get()=series.hits.isNotEmpty()
    private var switchOpen by mutableStateOf(false)
    private var episodesOpen by mutableStateOf(false)
    private var generation by mutableIntStateOf(0)
    private var player by mutableStateOf<ExoPlayer?>(null)
    private var cycIndex by mutableIntStateOf(0)
    private val cycani get() = Cycani.isSeries(series.id)
    private fun currentIndex(p: ExoPlayer) = if (cycani || usingRule) cycIndex else p.currentMediaItemIndex
    private var webOnly = false
    private var resume = true
    private var recorded = false
    private val prefs by lazy { animePrefs() }
    private val options by lazy { PlaybackOptions(prefs) }
    private var speed by mutableFloatStateOf(1f)
    private val room = WatchRoom()

    private var pip by mutableStateOf(false)
    override fun onPictureInPictureModeChanged(active:Boolean, config:android.content.res.Configuration) {
        super.onPictureInPictureModeChanged(active,config)
        pip=active
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        speed=prefs.getFloat("speed",1f).coerceIn(.75f,2f)
        if (intent.getBooleanExtra("cycaniLogin",false)) {
            WindowCompat.setDecorFitsSystemWindows(window,false)
            setContent { StarReaderTheme { CycaniPage(close=::finish) } }
            return
        }
        series = Series.decode(prefs.getString("last",null))?.takeIf { it.episodes.isNotEmpty() }
            ?: run { finish(); return }
        WindowCompat.setDecorFitsSystemWindows(window,false)
        if (cycani || usingRule) cycIndex = prefs.getInt("index:"+series.id,0).coerceIn(series.episodes.indices)
        val bars = WindowInsetsControllerCompat(window,window.decorView)
        bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        setContent {
            StarReaderTheme {
                val wide=LocalConfiguration.current.orientation==android.content.res.Configuration.ORIENTATION_LANDSCAPE
                LaunchedEffect(wide) {
                    bars.isAppearanceLightStatusBars=false
                    bars.isAppearanceLightNavigationBars=false
                    if(wide) bars.hide(WindowInsetsCompat.Type.systemBars()) else bars.show(WindowInsetsCompat.Type.systemBars())
                }
                if (switchOpen) SourceDialog()
                if(episodesOpen) EpisodeSheet(series,cycIndex,{episodesOpen=false}) {i->
                    episodesOpen=false;moveTo(series,i)
                }
                BackHandler(wide) { rotate(false) }
                val native = player
                SyncScreening(native)
                if (native != null) key(native) {
                    MonitorBuffer(native)
                    Watch(native,wide)
                }
                else if(usingRule) key(generation,cycIndex) { RulePage() }

                else if (cycani) key(generation,cycIndex) {
                    val index = cycIndex
                    val page = series.episodes[index].copy(url=Cycani.episodeUrl(series.id,index))
                    CycaniPage(close=::finish, episode=page, allowAuto=!webOnly,
                        switchSource={switchOpen=true},
                        resumeMs=if (index == prefs.getInt("index:"+series.id,0)) prefs.getLong("pos:"+series.id,0) else 0L,
                        onProgress={ ms ->
                        if (!recorded) {
                            prefs.recordSeries(series)
                            recorded=true
                        }
                        prefs.edit().putInt("index:"+series.id,index).putLong("pos:"+series.id,ms).apply()
                    }, onNative=::prepareFromPage)
                }
            }
        }
    }

    private val canSwitch get() = usingRule || cycani || AnimeCatalog.webSite(series.id) != null ||
        series.id.startsWith("source:")

    @Composable
    private fun SourceDialog() {
        val index = remember { (player?.let { currentIndex(it) } ?: cycIndex).coerceIn(series.episodes.indices) }
        val episode = series.episodes[index]
        var error by remember { mutableStateOf(false) }
        var search by remember { mutableIntStateOf(0) }
        var results by remember { mutableStateOf<List<Series>>(emptyList()) }
        var selected by remember { mutableStateOf(if (usingRule) series else null) }
        var searching by remember { mutableStateOf(!usingRule) }
        LaunchedEffect(search) {
            if (usingRule) return@LaunchedEffect
            searching = true
            rules.search(series.name, "") { rows, _, _, _ -> results = rows.take(16) }
            searching = false
        }
        AlertDialog(onDismissRequest={switchOpen=false},title={Text("选择播放线路")},text={
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement=Arrangement.spacedBy(6.dp)) {
                Text(series.name+" · "+episode.name, fontWeight=FontWeight.Medium)
                if (searching) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (!usingRule && selected == null) {
                    if (!searching && results.isEmpty()) {
                        Text("已启用的片源暂时没有匹配结果")
                        TextButton(onClick={search++}) { Text("重新搜索") }
                    }
                    results.forEach { row ->
                        TextButton(onClick={selected=row;error=false}) { Text(row.name+" · "+row.hits.size+" 个来源") }
                    }
                }
                selected?.let { item ->
                    if (!usingRule) TextButton(onClick={selected=null;error=false}) {Text("‹  "+item.name+" · 重选")}
                    RuleLines(rules,item,false) { next ->
                        val i=episodeMatch(episode.name,next.episodes)
                        if(i<0) error=true else {
                            switchOpen=false
                            moveTo(next, i)
                        }
                    }
                    if(error) Text("未匹配到当前集，请选择其他线路或返回详情手动选集")
                }
            }
        },confirmButton={TextButton(onClick={switchOpen=false}){Text("关闭")}})
    }

    private fun moveTo(next:Series,i:Int) {
        val ms=if(next!==series || i==cycIndex) player?.currentPosition?.takeIf {it>0} ?: prefs.getLong("pos:"+series.id,0) else 0L
        val old = player
        old?.pause()
        player = null
        old?.release()
        webOnly=false
        series=next
        cycIndex=i
        recorded=false
        resume=true
        prefs.edit().putString("last",next.encode()).putInt("index:"+next.id,i)
            .putString("episodeName:"+next.id,next.episodes[i].name).putLong("pos:"+next.id,ms).apply()
        generation++
    }

    @Composable private fun RulePage() {
        val ep=series.episodes[cycIndex]
        val name=series.hits.first().rule
        val rule=remember {rules.get(name)?.takeIf {rules.enabled(name)}}
        val start=remember {prefs.getLong("pos:"+series.id,0)}
        val token=generation
        if(rule==null || !runCatching {RuleHttp.url(ep.url).host in rule.hosts}.getOrDefault(false)) {
            Column(Modifier.systemBarsPadding()) {
                Text("当前片源已停用或地址变更")
                TextButton(onClick={switchOpen=true}) {Text("换源")}
                TextButton(onClick=::finish) {Text("返回")}
            }
        } else if(listOf(".mp4",".m3u8",".webm").any {Uri.parse(ep.url).path?.endsWith(it,true)==true}) {
            androidx.lifecycle.compose.LifecycleResumeEffect(token) {
                if(player==null) startPlayer(ep.url,start)
                onPauseOrDispose {}
            }
        } else CycaniPage(close=::finish,episode=ep,rule=rule,resumeMs=start,allowAuto=!webOnly,
            switchSource={switchOpen=true},selectEpisode={episodesOpen=true},onProgress={ms->
                if(generation==token && player==null) {
                    if(!recorded) {rules.rememberLine(series);prefs.recordSeries(series);recorded=true}
                    prefs.edit().putLong("pos:"+series.id,ms).apply()
                }
            },onNative=::prepareFromPage)
    }

    private fun rotate(wide:Boolean) {
        requestedOrientation=if(wide) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
    }

    private fun save() {
        val p=player ?: return
        val index=currentIndex(p)
        if (index !in series.episodes.indices || ((cycani || usingRule) && !recorded)) return
        if (p.playerError != null && p.currentPosition <= 0) return
        val edit = prefs.edit()
        if (p.duration > 0) edit.putLong("duration:"+series.id, p.duration)
        edit.putLong("seenAt:"+series.id,System.currentTimeMillis()).putInt("index:"+series.id,index)
            .putLong("pos:"+series.id,if(p.playbackState==Player.STATE_ENDED) 0L else p.currentPosition.coerceAtLeast(0L)).apply()
    }
    override fun onStart() {
        super.onStart()
        if (!::series.isInitialized || cycani || usingRule) return
        startPlayer()
    }

    private var pagePlayer by mutableStateOf(false)
    private var recoveryFailed by mutableStateOf(false)
    private var retrying by mutableStateOf(false)
    private var retryEpoch by mutableIntStateOf(0)

    private fun transient(error: androidx.media3.common.PlaybackException): Boolean {
        val status = generateSequence<Throwable>(error) { it.cause }
            .filterIsInstance<androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException>()
            .firstOrNull()?.responseCode
        if (status != null) return status == 408 || status in 500..599
        return when (error.errorCode) {
            androidx.media3.common.PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            androidx.media3.common.PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
            androidx.media3.common.PlaybackException.ERROR_CODE_TIMEOUT -> true
            else -> false
        }
    }

    // Prepare the actual player once. The caller owns the browser until we return true.
    private suspend fun prepareFromPage(media: WebMedia, retry: () -> Unit, valid: () -> Boolean): Boolean {
        val token = generation
        if (!valid() || player != null || isFinishing) return false
        val candidate = CinemaEngine.builder(this,options,media.pageOrigin).build()
        try {
            options.applyQuality(candidate)
            val item = MediaItem.Builder().setUri(media.url).apply {
                if (media.hls) setMimeType(MimeTypes.APPLICATION_M3U8)
            }.build()
            candidate.setMediaItem(item, media.positionMs)
            candidate.prepare()
            val watch = BufferWatch()
            var corrected = false
            while (valid() && token == generation && player == null && !isFinishing && !isDestroyed) {
                val error = candidate.playerError
                if (error != null && !transient(error)) return false
                if (candidate.playbackState == Player.STATE_READY) {
                    if (media.verifyDuration && (candidate.duration < 90_000L || candidate.videoFormat == null ||
                            candidate.videoFormat?.drmInitData != null)) return false
                    // Some streams expose seeking only after their final timeline becomes available.
                    if (!corrected && candidate.isCurrentMediaItemSeekable &&
                        media.positionMs in 1 until candidate.duration &&
                        kotlin.math.abs(candidate.currentPosition - media.positionMs) > 2500L) {
                        corrected = true
                        candidate.seekTo(media.positionMs)
                        delay(100)
                        continue
                    }
                    resume = true
                    attach(candidate, single = true, fromPage = true)
                    candidate.play()
                    return true
                }
                when (watch.poll(android.os.SystemClock.elapsedRealtime(), true, error != null)) {
                    BufferWatch.Action.RETRY -> {
                        retry()
                        candidate.stop()
                        delay(600)
                        if (!valid() || generation != token || isFinishing) return false
                        candidate.prepare()
                    }
                    BufferWatch.Action.GIVE_UP -> return false
                    BufferWatch.Action.WAIT -> delay(100)
                }
            }
            return false
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: IllegalArgumentException) {
            return false
        } finally {
            if (player !== candidate) candidate.release()
        }
    }

    private fun returnToPage(p: ExoPlayer) {
        if (!pagePlayer || player !== p) return
        if (room.joined || room.pending) room.end()
        save()
        webOnly = true
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        player = null
        p.release()
    }

    private fun retryPlayback(p: ExoPlayer) {
        if (player !== p) return
        recoveryFailed = false
        retryEpoch++
        p.prepare()
        p.play()
    }

    @Composable
    private fun MonitorBuffer(p: ExoPlayer) {
        LaunchedEffect(p, retryEpoch) {
            lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
                var watch = BufferWatch()
                var index = currentIndex(p)
                while (player === p && !recoveryFailed) {
                    if (index != currentIndex(p)) {
                        watch = BufferWatch()
                        index = currentIndex(p)
                    }
                    val error = p.playerError
                    val stalled = p.playWhenReady && p.playbackState == Player.STATE_BUFFERING
                    val action = if (error != null && !transient(error)) BufferWatch.Action.GIVE_UP
                        else watch.poll(android.os.SystemClock.elapsedRealtime(), stalled, error != null)
                    retrying = watch.retried && (stalled || error != null)
                    when (action) {
                        BufferWatch.Action.WAIT -> delay(250)
                        BufferWatch.Action.RETRY -> {
                            p.stop()
                            delay(600)
                            if (player !== p) break
                            p.prepare()
                        }
                        BufferWatch.Action.GIVE_UP -> {
                            retrying = false
                            if (pagePlayer) {
                                returnToPage(p)
                                android.widget.Toast.makeText(this@AnimePlayerActivity,
                                    "原生播放未能继续，已返回网页", android.widget.Toast.LENGTH_SHORT).show()
                            } else {
                                p.stop()
                                recoveryFailed = true
                            }
                            break
                        }
                    }
                }
            }
        }
    }

    private fun startPlayer(direct:String?=null, positionMs:Long=0L) {
        val start=prefs.getInt("index:"+series.id,0).coerceIn(series.episodes.indices)
        val builder=CinemaEngine.builder(this,options)
        val web=!cycani && AnimeCatalog.webSite(series.id)!=null
        if(web) {
            val resolver=ResolvingDataSource.Factory(CinemaEngine.sources(this)) { spec ->
                val url=spec.uri.toString()
                if(AnimeCatalog.webSite(url)==null || "/vod/play/id/" !in url) spec else try {
                    spec.withUri(Uri.parse(AnimeCatalog.resolvePage(url)))
                } catch(e:Exception) { throw IOException("无法加载该集",e) }
            }
            builder.setMediaSourceFactory(DefaultMediaSourceFactory(resolver))
        }
        val p=builder.build()
        attach(p, single = direct != null, fromPage = false)
        if (direct != null) p.setMediaItem(MediaItem.fromUri(direct),positionMs)
        else p.setMediaItems(series.episodes.map {
            if(web) MediaItem.Builder().setUri(it.url).setMimeType(MimeTypes.APPLICATION_M3U8).build()
            else MediaItem.fromUri(it.url)
        },start,prefs.getLong("pos:"+series.id,0L))
        p.prepare()
        p.playWhenReady=resume
    }

    private fun attach(p: ExoPlayer, single: Boolean, fromPage: Boolean) {
        pagePlayer = fromPage
        recoveryFailed = false
        retrying = false
        player = p
        p.volume = if(options.muted) 0f else 1f
        options.applyMode(p)
        options.applyQuality(p)
        p.setPlaybackSpeed(speed)
        p.setAudioAttributes(AudioAttributes.DEFAULT,true)
        p.setHandleAudioBecomingNoisy(true)
        p.addListener(object: Player.Listener {
            override fun onTracksChanged(tracks: androidx.media3.common.Tracks) {
                if (player === p && options.preferredHeight > 0) options.applyQuality(p)
            }
            override fun onPlaybackStateChanged(state:Int) {
                if(!room.following && state==Player.STATE_ENDED && options.advance && !options.repeat && single && cycIndex<series.episodes.lastIndex) {
                    window.decorView.post {
                        if(player===p && options.advance && !options.repeat && p.playbackState==Player.STATE_ENDED && !switchOpen && !isFinishing) moveTo(series,cycIndex+1)
                    }
                }
            }
            override fun onIsPlayingChanged(isPlaying:Boolean) {
                if (player !== p) return
                if(isPlaying) {
                    if(usingRule && !recorded) rules.rememberLine(series)
                    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    if(!recorded) {
                        prefs.recordSeries(series)
                        recorded=true
                    }
                }
                else { window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); save() }
            }
        })
    }
    override fun onPause() {
        resume=player?.playWhenReady==true
        if(!pip && !isInPictureInPictureMode) player?.pause()
        save()
        super.onPause()
    }
    override fun onResume() {
        super.onResume()
        if(resume && !room.following) player?.play()
    }
    override fun onStop() {
        save()
        room.tick(null, "waiting")

        val old = player
        player=null
        old?.release()
        super.onStop()
    }

    override fun onDestroy() {
        room.end()
        super.onDestroy()
    }

    private fun screening(p: ExoPlayer): Screening {
        val i = currentIndex(p).coerceIn(series.episodes.indices)
        return Screening(series.name, series.episodes[i].name, i, p.currentPosition.coerceAtLeast(0),
            p.isPlaying, p.playbackParameters.speed)
    }

    @Composable
    private fun SyncScreening(native: ExoPlayer?) {
        DisposableEffect(native, room.following) {
            val follower = room.following
            if (native != null && follower) {
                native.pauseAtEndOfMediaItems = true
                native.repeatMode = Player.REPEAT_MODE_OFF
            }
            onDispose {
                if (native != null && native === player && follower) {
                    options.applyMode(native)
                    native.setPlaybackSpeed(speed)
                }
            }
        }
        LaunchedEffect(native, room.joined) {
            if (!room.joined) return@LaunchedEffect
            if (native == null) {
                room.tick(null, "waiting")
                return@LaunchedEffect
            }
            var matched: Pair<String, Int>? = null
            var target = -1
            var lastSeek = -5000L
            while (room.joined && player === native) {
                val state = room.remote
                if (room.following && state != null) {
                    val key = state.episode to state.index
                    if (matched != key) {
                        matched = key
                        val exact = episodeMatch(state.episode, series.episodes)
                        target = when {
                            series.episodes.size == 1 && key == room.firstEpisode -> 0
                            exact >= 0 -> exact
                            state.index in series.episodes.indices && titleKey(series.name) == titleKey(state.title) -> state.index
                            else -> -1
                        }
                        room.mismatch = target < 0
                        lastSeek = -5000L
                    }
                    val ms = state.positionAt(room.now)
                    val time = android.os.SystemClock.elapsedRealtime()
                    when {
                        target < 0 || !room.online -> native.pause()
                        currentIndex(native) != target -> {
                            if (usingRule || cycani) {
                                moveTo(series, target)
                                return@LaunchedEffect
                            }
                            native.seekTo(target, ms)
                        }
                        else -> {
                            if (native.playbackParameters.speed != state.rate) native.setPlaybackSpeed(state.rate)
                            val diff = kotlin.math.abs(native.currentPosition - ms)
                            if (native.isCurrentMediaItemSeekable && diff > (if (state.playing) 650 else 120)
                                && (time - lastSeek > 1800 || diff > 3000 && time - lastSeek > 500)) {
                                native.seekTo(if (native.duration > 0) ms.coerceAtMost(native.duration) else ms)
                                lastSeek = time
                            }
                            val play = state.playing && room.now - state.at < 10000 &&
                                (pip || lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED))
                            if (native.playWhenReady != play) native.playWhenReady = play
                        }
                    }
                }
                room.tick(screening(native), when {
                    room.mismatch || native.playerError != null || recoveryFailed -> "error"
                    native.playbackState == Player.STATE_BUFFERING -> "buffering"
                    native.playbackState == Player.STATE_IDLE -> "waiting"
                    else -> "ready"
                })
                delay(200)
            }
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun Watch(p:ExoPlayer,wide:Boolean) {
        if(pip) {
            MovieSurface(p, options, p.videoSize.width, p.videoSize.height)
            return
        }
        var controls by remember { mutableStateOf(true) }
        var index by remember(p) { mutableIntStateOf(currentIndex(p)) }
        var position by remember(p) { mutableLongStateOf(p.currentPosition) }
        var duration by remember(p) { mutableLongStateOf(0) }
        var seeking by remember { mutableStateOf<Float?>(null) }
        var playing by remember { mutableStateOf(false) }
        var loading by remember { mutableStateOf(true) }
        val failed = recoveryFailed
        var frame by remember(p) { mutableStateOf(false) }
        DisposableEffect(p) {
            val listener = object : Player.Listener {
                override fun onRenderedFirstFrame() { frame = true }
                override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) { frame = false }
            }
            p.addListener(listener)
            onDispose { p.removeListener(listener) }
        }
        var menu by remember { mutableStateOf<CinemaMenu?>(null) }
        var buffered by remember { mutableLongStateOf(0L) }
        var tracks by remember { mutableStateOf(p.currentTracks) }
        var videoSize by remember { mutableStateOf(p.videoSize) }
        var favorite by remember { mutableStateOf(prefs.contains("fav:"+series.id)) }
        var allEpisodes by remember(wide) { mutableStateOf(false) }
        var panel by remember(wide) { mutableStateOf(false) }
        var locked by remember(wide) { mutableStateOf(false) }
        var boost by remember { mutableStateOf(false) }
        var hint by remember { mutableStateOf("") }
        BackHandler(panel || locked) { panel=false;locked=false;controls=true }
        LaunchedEffect(hint) { delay(850);hint="" }
        LaunchedEffect(locked,controls) { if(locked && controls) {delay(2200);controls=false} }
        val episode=series.episodes[index]
        val following=room.following
        if (room.panel && (!room.joined || (!wide && room.host))) {
            val suggestion = remember(p, index) {
                val address = p.currentMediaItem?.localConfiguration?.uri?.toString().orEmpty()
                roomVideo(address)?.takeIf {
                    val path = Uri.parse(it).path.orEmpty().lowercase()
                    path.endsWith(".mp4") || path.endsWith(".m3u8") || path.endsWith(".m4v")
                }.orEmpty()
            }
            RoomSetup(room, screening(p), suggestion)
        }
        LaunchedEffect(p) {
            var savedSecond = -1L
            while(player === p) {
                position=p.currentPosition.coerceAtLeast(0)
                duration=p.duration.coerceAtLeast(0)
                buffered=p.bufferedPosition.coerceAtLeast(0)
                tracks=p.currentTracks
                videoSize=p.videoSize
                index=currentIndex(p).coerceIn(series.episodes.indices)
                playing=p.isPlaying
                loading=!recoveryFailed && (p.playbackState==Player.STATE_BUFFERING || retrying || p.playerError!=null)
                if(playing && position/1000%10==0L && position/1000!=savedSecond) {save(); savedSecond=position/1000}
                delay(300)
            }
        }
        LaunchedEffect(controls,playing,seeking,menu,wide) {
            if(playing && controls && seeking==null && menu==null) { delay(3300); controls=false }
        }
        fun stamp(ms:Long)=filmTime(ms)
        fun choose(i:Int) {
            if(usingRule || cycani) {moveTo(series,i);return}
            recoveryFailed = false
            retryEpoch++
            p.seekToDefaultPosition(i)
            if(p.playerError!=null || p.playbackState == Player.STATE_IDLE) p.prepare()
            p.play()
        }
        val shown=failed || ((controls || !playing || loading) && !panel && !locked && !boost)
        val accent=Color(0xffb69bff)
        val cinema=Color(0xff19152b)
        val allowPip = packageManager.hasSystemFeature("android.software.picture_in_picture")
        fun launchPip() {
            val ok=runCatching { enterPictureInPictureMode(android.app.PictureInPictureParams.Builder()
                .setAspectRatio(android.util.Rational(16,9)).build()) }.getOrDefault(false)
            if(!ok) hint="请在系统中允许画中画"
        }
        Box(Modifier.fillMaxSize()) {
        val typing = room.joined && !wide && WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current) > 0
        Column(Modifier.fillMaxSize().background(if (options.lightsOut) Color.Black else cinema)
            .then(if(wide) Modifier else Modifier.systemBarsPadding())) {
            if(!wide) Row(Modifier.fillMaxWidth().height(46.dp).padding(end=14.dp),
                verticalAlignment=Alignment.CenterVertically) {
                IconButton(onClick={finish()}) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft,"返回",tint=Color.White) }
                Icon(Icons.Rounded.AutoAwesome,null,Modifier.size(15.dp),tint=Color(0xffffd994))
                Text("  星光放映室",fontSize=15.sp,fontWeight=FontWeight.Medium,color=Color.White)
                Text(episode.name,Modifier.weight(1f).padding(horizontal=10.dp),
                    color=Color(0xffe0d5ff),fontSize=12.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                if (!room.joined) TextButton(onClick={room.panel=true}) {
                    Icon(Icons.Rounded.Groups,null,tint=accent)
                    Text(if(room.pending) " 连接中" else " 一起看",color=accent)
                } else Text("${room.seats.size} 人在看",color=accent,fontSize=13.sp)
            }
            Box((if(wide) Modifier.fillMaxSize() else if(typing) Modifier.fillMaxWidth().height(100.dp)
                 else Modifier.fillMaxWidth().aspectRatio(16f/9))
                .background(Color.Black),contentAlignment=Alignment.Center) {
                MovieSurface(p,options,videoSize.width,videoSize.height)
                if(!frame || failed) {
                    Box(Modifier.matchParentSize().background(StarTokens.HeroGradient)) {
                        NightSky(Modifier.matchParentSize())
                        AnimeCover(series,Modifier.matchParentSize(),decorative=true)
                        Box(Modifier.matchParentSize().background(Color(0xbb1c142f)))
                        if (!failed) com.starreader.app.ui.theme.Starfield(Modifier.matchParentSize(), 52, 87)
                    }
                }
                if (room.joined) RoomDanmaku(room)
                Box(Modifier.matchParentSize().pointerInput(p,locked,wide,following) {
                    if(locked) return@pointerInput
                    val audio=getSystemService(android.media.AudioManager::class.java)
                    val stream=android.media.AudioManager.STREAM_MUSIC
                    val max=audio.getStreamMaxVolume(stream).coerceAtLeast(1)
                    var left=false
                    var axis=0
                    var dx=0f
                    var dy=0f
                    var level=0f
                    var start=0L
                    detectDragGestures(onDragStart={ point ->
                        axis=0; dx=0f;dy=0f;left=point.x<size.width/2
                        start=p.currentPosition
                        level=if(left) window.attributes.screenBrightness.takeIf {it>=0} ?:
                            (android.provider.Settings.System.getInt(contentResolver,"screen_brightness",128)/255f)
                        else audio.getStreamVolume(stream).toFloat()/max
                    },onDragEnd={
                        if(axis==1 && p.duration>0) seeking?.let { p.seekTo((p.duration*it).toLong()) }
                        seeking=null
                    },onDragCancel={seeking=null}) { change,offset ->
                        change.consume()
                        dx+=offset.x;dy+=offset.y
                        if(axis==0) axis=if(kotlin.math.abs(dx)>kotlin.math.abs(dy)) 1 else 2
                        if(axis==1) {
                            if(!following && p.duration>0 && p.isCurrentMediaItemSeekable) seeking=((start+dx/size.width*120000f)/p.duration).coerceIn(0f,1f)
                        } else {
                            val value=(level-dy/size.height).coerceIn(if(left) .02f else 0f,1f)
                            if(left) window.attributes=window.attributes.apply { screenBrightness=value }
                            else runCatching { audio.setStreamVolume(stream,(value*max+.5f).toInt(),0) }
                            hint=(if(left) "亮度 " else "音量 ")+(100*value).toInt()+"%"
                        }
                    }
                }.pointerInput(p,locked,wide,speed,following) {
                    detectTapGestures(
                        onTap={controls=!controls},
                        onDoubleTap={ point ->
                            if(!locked && !following && duration > 0 && !failed) when {
                                point.x<size.width*.35f -> { p.seekTo((p.currentPosition-10000L).coerceAtLeast(0));hint="后退 10 秒" }
                                point.x>size.width*.65f -> { p.seekTo((p.currentPosition+10000L).coerceAtMost(p.duration.coerceAtLeast(0)));hint="快进 10 秒" }
                                p.isPlaying -> p.pause()
                                else -> p.play()
                            }
                        },
                        onLongPress={ if(!locked && !following && p.isPlaying) {boost=true;p.setPlaybackSpeed(2f)} },
                        onPress={
                            try { tryAwaitRelease() } finally {
                                if(boost) {boost=false;if(player===p) p.setPlaybackSpeed(speed)}
                            }
                        }
                    )
                })
                if(seeking!=null && !shown) Text(stamp((duration*(seeking ?: 0f)).toLong())+" / "+stamp(duration),
                    Modifier.align(Alignment.TopCenter).padding(top=if(wide) 76.dp else 12.dp)
                        .background(Color.Black.copy(.8f),CircleShape).padding(14.dp,7.dp),color=Color.White,fontSize=15.sp)
                if(boost || hint.isNotEmpty()) Text(if(boost) "▶▶  2.0× 加速中" else hint,
                    Modifier.align(Alignment.TopCenter).padding(top=22.dp).background(Color.Black.copy(.65f),CircleShape).padding(16.dp,8.dp),
                    color=Color.White,fontSize=14.sp)
                if(wide && (shown || (locked && controls))) IconButton(onClick={locked=!locked;controls=true},
                    modifier=Modifier.align(Alignment.CenterStart).displayCutoutPadding().padding(start=16.dp)
                        .background(Color.Black.copy(.46f),CircleShape)) {
                    Icon(if(locked) Icons.Rounded.Lock else Icons.Rounded.LockOpen,if(locked) "解锁" else "锁定",tint=Color.White)
                }
                if(shown) {
                    Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(
                        Color.Black.copy(if(wide) .62f else .12f),Color.Transparent,Color.Black.copy(.72f)))))
                    if(!wide) Row(Modifier.align(Alignment.TopEnd).padding(horizontal=6.dp)) {
                        if(!following && duration>90000 && position<90000 && p.isCurrentMediaItemSeekable)
                            TextButton(onClick={ p.seekTo(90000) }) { Text("跳过片头",color=Color.White) }
                        if(allowPip) IconButton(onClick=::launchPip) {
                            Icon(Icons.Rounded.PictureInPictureAlt,"画中画",tint=Color.White)
                        }
                    }
                    if(wide) Row(Modifier.align(Alignment.TopStart).displayCutoutPadding().padding(8.dp),
                        verticalAlignment=Alignment.CenterVertically) {
                        IconButton(onClick={rotate(false)}) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft,"退出全屏",tint=Color.White) }
                        Column(Modifier.weight(1f)) {
                            Text(series.name,color=Color.White,fontSize=17.sp,fontWeight=FontWeight.Bold,maxLines=1,overflow=TextOverflow.Ellipsis)
                            Text(episode.name+"  ·  "+sourceLabel(series),color=accent,fontSize=12.sp)
                        }
                        TextButton(onClick={room.panel=true}) {
                            Text(if(room.joined) "聊天 · ${room.seats.size}" else "一起看",color=accent)
                        }
                        if(canSwitch) TextButton(onClick={switchOpen=true}) {Text("换源",color=accent)}
                        if(!following && duration>90000 && position<90000 && p.isCurrentMediaItemSeekable)
                            TextButton(onClick={ p.seekTo(90000) }) { Text("跳过片头",color=Color.White) }
                        TextButton(onClick={options.crop=!options.crop;options.ratio=0;options.original=false}) {
                            Icon(Icons.Rounded.AspectRatio,null,Modifier.size(20.dp),tint=Color.White)
                            Text(if(options.crop) "  适应" else "  铺满",color=Color.White)
                        }
                    }
                    if(failed || loading) Column(Modifier.offset(y=if(wide) 0.dp else (-10).dp).background(Color.Black.copy(.54f),RoundedCornerShape(20.dp))
                        .padding(horizontal=16.dp,vertical=8.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                            if(!failed) CircularProgressIndicator(Modifier.size(17.dp),strokeWidth=2.dp,color=accent)
                            Text(when {
                                failed -> "暂时无法播放"
                                retrying -> "正在重新连接…"
                                duration<=0L -> "正在连接片源"
                                else -> "正在缓冲"
                            },color=Color.White,fontSize=13.sp)
                        }
                        Row {
                            if(failed) TextButton(onClick={retryPlayback(p)}) {Text("重试",color=accent)}
                            if(pagePlayer) TextButton(onClick={returnToPage(p)}) {Text("网页播放",color=accent)}
                            if(canSwitch) TextButton(onClick={switchOpen=true}) {Text("换源",color=accent)}
                        }
                    }
                    Box(Modifier.align(Alignment.BottomCenter)) {
                        MovieBar(p,wide,options,playing,position,duration,buffered,videoSize.height,speed,
                            failed,seeking,{seeking=it},{ms->
                                if(p.isCurrentMediaItemSeekable) {
                                    p.seekTo(ms)
                                    position=ms
                                    save()
                                } else hint="当前视频不支持跳转"
                            },{menu=it},
                            next=if(index<series.episodes.lastIndex) ({choose(index+1)}) else null,
                            episodes=if(series.episodes.size>1) ({panel=true}) else null,
                            pip=if(allowPip) ::launchPip else null,rotate={rotate(!wide)},following=following)
                    }
                }
                if(panel) {
                    Box(Modifier.matchParentSize().background(Color.Black.copy(.32f)).clickable {panel=false})
                    Column(Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(324.dp)
                        .background(Color(0xf51c182e),RoundedCornerShape(topStart=24.dp,bottomStart=24.dp))
                        .displayCutoutPadding().padding(18.dp)) {
                        Row(verticalAlignment=Alignment.CenterVertically) {
                            Text("选集  ·  "+series.episodes.size,Modifier.weight(1f),color=Color.White,fontWeight=FontWeight.Bold,fontSize=18.sp)
                            IconButton(onClick={panel=false}) {Icon(Icons.Rounded.Close,"关闭选集",tint=Color.White)}
                        }
                        LazyVerticalGrid(GridCells.Fixed(3),state=rememberLazyGridState(initialFirstVisibleItemIndex=index),
                            horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                            items(series.episodes.size) { i ->
                                Box(Modifier.height(44.dp).clip(RoundedCornerShape(12.dp))
                                    .background(if(i==index) P.Primary else Color.White.copy(.09f))
                                    .clickable {choose(i);panel=false;controls=true},contentAlignment=Alignment.Center) {
                                    Text(series.episodes[i].name,color=Color.White,fontSize=13.sp,maxLines=1)
                                }
                            }
                        }
                    }
                }
            }
            if(room.joined) {
                RoomOverlay(room, wide, if (series.episodes.size>1) ({allEpisodes=true}) else null,
                    speed = {menu=CinemaMenu.SPEED})
            } else if(!wide && options.lightsOut) {
                Box(Modifier.fillMaxSize().background(Color.Black),contentAlignment=Alignment.Center) {
                    TextButton(onClick={options.lightsOut=false}) { Text("开灯",color=accent) }
                }
            } else if(!wide) {
                Column(Modifier.fillMaxSize().background(P.PageBg).verticalScroll(rememberScrollState())
                    .padding(horizontal=16.dp,vertical=16.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
                    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,
                        horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                        Box(Modifier.size(54.dp,76.dp).clip(RoundedCornerShape(10.dp)).background(StarTokens.HeroGradient),
                            contentAlignment=Alignment.Center) {
                            Icon(Icons.Rounded.Theaters,null,tint=Color.White)
                            AnimeCover(series,Modifier.matchParentSize())
                        }
                        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                            Text(series.name,color=P.Title,fontWeight=FontWeight.Bold,fontSize=17.sp,lineHeight=23.sp,
                                maxLines=3,overflow=TextOverflow.Ellipsis)
                            if(canSwitch) TextButton(onClick={switchOpen=true}) {Text(sourceLabel(series)+" · 换源",maxLines=1)}
                            else Text(sourceLabel(series),fontSize=12.sp,color=P.Subtitle)
                        }
                        Column(Modifier.clip(RoundedCornerShape(16.dp)).background(if(favorite) P.SoftPurple else P.Primary)
                            .clickable {
                                val edit=prefs.edit()
                                if(favorite) edit.remove("fav:"+series.id) else edit.putString("fav:"+series.id,series.encode())
                                edit.apply();favorite=!favorite
                            }.width(54.dp).padding(vertical=9.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                            val ink=if(favorite) P.PrimaryDeep else Color.White
                            Icon(if(favorite) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,null,Modifier.size(19.dp),tint=ink)
                            Text(if(favorite) "已追番" else "追番",color=ink,fontSize=11.sp)
                        }
                    }
                    Row(Modifier.fillMaxWidth().background(P.Card,RoundedCornerShape(17.dp)).padding(4.dp),
                        verticalAlignment=Alignment.CenterVertically) {
                        TextButton(onClick={menu=CinemaMenu.SPEED},modifier=Modifier.weight(1f),contentPadding=PaddingValues(0.dp)) {
                            Icon(Icons.Rounded.Speed,null,Modifier.size(18.dp),tint=P.PrimaryDeep)
                            Text("  "+speed+"×",color=P.PrimaryDeep)
                        }
                        if(series.episodes.size>1) {
                            Box(Modifier.size(1.dp,16.dp).background(P.Divider))
                            TextButton(enabled=index>0,onClick={choose(index-1)},modifier=Modifier.weight(1f),contentPadding=PaddingValues(0.dp)) {
                                Icon(Icons.Rounded.SkipPrevious,null,Modifier.size(19.dp))
                                Text(" 上一集",fontSize=13.sp)
                            }
                            Box(Modifier.size(1.dp,16.dp).background(P.Divider))
                            TextButton(enabled=index<series.episodes.lastIndex,onClick={choose(index+1)},modifier=Modifier.weight(1f),contentPadding=PaddingValues(0.dp)) {
                                Text("下一集 ",fontSize=13.sp)
                                Icon(Icons.Rounded.SkipNext,null,Modifier.size(19.dp))
                            }
                        } else TextButton(onClick={rotate(true)},modifier=Modifier.weight(1f)) {
                            Icon(Icons.Rounded.Fullscreen,null);Text("全屏播放")
                        }
                    }
                    if(series.episodes.size>1) {
                        val row=rememberLazyListState()
                        LaunchedEffect(index) { row.scrollToItem((index-1).coerceAtLeast(0)) }
                        Column(Modifier.fillMaxWidth().background(P.Card,RoundedCornerShape(20.dp)).padding(14.dp),
                            verticalArrangement=Arrangement.spacedBy(12.dp)) {
                            Row(verticalAlignment=Alignment.CenterVertically) {
                                Text("选集",fontSize=17.sp,fontWeight=FontWeight.Bold,color=P.Title)
                                Spacer(Modifier.weight(1f))
                                Row(Modifier.clip(CircleShape).clickable {allEpisodes=true}.padding(vertical=5.dp),
                                    verticalAlignment=Alignment.CenterVertically) {
                                    Text("全部 "+series.episodes.size+" 集",color=P.PrimaryDeep,fontSize=13.sp)
                                    Icon(Icons.Rounded.ChevronRight,null,Modifier.size(18.dp),tint=P.PrimaryDeep)
                                }
                            }
                            LazyRow(state=row,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                                items(series.episodes.size) { i ->
                                    val active=i==index
                                    Row(Modifier.clip(RoundedCornerShape(13.dp)).background(if(active) P.Primary else P.PageBg)
                                        .clickable {if(!active) choose(i)}.height(44.dp).widthIn(min=56.dp).padding(horizontal=11.dp),
                                        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.Center) {
                                        if(active) Icon(Icons.Rounded.GraphicEq,"正在播放",Modifier.size(16.dp),tint=Color.White)
                                        Text(series.episodes[i].name,Modifier.padding(start=if(active) 4.dp else 0.dp),
                                            color=if(active) Color.White else P.ItemText,fontSize=13.sp)
                                    }
                                }
                            }
                        }
                    }
                    if(series.info.isNotBlank()) Column(Modifier.fillMaxWidth().background(P.Card,RoundedCornerShape(20.dp)).padding(16.dp),
                        verticalArrangement=Arrangement.spacedBy(8.dp)) {
                        Text("剧情简介",fontSize=16.sp,fontWeight=FontWeight.Bold,color=P.Title)
                        Synopsis(series.info)
                    }
                }
            }
        }
        if(allEpisodes) EpisodeSheet(series,index,{allEpisodes=false}) { i ->
            if(i!=index) choose(i)
            allEpisodes=false
        }
        menu?.let { openMenu ->
            key(openMenu) {
                CinemaPanel(p,options,openMenu,wide,tracks,videoSize.height,speed,{rate->
                    speed=rate
                    prefs.edit().putFloat("speed",rate).apply()
                    p.setPlaybackSpeed(rate)
                },{ menu=it; controls=true })
            }
        }
        }
    }
}


@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EpisodeSheet(series:Series,index:Int,dismiss:()->Unit,choose:(Int)->Unit) {
    var reverse by remember {mutableStateOf(false)}
    val episodes=series.episodes
    val grid=rememberLazyGridState()
    val categories=rememberLazyListState()
    var group by remember {mutableIntStateOf(index/40)}
    LaunchedEffect(group,reverse) {
        val target=if(group==index/40) index else if(reverse) minOf(group*40+39,episodes.lastIndex) else group*40
        grid.scrollToItem(if(reverse) episodes.lastIndex-target else target)
        if(episodes.size>40) categories.scrollToItem(group)
    }
    ModalBottomSheet(onDismissRequest=dismiss,containerColor=P.PageBg,sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true)) {
        Column(Modifier.fillMaxWidth().padding(horizontal=18.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text("选集  ·  "+episodes.size,Modifier.weight(1f),color=P.Title,fontSize=19.sp,fontWeight=FontWeight.Bold)
                TextButton(onClick={reverse=!reverse}) {
                    Icon(Icons.AutoMirrored.Rounded.Sort,null,Modifier.size(18.dp))
                    Text(if(reverse) " 倒序" else " 正序")
                }
            }
            if(episodes.size>40) LazyRow(state=categories,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                items((episodes.size+39)/40) { i ->
                    Text((i*40+1).toString()+" – "+minOf(i*40+40,episodes.size),
                        Modifier.clip(CircleShape).background(if(group==i) P.SoftPurple else P.Card)
                            .clickable {group=i}.padding(13.dp,8.dp),color=if(group==i) P.PrimaryDeep else P.Title,fontSize=13.sp)
                }
            }
            LazyVerticalGrid(GridCells.Adaptive(72.dp),state=grid,modifier=Modifier.heightIn(max=430.dp),
                horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(8.dp),
                contentPadding=PaddingValues(bottom=24.dp)) {
                items(episodes.size) { pos ->
                    val i=if(reverse) episodes.lastIndex-pos else pos
                    Box(Modifier.height(46.dp).clip(RoundedCornerShape(13.dp)).background(if(i==index) P.Primary else P.Card)
                        .clickable {choose(i)},contentAlignment=Alignment.Center) {
                        Text(episodes[i].name,fontSize=13.sp,color=if(i==index) Color.White else P.Title,maxLines=2)
                    }
                }
            }
        }
    }
}
