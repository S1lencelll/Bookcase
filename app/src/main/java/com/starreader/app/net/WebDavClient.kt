package com.starreader.app.net

import com.starreader.app.data.prefs.WebDavSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * 轻量 WebDAV 客户端：只用 PUT / GET / MKCOL 三个动词，兼容坚果云等标准实现。
 *
 * 只上传单个 JSON 备份包（不传小说原文件），所以秒级同步。
 */
class WebDavClient {

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    /** 上传备份；父目录不存在时先 MKCOL 再重试 */
    suspend fun upload(settings: WebDavSettings, content: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                if (!settings.isConfigured) throw IOException("请先填写 WebDAV 地址")
                val target = settings.fileUrl
                val request = buildRequest(settings, target)
                    .put(content.toRequestBody(JSON))
                    .build()

                client.newCall(request).execute().use { response ->
                    if (response.isSuccessful) return@runCatching

                    if (response.code == 409 || response.code == 404) {
                        // 目录不存在 → 建目录（可能有多级）
                        ensureCollection(settings, target.substringBeforeLast('/', ""))
                        client.newCall(request).execute().use { retry ->
                            if (!retry.isSuccessful) {
                                throw IOException("上传失败：HTTP ${retry.code}")
                            }
                        }
                    } else {
                        throw IOException("上传失败：HTTP ${response.code}")
                    }
                }
            }
        }

    /** 从云端拉备份文本 */
    suspend fun download(settings: WebDavSettings): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            if (!settings.isConfigured) throw IOException("请先填写 WebDAV 地址")
            val request = buildRequest(settings, settings.fileUrl).get().build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("下载失败：HTTP ${response.code}${hint(response.code)}")
                }
                response.body?.string() ?: throw IOException("云端备份为空")
            }
        }
    }

    /** 连通性测试：对目录发 PROPFIND，返回可读结果 */
    suspend fun test(settings: WebDavSettings): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            if (!settings.isConfigured) throw IOException("请先填写 WebDAV 地址")
            val request = buildRequest(settings, settings.url.trim().trimEnd('/'))
                .method("PROPFIND", null)
                .header("Depth", "0")
                .build()
            client.newCall(request).execute().use { response ->
                when {
                    response.isSuccessful -> "连接成功，目录可写（${settings.url}）"
                    response.code == 401 -> throw IOException("账号或密码不对（401）")
                    response.code == 403 -> throw IOException("没有权限访问该目录（403）")
                    response.code == 404 -> "目录不存在，首次备份会自动创建"
                    else -> throw IOException("连接失败：HTTP ${response.code}")
                }
            }
        }
    }

    private fun ensureCollection(settings: WebDavSettings, url: String) {
        if (url.isBlank()) return
        // 逐级创建，忽略已存在
        val segments = url.substringAfter("://").split('/')
        if (segments.size < 2) return
        val scheme = url.substringBefore("://")
        val host = segments.first()
        var current = "$scheme://$host"
        segments.drop(1).filter { it.isNotBlank() }.forEach { segment ->
            current = "$current/$segment"
            val request = buildRequest(settings, current).method("MKCOL", null).build()
            runCatching {
                client.newCall(request).execute().use { response ->
                    // 201 新建成功，405 已存在，都算 OK
                    if (response.code !in 200..299 && response.code != 405) {
                        throw IOException("创建目录失败：HTTP ${response.code}")
                    }
                }
            }
        }
    }

    private fun buildRequest(settings: WebDavSettings, url: String): Request.Builder {
        return Request.Builder()
            .url(url)
            .header("Authorization", Credentials.basic(settings.username, settings.password))
            .header("User-Agent", "StarReader/1.0 (Android)")
    }

    private fun hint(code: Int): String = when (code) {
        401 -> "（账号或密码不对）"
        403 -> "（没有权限）"
        404 -> "（云端还没有备份文件）"
        409 -> "（目录结构有问题）"
        else -> ""
    }

    companion object {
        private val JSON = "application/json; charset=utf-8".toMediaType()
    }
}
