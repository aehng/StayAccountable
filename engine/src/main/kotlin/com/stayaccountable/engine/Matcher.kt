package com.stayaccountable.engine

import java.text.Normalizer

/** Finds word list entries in a piece of screen text. See `spec/README.md`. */
class Matcher(words: List<Word>) {
    // Each entry is keyed by its plain tokens, so phrases and hyphenated words compare token by token.
    private val entries: Map<List<String>, Word> =
        words.associateBy { entry -> tokens(entry.word).flatMap(::plain) }.filterKeys { it.isNotEmpty() }
    private val longest = entries.keys.maxOfOrNull { it.size } ?: 0

    fun match(text: String): List<Word> = count(text).keys.sortedByDescending { it.severity }

    /** How many times each entry appears. */
    fun count(text: String): Map<Word, Int> {
        val tokens = tokens(text)
        val found = scan(tokens.flatMap(::plain))
        // The two readings see most words twice, so the larger count stands rather than the sum.
        for ((word, times) in scan(tokens.mapNotNull(::lookAlike))) found[word] = maxOf(times, found[word] ?: 0)
        return found
    }

    private fun scan(stream: List<String>): LinkedHashMap<Word, Int> {
        val found = LinkedHashMap<Word, Int>()
        // A match wholly inside an everyday name or saying, such as "cum laude", is not counted.
        val innocent = INNOCENT.flatMap { phrase ->
            (0..stream.size - phrase.size).filter { stream.subList(it, it + phrase.size) == phrase }
                .map { it until it + phrase.size }
        }
        for (start in stream.indices) {
            for (end in start + 1..minOf(start + longest, stream.size)) {
                val word = entries[stream.subList(start, end)] ?: continue
                if (innocent.none { start in it && end - 1 in it }) found[word] = (found[word] ?: 0) + 1
            }
        }
        return found
    }

    private fun tokens(text: String): List<String> {
        val folded = Normalizer.normalize(text, Normalizer.Form.NFKD).replace(MARKS, "").lowercase()
        return TOKEN.findAll(folded).map { it.value }.toList()
    }

    // A code or random ID, such as part of a web address, is not cut into words.
    private fun plain(token: String): List<String> =
        if (DIGITS.findAll(token).count() >= 3) listOf(token) else RUNS.findAll(token).map { it.value }.toList()

    private fun lookAlike(token: String): String? {
        val trimmed = token.trim('!')
        if (trimmed.none(Char::isLetter)) return null
        // Model numbers such as "A55" are not disguised words: digits do not outnumber the rest.
        if (trimmed.count(Char::isDigit) * 2 > trimmed.length) return null
        return String(CharArray(trimmed.length) { LOOK_ALIKES[trimmed[it]] ?: trimmed[it] })
    }

    private companion object {
        val MARKS = Regex("\\p{M}+")
        val TOKEN = Regex("[\\p{L}\\p{N}@$!]+")
        val RUNS = Regex("\\p{L}+|\\p{N}+")
        val DIGITS = Regex("\\p{N}+")
        val LOOK_ALIKES = mapOf(
            '4' to 'a', '@' to 'a', '3' to 'e', '1' to 'i', '!' to 'i',
            '0' to 'o', '5' to 's', '$' to 's', '7' to 't',
        )
        // The C# engine holds the same list.
        val INNOCENT = listOf(
            "bj s wholesale", "bj s club", "bj s restaurant", "bj s brewhouse", "cum laude", "ford escort",
            "police escort", "military escort", "armed escort", "escort mission", "oral b", "oral history",
            "oral surgery", "oral health", "oral hygiene", "naked eye", "cumming ga", "cumming georgia",
            "cock a doodle", "blue tit", "blue tits", "pussy willow", "pussy willows", "sex male female",
            "moby dick", "dick cheney", "dick clark", "dick tracy", "dick van dyke", "dick s sporting goods",
            "philip k dick", "spotted dick", "super bowl xxx", "chicken breast", "chicken breasts", "turkey breast",
            "duck breast", "breast cancer", "breast milk", "breast pump", "same sex marriage", "sex offender",
            "sex ed", "sex education", "sex discrimination", "sex trafficking",
        ).map { it.split(' ') }
    }
}
