package com.starreader.app.tts

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.widget.Toast
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.media.app.NotificationCompat as MediaNotificationCompat
import com.starreader.app.MainActivity
import com.starreader.app.StarReaderApp
import com.starreader.app.data.prefs.ReaderPreferences
import kotlinx.coroutines.flow.first
import com.starreader.app.data.prefs.TtsEngineKind
import com.starreader.app.data.prefs.TtsSettings
import com.starreader.app.data.repo.LibraryRepository
import com.starreader.app.ui.reader.InlineGlyphStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 本机系统 TTS 已安装的离线/在线语音包音色 */
data class LocalVoiceItem(
    val name: String,
    val label: String,
    val isNetwork: Boolean
)

/** 听书对外暴露的状态，阅读页据此做高亮、跟随滚动与三引擎 UI 反馈 */
data class TtsState(
    val active: Boolean = false,
    val playing: Boolean = false,
    val bookId: Long = 0L,
    val bookTitle: String = "",
    val chapterIndex: Int = 0,
    val chapterTitle: String = "",
    val currentIndex: Int = 0,
    val sentenceCount: Int = 0,
    val currentSentence: Sentence? = null,
    val currentRole: TtsRoleType = TtsRoleType.NARRATION,
    val currentRoleSlot: RoleSlot = RoleSlot.NARRATOR,
    val currentEmotion: TtsEmotion = TtsEmotion.NEUTRAL,
    val engine: TtsEngineKind = TtsEngineKind.default,
    val offlineFallback: Boolean = false,
    val fallbackEngineLabel: String = "",
    val voice: String = "",
    val speed: Float = 1f,
    val pitchHz: Int = 0,
    val localVoices: List<LocalVoiceItem> = emptyList(),
    val sherpaNumSpeakers: Int = 1,
    val message: String? = null
)

/**
 * 统一三引擎「声情并茂」听书前台服务：
 * - 共享 [ExpressiveTtsScriptBuilder]（旁白/对话双音色分轨 + 标点情绪韵律 + 真实呼吸停顿）；
 * - 统一调度 [EdgeExpressiveTtsEngine] / [LocalExpressiveTtsEngine] / [SherpaOnnxExpressiveTtsEngine]；
 * - 完整保留 MediaSession、锁屏媒体通知、音频焦点、耳机拔出暂停、定时关闭与听书时长统计。
 */
class TtsService : Service() {

    companion object {
        private val _state = MutableStateFlow(TtsState())
        val state: StateFlow<TtsState> = _state.asStateFlow()

        const val ACTION_START = "com.starreader.app.tts.action.START"
        const val ACTION_TOGGLE = "com.starreader.app.tts.action.TOGGLE"
        const val ACTION_NEXT = "com.starreader.app.tts.action.NEXT"
        const val ACTION_PREV = "com.starreader.app.tts.action.PREV"
        const val ACTION_STOP = "com.starreader.app.tts.action.STOP"
        const val ACTION_TIMER = "com.starreader.app.tts.action.TIMER"

        private const val EXTRA_BOOK_ID = "bookId"
        private const val EXTRA_CHAPTER = "chapterIndex"
        private const val EXTRA_FROM_CHAR = "fromChar"
        private const val EXTRA_MINUTES = "minutes"

        private const val CHANNEL_ID = "tts_playback"
        private const val NOTIFICATION_ID = 0x5A11

        fun start(context: Context, bookId: Long, chapterIndex: Int, fromCharOffset: Int) {
            val intent = Intent(context, TtsService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_BOOK_ID, bookId)
                putExtra(EXTRA_CHAPTER, chapterIndex)
                putExtra(EXTRA_FROM_CHAR, fromCharOffset)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun send(context: Context, action: String) {
            val intent = Intent(context, TtsService::class.java).apply { this.action = action }
            ContextCompat.startForegroundService(context, intent)
        }

        fun setTimer(context: Context, minutes: Int) {
            val intent = Intent(context, TtsService::class.java).apply {
                action = ACTION_TIMER
                putExtra(EXTRA_MINUTES, minutes)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) = send(context, ACTION_STOP)
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var repository: LibraryRepository
    private lateinit var preferences: ReaderPreferences
    private lateinit var edgeEngine: EdgeExpressiveTtsEngine
    private lateinit var localEngine: LocalExpressiveTtsEngine
    private lateinit var sherpaEngine: SherpaOnnxExpressiveTtsEngine
    private lateinit var customHttpEngine: CustomHttpTtsEngine
    private lateinit var sherpaModelManager: SherpaModelManager
    private val roleDirector = LocalRoleDirector()

    private var activeEngine: TtsPlaybackEngine? = null
    private var currentSettings: TtsSettings = TtsSettings()
    private var settingsInitialized = false
    private var fallbackTarget: TtsEngineType? = null

    private var bookId = 0L
    private var bookTitle = ""
    private var chapterIndex = 0
    private var chapterTitle = ""
    private var chapterRawContent = ""
    private var chapterCharCount = 0
    private var ttsCharCount = 0
    private var segments: List<TtsSegment> = emptyList()
    private var currentIndex = 0

    private var playing = false
    private var paused = false
    private var forceOffline = false
    private var stopAfterChapter = false

    private var timerJob: Job? = null
    private var audioManager: AudioManager? = null
    private var focusRequest: AudioFocusRequest? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var mediaSession: MediaSessionCompat? = null
    private var noisyReceiverRegistered = false
    private var listenSegmentStartMs: Long = 0L

    private val becomingNoisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                pausePlayback()
            }
        }
    }

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> pausePlayback()
            AudioManager.AUDIOFOCUS_GAIN -> resumePlayback()
            else -> Unit
        }
    }

    override fun onCreate() {
        super.onCreate()
        val app = application as StarReaderApp
        repository = app.container.repository
        preferences = app.container.preferences
        edgeEngine = EdgeExpressiveTtsEngine(this)
        localEngine = LocalExpressiveTtsEngine(this)
        sherpaModelManager = app.container.sherpaModelManager
        sherpaEngine = SherpaOnnxExpressiveTtsEngine(sherpaModelManager)
        customHttpEngine = CustomHttpTtsEngine(this)
        audioManager = getSystemService(Context.AUDIO_SERVICE) as? AudioManager

        createNotificationChannel()
        initMediaSession()

        // 后台预初始化本地系统语音以扫描已安装中文音色
        scope.launch {
            if (localEngine.initialize(currentSettings.toPlaybackConfig()).isSuccess) {
                _state.update { it.copy(localVoices = localEngine.getInstalledVoices()) }
            }
        }

        // 监听 Sherpa 模型说话人数量
        scope.launch {
            sherpaEngine.loadedNumSpeakers.collect { num ->
                _state.update { it.copy(sherpaNumSpeakers = num) }
            }
        }

        // 监听三引擎配置变化，播放中实时生效
        scope.launch {
            preferences.ttsSettings.collect { newSettings ->
                val old = currentSettings
                val changed = settingsInitialized && old != newSettings
                val scriptChanged = changed && (
                    old.dualRoleEnabled != newSettings.dualRoleEnabled ||
                        old.multiRoleEnabled != newSettings.multiRoleEnabled ||
                        old.expressiveProsodyEnabled != newSettings.expressiveProsodyEnabled
                    )
                currentSettings = newSettings
                settingsInitialized = true

                if (changed && (newSettings.engine == TtsEngineKind.EDGE || newSettings.engine == TtsEngineKind.CUSTOM_HTTP)) {
                    forceOffline = false
                    fallbackTarget = null
                }

                _state.update {
                    it.copy(
                        voice = newSettings.voice,
                        speed = newSettings.speed,
                        pitchHz = newSettings.pitchHz,
                        engine = newSettings.engine,
                        offlineFallback = forceOffline
                    )
                }

                if (changed && playing && chapterRawContent.isNotEmpty()) {
                    val curChar = segments.getOrNull(currentIndex)?.startChar ?: 0
                    if (scriptChanged) {
                        rebuildSegments(curChar)
                    }
                    startEngineFrom(currentIndex)
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        startForegroundSafely(buildNotification())

        when (action) {
            ACTION_START -> {
                val id = intent.getLongExtra(EXTRA_BOOK_ID, 0L)
                val chapter = intent.getIntExtra(EXTRA_CHAPTER, 0)
                val fromChar = intent.getIntExtra(EXTRA_FROM_CHAR, 0)
                scope.launch { beginReading(id, chapter, fromChar) }
            }

            ACTION_TOGGLE -> if (playing) pausePlayback() else resumePlayback()

            ACTION_NEXT -> {
                if (segments.isNotEmpty()) {
                    val next = (currentIndex + 1).coerceAtMost(segments.lastIndex)
                    startEngineFrom(next)
                }
            }

            ACTION_PREV -> {
                if (segments.isNotEmpty()) {
                    val prev = (currentIndex - 1).coerceAtLeast(0)
                    startEngineFrom(prev)
                }
            }

            ACTION_STOP -> stopEverything()
            ACTION_TIMER -> setTimer(intent.getIntExtra(EXTRA_MINUTES, 0))
            else -> Unit
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        flushListeningDuration()
        unregisterNoisyReceiver()
        timerJob?.cancel()
        stopAllEngines()
        edgeEngine.release()
        localEngine.release()
        sherpaEngine.release()
        customHttpEngine.release()
        mediaSession?.isActive = false
        mediaSession?.release()
        mediaSession = null
        abandonFocus()
        releaseWakeLock()
        scope.cancel()
        _state.update { TtsState() }
        super.onDestroy()
    }

    // ---------------- 朗读主流程 ----------------

    private suspend fun beginReading(id: Long, chapter: Int, fromChar: Int) {
        bookId = id
        forceOffline = false
        fallbackTarget = null
        roleDirector.bindBook(id)
        val book = repository.getBook(id) ?: run {
            _state.update { it.copy(message = "找不到这本书") }
            return
        }
        bookTitle = book.title
        acquireFocus()
        acquireWakeLock()
        registerNoisyReceiver()
        mediaSession?.isActive = true
        loadChapter(chapter, fromChar)
    }

    private suspend fun loadChapter(index: Int, fromChar: Int) {
        val chapter = repository.getChapter(bookId, index)
        val raw = repository.readChapter(bookId, index)
        val clean = InlineGlyphStore.stripTokens(raw)
        if (clean.isBlank()) {
            stopEverything("本章没有可朗读的文本")
            return
        }
        chapterIndex = index
        chapterTitle = chapter?.title ?: "第 ${index + 1} 章"
        val reading = preferences.settingsForBook(bookId).first()
        com.starreader.app.data.prefs.ChineseTextConverter.warmUp(reading.chineseConvertMode, reading.convertTaiwanPhrases)
        chapterRawContent = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            com.starreader.app.data.prefs.ChineseTextConverter.convertReaderText(clean, reading.chineseConvertMode, reading.convertTaiwanPhrases)
        }
        chapterCharCount = clean.length
        ttsCharCount = chapterRawContent.length
        val mappedFrom = if (chapterCharCount == 0) 0 else
            ((fromChar.toLong() * ttsCharCount) / chapterCharCount).toInt()
        rebuildSegments(mappedFrom)
        if (segments.isEmpty()) {
            stopEverything("本章没有可朗读的文本")
            return
        }
        paused = false
        startEngineFrom(currentIndex)
    }

    private fun rebuildSegments(fromChar: Int) {
        segments = ExpressiveTtsScriptBuilder.buildForChapter(
            chapterText = chapterRawContent,
            dualRoleEnabled = currentSettings.dualRoleEnabled,
            expressiveProsodyEnabled = currentSettings.expressiveProsodyEnabled,
            multiRoleEnabled = currentSettings.multiRoleEnabled,
            roleDirector = roleDirector
        )
        currentIndex = segments.indexOfFirst { it.endChar > fromChar }.coerceAtLeast(0)
    }

    private fun resolveTargetEngine(): TtsPlaybackEngine {
        if (forceOffline) {
            return when (fallbackTarget) {
                TtsEngineType.SHERPA_ONNX -> sherpaEngine
                else -> localEngine
            }
        }
        return when (currentSettings.engine) {
            TtsEngineKind.SHERPA -> sherpaEngine
            TtsEngineKind.SYSTEM -> localEngine
            TtsEngineKind.CUSTOM_HTTP -> customHttpEngine
            TtsEngineKind.EDGE -> edgeEngine
        }
    }

    private fun startEngineFrom(startIdx: Int) {
        if (segments.isEmpty()) {
            gotoNextChapter()
            return
        }
        val safeIdx = startIdx.coerceIn(0, segments.lastIndex)
        currentIndex = safeIdx
        paused = false

        stopAllEngines()
        val targetEngine = resolveTargetEngine()
        activeEngine = targetEngine
        publish(playing = true)

        val config = currentSettings.toPlaybackConfig()
        val spokenBook = bookId
        val spokenChapter = chapterIndex
        var visitSent = false
        targetEngine.playSegments(
            segments = segments,
            startIndex = safeIdx,
            config = config,
            onSegmentStarted = { idx, seg ->
                currentIndex = idx
                publish(playing = true, role = seg.roleType, slot = seg.roleSlot, emotion = seg.emotion)
                if (!visitSent) {
                    visitSent = true
                    scope.launch { repository.markChapterShown(spokenBook, spokenChapter, null) }
                }
                syncProgress(seg)
            },
            onCompleted = {
                if (playing) gotoNextChapter()
            },
            onError = { errMsg ->
                if (!playing) return@playSegments
                val isOnlineEngine = targetEngine.engineType == TtsEngineType.EDGE_ONLINE ||
                    targetEngine.engineType == TtsEngineType.CUSTOM_HTTP
                if (isOnlineEngine && !forceOffline) {
                    val retryIndex = targetEngine.playbackState.value.currentSegmentIndex
                        .takeIf { it in safeIdx..segments.lastIndex } ?: currentIndex
                    // 优先无缝降级到已就绪的 Sherpa-ONNX 离线 AI，否则降级到本地系统 TTS
                    val hasSherpaModel = sherpaModelManager.runtime.installed.value &&
                        sherpaModelManager.refreshInstalledModels().isNotEmpty()
                    forceOffline = true
                    fallbackTarget = if (hasSherpaModel) TtsEngineType.SHERPA_ONNX else TtsEngineType.SYSTEM_LOCAL
                    val targetLabel = if (hasSherpaModel) "Sherpa 离线 AI" else "本地系统语音"
                    Toast.makeText(
                        applicationContext,
                        "在线语音暂不可用，已切换到离线语音",
                        Toast.LENGTH_SHORT
                    ).show()
                    _state.update {
                        it.copy(
                            offlineFallback = true,
                            fallbackEngineLabel = targetLabel,
                            message = "在线接口暂不可用（$errMsg），已自动切换「$targetLabel」"
                        )
                    }
                    startEngineFrom(retryIndex)
                } else {
                    stopEverything(errMsg)
                }
            }
        )
    }

    private fun gotoNextChapter() {
        if (stopAfterChapter) {
            stopEverything("本章已读完")
            return
        }
        scope.launch {
            val total = repository.getBook(bookId)?.chapterCount ?: 0
            if (total > 0 && chapterIndex + 1 >= total) {
                stopEverything("全书已读完")
                return@launch
            }
            loadChapter(chapterIndex + 1, 0)
        }
    }

    // ---------------- 播放控制 ----------------

    private fun pausePlayback() {
        if (!playing) return
        flushListeningDuration()
        playing = false
        paused = true
        activeEngine?.pause()
        publish(playing = false)
    }

    private fun resumePlayback() {
        if (segments.isEmpty()) return
        if (paused) {
            playing = true
            paused = false
            listenSegmentStartMs = System.currentTimeMillis()
            activeEngine?.resume() ?: startEngineFrom(currentIndex)
            publish(playing = true)
        } else if (!playing) {
            playing = true
            listenSegmentStartMs = System.currentTimeMillis()
            startEngineFrom(currentIndex)
        }
    }

    private fun stopAllEngines() {
        edgeEngine.stop()
        localEngine.stop()
        sherpaEngine.stop()
        customHttpEngine.stop()
        activeEngine = null
    }

    private fun stopEverything(message: String? = null) {
        flushListeningDuration()
        unregisterNoisyReceiver()
        mediaSession?.isActive = false
        playing = false
        paused = false
        stopAllEngines()
        abandonFocus()
        releaseWakeLock()
        _state.update {
            TtsState(
                localVoices = it.localVoices,
                sherpaNumSpeakers = it.sherpaNumSpeakers,
                message = message
            )
        }
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun setTimer(minutes: Int) {
        timerJob?.cancel()
        timerJob = null
        stopAfterChapter = false
        when {
            minutes == -1 -> {
                stopAfterChapter = true
                _state.update { it.copy(message = "将在本章读完后停止") }
            }
            minutes > 0 -> {
                timerJob = scope.launch {
                    delay(minutes * 60_000L)
                    stopEverything("定时 $minutes 分钟已到")
                }
                _state.update { it.copy(message = "$minutes 分钟后停止朗读") }
            }
            else -> _state.update { it.copy(message = "已取消定时") }
        }
    }

    // ---------------- 进度 & 时长 ----------------

    private fun syncProgress(seg: TtsSegment) {
        scope.launch {
            runCatching {
                repository.saveProgress(
                    bookId = bookId,
                    chapterIndex = chapterIndex,
                    charOffset = if (ttsCharCount == 0) 0 else
                        ((seg.startChar.toLong() * chapterCharCount) / ttsCharCount).toInt(),
                    chapterCharCount = chapterCharCount
                )
            }
        }
    }

    private fun flushListeningDuration() {
        if (listenSegmentStartMs <= 0L) return
        val start = listenSegmentStartMs
        val now = System.currentTimeMillis()
        val elapsedSec = (now - start) / 1000L
        listenSegmentStartMs = 0L
        if (elapsedSec >= 5L) {
            val trackedBookId = bookId
            val trackedTitle = bookTitle
            scope.launch {
                runCatching { repository.addReadingSeconds(elapsedSec) }
                runCatching {
                    (application as StarReaderApp).container.readingTracker
                        .recordListenSegment(start, now, trackedBookId, trackedTitle)
                }
            }
        }
    }

    // ---------------- MediaSession / 音频焦点 / 通知 ----------------

    private fun initMediaSession() {
        val session = MediaSessionCompat(this, "StarReaderTtsSession")
        session.setCallback(object : MediaSessionCompat.Callback() {
            override fun onPlay() = resumePlayback()
            override fun onPause() = pausePlayback()
            override fun onStop() = stopEverything()
            override fun onSkipToNext() {
                if (segments.isNotEmpty()) {
                    startEngineFrom((currentIndex + 1).coerceAtMost(segments.lastIndex))
                }
            }
            override fun onSkipToPrevious() {
                if (segments.isNotEmpty()) {
                    startEngineFrom((currentIndex - 1).coerceAtLeast(0))
                }
            }
        })
        mediaSession = session
    }

    private fun updateMediaSessionState(isPlaying: Boolean) {
        val session = mediaSession ?: return
        val actions = PlaybackStateCompat.ACTION_PLAY or
            PlaybackStateCompat.ACTION_PAUSE or
            PlaybackStateCompat.ACTION_PLAY_PAUSE or
            PlaybackStateCompat.ACTION_SKIP_TO_NEXT or
            PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or
            PlaybackStateCompat.ACTION_STOP
        val playbackState = PlaybackStateCompat.Builder()
            .setActions(actions)
            .setState(
                if (isPlaying) PlaybackStateCompat.STATE_PLAYING else PlaybackStateCompat.STATE_PAUSED,
                PlaybackStateCompat.PLAYBACK_POSITION_UNKNOWN,
                currentSettings.speed
            )
            .build()
        session.setPlaybackState(playbackState)

        val metadata = MediaMetadataCompat.Builder()
            .putString(MediaMetadataCompat.METADATA_KEY_TITLE, chapterTitle.ifBlank { "星阅听书" })
            .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, bookTitle.ifBlank { "星阅" })
            .build()
        session.setMetadata(metadata)
    }

    private fun registerNoisyReceiver() {
        if (noisyReceiverRegistered) return
        val filter = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
        runCatching {
            ContextCompat.registerReceiver(this, becomingNoisyReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            noisyReceiverRegistered = true
        }
    }

    private fun unregisterNoisyReceiver() {
        if (!noisyReceiverRegistered) return
        runCatching { unregisterReceiver(becomingNoisyReceiver) }
        noisyReceiverRegistered = false
    }

    private fun acquireFocus() {
        val manager = audioManager ?: return
        focusRequest?.let { manager.abandonAudioFocusRequest(it) }
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setOnAudioFocusChangeListener(focusListener)
            .build()
        focusRequest = request
        manager.requestAudioFocus(request)
    }

    private fun abandonFocus() {
        val manager = audioManager ?: return
        focusRequest?.let { manager.abandonAudioFocusRequest(it) }
        focusRequest = null
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val power = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
        wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "StarReader:Tts").apply {
            setReferenceCounted(false)
            acquire(30 * 60 * 1000L)
        }
    }

    private fun releaseWakeLock() {
        runCatching { wakeLock?.takeIf { it.isHeld }?.release() }
        wakeLock = null
    }

    private fun publish(
        playing: Boolean,
        role: TtsRoleType = segments.getOrNull(currentIndex)?.roleType ?: TtsRoleType.NARRATION,
        slot: RoleSlot = segments.getOrNull(currentIndex)?.roleSlot ?: RoleSlot.NARRATOR,
        emotion: TtsEmotion = segments.getOrNull(currentIndex)?.emotion ?: TtsEmotion.NEUTRAL
    ) {
        this.playing = playing
        if (playing && listenSegmentStartMs == 0L) {
            listenSegmentStartMs = System.currentTimeMillis()
        }
        val seg = segments.getOrNull(currentIndex)
        val sentence = seg?.let { Sentence(it.text, it.startChar, it.endChar) }
        _state.update {
            it.copy(
                active = true,
                playing = playing,
                bookId = bookId,
                bookTitle = bookTitle,
                chapterIndex = chapterIndex,
                chapterTitle = chapterTitle,
                currentIndex = currentIndex,
                sentenceCount = segments.size,
                currentSentence = sentence,
                currentRole = role,
                currentRoleSlot = slot,
                currentEmotion = emotion,
                engine = currentSettings.engine,
                offlineFallback = forceOffline,
                voice = currentSettings.voice,
                speed = currentSettings.speed,
                pitchHz = currentSettings.pitchHz
            )
        }
        updateMediaSessionState(playing)
        updateNotification()
    }

    private fun createNotificationChannel() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "听书播放",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "听书时的后台播放控制"
                setShowBadge(false)
            }
            manager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(if (bookTitle.isBlank()) "星阅听书" else bookTitle)
            .setContentText(
                if (chapterTitle.isBlank()) "正在准备朗读…"
                else "$chapterTitle · ${currentIndex + 1}/${segments.size.coerceAtLeast(1)}"
            )
            .setContentIntent(openApp)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .addAction(android.R.drawable.ic_media_previous, "上一句", servicePending(ACTION_PREV))
            .addAction(
                if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                if (playing) "暂停" else "播放",
                servicePending(ACTION_TOGGLE)
            )
            .addAction(android.R.drawable.ic_media_next, "下一句", servicePending(ACTION_NEXT))
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "停止", servicePending(ACTION_STOP))

        mediaSession?.let { session ->
            builder.setStyle(
                MediaNotificationCompat.MediaStyle()
                    .setMediaSession(session.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2)
            )
        }

        return builder.build()
    }

    private fun servicePending(action: String): PendingIntent {
        val intent = Intent(this, TtsService::class.java).apply { this.action = action }
        return PendingIntent.getService(
            this,
            action.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun updateNotification() {
        if (!_state.value.active) return
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        runCatching { manager.notify(NOTIFICATION_ID, buildNotification()) }
    }

    private fun startForegroundSafely(notification: Notification) {
        try {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                } else {
                    0
                }
            )
        } catch (_: Exception) {
        }
    }
}
