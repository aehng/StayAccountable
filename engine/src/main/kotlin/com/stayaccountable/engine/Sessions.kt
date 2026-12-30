package com.stayaccountable.engine

/** The day's flagged screens split into sessions. Kept the same as backend/web/day.js. */
object Sessions {
    /** Flagged screens closer together than this are one session, whatever app they were in. */
    const val GAP_MS = 10 * 60 * 1000L

    /** [items], oldest first, split where there is a gap of [GAP_MS] or more. */
    fun <T> group(items: List<T>, at: (T) -> Long): List<List<T>> {
        val found = ArrayList<MutableList<T>>()
        for (item in items) {
            val last = found.lastOrNull()
            if (last != null && at(item) - at(last.last()) < GAP_MS) last.add(item) else found.add(mutableListOf(item))
        }
        return found
    }
}
