package com.starreader.app.ui.anime

internal fun progressFraction(position: Long, duration: Long): Float =
    if (duration <= 0) 0f else (position.toFloat() / duration).coerceIn(0f, 1f)

/** One retry per stall. A brief ready/buffering oscillation must not reset the retry budget. */
internal class BufferWatch {
    enum class Action { WAIT, RETRY, GIVE_UP }

    private var since: Long? = null
    private var stableSince: Long? = null
    var retried = false
        private set

    fun poll(now: Long, stalled: Boolean, transientError: Boolean = false): Action {
        if (!stalled && !transientError) {
            since = null
            val stable = stableSince ?: now.also { stableSince = it }
            if (now - stable >= 5000L) retried = false
            return Action.WAIT
        }
        stableSince = null
        val start = since ?: now.also { since = it }
        if (!transientError && now - start < 12_000L) return Action.WAIT
        if (retried) return Action.GIVE_UP
        retried = true
        since = now
        return Action.RETRY
    }
}
