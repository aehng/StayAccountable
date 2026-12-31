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
        private val ENDINGS = setOf("xxx", "porn", "sex", "adult")
    }
}
