package com.stayaccountable.engine

/** The few words around a match, with private-looking text removed. This is all of the screen a partner sees. */
object Excerpt {
    private const val SIDE = 8
    private const val LIMIT = 160
    private const val LONGEST_PHRASE = 4

    /**
     * The words that can be read somewhere on the screen, out of those [found] in all of it. One that is
     * only in a web address path or a random code, which no excerpt shows, was not on the page. A phrase
     * may be split over several pieces of the screen, so it is kept.
     */
    fun readable(matcher: Matcher, found: Collection<Word>, texts: List<String>): List<Word> =
        found.filter { word ->
            ' ' in word.word || texts.any { matcher.count(it).containsKey(word) && around(matcher, word.word, it) != null }
        }

    fun around(matcher: Matcher, word: String, text: String): String? {
        val words = Redact.clean(text).split(SPACE).filter { it.isNotEmpty() }
        for (size in 1..LONGEST_PHRASE) {
            for (start in 0..words.size - size) {
                val hit = words.subList(start, start + size).joinToString(" ")
                if (matcher.match(hit).none { it.word == word }) continue
                // Not the "cum" of "cum laude": the words around must agree that this one counts.
                val before = words.subList(maxOf(0, start - LONGEST_PHRASE), start)
                val after = words.subList(start + size, minOf(words.size, start + size + LONGEST_PHRASE))
                fun times(part: List<String>) =
                    matcher.count(part.joinToString(" ")).entries.firstOrNull { it.key.word == word }?.value ?: 0
                if (times(before + words.subList(start, start + size) + after) > times(before) + times(after)) {
                    return cut(words, start, start + size)
                }
            }
        }
        return null
    }

    private fun cut(words: List<String>, from: Int, to: Int): String {
        var side = SIDE
        while (true) {
            val start = maxOf(0, from - side)
            val end = minOf(words.size, to + side)
            val excerpt = (if (start > 0) "… " else "") + words.subList(start, end).joinToString(" ") +
                (if (end < words.size) " …" else "")
            if (excerpt.length <= LIMIT || side == 0) return excerpt.take(LIMIT)
            side--
        }
    }

    private val SPACE = Regex("\\s+")
}
