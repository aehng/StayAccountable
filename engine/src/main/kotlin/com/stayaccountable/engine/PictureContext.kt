package com.stayaccountable.engine

/** A picture says nothing by itself, so one line of the screen's text is kept with its flag. */
object PictureContext {
    private const val ASKED = 8
    private const val WORDS = 16
    private const val LIMIT = 160

    /**
     * Of the longest few lines, the one [score] (the context model) ranks highest, however low that is,
     * cleaned by [Redact]. Without the model, the longest. Null when the screen has only short labels.
     */
    fun line(texts: List<String>, score: (String) -> Float?): String? =
        texts.flatMap { it.split('\n') }
            .map { Redact.clean(it).split(SPACE).filter(String::isNotEmpty) }
            .filter { it.size >= 3 }
            .distinct()
            .sortedByDescending { it.size }
            .take(ASKED)
            .map { words -> words.take(WORDS).joinToString(" ").take(LIMIT) + if (words.size > WORDS) " …" else "" }
            .map { it to (score(it) ?: -Float.MAX_VALUE) }
            .maxByOrNull { it.second }
            ?.first

    private val SPACE = Regex("\\s+")
}
