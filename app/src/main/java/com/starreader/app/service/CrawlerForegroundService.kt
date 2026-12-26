package com.starreader.app.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.starreader.app.MainActivity
import com.starreader.app.StarReaderApp
import com.starreader.app.data.repo.CrawlProgress
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

/**
 * 后台缓存服务：把 CrawlerEngine 的进度映射到通知栏，支持暂停/继续/取消。
 */
class CrawlerForegroundService : Service() {

    companion object {
        private const val CHANNEL_ID = "crawler_progress"
        private const val NOTIFICATION_ID = 0x5A22

        const val ACTION_START = "com.starreader.app.crawler.START"
        const val ACTION_PAUSE = "com.starreader.app.crawler.PAUSE"
        const val ACTION_RESUME = "com.starreader.app.crawler.RESUME"
        const val ACTION_CANCEL = "com.starreader.app.crawler.CANCEL"

        private const val EXTRA_BOOK_ID = "bookId"
        private const val EXTRA_FROM = "from"
        private const val EXTRA_COUNT = "count"

        private const val EXTRA_TASK_ID = "taskId"
        private const val EXTRA_INDICES = "indices"

        fun removeNotification(context: Context) {
            context.getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID)
        }

        fun start(context: Context, bookId: Long, fromIndex: Int, count: Int, indices: IntArray? = null) {
            val intent = Intent(context, CrawlerForegroundService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_BOOK_ID, bookId)
                putExtra(EXTRA_FROM, fromIndex)
                putExtra(EXTRA_COUNT, count)
                if (indices != null) putExtra(EXTRA_INDICES, indices)
            }
            ContextCompat.startForegroundService(context, intent)
        }

    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observeJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
        val container = (application as StarReaderApp).container
        scope.launch { container.statsPreferences.settings.collect { container.crawlerEngine.speed = it.crawlerSpeedLevel } }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = application as StarReaderApp
        val engine = app.container.crawlerEngine

        when (intent?.action) {
            ACTION_START -> {
                val bookId = intent.getLongExtra(EXTRA_BOOK_ID, 0L)
                val from = intent.getIntExtra(EXTRA_FROM, 0)
                val count = intent.getIntExtra(EXTRA_COUNT, 0)
                observeJob?.cancel()
                if (!startForegroundSafely(buildNotification(engine.state.value.takeIf { it.running }
                        ?: CrawlProgress(running = true)))) {
                    stopEverything(startId)
                    return START_NOT_STICKY
                }
                engine.enqueue(bookId, from, count, intent.getIntArrayExtra(EXTRA_INDICES))
            }
            ACTION_PAUSE -> engine.setPaused(intent.getLongExtra(EXTRA_TASK_ID, 0L), true)
            ACTION_RESUME -> engine.setPaused(intent.getLongExtra(EXTRA_TASK_ID, 0L), false)
            ACTION_CANCEL -> engine.cancelCurrent(intent.getLongExtra(EXTRA_TASK_ID, 0L))
            else -> { stopEverything(startId); return START_NOT_STICKY }
        }

        observeJob?.cancel()
        observeJob = scope.launch {
            engine.state.collect { progress ->
                if (progress.running) updateNotification(progress)
                else stopEverything(startId)
            }
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        observeJob?.cancel()
        scope.cancel()
        super.onDestroy()
    }

    private fun stopEverything(startId: Int) {
        if (!stopSelfResult(startId)) return
        observeJob?.cancel()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        removeNotification(this)
    }

    // ---------------- 通知 ----------------

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "下载缓存",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "网页小说后台缓存进度"
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(progress: CrawlProgress): android.app.Notification {
        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).setAction(MainActivity.OPEN_DOWNLOADS)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = if (progress.bookTitle.isBlank()) "正在缓存章节" else progress.bookTitle
        val text = when {
            progress.message != null -> progress.message.orEmpty()
            progress.total == 0 -> "正在检查本地缓存…"
            progress.paused -> "已暂停 · ${progress.done}/${progress.total}"
            else -> "已缓存 ${progress.done}/${progress.total} 章" +
                if (progress.failed > 0) "（失败 ${progress.failed}）" else ""
        }

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(if (progress.queued > 0) "$text · ${progress.queued} 个排队" else text)
            .setContentIntent(openApp)
            .setOnlyAlertOnce(true)
            .setOngoing(progress.running)
            .setPriority(NotificationCompat.PRIORITY_LOW)

        if (progress.total > 0) {
            builder.setProgress(progress.total, progress.done + progress.failed, false)
        }

        if (progress.running && progress.taskId != 0L) {
            if (progress.paused) {
                builder.addAction(
                    android.R.drawable.ic_media_play,
                    "继续",
                    servicePending(ACTION_RESUME, progress.taskId)
                )
            } else {
                builder.addAction(
                    android.R.drawable.ic_media_pause,
                    "暂停",
                    servicePending(ACTION_PAUSE, progress.taskId)
                )
            }
            builder.addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                "取消当前",
                servicePending(ACTION_CANCEL, progress.taskId)
            )
        }

        return builder.build()
    }

    private fun servicePending(action: String, taskId: Long): PendingIntent {
        val intent = Intent(this, CrawlerForegroundService::class.java).apply {
            this.action = action
            putExtra(EXTRA_TASK_ID, taskId)
        }
        return PendingIntent.getService(
            this,
            taskId.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun updateNotification(progress: CrawlProgress) {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        runCatching { manager.notify(NOTIFICATION_ID, buildNotification(progress)) }
    }

    private fun startForegroundSafely(notification: android.app.Notification): Boolean {
        return try {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                } else {
                    0
                }
            )
            true
        } catch (_: Exception) {
            android.widget.Toast.makeText(this, "后台缓存启动失败，请回到星阅重试", android.widget.Toast.LENGTH_SHORT).show()
            false
        }
    }
}
