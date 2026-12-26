package com.starreader.app.data.music

import android.app.*
import android.content.Context
import android.content.Intent
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.*
import androidx.media3.common.*
import androidx.media3.exoplayer.ExoPlayer
import com.starreader.app.MainActivity
import kotlinx.coroutines.flow.MutableStateFlow

internal enum class Order(val label: String) { LOOP("列表循环"), ONE("单曲循环"), SHUFFLE("随机播放") }
internal data class Deck(
    val queue: List<Track> = emptyList(), val index: Int = 0, val play: Boolean = false,
    val elapsed: Long = 0, val length: Long = 0, val order: Order = Order.LOOP,
    val until: Long = 0, val error: String = "", val loading: Boolean = false, val buffered: Long = 0,
    val isPlaying: Boolean = false
) {
    val track get() = queue.getOrNull(index)
}

internal object Music {
    var readingTrack:String?=null
    val state = MutableStateFlow(Deck())
    var pending: Deck? = null
        private set
    fun takeQueue():Deck? = pending.also { pending=null }
    fun start(context: Context, tracks: List<Track>, song: Track, offset:Long=0L) {
        if (tracks.isEmpty()) return
        val prev = state.value
        pending = Deck(tracks, tracks.indexOf(song).coerceAtLeast(0), elapsed=offset.coerceAtLeast(0),order = prev.order, until = prev.until)
        runCatching { context.startForegroundService(Intent(context, MusicService::class.java).setAction("load")) }
            .onFailure {
                pending = null
                android.widget.Toast.makeText(context,"暂时无法启动音乐服务", android.widget.Toast.LENGTH_SHORT).show()
            }
    }
    fun send(context: Context, action: String, value: Long = 0) {
        if (state.value.track != null || pending!=null) context.startService(Intent(context,MusicService::class.java)
            .setAction(action).putExtra("value",value))
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class MusicService : Service() {
    private lateinit var engine: ExoPlayer
    private lateinit var session: MediaSession
    private val handler = Handler(Looper.getMainLooper())
    private val library by lazy { MusicLibrary(this) }
    private val prefs by lazy { getSharedPreferences("starlight_music",0) }
    private val sound by lazy { RoomSound(this,prefs) }
    private var savedAt=0L
    private val channel = "stellar_music"
    private val notificationId = 8246
    private var active = false
    private var lastId = ""
    private var pausedSince = 0L
    private var queue = emptyList<Track>()
    private var until = 0L
    private var order = Order.LOOP
    private var error = ""
    private val ticker = object: Runnable {
        override fun run() {
            val now = SystemClock.elapsedRealtime()
            if (until > 0 && now >= until || pausedSince > 0 && now - pausedSince >= 900000) {
                command("stop")
                return
            }
            publish(false)
            handler.postDelayed(this, 500)
        }
    }

    override fun onBind(intent: Intent?) = null
    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(channel,"星光音乐",NotificationManager.IMPORTANCE_LOW))
        order = Order.entries.getOrElse(prefs.getInt("order",0)) { Order.LOOP }
        session = MediaSession(this,"StarMusic")
        session.setCallback(object: MediaSession.Callback() {
            override fun onPlay() = command("play")
            override fun onPause() = command("pause")
            override fun onStop() = command("stop")
            override fun onSkipToNext() = command("next")
            override fun onSkipToPrevious() = command("prev")
            override fun onSeekTo(pos: Long) = command("seek",pos)
        })
        engine = ExoPlayer.Builder(this).build().apply {
            setAudioAttributes(AudioAttributes.DEFAULT,true)
            setHandleAudioBecomingNoisy(true)
            setWakeMode(C.WAKE_MODE_LOCAL)
            addListener(object: Player.Listener {
                override fun onPlayerError(e: PlaybackException) {
                    error = when (e.errorCode) {
                        PlaybackException.ERROR_CODE_IO_NO_PERMISSION -> "权限失效，请在歌曲菜单重新选择文件授权"
                        PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND -> "找不到文件，请确认下载位置或重新选文件"
                        PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
                        PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED -> "无法识别音频，请检查下载是否完整或在原应用播放"
                        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
                        PlaybackException.ERROR_CODE_DECODING_FAILED -> "设备无法解码此音频，请尝试普通 MP3 或 FLAC"
                        else -> if (queue.getOrNull(engine.currentMediaItemIndex)?.id?.startsWith("file:") == true)
                            "读取失败，请在歌曲菜单重新选文件或点此重试" else "无法播放，请检查音频链接或点此重试"
                    }
                    engine.pause()
                    publish(true)
                }
                override fun onEvents(player: Player, events: Player.Events) {
                    if (events.containsAny(Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_PLAYBACK_STATE_CHANGED,
                            Player.EVENT_IS_PLAYING_CHANGED, Player.EVENT_PLAY_WHEN_READY_CHANGED, Player.EVENT_POSITION_DISCONTINUITY))
                        publish(true)
                }
            })
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val next = if(intent?.action=="load") Music.takeQueue() else null
        val deck = next ?: Music.state.value
        if (deck.track == null) { stopSelf(); return START_NOT_STICKY }
        if (next!=null || !active) {
            active = false
            error = ""
            queue = deck.queue
            prefs.edit().putString("lastQueue",org.json.JSONArray(queue.map{it.id}).toString()).apply()
            until = deck.until
            startForeground(notificationId, notification(deck))
            session.isActive = true
            engine.setMediaItems(queue.map { MediaItem.Builder().setMediaId(it.id).setUri(it.uri)
                .apply { if (it.uri.substringBefore('?').endsWith(".m3u8",true)) setMimeType(MimeTypes.APPLICATION_M3U8) }.build() },
                deck.index,deck.elapsed)
            setOrder()
            active = true
            engine.prepare()
            engine.play()
            handler.removeCallbacks(ticker)
            ticker.run()
        } else if (intent != null) command(intent.action.orEmpty(), intent.getLongExtra("value",0))
        return START_NOT_STICKY
    }
    private fun setOrder() {
        engine.shuffleModeEnabled = order == Order.SHUFFLE
        engine.repeatMode = if (order == Order.ONE) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_ALL
    }
    private fun command(action: String, value: Long = 0L) {
        if (!active) return
        when(action) {
            "toggle" -> return command(if (engine.playWhenReady) "pause" else "play")
            "pause" -> engine.pause()
            "play" -> {
                error = ""
                if (engine.playbackState == Player.STATE_IDLE) engine.prepare()
                engine.play()
            }
            "next", "prev", "item" -> {
                val index = when(action) {
                    "next" -> engine.nextMediaItemIndex
                    "prev" -> engine.previousMediaItemIndex
                    else -> value.toInt()
                }
                if (index in queue.indices) engine.seekToDefaultPosition(index)
                else engine.seekTo(0)
                command("play")
            }
            "seek" -> engine.seekTo(value.coerceAtLeast(0))
            "up","down" -> {
                val from=value.toInt()
                val to=from+if(action=="up") -1 else 1
                if(from in queue.indices && to in queue.indices) {
                    queue=queue.toMutableList().apply {add(to,removeAt(from))}
                    engine.moveMediaItem(from,to)
                    prefs.edit().putString("lastQueue",org.json.JSONArray(queue.map{it.id}).toString()).apply()
                }
            }
            "order" -> {
                order = Order.entries[(order.ordinal + 1) % Order.entries.size]
                prefs.edit().putInt("order", order.ordinal).apply()
                setOrder()
            }
            "timer" -> until = if (value > 0) SystemClock.elapsedRealtime() + value * 60000L else 0
            "stop" -> {
                sound.release()
                active = false
                handler.removeCallbacks(ticker)
                session.isActive = false
                engine.stop()
                Music.state.value = Deck(order=order)
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return
            }
        }
        publish(true)
    }

    private fun publish(notify: Boolean) {
        if (!active) return
        val index = engine.currentMediaItemIndex
        val song = queue.getOrNull(index) ?: return
        val state = Deck(queue,index,engine.playWhenReady,engine.currentPosition.coerceAtLeast(0),
            engine.duration.coerceAtLeast(0),order,until,error,engine.playbackState == Player.STATE_BUFFERING,
            engine.bufferedPosition.coerceAtLeast(0),isPlaying=engine.isPlaying)
        Music.state.value = state
        sound.sync(engine,state)
        if(notify || SystemClock.elapsedRealtime()-savedAt>4000) {
            prefs.edit().putString("lastSong",song.id).putLong("lastMs",state.elapsed).apply()
            savedAt=SystemClock.elapsedRealtime()
        }
        if (state.play) pausedSince = 0 else if (pausedSince == 0L) pausedSince = SystemClock.elapsedRealtime()
        if (engine.isPlaying && lastId != song.id && !song.id.startsWith("ambient:")) {
            lastId = song.id
            library.played(song.id)
        }
        if (!notify) return
        session.setMetadata(MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE,song.title)
            .putString(MediaMetadata.METADATA_KEY_ARTIST,song.artist)
            .putLong(MediaMetadata.METADATA_KEY_DURATION,state.length).build())
        session.setPlaybackState(PlaybackState.Builder().setActions(PlaybackState.ACTION_PLAY_PAUSE or
            PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_SKIP_TO_NEXT or
            PlaybackState.ACTION_SKIP_TO_PREVIOUS or PlaybackState.ACTION_SEEK_TO or PlaybackState.ACTION_STOP)
            .setState(if (state.play) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED,
                state.elapsed, if (engine.isPlaying) 1f else 0f).build())
        getSystemService(NotificationManager::class.java).notify(notificationId,notification(state))
    }
    private fun notification(deck: Deck): Notification {
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        fun button(icon: Int, name: String, action: String) = Notification.Action.Builder(
            android.graphics.drawable.Icon.createWithResource(this,icon), name, PendingIntent.getService(this, 0,
                Intent(this,MusicService::class.java).setAction(action),flags)).build()
        return Notification.Builder(this,channel).setContentTitle(deck.track?.title).setContentText(deck.track?.artist)
            .setSmallIcon(android.R.drawable.ic_media_play).setOnlyAlertOnce(true).setShowWhen(false)
            .setContentIntent(PendingIntent.getActivity(this,0,Intent(this,MainActivity::class.java),flags))
            .setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken).setShowActionsInCompactView(0,1,2))
            .addAction(button(android.R.drawable.ic_media_previous,"上一首","prev"))
            .addAction(if (deck.play) button(android.R.drawable.ic_media_pause,"暂停","pause")
                else button(android.R.drawable.ic_media_play,"播放","play"))
            .addAction(button(android.R.drawable.ic_media_next,"下一首","next"))
            .addAction(button(android.R.drawable.ic_menu_close_clear_cancel,"关闭","stop"))
            .build()
    }
    override fun onDestroy() {
        active = false
        handler.removeCallbacksAndMessages(null)
        session.release()
        sound.release()
        engine.release()
        Music.state.value = Deck(order=order)
        super.onDestroy()
    }
}
