package com.stayaccountable.engine

/** One entry of the word list. [word] may be a phrase. */
data class Word(val word: String, val severity: Int)

/** Reads the `word,severity` CSV described in `spec/README.md`. */
object WordList {
    fun parse(csv: String): List<Word> = csv.lineSequence().drop(1).mapNotNull { line ->
        val parts = line.split(',')
        if (parts.size != 2) return@mapNotNull null
        val word = parts[0].trim().lowercase()
        val severity = parts[1].trim().toIntOrNull()
        if (word.isEmpty() || severity == null) null else Word(word, severity)
    }.toList()
}
