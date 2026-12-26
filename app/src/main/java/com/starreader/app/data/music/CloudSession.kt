package com.starreader.app.data.music

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.DocumentsContract
import android.provider.Settings
import android.service.notification.NotificationListenerService
import androidx.annotation.MainThread
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

internal data class CloudEntry(
    val id: Long, val title: String, val artist: String = "", val mediaId: String? = null
)

internal data class CloudState(
    val enabled: Boolean = false, val authorized: Boolean = false, val connected: Boolean = false,
    val title: String = "", val artist: String = "", val album: String = "", val cover: Bitmap? = null,
    val playing: Boolean = false, val loading: Boolean = false, val elapsed: Long = 0L,
    val length: Long = 0L, val actions: Long = 0L, val queue: List<CloudEntry> = emptyList(),
    val activeId: Long = -1L, val mediaId: String? = null
)

/** Android authorizes access to active sessions through this component. No notification callbacks. */
class CloudSessionListener : NotificationListenerService() {
    override fun onListenerConnected() {
        super.onListenerConnected()
        CloudSession.refresh(applicationContext)
    }

    override fun onListenerDisconnected() {
        CloudSession.disconnected()
        super.onListenerDisconnected()
    }
}

private const val CLOUD_PACKAGE = "com.netease.cloudmusic"
private const val READ = Intent.FLAG_GRANT_READ_URI_PERMISSION

internal fun PlaybackState.cloudPosition(duration: Long, now: Long): Long {
    if (position == PlaybackState.PLAYBACK_POSITION_UNKNOWN) return 0
    val advanced = if (state == PlaybackState.STATE_PLAYING && lastPositionUpdateTime in 1..now &&
        playbackSpeed.isFinite()) (now - lastPositionUpdateTime) * playbackSpeed.toDouble() else 0.0
    return (position + advanced).toLong().coerceIn(0, duration.takeIf { it > 0 } ?: Long.MAX_VALUE)
}

internal fun cloudEntries(items: List<MediaSession.QueueItem>?): List<CloudEntry> {
    val byId = LinkedHashMap<Long, CloudEntry?>()
    items.orEmpty().forEach { item ->
        val id = item.queueId
        if (id == MediaSession.QueueItem.UNKNOWN_ID.toLong()) return@forEach
        val info = item.description
        // An ambiguous queue id cannot be safely sent to skipToQueueItem.
        byId[id] = if (id in byId) null else CloudEntry(id, info.title?.toString().orEmpty(),
            info.subtitle?.toString().orEmpty(), info.mediaId?.takeIf { it.isNotBlank() })
    }
    return byId.values.filterNotNull()
}

/** All service and controller callbacks share the main looper with UI commands. */
internal object CloudSession {
    private val handler = Handler(Looper.getMainLooper())
    private val output = MutableStateFlow(CloudState())
    val state: StateFlow<CloudState> = output.asStateFlow()
    private var app: Context? = null
    private var manager: MediaSessionManager? = null
    private var active: Connection? = null
    private var fallback: MediaController? = null
    private var granted: Uri? = null
    private val expireGrant = Runnable { revoke() }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("cloud_session", Context.MODE_PRIVATE)
    private fun component(ctx: Context) = ComponentName(ctx, CloudSessionListener::class.java)

    internal fun authorized(ctx: Context): Boolean = runCatching {
        val name = component(ctx)
        if (Build.VERSION.SDK_INT >= 27) {
            ctx.getSystemService(NotificationManager::class.java)?.isNotificationListenerAccessGranted(name) == true
        } else {
            Settings.Secure.getString(ctx.contentResolver, "enabled_notification_listeners")
                .orEmpty().split(':').any { ComponentName.unflattenFromString(it) == name }
        }
    }.getOrDefault(false)

    private fun revoke() {
        handler.removeCallbacks(expireGrant)
        val uri = granted ?: return
        granted = null
        runCatching { app?.revokeUriPermission(CLOUD_PACKAGE, uri, READ) }
    }

    private fun detach() {
        revoke()
        val old = active
        active = null
        if (old != null) {
            handler.removeCallbacks(old.tick)
            runCatching { old.controller.unregisterCallback(old) }
        }
        output.value = CloudState(output.value.enabled, output.value.authorized)
    }

    private fun stop(enabled: Boolean, authorized: Boolean) {
        if (!enabled || !authorized) CloudRecent.clear()
        fallback = null
        detach()
        val old = manager
        manager = null
        runCatching { old?.removeOnActiveSessionsChangedListener(sessions) }
        app = null
        output.value = CloudState(enabled, authorized)
    }

    @MainThread
    internal fun disconnected() = stop(output.value.enabled, false)

    @MainThread
    fun enable(ctx: Context, on: Boolean) {
        prefs(ctx).edit().putBoolean("enabled", on).apply()
        refresh(ctx)
    }

    /** An explicitly connected Android MediaBrowser can expose a session before it becomes active. */
    @MainThread
    fun browser(ctx: Context, token: MediaSession.Token?) {
        val context = ctx.applicationContext
        if (!prefs(context).getBoolean("enabled", false) || !authorized(context)) {
            refresh(context)
            return
        }
        if (token == null && fallback == null) return
        if (manager == null) refresh(context)
        if (manager == null) return
        fallback = token?.let {
            runCatching { MediaController(context, it).takeIf { c -> c.packageName == CLOUD_PACKAGE } }.getOrNull()
        }
        refresh(context)
    }

    @MainThread
    fun refresh(ctx: Context) {
        val context = ctx.applicationContext
        val enabled = prefs(context).getBoolean("enabled", false)
        val access = authorized(context)
        if (!enabled || !access) return stop(enabled, access)
        val service = context.getSystemService(MediaSessionManager::class.java) ?: return stop(true, true)
        if (manager !== service) {
            stop(true, true)
            app = context
            manager = service
            try {
                service.addOnActiveSessionsChangedListener(sessions, component(context), handler)
            } catch (_: SecurityException) {
                return disconnected()
            } catch (_: RuntimeException) {
                return stop(true, true)
            }
        }
        try {
            select(service.getActiveSessions(component(context)))
        } catch (_: SecurityException) {
            disconnected()
        } catch (_: RuntimeException) {
            detach()
        }
    }

    private val sessions: MediaSessionManager.OnActiveSessionsChangedListener =
        MediaSessionManager.OnActiveSessionsChangedListener { controllers ->
            val context = app ?: return@OnActiveSessionsChangedListener
            if (authorized(context)) select(controllers.orEmpty()) else disconnected()
        }

    private fun target(controllers: List<MediaController>): MediaController? {
        val candidates = controllers.filter { it.packageName == CLOUD_PACKAGE }
        return candidates.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
            ?: fallback?.takeIf { it.playbackState?.state == PlaybackState.STATE_PLAYING }
            ?: candidates.firstOrNull() ?: fallback
    }

    private fun select(controllers: List<MediaController>) {
        try {
            val controller = target(controllers) ?: return detach()
            val old = active
            if (old != null && old.controller.sessionToken == controller.sessionToken) {
                old.read()
                return
            }
            detach()
            val next = Connection(controller)
            active = next
            controller.registerCallback(next, handler)
            next.read()
        } catch (_: SecurityException) {
            disconnected()
        } catch (_: RuntimeException) {
            detach()
        }
    }

    private class Connection(val controller: MediaController) : MediaController.Callback() {
        private var playback: PlaybackState? = null
        private var metadata: MediaMetadata? = null
        private var queue: List<CloudEntry> = emptyList()
        private var lastAccessCheck = SystemClock.elapsedRealtime()
        val tick = object : Runnable {
            override fun run() {
                if (active !== this@Connection) return
                val current = output.value
                if (!current.playing) return
                val now = SystemClock.elapsedRealtime()
                if (now - lastAccessCheck >= 4_000) {
                    lastAccessCheck = now
                    if (app?.let(::authorized) != true) return disconnected()
                }
                val elapsed = playback?.cloudPosition(current.length, now) ?: return
                output.value = current.copy(elapsed = elapsed)
                handler.postDelayed(this, 500)
            }
        }

        fun read() {
            playback = controller.playbackState
            metadata = controller.metadata
            queue = cloudEntries(controller.queue)
            publish()
        }

        override fun onSessionDestroyed() {
            if (active !== this) return
            if (fallback?.sessionToken == controller.sessionToken) fallback = null
            detach()
        }

        override fun onPlaybackStateChanged(state: PlaybackState?) {
            if (active !== this) return
            playback = state
            if (state == null || state.state == PlaybackState.STATE_STOPPED ||
                state.state == PlaybackState.STATE_ERROR) revoke()
            publish()
        }

        override fun onMetadataChanged(value: MediaMetadata?) {
            if (active !== this) return
            metadata = value
            publish()
        }

        override fun onQueueChanged(items: MutableList<MediaSession.QueueItem>?) {
            if (active !== this) return
            queue = cloudEntries(items)
            publish()
        }

        private fun publish() {
            val context = app ?: return
            if (!authorized(context)) return disconnected()
            handler.removeCallbacks(tick)
            val p = playback
            val m = metadata
            val id = p?.activeQueueItemId ?: -1L
            val song = queue.firstOrNull { it.id == id }
            val duration = m?.getLong(MediaMetadata.METADATA_KEY_DURATION)?.coerceAtLeast(0L) ?: 0L
            fun text(key: String) = m?.getText(key)?.toString()?.trim()?.takeIf { it.isNotEmpty() }
            val next = CloudState(enabled = true, authorized = true, connected = true,
                title = text(MediaMetadata.METADATA_KEY_TITLE) ?: text(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
                    ?: song?.title.orEmpty(),
                artist = text(MediaMetadata.METADATA_KEY_ARTIST) ?: text(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
                    ?: text(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE) ?: song?.artist.orEmpty(),
                album = text(MediaMetadata.METADATA_KEY_ALBUM).orEmpty(),
                cover = (m?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                    ?: m?.getBitmap(MediaMetadata.METADATA_KEY_ART)
                    ?: m?.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON))?.takeUnless { it.isRecycled },
                playing = p?.state == PlaybackState.STATE_PLAYING,
                loading = when (p?.state) {
                    PlaybackState.STATE_BUFFERING, PlaybackState.STATE_CONNECTING,
                    PlaybackState.STATE_SKIPPING_TO_NEXT, PlaybackState.STATE_SKIPPING_TO_PREVIOUS,
                    PlaybackState.STATE_SKIPPING_TO_QUEUE_ITEM -> true
                    else -> false
                },
                elapsed = p?.cloudPosition(duration, SystemClock.elapsedRealtime()) ?: 0L,
                length = duration, actions = p?.actions ?: 0L, queue = queue, activeId = id,
                mediaId = text(MediaMetadata.METADATA_KEY_MEDIA_ID) ?: song?.mediaId)
            if (output.value != next && next.title.isNotBlank()) CloudRecent.observe(next)
            output.value = next
            if (next.playing) handler.postDelayed(tick, 500)
        }
    }

    // A successful return means Android accepted the request for dispatch, never that playback started.
    private inline fun send(required: Long, request: (MediaController, CloudState) -> String?): String? {
        val prior = output.value
        if (!prior.enabled) return "请先开启网易云联动"
        val context = app ?: return if (prior.authorized) "播放联动暂不可用，请刷新" else "请先授权通知使用权"
        if (!authorized(context)) {
            disconnected()
            return "授权已失效，请重新授权通知使用权"
        }
        val session = active ?: return "未连接网易云音乐，请先在网易云播放一首歌"
        return try {
            val latest = manager?.getActiveSessions(component(context)).orEmpty()
            if (target(latest)?.sessionToken != session.controller.sessionToken) {
                select(latest)
                return "网易云播放会话已变化，请确认后再试"
            }
            val controller = session.controller
            if (((controller.playbackState?.actions ?: 0L) and required) == 0L)
                return "当前网易云播放会话不支持这项操作"
            request(controller, prior)
        } catch (_: SecurityException) {
            if (!authorized(context)) disconnected()
            "系统没有允许这次播放操作，请检查授权"
        } catch (_: RuntimeException) {
            "未能提交播放请求，请刷新网易云联动"
        }
    }

    @MainThread
    fun command(action: String, value: Long = 0L): String? {
        val required = when (action) {
            "play" -> PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PLAY_PAUSE
            "pause" -> PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE
            "next" -> PlaybackState.ACTION_SKIP_TO_NEXT
            "prev" -> PlaybackState.ACTION_SKIP_TO_PREVIOUS
            "seek" -> PlaybackState.ACTION_SEEK_TO
            "item" -> PlaybackState.ACTION_SKIP_TO_QUEUE_ITEM
            else -> return "未知的播放操作"
        }
        return send(required) { controller, prior ->
            val controls = controller.transportControls
            when (action) {
                "play" -> controls.play()
                "pause" -> controls.pause()
                "next" -> controls.skipToNext()
                "prev" -> controls.skipToPrevious()
                "seek" -> {
                    if (value < 0 || prior.length <= 0 || value > prior.length) return@send "进度超出可用范围"
                    if (prior.activeId != (controller.playbackState?.activeQueueItemId ?: -1L))
                        return@send "歌曲已切换，请重新选择进度"
                    controls.seekTo(value)
                }
                "item" -> {
                    val selected = prior.queue.singleOrNull { it.id == value }
                    if (selected == null || selected != cloudEntries(controller.queue).singleOrNull { it.id == value })
                        return@send "网易云队列已变化，请重新选择歌曲"
                    controls.skipToQueueItem(value)
                }
            }
            if (action == "next" || action == "prev" || action == "item") revoke()
            null
        }
    }

    @MainThread
    fun step(plan: CloudSteps, index: Int): String? {
        val next = plan.action == "next"
        val required = if (next) PlaybackState.ACTION_SKIP_TO_NEXT else PlaybackState.ACTION_SKIP_TO_PREVIOUS
        return send(required) { controller, prior ->
            val expected = if (index == 0) plan.start else plan.targets[index - 1]
            val fresh = cloudEntries(controller.queue)
            val from = fresh.indexOf(expected)
            if (prior.loading || prior.currentEntry() != expected || from < 0 ||
                fresh.getOrNull(from + (if (next) 1 else -1)) != plan.targets[index])
                return@send "播放顺序已变化，已停止切换"
            if (next) controller.transportControls.skipToNext() else controller.transportControls.skipToPrevious()
            revoke()
            null
        }
    }

    @MainThread
    fun playFile(ctx: Context, uri: Uri): String? {
        if (uri.scheme != "content" || uri.authority.isNullOrBlank() || uri.pathSegments.isEmpty() ||
            (DocumentsContract.isTreeUri(uri) && uri.lastPathSegment == DocumentsContract.getTreeDocumentId(uri)))
            return "请选择可共享的本地音频文件"
        return send(PlaybackState.ACTION_PLAY_FROM_URI) { controller, _ ->
            revoke()
            try {
                ctx.applicationContext.grantUriPermission(CLOUD_PACKAGE, uri, READ)
                granted = uri
                controller.transportControls.playFromUri(uri, null)
                // Limit access to the initial file-open window even if the other app ignores the request.
                handler.postDelayed(expireGrant, 30_000)
                null
            } catch (_: RuntimeException) {
                revoke()
                "未能把这首歌交给网易云，请检查文件授权"
            }
        }
    }

    @MainThread
    fun search(query: String): String? {
        if (query.isBlank()) return "请输入歌曲名"
        return send(PlaybackState.ACTION_PLAY_FROM_SEARCH) { controller, _ ->
            controller.transportControls.playFromSearch(query.trim(), null)
            revoke()
            null
        }
    }

    @MainThread
    fun playId(id: String): String? {
        if (id.isBlank()) return "没有可用的歌曲标识"
        return send(PlaybackState.ACTION_PLAY_FROM_MEDIA_ID) { controller, prior ->
            if (prior.mediaId != id && prior.queue.none { it.mediaId == id } &&
                CloudRecent.items.value.none { it.mediaId == id }) return@send "这首歌没有可用的网易云播放记录"
            controller.transportControls.playFromMediaId(id, android.os.Bundle())
            revoke()
            null
        }
    }
}
