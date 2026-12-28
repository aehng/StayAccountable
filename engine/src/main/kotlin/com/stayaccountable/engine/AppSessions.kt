package com.stayaccountable.engine

data class AppSession(val app: String, val from: Long, val to: Long)

/** Turns "this app is in front" sightings into stretches of use. */
class AppSessions(private val shortest: Long = 5_000, private val longest: Long = 10 * 60_000) {
    private var app: String? = null
    private var from = 0L

    /** Returns a stretch that has just ended, or a piece of a long one. */
    fun seen(packageName: String, at: Long): AppSession? {
        if (packageName == app && at - from < longest) return null
        return stop(at).also {
            app = packageName
            from = at
        }
    }

    /** The screen went off, or monitoring is ending. */
    fun stop(at: Long): AppSession? {
        val current = app ?: return null
        app = null
        return if (at - from < shortest) null else AppSession(current, from, at)
    }
}
