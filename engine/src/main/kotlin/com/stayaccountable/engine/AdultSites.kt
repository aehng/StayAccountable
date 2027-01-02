package com.stayaccountable.engine

import java.security.MessageDigest

/**
 * Websites known to be pornographic. Many open on an age notice or a tame front page, so neither the words nor
 * the pictures on the screen give them away. [hashes] is `spec/wordlists/adult-sites.bin`: the first [WIDTH]
 * bytes of each site's SHA-256, sorted. See `docs/third-party.md` for where the sites come from.
 */
class AdultSites(private val hashes: ByteArray) {
    /** Whether [host], or a site it is part of, is one of them. */
    fun contains(host: String): Boolean {
        val parts = host.lowercase().removePrefix("www.").split('.')
        if (parts.size < 2) return false
        return parts.last() in ENDINGS || (0..parts.size - 2).any { listed(parts.drop(it).joinToString(".")) }
    }

    private fun listed(site: String): Boolean {
        val wanted = MessageDigest.getInstance("SHA-256").digest(site.toByteArray())
        var low = 0
        var high = hashes.size / WIDTH - 1
        while (low <= high) {
            val middle = (low + high) / 2
            val order = (0 until WIDTH).firstNotNullOfOrNull { i ->
                ((hashes[middle * WIDTH + i].toInt() and 255) - (wanted[i].toInt() and 255)).takeIf { it != 0 }
            } ?: return true
            if (order < 0) low = middle + 1 else high = middle - 1
        }
        return false
    }

    companion object {
        /** What such a site is recorded as, in place of a word, and the `context` that says so. */
        const val WORD = "adult website"
        const val CONTEXT = "site"
        const val SEVERITY = 9
        private const val WIDTH = 5
        private val AGE = Regex("""\b(over 18|18 or older|at least 18|18 years (of age|old)|of legal age|are you 18|i am 18|i'm 18|18 ?\+)""", RegexOption.IGNORE_CASE)
        private val ADULT = Regex("""\b(adults? only|adult (content|material|website|site|oriented|entertainment|videos?)|sexually explicit|explicit (content|material)|pornograph\w*)""", RegexOption.IGNORE_CASE)
        private val CHOICE = Regex("""\b(enter|leave|exit|i agree|i am|yes|no)\b""", RegexOption.IGNORE_CASE)

        /**
         * Whether a screen is the age notice of an adult website: an age, words for adult content and a button
         * to go in or leave, all three. A site that is not on the list is caught by this.
         */
        fun notice(texts: List<String>): Boolean {
            val all = texts.joinToString(" ")
            return AGE.containsMatchIn(all) && ADULT.containsMatchIn(all) &&
                texts.any { it.trim().split(' ', '\n').size <= 6 && CHOICE.containsMatchIn(it) }
        }
        private val ENDINGS = setOf("xxx", "porn", "sex", "adult")
    }
}
