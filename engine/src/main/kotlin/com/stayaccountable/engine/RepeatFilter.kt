package com.stayaccountable.engine

/** Reports the same word in the same app and website at most once per [windowMs]. */
class RepeatFilter(private val windowMs: Long = 60_000, private val clock: () -> Long = System::currentTimeMillis) {
    private val last = HashMap<Triple<String, String, String?>, Long>()

    @Synchronized
    fun allow(word: String, app: String, site: String? = null): Boolean {
        val now = clock()
        val key = Triple(word, app, site)
        val previous = last[key]
        if (previous != null && now - previous in 0 until windowMs) return false
        last[key] = now
        return true
    }
}
