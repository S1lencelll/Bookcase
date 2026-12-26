package com.starreader.app

import android.app.Application
import androidx.lifecycle.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import com.starreader.app.data.local.AppDatabase
import com.starreader.app.data.prefs.AiPreferences
import com.starreader.app.data.prefs.ReaderPreferences
import com.starreader.app.data.prefs.UpdatePreferences
import com.starreader.app.data.repo.AiRepository
import com.starreader.app.data.repo.AppUpdateManager
import com.starreader.app.data.repo.EpubImporter
import com.starreader.app.data.repo.LibraryRepository
import com.starreader.app.data.repo.ReadingSessionTracker
import com.starreader.app.data.repo.TxtImporter
import com.starreader.app.net.AiClient
import com.starreader.app.net.WebDavClient
import com.starreader.app.net.WebPageFetcher

/**
 * 极简服务容器。项目规模不大，用不上 DI 框架，构造函数注入已经足够清晰。
 */
class AppContainer(application: Application) {
    internal val comicImages by lazy { com.starreader.app.ui.comic.ComicImageLoader(application) }
    val database: AppDatabase = AppDatabase.get(application)
    val preferences: ReaderPreferences = ReaderPreferences(application)
    val aiPreferences: AiPreferences = AiPreferences(application)
    val webFetcher: WebPageFetcher = WebPageFetcher(application)
    val repository: LibraryRepository = LibraryRepository(
        context = application,
        database = database,
        importer = TxtImporter(application),
        epubImporter = EpubImporter(application),
        webFetcher = webFetcher
    )
    val aiRepository: AiRepository = AiRepository(database)
    val aiClient: AiClient = AiClient()
    val webDavClient: WebDavClient = WebDavClient()
    val updatePreferences: UpdatePreferences = UpdatePreferences(application)
    val updateManager: AppUpdateManager = AppUpdateManager(application, updatePreferences)
    val statsPreferences: com.starreader.app.data.prefs.StatsPreferences =
        com.starreader.app.data.prefs.StatsPreferences(application)
    val readingTracker: ReadingSessionTracker = ReadingSessionTracker(repository = repository)
    val legadoService: com.starreader.app.data.repo.LegadoService =
        com.starreader.app.data.repo.LegadoService(application, webFetcher, repository)
    val crawlerEngine: com.starreader.app.data.repo.CrawlerEngine =
        com.starreader.app.data.repo.CrawlerEngine(repository = repository)
    val sherpaModelManager: com.starreader.app.tts.SherpaModelManager =
        com.starreader.app.tts.SherpaModelManager(application)
    val circleStore: com.starreader.app.data.circle.CircleLocalStore =
        com.starreader.app.data.circle.CircleLocalStore(application)
    val circleApi: com.starreader.app.data.circle.CircleApiClient =
        com.starreader.app.data.circle.CircleApiClient()

    /** 阅读页打开书籍时静默节流同步「当前在读」到星光书圈（失败静默忽略，不影响阅读） */
    suspend fun syncCurrentReadingBook(bookTitle: String) {
        val clean = bookTitle.trim()
        if (clean.isEmpty()) return
        runCatching {
            val identity = circleStore.getIdentity()
            if (!identity.isJoined || !identity.shareReadingStatus || identity.userId.isBlank() || identity.authToken.isBlank()) return
            val config = circleStore.getCloudConfig()
            if (!config.isConfigured) return
            if (circleStore.getLastSyncedBook() == clean) return
            circleApi.patchCurrentBook(config, identity.authToken, identity.userId, clean)
                .onSuccess { circleStore.setLastSyncedBook(clean) }
        }
    }
}

class StarReaderApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        com.starreader.app.service.CrawlerForegroundService.removeNotification(this)
        val process = ProcessLifecycleOwner.get()
        process.lifecycleScope.launch {
            process.repeatOnLifecycle(Lifecycle.State.STARTED) {
                container.circleStore.session.distinctUntilChangedBy { (cfg, me) ->
                    Triple(cfg, me.authToken, me.sharePresence)
                }.collectLatest { (cfg, me) ->
                    if (!cfg.isConfigured || !me.isJoined) return@collectLatest
                    while (true) {
                        if (container.circleStore.renewIfDue(container.circleApi, cfg, me)) return@collectLatest
                        if (me.sharePresence) container.circleApi.presence(cfg, me, true)
                        delay(if (me.sharePresence) 40_000L else 3_600_000L)
                    }
                }
            }
        }
        // 每次启动清理旧的更新包缓存
        container.updateManager.cleanupOldDownloads()
    }
}
