package com.starreader.mobile

import java.io.File
import kotlin.test.assertTrue
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.encodeToString

/**
 * Optional visual checks, run with :shared:desktopTest --tests '*MobileRenderTest' --rerun.
 * STAR_READER_REVIEW accepts comma-separated groups below, or "all".
 * STAR_READER_PANELS optionally restricts the groups to named Panel entries.
 * This uses only the synthetic fixture and the inLibrary temporary directory.
 */
internal class MobileUiReview {
    private data class Screen(val width: Int, val height: Int, val scale: Float, val dark: Boolean)
    private val screens = mapOf(
        "regular" to Screen(390, 844, 1f, false),
        "regular-night" to Screen(390, 844, 1f, true),
        "compact" to Screen(320, 640, 1.22f, false),
        "compact-night" to Screen(320, 640, 1.22f, true),
        "wide" to Screen(834, 1000, 1f, false),
        "wide-night" to Screen(834, 1000, 1f, true)
    )
    private fun options(name: String) = System.getenv(name).orEmpty().lowercase()
        .split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
    private val available = screens.keys + setOf("states", "details", "reader")
    private val groups = options("STAR_READER_REVIEW").let { if ("all" in it) available else it }
    private val panels = options("STAR_READER_PANELS").let { requested ->
        Panel.entries.filter { requested.isEmpty() || it.name.lowercase() in requested }.also { matches ->
            if (requested.isNotEmpty()) require(matches.size == requested.size) {
                "Unknown STAR_READER_PANELS values: " + (requested - matches.map { it.name.lowercase() }.toSet())
            }
        }
    }
    val enabled get() = groups.isNotEmpty()

    suspend fun capture(app: LibraryState, output: File, render: suspend (String, Int, Int, Float, Boolean) -> Unit) {
        require(available.containsAll(groups)) { "Unknown STAR_READER_REVIEW groups: ${groups - available}" }
        // Preview the built-in day and night themes. The default regression suite separately
        // exercises saved skins and the custom reading paper from the original fixture.
        app.settings { it.copy(skin=0,customSkin="",appearance=1) }
        val original = app.data
        suspend fun state(panel: Panel, name: String) {
            if (panel !in panels) return
            app.page = panel
            render("states/$name", 360, 736, 1f, false)
        }
        if ("states" in groups) {
            state(Panel.CIRCLE, "login")
            state(Panel.CLOUD, "cloud-guest")
            app.loading = true
            state(Panel.SHELF, "launch")
            app.loading = false
            app.fatal = "无法读取本地书架，请检查设备存储空间。"
            state(Panel.SHELF, "failure")
            app.fatal = ""
            app.busy = "正在整理书籍"
            state(Panel.SHELF, "importing")
            app.busy = ""
            app.importing = "{}"
            state(Panel.BACKUP, "restore-prompt")
            app.importing = null
            app.update = "v3.0"
            state(Panel.ABOUT, "update-prompt")
            app.update = null
            app.download = CacheRun(3L, 16, 40, 1)
            state(Panel.DOWNLOADS, "caching")
            app.download = null
            app.edit { Library(preferences=original.preferences) }
            for (panel in listOf(Panel.SHELF, Panel.NOTES, Panel.HISTORY, Panel.DOWNLOADS,
                Panel.STATS, Panel.FOOTPRINTS, Panel.REPORT, Panel.FINISHED)) {
                state(panel, "empty-" + panel.name.lowercase())
            }
            app.edit { original }
        }
        app.vault.connect("https://readers.example.org", "fixture", "offline")
        if ("states" in groups) {
            app.vault.expired = true
            state(Panel.CIRCLE, "expired")
            app.vault.expired = false
        }
        for ((name, screen) in screens) {
            if (name !in groups) continue
            // Keep the same skin to compare contrast across light and dark appearances.
            app.settings { it.copy(appearance=if (screen.dark) 2 else 1) }
            for (panel in panels) {
                app.page = panel
                val label = "$name/${panel.name.lowercase()}"
                render(label, screen.width, screen.height, screen.scale, false)
                if (panel == Panel.DISCOVER) {
                    withTimeout(5000) { while (app.browsing.running > 0) delay(20) }
                    assertTrue(app.browsing.results.isNotEmpty(), "The offline discovery fixture did not load")
                    render(label, screen.width, screen.height, screen.scale, false)
                }
            }
        }
        app.edit { original }
        val missing = mutableListOf<String>()
        suspend fun detail(panel: Panel, name: String, tap: String, expect: String, menu: String? = null) {
            if (panel !in panels) return
            app.page = panel
            val phone = PhoneScreen(app)
            try {
                if (menu != null) phone.tap(menu)
                phone.tap(tap)
                phone.visible(expect)
                save(File(output,"details/$name.png"), phone)
            } catch (e: AssertionError) {
                missing += "$name: ${e.message}"
            } finally {
                phone.close()
            }
        }
        if ("details" in groups) {
            detail(Panel.SHELF, "new-folder", "新建分组", "新建分组", menu = "分组视图")
            detail(Panel.SHELF, "shelf-categories", "全部分类", "书架分类")
            detail(Panel.DISCOVER, "book-detail", "风的方向", "打开原网页")
            detail(Panel.STATS, "reading-goal", "调整目标", "每日阅读目标")
            detail(Panel.STATS, "annual-report", "年度阅读报告", "切换年份")
            detail(Panel.PROFILE, "search-settings", "搜索设置", "取消")
            detail(Panel.PROFILE, "wish-list", "想读清单", "来自圈友的推荐")
            detail(Panel.CIRCLE, "circle-settings", "邀请和书圈设置", "查看邀请信息")
            detail(Panel.CIRCLE, "threads", "私信", "星光私信")
            if (Panel.DOWNLOADS in panels) {
                val book = original.books.first { it.web }
                val chapters = List(book.count) { Chapter("第${it+1}章 海风", "https://readers.example.org/$it") }
                app.store.write(app.store.toc(book.id), codec.encodeToString(chapters))
                repeat(book.cached) {
                    app.store.write(app.store.cache(book.id, it), codec.encodeToString(Content("海风")))
                }
                detail(Panel.DOWNLOADS, "cache-chapters", book.title, "全选结果")
            }
            detail(Panel.RULES, "new-rule", "新建分章规则", "保存并启用")
            detail(Panel.NOTES, "edit-note", "编辑批注", "保存")
            detail(Panel.NOTES, "share-note", "分享到书圈", "去写动态")
            detail(Panel.NOTES, "delete-note", "删除笔记", "删除后无法找回")
            detail(Panel.SPEECH, "voice-picker", "旁白音色", "系统默认")
            detail(Panel.ART, "art-filters", "筛选与线路", "Pixiv 插画")
            detail(Panel.BEAT, "beat-settings", "演奏设置", "判定偏移")
            detail(Panel.HOME, "edit-room", "修改名称", "小屋名称")
            detail(Panel.CLOUD, "cloud-backup", "一键备份到星光云", "确认备份")
            detail(Panel.CLOUD, "cloud-restore", "从星光云恢复", "合并恢复")
            detail(Panel.CHAT, "chat-history", "历史对话", "暂时没有对话")
            detail(Panel.CIRCLE, "new-post", "发动态", "发布到书圈")
            detail(Panel.MUSIC, "local-music", "本地音乐", "导入你的音乐")
        }
        if ("reader" in groups) {
            app.page = Panel.SHELF
            val text = (1..10).joinToString("\n") { "第${it}章 风的方向\n" + "清晨，海面升起一束柔和的光。\n".repeat(50) }
            app.store.write(app.store.staged("review.txt"), text)
            val book = app.store.importDocument("review.txt", "海风邮局.txt")
            app.edit { it.copy(books=it.books+book) }
            app.open(book.id)
            withTimeout(5000) { while (app.reader?.content == null) delay(20) }
            render("reader/compact", 320, 640, 1.22f, false)
            render("reader/wide", 834, 1000, 1f, true)
            for ((name, control, expect) in listOf(
                Triple("catalog", "目录", "正倒序"),
                Triple("tools", "阅读工具", "写笔记"),
                Triple("settings", "设置", "页边距")
            )) {
                val phone = PhoneScreen(app)
                try {
                    phone.visible("海面升起")
                    phone.menu()
                    phone.tap(control)
                    phone.visible(expect)
                    save(File(output, "reader/$name.png"), phone)
                    if (name == "tools") {
                        phone.tap("伴读与回顾")
                        phone.visible("防剧透问答")
                        save(File(output, "reader/companion.png"), phone)
                        phone.tap("剧情时间线")
                        phone.visible("人物线索")
                        save(File(output, "reader/timeline.png"), phone)
                    }
                } catch (e: AssertionError) {
                    missing += "reader/$name: ${e.message}"
                } finally {
                    phone.close()
                }
            }
            app.close()
        }
        assertTrue(missing.isEmpty(), missing.joinToString("\n"))
    }

    private suspend fun save(file: File, phone: PhoneScreen) {
        val bytes = phone.snapshot()
        assertTrue(bytes.size > 1400, "${file.name} appears empty")
        file.parentFile.mkdirs()
        file.writeBytes(bytes)
    }
}
