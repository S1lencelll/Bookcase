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
    val ILLUSTRATION_REGEX = Regex("""\[\[img:([^\]]+)]]""")
    private val SKIP_IMAGE_HINT = Regex("""(logo|icon|avatar|qrcode|erweima|loading|blank|spacer|ads|banner|btn|button|badge|emoji|smile|pixel)""", RegexOption.IGNORE_CASE)

    private val memoryCache = LruCache<String, Bitmap>(512)
    private val illustrationCache = object : LruCache<String, Bitmap>(28 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount
    }
    private val failedIllustrations = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private var cacheDir: File? = null
    private var illustrationDir: File? = null

    private val ipv4FirstDns = object : okhttp3.Dns {
        override fun lookup(hostname: String): List<java.net.InetAddress> {
            val all = okhttp3.Dns.SYSTEM.lookup(hostname)
            val v4 = all.filterIsInstance<java.net.Inet4Address>()
            val others = all.filterNot { it is java.net.Inet4Address }
            return if (v4.isNotEmpty()) v4 + others else all
        }
    }

    private val client = OkHttpClient.Builder()
        .dns(ipv4FirstDns)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .retryOnConnectionFailure(true)
        .build()

    fun init(context: Context) {
        if (cacheDir == null) {
            cacheDir = File(context.applicationContext.cacheDir, "inline_glyphs").apply { mkdirs() }
        }
        if (illustrationDir == null) {
            illustrationDir = File(context.applicationContext.cacheDir, "chapter_illustrations").apply { mkdirs() }
        }
    }

    /** O(1) 同步获取行内图片字内存缓存 */
    fun getCached(url: String): Bitmap? = memoryCache.get(url)

    /** O(1) 同步获取整页插画内存缓存 */
    fun getCachedIllustration(pathOrUrl: String): Bitmap? = illustrationCache.get(pathOrUrl)

    fun clearMemoryCache() {
        memoryCache.evictAll()
        illustrationCache.evictAll()
        failedIllustrations.clear()
    }

    fun isIllustrationFailed(pathOrUrl: String): Boolean = pathOrUrl in failedIllustrations

    /**
     * 供离屏位图渲染线程使用：
     * 1) 优先命中内存缓存；
     * 2) 本地 EPUB 插画文件或已落盘在 `chapter_illustrations/<md5>.img` 的在线插画（被内存 LRU 淘汰时），
     *    直接同步从磁盘解码并回填缓存，确保翻页秒出不卡在「插画加载中…」。
     */
    fun getOrLoadLocalIllustrationSync(pathOrUrl: String, width: Int, height: Int): Bitmap? {
        check(android.os.Looper.myLooper() != android.os.Looper.getMainLooper())

        illustrationCache.get(pathOrUrl)?.let { return it }
        val f = if (pathOrUrl.startsWith("http://", ignoreCase = true) ||
            pathOrUrl.startsWith("https://", ignoreCase = true)
        ) {
            illustrationDir?.let { File(it, "${md5(pathOrUrl)}.img") }
        } else {
            File(pathOrUrl)
        }
        if (f == null || !f.exists() || f.length() <= 0L) return null
        val bmp = decodeDownsampledFile(f, maxEdgePx = maxOf(width, height).coerceIn(1, 2048)) ?: return null
        illustrationCache.put(pathOrUrl, bmp)
        failedIllustrations.remove(pathOrUrl)
        return bmp
    }

    /** 从正文中提取所有行内图片字 URL（去重） */
    fun extractUrls(text: String): List<String> {
        if (!text.contains(TOKEN_PREFIX)) return emptyList()
        return TOKEN_REGEX.findAll(text).map { it.groupValues[1] }.distinct().toList()
    }

    /** 从正文中提取所有章节插画路径/URL（去重） */
    fun extractIllustrationPaths(text: String): List<String> {
        if (!text.contains("[[img:")) return emptyList()
        return ILLUSTRATION_REGEX.findAll(text).map { it.groupValues[1].trim() }.filter { it.isNotBlank() }.distinct().toList()
    }

    /** 去除占位符（供朗读 TTS、书摘预览等纯文本场景使用） */
    fun stripTokens(text: String): String {
        var result = text
        if (result.contains(TOKEN_PREFIX)) result = TOKEN_REGEX.replace(result, "")
        if (result.contains("[[img:")) result = ILLUSTRATION_REGEX.replace(result, "")
        return result
    }

    /**
     * 在 HTML 正文容器提取文字前：
     * 1. 将行内 `1em` 单字防爬图替换为 `⟦g:ABS_URL⟧`；
     * 2. 将正文内轻小说插画（如 `class="imagecontent"`、普通内容 `<img>`）替换为独立行 `[[img:ABS_URL]]`！
     */
    fun replaceInlineGlyphImages(container: Element, baseUrl: String) {
        val imgs = container.select("img")
        for (img in imgs) {
            val rawSrc = img.attr("data-src").trim()
                .ifBlank { img.attr("data-original").trim() }
                .ifBlank { img.attr("src").trim() }
            if (rawSrc.isBlank() || rawSrc.startsWith("data:", ignoreCase = true)) continue
            val style = img.attr("style").lowercase()
            val cls = img.className().lowercase()
            val widthAttr = img.attr("width").toIntOrNull()
            val heightAttr = img.attr("height").toIntOrNull()

            val isInlineGlyph = rawSrc.contains("/toimg/", ignoreCase = true) ||
                style.contains("1em") ||
                style.contains("1.0em") ||
                (style.contains("inline-block") && style.contains("vertical-align")) ||
                cls.contains("word") ||
                (widthAttr != null && widthAttr in 8..36 && heightAttr != null && heightAttr in 8..36)

            val absUrl = runCatching { java.net.URI(baseUrl).resolve(rawSrc).toString() }.getOrDefault(rawSrc)
            if (!absUrl.startsWith("http://", true) && !absUrl.startsWith("https://", true)) continue

            if (isInlineGlyph) {
                img.replaceWith(org.jsoup.nodes.TextNode("$TOKEN_PREFIX$absUrl$TOKEN_SUFFIX"))
            } else {
                // 轻小说正文插画（过滤掉明显的图标/广告/二维码等杂图）
                val isTinyNoise = (widthAttr != null && widthAttr < 80) || (heightAttr != null && heightAttr < 80)
                if (!isTinyNoise && !SKIP_IMAGE_HINT.containsMatchIn(absUrl) && !SKIP_IMAGE_HINT.containsMatchIn(cls)) {
                    img.replaceWith(org.jsoup.nodes.TextNode("\n[[img:$absUrl]]\n"))
                }
            }
        }
    }

    /**
     * 并发预加载本章所有缺失的整页插画（支持本地 EPUB 文件路径与在线 HTTP/HTTPS URL）。
     * 每完成一张即触发 [onEachLoaded] 增量刷新，无需干等整章全部下完；单张失败时自动重试 1 次并标记状态。
     */
    suspend fun prefetchIllustrations(
        pathsOrUrls: Collection<String>,
        referer: String? = null,
        onEachLoaded: (() -> Unit)? = null
    ): Int = withContext(Dispatchers.IO) {
        val missing = pathsOrUrls.distinct().filter { illustrationCache.get(it) == null }
        if (missing.isEmpty()) return@withContext 0

        val sem = Semaphore(3)
        var newlyLoaded = 0
        coroutineScope {
            missing.map { target ->
                async {
                    sem.withPermit {
                        failedIllustrations.remove(target)
                        val bmp = loadIllustrationBitmap(target, referer)
                            ?: loadIllustrationBitmap(target, referer)
                        if (bmp != null) {
                            illustrationCache.put(target, bmp)
                            failedIllustrations.remove(target)
                            newlyLoaded++
                            onEachLoaded?.invoke()
                        } else {
                            failedIllustrations.add(target)
                            onEachLoaded?.invoke()
                        }
                    }
                }
            }.awaitAll()
        }
        newlyLoaded
    }

    private fun loadIllustrationBitmap(pathOrUrl: String, referer: String?): Bitmap? {
        // 1. 本地 EPUB 插画文件
        if (!pathOrUrl.startsWith("http://", true) && !pathOrUrl.startsWith("https://", true)) {
            val f = File(pathOrUrl)
            if (!f.exists() || f.length() <= 0L) return null
            return decodeDownsampledFile(f, maxEdgePx = 1440)
        }

        // 2. 在线插画：先查本地磁盘缓存
        val file = illustrationDir?.let { File(it, "${md5(pathOrUrl)}.img") }
        if (file != null && file.exists() && file.length() > 0L) {
            val cached = decodeDownsampledFile(file, maxEdgePx = 1440)
            if (cached != null) return cached
        }

        fun tryDownload(targetUrl: String, ref: String?): ByteArray? = runCatching {
            val reqBuilder = Request.Builder()
                .url(targetUrl)
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36")
            if (!ref.isNullOrBlank()) {
                reqBuilder.header("Referer", ref)
            }
            client.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val bytes = resp.body?.bytes() ?: return@use null
                if (bytes.size < 256) null else bytes
            }
        }.getOrNull()

        val hostOrigin = runCatching {
            val u = java.net.URI(pathOrUrl)
            "${u.scheme}://${u.host}/"
        }.getOrNull()
        val effectiveReferer = referer?.takeIf { it.isNotBlank() } ?: hostOrigin

        // 优先带 Referer 下载；若遇防盗链 403 则自动降级为无 Referer / HTTPS 重试（兼容 Wenku8 / 哔哩轻小说等图床）
        val bytes = tryDownload(pathOrUrl, effectiveReferer)
            ?: tryDownload(pathOrUrl, null)
            ?: if (pathOrUrl.startsWith("http://", ignoreCase = true)) {
                tryDownload("https://" + pathOrUrl.removePrefix("http://"), null)
            } else {
                null
            } ?: return null

        if (file != null) {
            runCatching { file.writeBytes(bytes) }
        }
        return decodeDownsampledBytes(bytes, maxEdgePx = 1440)
    }

    private fun decodeDownsampledFile(file: File, maxEdgePx: Int): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        val sample = computeInSampleSize(bounds.outWidth, bounds.outHeight, maxEdgePx)
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        BitmapFactory.decodeFile(file.absolutePath, opts)
    }.getOrNull()

    private fun decodeDownsampledBytes(bytes: ByteArray, maxEdgePx: Int): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val sample = computeInSampleSize(bounds.outWidth, bounds.outHeight, maxEdgePx)
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }.getOrNull()

    private fun computeInSampleSize(w: Int, h: Int, maxEdge: Int): Int {
        var sample = 1
        var curW = w
        var curH = h
        while (curW > maxEdge || curH > maxEdge) {
            sample *= 2
            curW /= 2
            curH /= 2
        }
        return sample.coerceAtLeast(1)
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
