package com.stayaccountable.engine

/** Reports the same word in the same app at most once per [windowMs]. */
class RepeatFilter(private val windowMs: Long = 60_000, private val clock: () -> Long = System::currentTimeMillis) {
    private val last = HashMap<Pair<String, String>, Long>()

    @Synchronized
    fun allow(word: String, app: String): Boolean {
        val now = clock()
        val previous = last[word to app]
        if (previous != null && now - previous in 0 until windowMs) return false
        last[word to app] = now
        return true
    }
}
