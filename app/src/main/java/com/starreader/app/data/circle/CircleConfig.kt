package com.starreader.app.data.circle

/** 书圈服务只允许 HTTPS，旧内置地址自动迁移。 */
object CircleConfig {
    const val DEFAULT_BASE_URL = com.starreader.app.BuildConfig.CIRCLE_BASE_URL

    internal fun endpoint(saved: String?, defaultUrl: String = DEFAULT_BASE_URL): String {
        val current = saved?.trim()?.trimEnd('/').orEmpty()
        if (current.isEmpty()) return defaultUrl
        val host = runCatching { java.net.URI(defaultUrl).host }.getOrNull() ?: return current
        val legacy = "http://$host:8090"
        return when (current) {
            legacy, "$legacy/api", "$legacy/api/collections" -> defaultUrl
            else -> current
        }
    }
    const val DEFAULT_ANON_KEY: String = ""
}

data class CircleCloudConfig(
    val baseUrl: String = CircleConfig.DEFAULT_BASE_URL,
    val anonKey: String = CircleConfig.DEFAULT_ANON_KEY
) {
    val normalizedBaseUrl: String
        get() = baseUrl.trim().trimEnd('/')

    val collectionsBaseUrl: String
        get() {
            val clean = normalizedBaseUrl
            return when {
                clean.endsWith("/api/collections") -> clean
                clean.endsWith("/api") -> "$clean/collections"
                else -> "$clean/api/collections"
            }
        }

    val isConfigured: Boolean
        get() = normalizedBaseUrl.startsWith("https://", ignoreCase = true)
}
