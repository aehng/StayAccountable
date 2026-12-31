package com.stayaccountable.engine

/** One entry of the word list. [word] may be a phrase. [chosen] when a partner set its weight. */
data class Word(val word: String, val severity: Int, val chosen: Boolean = false)

/** Reads the `word,severity` CSV described in `spec/README.md`. */
object WordList {
    /** A partner's weights over the built-in list: 0 removes a word, a new word is added. */
    fun apply(base: List<Word>, weights: Map<String, Int>): List<Word> {
        val changes = weights.entries.associate { it.key.trim().lowercase() to it.value }.filterKeys { it.isNotEmpty() }
        val known = base.map { it.word }.toSet()
        return base.map { word -> changes[word.word]?.let { Word(word.word, it, chosen = true) } ?: word }.filter { it.severity > 0 } +
            changes.filter { it.key !in known && it.value > 0 }.map { Word(it.key, it.value, chosen = true) }
    }

    fun parse(csv: String): List<Word> = csv.lineSequence().drop(1).mapNotNull { line ->
        val parts = line.split(',')
        if (parts.size != 2) return@mapNotNull null
        val word = parts[0].trim().lowercase()
        val severity = parts[1].trim().toIntOrNull()
        if (word.isEmpty() || severity == null) null else Word(word, severity)
    }.toList()
}
