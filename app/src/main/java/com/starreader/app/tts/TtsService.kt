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
import android.media.MediaPlayer
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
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
import com.starreader.app.data.prefs.TtsEngineKind
import com.starreader.app.data.prefs.TtsSettings
import com.starreader.app.data.repo.LibraryRepository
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
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

/** 本机系统 TTS 已安装的离线/在线语音包音色 */
data class LocalVoiceItem(
    val name: String,
    val label: String,
    val isNetwork: Boolean
)

/** 听书对外暴露的状态，阅读页据此做高亮与跟随滚动 */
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
    val engine: TtsEngineKind = TtsEngineKind.EDGE,
    val offlineFallback: Boolean = false,
    val voice: String = "",
    val speed: Float = 1f,
    val pitchHz: Int = 0,
    val localVoices: List<LocalVoiceItem> = emptyList(),
    val message: String? = null
)

/**
 * 听书前台服务：Edge-TTS 在线合成 + 本地缓存预取 + 系统 TTS 离线兜底。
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
    private lateinit var cache: TtsCache
    private val engine = EdgeTtsEngine()

    private var player: MediaPlayer? = null
    private var systemTts: TextToSpeech? = null
    private var systemTtsReady = false

    private var bookId = 0L
    private var bookTitle = ""
    private var chapterIndex = 0
    private var chapterTitle = ""
    private var chapterCharCount = 0
    private var sentences: List<Sentence> = emptyList()
    private var currentIndex = 0

    private var playing = false
    private var paused = false
    private var engineKind = TtsEngineKind.EDGE
    private var forceOffline = false
    private var consecutiveEdgeFailures = 0
    private var stopAfterChapter = false

    private var voice = "zh-CN-XiaoxiaoNeural"
    private var speed = 1f
    private var pitchHz = 0
    private var settingsInitialized = false

    private var playJob: Job? = null
    private var timerJob: Job? = null
    private val inFlight = ConcurrentHashMap.newKeySet<String>()

    private var audioManager: AudioManager? = null
    private var focusRequest: AudioFocusRequest? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var mediaSession: MediaSessionCompat? = null
    private var noisyReceiverRegistered = false

    /** 听书时长统计：记录当前播放段起始时间 */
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
        cache = TtsCache(this)
        audioManager = getSystemService(Context.AUDIO_SERVICE) as? AudioManager

        createNotificationChannel()
        initMediaSession()
        initSystemTts()

        scope.launch {
            preferences.ttsSettings.collect { settings: TtsSettings ->
                val changed = settingsInitialized && (
                    voice != settings.voice ||
                        speed != settings.speed ||
                        pitchHz != settings.pitchHz ||
                        engineKind != settings.engine
                    )
                voice = settings.voice
                speed = settings.speed
                pitchHz = settings.pitchHz
                engineKind = settings.engine
                settingsInitialized = true

                // 切换 Edge 音色或切回 Edge 引擎时解除离线锁定，重新尝试 Edge 高清语音
                if (changed && !voice.startsWith("sys:")) {
                    forceOffline = false
                    consecutiveEdgeFailures = 0
                    inFlight.clear()
                }

                _state.update {
                    it.copy(
                        voice = voice,
                        speed = speed,
                        pitchHz = pitchHz,
                        engine = engineKind,
                        offlineFallback = forceOffline
                    )
                }

                // 正在播放时改了音色/语速/音调/引擎 → 立刻按新参数重播当前句！
                if (changed && playing && sentences.isNotEmpty()) {
                    stopCurrentAudio()
                    playCurrent()
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        // 先把自己提升为前台，避免 Android 8+ 直接抛异常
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
                val next = (currentIndex + 1).coerceAtMost(sentences.size - 1)
                currentIndex = if (next >= 0) next else 0
                stopCurrentAudio()
                playCurrent()
            }

            ACTION_PREV -> {
                currentIndex = (currentIndex - 1).coerceAtLeast(0)
                stopCurrentAudio()
                playCurrent()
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
        releasePlayer()
        systemTts?.stop()
        systemTts?.shutdown()
        systemTts = null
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
        // 每次重新开启听书时重置离线回退标记，优先恢复 Edge 高清音色
        forceOffline = false
        consecutiveEdgeFailures = 0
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
        val content = repository.readChapter(bookId, index)
        if (content.isEmpty()) {
            stopEverything("本章内容为空")
            return
        }
        chapterIndex = index
        chapterTitle = chapter?.title ?: "第 ${index + 1} 章"
        chapterCharCount = content.length
        sentences = TextSegmenter.split(content)
        currentIndex = sentences.indexOfFirst { it.endChar > fromChar }.coerceAtLeast(0)
        paused = false
        publish(playing = true)
        playCurrent()
    }

    private fun playCurrent() {
        val sentence = sentences.getOrNull(currentIndex)
        if (sentence == null) {
            if (sentences.isEmpty()) {
                stopEverything("本章没有可朗读的文本")
            } else {
                gotoNextChapter()
            }
            return
        }
        publish(playing = true)
        syncProgress(sentence)

        if (engineKind == TtsEngineKind.EDGE && !forceOffline) {
            playEdge(sentence)
        } else {
            playOffline(sentence)
        }
    }

    private fun playEdge(sentence: Sentence) {
        val speedPercent = ((speed - 1f) * 100f).roundToInt()
        val key = cache.keyOf(sentence.text, voice, speedPercent, pitchHz)
        val target = cache.fileOf(key)

        playJob?.cancel()
        playJob = scope.launch {
            if (!cache.has(key)) {
                val ok = withTimeoutOrNull(22_000L) {
                    engine.synthesize(sentence.text, voice, speedPercent, pitchHz, target)
                } == true
                if (!playing) return@launch
                if (!ok && !cache.has(key)) {
                    consecutiveEdgeFailures++
                    val errDetail = engine.lastError?.let { "（$it）" } ?: ""
                    if (consecutiveEdgeFailures >= 2) {
                        // 连续 2 次在线合成失败才临时回退系统离线语音
                        forceOffline = true
                        _state.update {
                            it.copy(
                                offlineFallback = true,
                                message = "Edge 在线语音不可用$errDetail，已临时切换系统语音"
                            )
                        }
                        playOffline(sentence, retryCount = 0)
                    } else {
                        // 首次失败先快速重试一次，避免偶发网络抖动直接锁死成机械音
                        val retryOk = withTimeoutOrNull(20_000L) {
                            engine.synthesize(sentence.text, voice, speedPercent, pitchHz, target)
                        } == true
                        if (!playing) return@launch
                        if (retryOk || cache.has(key)) {
                            consecutiveEdgeFailures = 0
                            playFile(target)
                            prefetchUpcoming()
                        } else {
                            forceOffline = true
                            _state.update {
                                it.copy(
                                    offlineFallback = true,
                                    message = "Edge 在线语音连接失败$errDetail，已切换系统语音"
                                )
                            }
                            playOffline(sentence, retryCount = 0)
                        }
                    }
                    return@launch
                }
            }
            if (!playing) return@launch
            consecutiveEdgeFailures = 0
            playFile(target)
            prefetchUpcoming()
        }
    }

    private fun playFile(file: File) {
        releasePlayer()
        val mediaPlayer = MediaPlayer()
        player = mediaPlayer
        try {
            mediaPlayer.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            mediaPlayer.setDataSource(file.absolutePath)
            mediaPlayer.setOnPreparedListener { mp ->
                if (playing) mp.start() else paused = true
            }
            mediaPlayer.setOnCompletionListener {
                if (playing) {
                    currentIndex++
                    playCurrent()
                }
            }
            mediaPlayer.setOnErrorListener { _, _, _ ->
                if (playing) {
                    currentIndex++
                    playCurrent()
                }
                true
            }
            mediaPlayer.prepareAsync()
        } catch (e: Exception) {
            if (playing) {
                currentIndex++
                playCurrent()
            }
        }
    }

    private fun playOffline(sentence: Sentence, retryCount: Int = 0) {
        if (!systemTtsReady) {
            if (retryCount >= 5) {
                stopEverything("本机未安装可用的中文语音引擎，且 Edge 在线语音连接失败，请检查网络或在系统设置中安装语音引擎")
                return
            }
            playJob?.cancel()
            playJob = scope.launch {
                delay(400)
                if (playing) playOffline(sentence, retryCount + 1)
            }
            return
        }
        val tts = systemTts ?: run {
            stopEverything("系统语音引擎初始化失败")
            return
        }
        // 若用户选择了本机已安装的指定系统语音包音色（sys:xxx），切换应用
        if (voice.startsWith("sys:")) {
            val targetName = voice.removePrefix("sys:")
            runCatching {
                tts.voices?.firstOrNull { it.name == targetName }?.let { tts.voice = it }
            }
        }
        tts.setSpeechRate(speed.coerceIn(0.5f, 2f))
        tts.setPitch((1f + pitchHz / 50f).coerceIn(0.5f, 2f))
        val params = android.os.Bundle()
        params.putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1f)
        val res = tts.speak(sentence.text, TextToSpeech.QUEUE_FLUSH, params, "tts-$currentIndex")
        if (res == TextToSpeech.ERROR) {
            stopEverything("系统语音播报失败，请在系统设置中检查文字转语音引擎")
        }
    }

    /** 预合成后面两句，消除句间停顿 */
    private fun prefetchUpcoming() {
        if (engineKind != TtsEngineKind.EDGE || forceOffline) return
        val speedPercent = ((speed - 1f) * 100f).roundToInt()
        for (offset in 1..2) {
            val sentence = sentences.getOrNull(currentIndex + offset) ?: continue
            val key = cache.keyOf(sentence.text, voice, speedPercent, pitchHz)
            if (cache.has(key)) continue
            if (!inFlight.add(key)) continue
            scope.launch {
                try {
                    withTimeoutOrNull(25_000L) {
                        engine.synthesize(sentence.text, voice, speedPercent, pitchHz, cache.fileOf(key))
                    }
                    cache.trimIfNeeded()
                } finally {
                    inFlight.remove(key)
                }
            }
        }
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

    // ---------------- 控制 ----------------

    private fun pausePlayback() {
        if (!playing) return
        flushListeningDuration()
        playing = false
        paused = true
        player?.let { if (it.isPlaying) it.pause() }
        systemTts?.stop()
        publish(playing = false)
    }

    private fun resumePlayback() {
        if (sentences.isEmpty()) return
        if (paused) {
            val resumed = player?.let {
                runCatching {
                    it.start()
                    true
                }.getOrDefault(false)
            } ?: false
            playing = true
            paused = false
            listenSegmentStartMs = System.currentTimeMillis()
            if (!resumed) playCurrent()
            publish(playing = true)
        } else if (!playing) {
            playing = true
            listenSegmentStartMs = System.currentTimeMillis()
            playCurrent()
        }
    }

    private fun stopCurrentAudio() {
        playJob?.cancel()
        playJob = null
        releasePlayer()
        systemTts?.stop()
    }

    private fun stopEverything(message: String? = null) {
        flushListeningDuration()
        unregisterNoisyReceiver()
        mediaSession?.isActive = false
        playing = false
        paused = false
        stopCurrentAudio()
        abandonFocus()
        releaseWakeLock()
        _state.update { TtsState(message = message) }
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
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
                // 双轨明细：按日期/小时拆分写入 reading_logs
                runCatching {
                    (application as StarReaderApp).container.readingTracker
                        .recordListenSegment(start, now, trackedBookId, trackedTitle)
                }
            }
        }
    }

    private fun initMediaSession() {
        val session = MediaSessionCompat(this, "StarReaderTtsSession")
        session.setCallback(object : MediaSessionCompat.Callback() {
            override fun onPlay() = resumePlayback()
            override fun onPause() = pausePlayback()
            override fun onStop() = stopEverything()
            override fun onSkipToNext() {
                val next = (currentIndex + 1).coerceAtMost(sentences.size - 1)
                currentIndex = if (next >= 0) next else 0
                stopCurrentAudio()
                playCurrent()
            }

            override fun onSkipToPrevious() {
                currentIndex = (currentIndex - 1).coerceAtLeast(0)
                stopCurrentAudio()
                playCurrent()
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
                speed
            )
            .build()
        session.setPlaybackState(playbackState)

        val metadata = MediaMetadataCompat.Builder()
            .putString(MediaMetadataCompat.METADATA_KEY_TITLE, chapterTitle.ifBlank { "星阅听书" })
            .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, bookTitle.ifBlank { "S1lence 的书屋" })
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

    private fun setTimer(minutes: Int) {
        timerJob?.cancel()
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

    // ---------------- 进度同步 ----------------

    private fun syncProgress(sentence: Sentence) {
        scope.launch {
            runCatching {
                repository.saveProgress(
                    bookId = bookId,
                    chapterIndex = chapterIndex,
                    charOffset = sentence.startChar,
                    chapterCharCount = chapterCharCount
                )
            }
        }
    }

    // ---------------- 音频焦点 / 电源 ----------------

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

    // ---------------- 系统 TTS ----------------

    private fun initSystemTts() {
        systemTts = TextToSpeech(this) { status ->
            systemTtsReady = status == TextToSpeech.SUCCESS
            if (systemTtsReady) {
                val tts = systemTts
                if (tts != null) {
                    val zhRes = tts.setLanguage(Locale.SIMPLIFIED_CHINESE)
                    if (zhRes == TextToSpeech.LANG_MISSING_DATA || zhRes == TextToSpeech.LANG_NOT_SUPPORTED) {
                        val fallbackRes = tts.setLanguage(Locale.CHINESE)
                        if (fallbackRes == TextToSpeech.LANG_MISSING_DATA || fallbackRes == TextToSpeech.LANG_NOT_SUPPORTED) {
                            tts.setLanguage(Locale.getDefault())
                        }
                    }
                    // 读取手机里已安装的中文系统语音包音色，供用户在离线/本地模式切换
                    val installed = runCatching {
                        val all = tts.voices.orEmpty()
                        val zhVoices = all.filter { v ->
                            v.locale?.language.equals("zh", ignoreCase = true)
                        }.ifEmpty { all.toList() }
                        zhVoices
                            .sortedWith(compareBy<android.speech.tts.Voice> { it.isNetworkConnectionRequired }.thenBy { it.name })
                            .take(12)
                            .mapIndexed { idx, v ->
                                val region = when (v.locale?.country?.uppercase()) {
                                    "TW" -> "台湾"
                                    "HK" -> "粤语/港"
                                    else -> "普通话"
                                }
                                val shortId = v.name.substringAfterLast('-').substringAfterLast('_').take(8)
                                LocalVoiceItem(
                                    name = v.name,
                                    label = "$region #${idx + 1}" + if (shortId.isNotBlank()) " ($shortId)" else "",
                                    isNetwork = v.isNetworkConnectionRequired
                                )
                            }
                    }.getOrDefault(emptyList())
                    _state.update { it.copy(localVoices = installed) }
                    tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) = Unit

                        override fun onDone(utteranceId: String?) {
                            if (!playing) return
                            currentIndex++
                            scope.launch(Dispatchers.Main) { playCurrent() }
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            if (!playing) return
                            currentIndex++
                            scope.launch(Dispatchers.Main) { playCurrent() }
                        }
                    })
                }
            }
        }
    }

    // ---------------- 状态发布 / 通知 ----------------

    private fun publish(playing: Boolean) {
        this.playing = playing
        if (playing && listenSegmentStartMs == 0L) {
            listenSegmentStartMs = System.currentTimeMillis()
        }
        val sentence = sentences.getOrNull(currentIndex)
        _state.update {
            it.copy(
                active = true,
                playing = playing,
                bookId = bookId,
                bookTitle = bookTitle,
                chapterIndex = chapterIndex,
                chapterTitle = chapterTitle,
                currentIndex = currentIndex,
                sentenceCount = sentences.size,
                currentSentence = sentence,
                engine = engineKind,
                offlineFallback = forceOffline,
                voice = voice,
                speed = speed,
                pitchHz = pitchHz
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
                else "$chapterTitle · ${currentIndex + 1}/${sentences.size.coerceAtLeast(1)}"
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
            // 前台服务被系统限制时仍然尝试继续播放
        }
    }

    private fun releasePlayer() {
        runCatching {
            player?.let {
                if (it.isPlaying) it.stop()
                it.reset()
                it.release()
            }
        }
        player = null
    }
}
