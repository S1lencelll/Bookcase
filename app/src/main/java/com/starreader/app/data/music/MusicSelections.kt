package com.starreader.app.data.music

import kotlin.random.Random

/** Stable for the day. Taking one song per artist in the first pass avoids a whole album at the top. */
internal fun dailySet(library: List<Track>, day: Long): List<Track> {
    val pool = library.distinctBy { it.id }.shuffled(Random(day))
    val first = pool.distinctBy { it.artist.trim().lowercase() }.take(30)
    val used = first.mapTo(hashSetOf()) { it.id }
    return first + pool.asSequence().filterNot { it.id in used }.take(30 - first.size)
}

internal fun heartSet(library: List<Track>, likes: Set<String>, day: Long): List<Track> {
    val (loved, rest) = library.distinctBy { it.id }.shuffled(Random(day + 17)).partition { it.id in likes }
    if (loved.isEmpty()) return emptyList()
    val artists = loved.mapTo(hashSetOf()) { it.artist.trim().lowercase() } - setOf("", "本地音乐")
    val similar = rest.filter { it.artist.trim().lowercase() in artists }
    return buildList {
        loved.forEachIndexed { i, song ->
            add(song)
            similar.getOrNull(i)?.let { add(it) }
        }
        addAll(similar.drop(loved.size))
    }
}

internal fun List<Track>.matchingSongs(query: String): List<Track> {
    val parts = query.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
    return if (parts.isEmpty()) this else filter { t ->
        parts.all { t.title.contains(it, true) || t.artist.contains(it, true) }
    }
}

internal fun playbackQueue(saved: List<String>, tracks: List<Track>, resume: Track): List<Track> {
    val known = tracks.associateBy { it.id }
    val queue = saved.distinct().mapNotNull(known::get)
    return if (queue.any { it.id == resume.id }) queue else tracks
}
