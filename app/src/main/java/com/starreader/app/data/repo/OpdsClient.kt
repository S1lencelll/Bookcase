package com.starreader.app.data.repo

import android.content.Context
import android.util.Base64
import com.starreader.app.data.local.OpdsCatalogEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import java.util.zip.ZipFile
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.net.URI
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore

class OpdsClient(private val context: Context) {
    private val http = OkHttpClient.Builder().connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS).build()
    private val downloads = http.newBuilder()
        .readTimeout(60, TimeUnit.SECONDS)
        .addNetworkInterceptor { chain ->
            val request = chain.request()
            val origin = request.tag(OpdsOrigin::class.java)?.value
            val builder = request.newBuilder().removeHeader("Referer")
            if (origin != null && request.url.newBuilder().encodedPath("/").query(null).fragment(null)
                    .username("").password("").build() == origin) {
                builder.header("Referer", origin.toString())
            }
            chain.proceed(builder.build())
        }.build()
    private val prefs = context.getSharedPreferences("opds_credentials", Context.MODE_PRIVATE)
    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey("starreader_opds", null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder("starreader_opds", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }
    fun savePassword(id: Long, password: String) {
        if (password.isEmpty()) { prefs.edit().remove(id.toString()).apply(); return }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        val data = cipher.iv + cipher.doFinal(password.toByteArray(Charsets.UTF_8))
        prefs.edit().putString(id.toString(), Base64.encodeToString(data, Base64.NO_WRAP)).apply()
    }
    fun deletePassword(id: Long) { prefs.edit().remove(id.toString()).apply() }
    private fun password(id: Long): String? = runCatching {
        val data = Base64.decode(prefs.getString(id.toString(), null), Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, data.copyOfRange(0, 12)))
        }
        String(cipher.doFinal(data.copyOfRange(12, data.size)), Charsets.UTF_8)
    }.getOrNull()
    private fun request(catalog: OpdsCatalogEntity, url: String): Request {
        val target = URI(url)
        val origin = URI(catalog.baseUrl)
        if (target.scheme != "https" && target.scheme != "http") throw IOException("书库地址必须是 HTTP 或 HTTPS")
        if (catalog.username.isNotBlank() && origin.scheme != "https") {
            throw IOException("使用账号密码的书库需要 HTTPS 地址")
        }
        val builder = Request.Builder().url(url).header("Accept", "application/opds+json, application/atom+xml, application/epub+zip")
        if (target.host.equals(origin.host, true) && target.port == origin.port && target.scheme == origin.scheme && catalog.username.isNotBlank()) {
            password(catalog.id)?.let { builder.header("Authorization", Credentials.basic(catalog.username, it)) }
        }
        return builder.build()
    }
    suspend fun page(catalog: OpdsCatalogEntity, url: String = catalog.baseUrl): OpdsPage = withContext(Dispatchers.IO) {
        http.newCall(request(catalog, url)).execute().use { response ->
            if (!response.isSuccessful) throw IOException("书库请求失败：HTTP ${response.code}")
            val input = response.body?.byteStream() ?: throw IOException("书库返回空内容")
            val buffer = java.io.ByteArrayOutputStream()
            input.use { stream ->
                val chunk = ByteArray(16 * 1024)
                while (true) {
                    val n = stream.read(chunk)
                    if (n < 0) break
                    if (buffer.size() + n > 4 * 1024 * 1024) throw IOException("书库目录超过 4 MB")
                    buffer.write(chunk, 0, n)
                }
            }
            val body = buffer.toString("UTF-8")
            OpdsParser.parse(body, response.request.url.toString())
        }
    }
    suspend fun search(catalog: OpdsCatalogEntity, template: String, query: String): OpdsPage {
        val actualTemplate = when {
            "{" in template -> template
            else -> withContext(Dispatchers.IO) {
                http.newCall(request(catalog, template)).execute().use { response ->
                    if(!response.isSuccessful) throw IOException("获取搜索描述失败")
                    val body=requireNotNull(response.body)
                    require(!body.source().request(128*1024L+1)) {"搜索描述过大"}
                    OpdsParser.descriptor(body.string(),response.request.url.toString())
                }
            }
        }
        return page(catalog,OpdsParser.searchUrl(actualTemplate,query))
    }

    suspend fun download(catalog: OpdsCatalogEntity, url: String, onProgress: (Long, Long) -> Unit = { _, _ -> }): File = withContext(Dispatchers.IO) {
        val origin = catalog.baseUrl.toHttpUrlOrNull()?.newBuilder()?.encodedPath("/")?.query(null)
            ?.fragment(null)?.username("")?.password("")?.build()
        val req = request(catalog, url).newBuilder()
            .header("Accept", "application/epub+zip, application/octet-stream, */*;q=0.5")
            .header("User-Agent", "StarReader/Android (OPDS)")
            .tag(OpdsOrigin::class.java, OpdsOrigin(origin)).build()
        val dest = File.createTempFile("opds_", ".epub", context.cacheDir)
        try {
            fetchEpub(downloads, req).use { response ->
                val body = response.body ?: throw IOException("下载内容为空")
                val total = body.contentLength()
                var count = 0L
                body.byteStream().use { input -> dest.outputStream().use { out ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        coroutineContext.ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        count += n
                        if (count > 200L * 1024 * 1024) throw IOException("EPUB 超过 200 MB")
                        out.write(buffer, 0, n)
                        onProgress(count, total)
                    }
                } }
                if (total >= 0 && total != count) throw IOException("文件下载不完整，请重试")
            }
            validateEpub(dest)
            dest
        } catch (e: Exception) { dest.delete(); throw e }
    }
}

private data class OpdsOrigin(val value: okhttp3.HttpUrl?)

internal suspend fun fetchEpub(client: OkHttpClient, request: Request, waitMs: Long = 1500): okhttp3.Response {
    for (attempt in 0..1) {
        kotlin.coroutines.coroutineContext.ensureActive()
        val response = try {
            client.newCall(request).execute()
        } catch (e: java.net.SocketTimeoutException) {
            throw IOException("书库响应超时，请稍后重试", e)
        }
        if (response.isSuccessful) return response
        val code = response.code
        response.close()
        if (code !in setOf(500, 502, 503, 504)) throw IOException(when (code) {
            401, 403 -> "书库拒绝访问，请检查登录或下载权限（HTTP $code）"
            404 -> "书库已找不到这本书，请重新打开目录（HTTP 404）"
            else -> "下载失败（HTTP $code）"
        })
        if (attempt == 0) delay(waitMs)
        else throw IOException("书库服务暂时异常（HTTP $code），已重试一次。请稍后再试，或在「发现 → 小说」搜索本书")
    }
    error("下载失败")
}

internal fun validateEpub(file: File) {
    try {
        ZipFile(file).use { zip ->
            val container = zip.getEntry("META-INF/container.xml")
                ?: throw IOException("未找到 EPUB 目录，请检查下载链接或书库登录状态")
            if (container.size !in 1..1048576) throw IOException("EPUB 目录无效")
            val xml = zip.getInputStream(container).bufferedReader().use { it.readText() }
            val paths = org.jsoup.Jsoup.parse(xml, "", org.jsoup.parser.Parser.xmlParser())
                .select("rootfile[full-path]").eachAttr("full-path")
            if (paths.none { zip.getEntry(it)?.size?.let { size -> size > 0 } == true })
                throw IOException("EPUB 缺少书籍信息，文件可能不完整")
        }
    } catch (e: java.util.zip.ZipException) {
        throw IOException("未收到完整 EPUB，书库可能返回了网页，请稍后重试", e)
    }
}
