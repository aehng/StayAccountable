package com.stayaccountable.engine

/** Flagged screens in the same app and website, less than five minutes apart, are one visit. */
data class Visit(val id: String, val last: Long) {
    companion object {
        const val GAP_MS = 5 * 60 * 1000L

        /**
         * The visit a screen flagged at [at] belongs to, given the last one in the same app and website.
         * [id] is random: the phone sends it in place of the website's name.
         */
        fun next(previous: Visit?, at: Long, id: () -> String): Visit =
            if (previous != null && at - previous.last in 0 until GAP_MS) Visit(previous.id, at) else Visit(id(), at)
    }
}
