package com.starreader.app

import android.app.Application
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
}

class StarReaderApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        // 每次启动清理旧的更新包缓存
        container.updateManager.cleanupOldDownloads()
    }
}
