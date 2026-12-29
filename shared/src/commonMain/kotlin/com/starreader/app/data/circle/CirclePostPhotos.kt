package com.starreader.app.data.circle

/** Both links address the same PocketBase file. Keep the viewer URL free of resize parameters. */
internal data class PostPhoto(val original: String) {
    val thumbnail get() = "$original?thumb=640x0"
}

private val postRecord = Regex("[A-Za-z0-9_-]{1,64}")

internal fun postPhotos(baseUrl: String, postId: String, names: List<String>): List<PostPhoto> {
    if (names.isEmpty() || !postRecord.matches(postId)) return emptyList()
    val base = baseUrl.trim().trimEnd('/')
    if (!base.startsWith("https://", ignoreCase = true) ||
        base.any { it.isWhitespace() || it.isISOControl() || it in "?#\\" }) return emptyList()
    val authority = base.drop(8).substringBefore('/')
    if (authority.isEmpty() || '@' in authority || authority.startsWith(':')) return emptyList()
    val api = when {
        base.endsWith("/api/collections") -> base.removeSuffix("/collections")
        base.drop(8).endsWith("/api") -> base
        else -> "$base/api"
    }
    return names.asSequence().filter { name ->
        name.isNotBlank() && name.length <= 512 && name != "." && name != ".." &&
            name.none { it.isISOControl() || it == '/' || it == '\\' }
    }.distinct().take(3).map { name ->
        PostPhoto("$api/files/circle_posts/$postId/${fileSegment(name)}")
    }.toList()
}

private fun fileSegment(file: String) = buildString {
    val hex = "0123456789ABCDEF"
    for (byte in file.encodeToByteArray()) {
        val n = byte.toInt() and 255
        val c = n.toChar()
        if (c in 'A'..'Z' || c in 'a'..'z' || c in '0'..'9' || c in "-_.~") append(c)
        else append('%').append(hex[n ushr 4]).append(hex[n and 15])
    }
}
