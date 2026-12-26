package com.starreader.app.net

import com.starreader.app.data.prefs.AiProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Response
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException

/** 对话消息（只保留接口需要的最小字段） */
data class ChatMessage(
    val role: String,
    val content: String,
    val images: List<String> = emptyList(),
    val toolCalls: JSONArray? = null,
    val toolCallId: String? = null,
    val reasoning: String? = null
) {
    companion object {
        fun system(content: String) = ChatMessage("system", content)
        fun user(content: String) = ChatMessage("user", content)
        fun assistant(content: String) = ChatMessage("assistant", content)
    }
}

data class ChatUsage(val prompt: Int = 0, val completion: Int = 0, val cached: Int = 0)

data class ChatOptions(
    val tools: JSONArray? = null,
    val maxTokens: Int? = null,
    val includeUsage: Boolean = false,
    val thinking: Boolean? = null
)

/** 流式事件 */
sealed interface AiStreamEvent {
    /** 正文增量 */
    data class Delta(val text: String) : AiStreamEvent

    /** 思考模型（DeepSeek-R1 / o1 等）的 reasoning_content 增量 */
    data class Reasoning(val text: String) : AiStreamEvent

    data class Tools(val changes: JSONArray) : AiStreamEvent
    data class Usage(val usage: ChatUsage) : AiStreamEvent

    data object Done : AiStreamEvent

    data class Failed(val message: String) : AiStreamEvent
}

/**
 * OpenAI 兼容接口客户端：`POST {baseUrl}/chat/completions`。
 * 兼容 DeepSeek / OpenRouter / Gemini 兼容层 / 各类中转站。
 */
class AiClient(
    private val client: OkHttpClient = defaultClient()
) {
    private class RequestFailure(val code: Int, message: String) : IOException(message)

    /** 流式对话：逐字返回，取消 Flow 即中断请求 */
    fun streamChat(
        profile: AiProfile,
        messages: List<ChatMessage>,
        options: ChatOptions = ChatOptions()
    ): Flow<AiStreamEvent> = callbackFlow {
        val body = buildRequestBody(profile, messages, stream = true, options = options)
        val request = Request.Builder()
            .url(profile.chatCompletionsUrl)
            .header("Authorization", "Bearer ${profile.apiKey}")
            .header("Content-Type", "application/json")
            .header("Accept", "text/event-stream")
            .post(body)
            .build()

        val call = client.newCall(request)

        val worker = Thread {
            try {
                call.execute().use { response ->
                    if (!response.isSuccessful) {
                        val text = runCatching { response.body?.string() }.getOrNull().orEmpty()
                        trySend(AiStreamEvent.Failed(httpError(response.code, text)))
                        return@use
                    }
                    val source = response.body?.source()
                    if (source == null) {
                        trySend(AiStreamEvent.Failed("响应体为空"))
                        return@use
                    }
                    while (!source.exhausted()) {
                        val line = source.readUtf8Line() ?: break
                        if (!line.startsWith("data:")) continue
                        val payload = line.removePrefix("data:").trim()
                        if (payload.isEmpty()) continue
                        if (payload == "[DONE]") {
                            trySend(AiStreamEvent.Done)
                            break
                        }
                        parseSsePayload(payload).forEach { event -> trySend(event) }
                    }
                }
            } catch (e: Exception) {
                if (!call.isCanceled()) {
                    trySend(AiStreamEvent.Failed(friendlyError(e)))
                }
            } finally {
                close()
            }
        }
        worker.isDaemon = true
        worker.start()

        awaitClose { runCatching { call.cancel() } }
    }.buffer(Channel.UNLIMITED).flowOn(Dispatchers.IO)

    /** 非流式补全（用于摘要、人物卡、润色这类一次性任务；若中转站仅支持流式或返回空正文则自动回退流式聚合） */
    suspend fun complete(
        profile: AiProfile,
        messages: List<ChatMessage>,
        options: ChatOptions = ChatOptions()
    ): Result<String> = withContext(Dispatchers.IO) {
        val direct = runCatching {
            val body = buildRequestBody(profile, messages, stream = false, options = options)
            val request = Request.Builder()
                .url(profile.chatCompletionsUrl)
                .header("Authorization", "Bearer ${profile.apiKey}")
                .header("Content-Type", "application/json")
                .post(body)
                .build()

            suspendCancellableCoroutine<String> { continuation ->
                val call = client.newCall(request)
                continuation.invokeOnCancellation { call.cancel() }
                call.enqueue(object : Callback {
                    override fun onFailure(call: Call, e: IOException) = continuation.resumeWith(Result.failure(e))
                    override fun onResponse(call: Call, response: Response) {
                        continuation.resumeWith(runCatching {
                            response.use {
                                val text = it.body?.string().orEmpty()
                                if (!it.isSuccessful) throw RequestFailure(it.code, httpError(it.code, text))
                                extractContent(text)
                            }
                        })
                    }
                })
            }
        }
        currentCoroutineContext().ensureActive()
        // Retrying an exhausted quota or invalid key with streaming only repeats the failure.
        val error = direct.exceptionOrNull()
        if (error is RequestFailure && error.code in listOf(401,403,429)) return@withContext direct
        val directText = direct.getOrNull().orEmpty().trim()
        if (directText.isNotEmpty()) return@withContext Result.success(directText)

        // 自动回退流式聚合，兼容只支持 stream=true 的中转站/思考模型
        runCatching {
            val sb = StringBuilder()
            var streamErr: String? = null
            streamChat(profile, messages, options).collect { event ->
                when (event) {
                    is AiStreamEvent.Tools, is AiStreamEvent.Usage -> Unit
                    is AiStreamEvent.Delta -> sb.append(event.text)
                    is AiStreamEvent.Failed -> streamErr = event.message
                    else -> Unit
                }
            }
            val collected = sb.toString().trim()
            if (collected.isNotEmpty()) {
                collected
            } else {
                throw IOException(streamErr ?: direct.exceptionOrNull()?.message ?: "模型未返回有效内容")
            }
        }
    }

    /** 拉取服务端可用模型列表：`GET {baseUrl}/models` */
    suspend fun fetchModels(baseUrl: String, apiKey: String): Result<List<String>> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanKey = apiKey.trim()
            if (cleanKey.isBlank()) throw IOException("请先填写 API Key")
            val normalized = baseUrl.trim()
                .trimEnd('/')
                .removeSuffix("/chat/completions")
                .removeSuffix("/models")
            if (!normalized.startsWith("http://", true) && !normalized.startsWith("https://", true)) {
                throw IOException("请先填写正确的接口地址（以 http:// 或 https:// 开头）")
            }
            val url = "$normalized/models"
            val request = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $cleanKey")
                .header("Accept", "application/json")
                .get()
                .build()

            client.newCall(request).execute().use { response ->
                val text = runCatching { response.body?.string() }.getOrNull().orEmpty()
                if (!response.isSuccessful) throw IOException(httpError(response.code, text))
                val ids = LinkedHashSet<String>()
                val rootObj = runCatching { JSONObject(text) }.getOrNull()
                if (rootObj != null) {
                    val data = rootObj.optJSONArray("data") ?: rootObj.optJSONArray("models")
                    if (data != null) {
                        for (i in 0 until data.length()) {
                            val item = data.opt(i)
                            val id = when (item) {
                                is JSONObject -> item.safeOptString("id").ifBlank { item.safeOptString("name") }
                                is String -> item
                                else -> ""
                            }.trim()
                            if (id.isNotEmpty()) ids.add(id)
                        }
                    }
                } else {
                    val arr = runCatching { JSONArray(text) }.getOrNull()
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            val item = arr.opt(i)
                            val id = when (item) {
                                is JSONObject -> item.safeOptString("id").ifBlank { item.safeOptString("name") }
                                is String -> item
                                else -> ""
                            }.trim()
                            if (id.isNotEmpty()) ids.add(id)
                        }
                    }
                }
                if (ids.isEmpty()) throw IOException("接口未返回可用模型列表，可手动填写模型 ID")
                ids.sorted()
            }
        }
    }

    /** 测试连接：发一条极短请求，返回可读结果 */
    suspend fun testConnection(profile: AiProfile): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            if (profile.apiKey.isBlank()) throw IOException("请先填写 API Key")
            if (profile.modelId.isBlank()) throw IOException("请先填写模型 ID")

            val body = JSONObject().apply {
                put("model", profile.modelId)
                put(
                    "messages",
                    JSONArray().put(
                        JSONObject().apply {
                            put("role", "user")
                            put("content", "ping")
                        }
                    )
                )
                put("max_tokens", 8)
                put("stream", false)
            }.toString().toRequestBody(JSON)

            val request = Request.Builder()
                .url(profile.chatCompletionsUrl)
                .header("Authorization", "Bearer ${profile.apiKey}")
                .header("Content-Type", "application/json")
                .post(body)
                .build()

            client.newCall(request).execute().use { response ->
                val text = runCatching { response.body?.string() }.getOrNull().orEmpty()
                if (!response.isSuccessful) throw IOException(httpError(response.code, text))
                val content = extractContent(text)
                "连接成功 · ${profile.modelId}\n模型回声：${content.take(40).ifBlank { "（空）" }}"
            }
        }
    }

    // ---------------- 内部 ----------------

    private fun buildRequestBody(
        profile: AiProfile,
        messages: List<ChatMessage>,
        stream: Boolean,
        options: ChatOptions = ChatOptions()
    ): okhttp3.RequestBody {
        val array = JSONArray()
        messages.forEach { message ->
            array.put(
                JSONObject().apply {
                    put("role", message.role)
                    val content = if (message.images.isEmpty()) message.content else JSONArray().apply {
                        if (message.content.isNotBlank()) put(JSONObject().put("type", "text").put("text", message.content))
                        message.images.forEach { url ->
                            put(JSONObject().put("type", "image_url").put("image_url", JSONObject().put("url", url)))
                        }
                    }
                    put("content", content)
                    message.toolCalls?.let { put("tool_calls", it) }
                    message.toolCallId?.let { put("tool_call_id", it) }
                    message.reasoning?.let { put("reasoning_content", it) }
                }
            )
        }
        val json = JSONObject().apply {
            put("model", profile.modelId)
            put("messages", array)
            put("stream", stream)
            options.tools?.takeIf { it.length() > 0 }?.let { put("tools", it) }
            options.maxTokens?.let { put("max_tokens", it) }
            if (profile.supportsThinkingToggle) options.thinking?.let {
                put("thinking", JSONObject().put("type", if (it) "enabled" else "disabled"))
            }
            if (stream && options.includeUsage) put("stream_options", JSONObject().put("include_usage", true))
            put("temperature", profile.temperature.toDouble().coerceIn(0.0, 2.0))
        }
        return json.toString().toRequestBody(JSON)
    }

    private fun extractContent(raw: String): String {
        val root = runCatching { JSONObject(raw) }.getOrNull() ?: return ""
        val choices = root.optJSONArray("choices") ?: return ""
        val message = choices.optJSONObject(0)?.optJSONObject("message") ?: return ""
        return message.safeOptString("content")
    }

    private fun parseSsePayload(payload: String): List<AiStreamEvent> {
        val json = runCatching { JSONObject(payload) }.getOrNull() ?: return emptyList()

        // 有些中转站会把错误塞在流里
        json.optJSONObject("error")?.let { error ->
            val message = error.safeOptString("message").ifBlank { "接口返回错误" }
            return listOf(AiStreamEvent.Failed(message))
        }

        val events = ArrayList<AiStreamEvent>(4)
        json.optJSONObject("usage")?.let {
            events.add(AiStreamEvent.Usage(ChatUsage(
                it.optInt("prompt_tokens"), it.optInt("completion_tokens"),
                it.optJSONObject("prompt_tokens_details")?.optInt("cached_tokens")
                    ?: it.optInt("prompt_cache_hit_tokens")
            )))
        }
        val delta = json.optJSONArray("choices")
            ?.optJSONObject(0)
            ?.optJSONObject("delta")
            ?: return events

        delta.optJSONArray("tool_calls")?.let { events.add(AiStreamEvent.Tools(it)) }
        val reasoning = delta.safeOptString("reasoning_content")
        if (reasoning.isNotEmpty()) events.add(AiStreamEvent.Reasoning(reasoning))

        val content = delta.safeOptString("content")
        if (content.isNotEmpty()) events.add(AiStreamEvent.Delta(content))
        return events
    }

    /** 规避 Android JSONObject.optString 遇到 JSON null 时返回字面量 "null" 的经典坑 */
    private fun JSONObject.safeOptString(key: String): String {
        if (!has(key) || isNull(key)) return ""
        return optString(key, "")
    }

    private fun httpError(code: Int, body: String): String = when (code) {
        401 -> "API Key 无效或已过期（401），请重新检查密钥"
        403 -> "这个 Key 没有访问该模型的权限（403）"
        404 -> "接口地址不对（404），确认 baseUrl 是否带 /v1"
        429 -> "请求过于频繁或额度用尽（429），稍后再试"
        in 500..599 -> "服务端错误（$code），稍后重试"
        else -> "请求失败（$code）：${body.take(120)}"
    }

    private fun friendlyError(e: Exception): String = when (e) {
        is SocketTimeoutException -> "连接超时，检查网络或代理设置"
        is UnknownHostException -> "域名解析失败，检查 baseUrl 是否正确"
        is SSLException -> "证书校验失败（${e.message?.take(60) ?: "SSL"}）"
        is IOException -> e.message ?: "网络错误"
        else -> e.message ?: e.javaClass.simpleName
    }

    companion object {
        private val JSON = "application/json; charset=utf-8".toMediaType()

        private fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(180, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }
}
