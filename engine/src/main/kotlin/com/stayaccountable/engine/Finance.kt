package com.stayaccountable.engine

/**
 * A guess that an app or site is a bank or wallet, only good enough to suggest a skip. Nothing is
 * skipped on this: the person has to ask and a partner has to approve.
 */
object Finance {
    private val SOUNDS_LIKE = Regex("\\bbank\\b|banking|credit ?union|fcu\\b|\\bfcu|\\bwallet\\b|bank\\.(com|org|net)$")

    fun looksLike(name: String): Boolean = SOUNDS_LIKE.containsMatchIn(name.lowercase())
}
