package com.stayaccountable.engine

import kotlin.math.abs

/**
 * Some browsers give their page to screen readers only. Their page is read from a picture of the screen,
 * on the phone, which is thrown away at once.
 */
object PictureRead {
    private val BROWSERS = setOf("com.sec.android.app.sbrowser")

    /** [sharesPage] is true when the page's text is already in the view tree, so no picture is needed. */
    fun wanted(app: String, sharesPage: Boolean): Boolean = app in BROWSERS && !sharesPage

    /** Whether two small grey copies of the screen differ by more than a cursor or a clock would. */
    fun changed(before: IntArray?, now: IntArray): Boolean {
        if (before == null || before.size != now.size) return true
        val differing = now.indices.count { abs(now[it] - before[it]) > 8 }
        return differing * 50 > now.size
    }
}
