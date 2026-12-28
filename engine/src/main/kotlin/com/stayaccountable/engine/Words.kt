package com.stayaccountable.engine

/** One entry of the word list. [word] may be a phrase. */
data class Word(val word: String, val severity: Int)

/** Reads the `word,severity` CSV described in `spec/README.md`. */
object WordList {
    /** A partner's weights over the built-in list: 0 removes a word, a new word is added. */
    fun apply(base: List<Word>, weights: Map<String, Int>): List<Word> {
        val changes = weights.entries.associate { it.key.trim().lowercase() to it.value }.filterKeys { it.isNotEmpty() }
        val known = base.map { it.word }.toSet()
        return base.map { Word(it.word, changes[it.word] ?: it.severity) }.filter { it.severity > 0 } +
            changes.filter { it.key !in known && it.value > 0 }.map { Word(it.key, it.value) }
    }

    fun parse(csv: String): List<Word> = csv.lineSequence().drop(1).mapNotNull { line ->
        val parts = line.split(',')
        if (parts.size != 2) return@mapNotNull null
        val word = parts[0].trim().lowercase()
        val severity = parts[1].trim().toIntOrNull()
        if (word.isEmpty() || severity == null) null else Word(word, severity)
    }.toList()
}
