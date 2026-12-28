package com.stayaccountable.engine

import java.text.Normalizer

/** Finds word list entries in a piece of screen text. See `spec/README.md`. */
class Matcher(words: List<Word>) {
    // Each entry is keyed by its plain tokens, so phrases and hyphenated words compare token by token.
    private val entries: Map<List<String>, Word> =
        words.associateBy { entry -> tokens(entry.word).flatMap(::plain) }.filterKeys { it.isNotEmpty() }
    private val longest = entries.keys.maxOfOrNull { it.size } ?: 0

    fun match(text: String): List<Word> {
        val tokens = tokens(text)
        val found = LinkedHashSet<Word>()
        scan(tokens.flatMap(::plain), found)
        scan(tokens.mapNotNull(::lookAlike), found)
        return found.sortedByDescending { it.severity }
    }

    private fun scan(stream: List<String>, found: MutableSet<Word>) {
        for (start in stream.indices) {
            for (end in start + 1..minOf(start + longest, stream.size)) {
                entries[stream.subList(start, end)]?.let(found::add)
            }
        }
    }

    private fun tokens(text: String): List<String> {
        val folded = Normalizer.normalize(text, Normalizer.Form.NFKD).replace(MARKS, "").lowercase()
        return TOKEN.findAll(folded).map { it.value }.toList()
    }

    private fun plain(token: String): List<String> = LETTERS.findAll(token).map { it.value }.toList()

    private fun lookAlike(token: String): String? {
        val trimmed = token.trim('!')
        if (trimmed.none(Char::isLetter)) return null
        return String(CharArray(trimmed.length) { LOOK_ALIKES[trimmed[it]] ?: trimmed[it] })
    }

    private companion object {
        val MARKS = Regex("\\p{M}+")
        val TOKEN = Regex("[\\p{L}\\p{N}@$!]+")
        val LETTERS = Regex("\\p{L}+")
        val LOOK_ALIKES = mapOf(
            '4' to 'a', '@' to 'a', '3' to 'e', '1' to 'i', '!' to 'i',
            '0' to 'o', '5' to 's', '$' to 's', '7' to 't',
        )
    }
}
