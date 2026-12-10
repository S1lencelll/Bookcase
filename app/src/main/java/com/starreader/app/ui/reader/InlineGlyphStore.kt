package com.starreader.app.ui.reader

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.nodes.Element
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * 行内图片字（例如防爬站点用 `<img src="/toimg/data/xxx.png" style="height:1.0em">` 替换的单个汉字）
 * 的提取、磁盘+内存双层缓存与预加载中心。
 *
 * 工作流：
 * 1. [replaceInlineGlyphImages] 在解析正文 HTML 前，把行内 `1em` 单字小图替换成稳定占位标记 `⟦g:URL⟧`；
 * 2. [PageLayoutEngine] 将每个 `⟦g:URL⟧` 映射为 1 个全角空白 `\u3000` 进行精确 1em 排版，并记录到 [PageLine.inlineGlyphs]；
 * 3. [prefetchAll] 后台并发下载并缓存 PNG 到磁盘与内存；
 * 4. [PageBitmapPool] 与 `ScrollReader` 在渲染文字行时将缓存位图按当前主题文字色（`SRC_IN`）精准着墨绘制。
 */
object InlineGlyphStore {

    const val TOKEN_PREFIX = "\u27E6g:"
    const val TOKEN_SUFFIX = "\u27E7"
    val TOKEN_REGEX = Regex("""\u27E6g:([^\u27E7]+)\u27E7""")

    private val memoryCache = LruCache<String, Bitmap>(512)
    private var cacheDir: File? = null

    private val client = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .build()

    fun init(context: Context) {
        if (cacheDir == null) {
            cacheDir = File(context.applicationContext.cacheDir, "inline_glyphs").apply { mkdirs() }
        }
    }

    /** O(1) 同步获取内存缓存（供 120Hz 离屏位图绘制直接读取，绝不阻塞主线程） */
    fun getCached(url: String): Bitmap? = memoryCache.get(url)

    /** 从正文中提取所有行内图片字 URL（去重） */
    fun extractUrls(text: String): List<String> {
        if (!text.contains(TOKEN_PREFIX)) return emptyList()
        return TOKEN_REGEX.findAll(text).map { it.groupValues[1] }.distinct().toList()
    }

    /** 去除占位符（供朗读 TTS、书摘预览等纯文本场景使用） */
    fun stripTokens(text: String): String {
        if (!text.contains(TOKEN_PREFIX)) return text
        return TOKEN_REGEX.replace(text, "")
    }

    /**
     * 在 HTML 正文容器提取文字前，将行内单字防爬图替换为 `⟦g:ABS_URL⟧` 标记。
     * 仅匹配明确的行内文字替代图（路径含 `/toimg/` 或样式带 `1em` / `1.0em` / `inline-block`），不影响普通插画。
     */
    fun replaceInlineGlyphImages(container: Element, baseUrl: String) {
        val imgs = container.select("img[src]")
        for (img in imgs) {
            val rawSrc = img.attr("src").trim()
            if (rawSrc.isBlank() || rawSrc.startsWith("data:", ignoreCase = true)) continue
            val style = img.attr("style").lowercase()
            val cls = img.className().lowercase()
            val widthAttr = img.attr("width").toIntOrNull()
            val heightAttr = img.attr("height").toIntOrNull()

            val isInlineGlyph = rawSrc.contains("/toimg/", ignoreCase = true) ||
                style.contains("1em") ||
                style.contains("1.0em") ||
                (style.contains("inline-block") && style.contains("vertical-align")) ||
                cls.contains("imagecontent") ||
                cls.contains("word") ||
                (widthAttr != null && widthAttr in 8..36 && heightAttr != null && heightAttr in 8..36)

            if (isInlineGlyph) {
                val absUrl = runCatching { java.net.URI(baseUrl).resolve(rawSrc).toString() }.getOrDefault(rawSrc)
                if (absUrl.startsWith("http://", true) || absUrl.startsWith("https://", true)) {
                    img.replaceWith(org.jsoup.nodes.TextNode("$TOKEN_PREFIX$absUrl$TOKEN_SUFFIX"))
                }
            }
        }
    }

    /**
     * 并发预加载本章所有缺失的行内图片字（先查磁盘缓存，未命中再下载）。
     * @return 新就绪的位图数量（>0 时阅读页触发一次离屏位图刷新即可立即显现清晰原字）
     */
    suspend fun prefetchAll(urls: Collection<String>, referer: String? = null): Int = withContext(Dispatchers.IO) {
        val missing = urls.filter { memoryCache.get(it) == null }
        if (missing.isEmpty()) return@withContext 0

        val sem = Semaphore(8)
        var newlyLoaded = 0
        coroutineScope {
            missing.map { url ->
                async {
                    sem.withPermit {
                        val bmp = loadFromDiskOrNetwork(url, referer)
                        if (bmp != null) {
                            memoryCache.put(url, bmp)
                            newlyLoaded++
                        }
                    }
                }
            }.awaitAll()
        }
        newlyLoaded
    }

    private fun loadFromDiskOrNetwork(url: String, referer: String?): Bitmap? {
        val file = cacheDir?.let { File(it, "${md5(url)}.png") }
        if (file != null && file.exists() && file.length() > 0) {
            val decoded = runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
            if (decoded != null) return decoded
        }

        return runCatching {
            val reqBuilder = Request.Builder()
                .url(url)
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/120.0.0.0 Mobile Safari/537.36")
            if (!referer.isNullOrBlank()) {
                reqBuilder.header("Referer", referer)
            }
            client.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val bytes = resp.body?.bytes() ?: return@use null
                if (bytes.isEmpty()) return@use null
                val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return@use null
                if (file != null) {
                    runCatching { file.writeBytes(bytes) }
                }
                bmp
            }
        }.getOrNull()
    }

    private fun md5(input: String): String {
        val digest = MessageDigest.getInstance("MD5").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}
