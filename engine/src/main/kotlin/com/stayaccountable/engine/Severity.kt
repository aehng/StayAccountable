package com.stayaccountable.engine

/** How context changes a match. Explicit context makes it high; harmless context lowers it one level. It never hides it. */
object Severity {
    private const val HIGH = 8

    /** The most a word that health writing uses plainly counts for on a health or anatomy page: Medium. */
    const val HEALTH_CAP = 7

    private val CLINICAL = setOf(
        "breast", "breasts", "nipple", "nipples", "vagina", "vulva", "clitoris", "clit", "penis", "testicles", "scrotum",
        "anus", "buttocks", "sex", "intercourse", "orgasm", "orgasms", "climax", "erection", "aroused", "masturbation",
        "masturbate", "masturbating", "vibrator", "sex toys",
    )
    private val HEALTH_WORDS = Regex(
        "\\b(anatomy|anatomical|physiology|symptoms?|diagnosis|medical|health|disease|infection|cancer|glands?|tissue|nerves?|treatment|wikipedia)\\b",
        RegexOption.IGNORE_CASE,
    )

    fun isClinical(word: String) = word in CLINICAL

    /** Two different health words on a screen. One alone turns up in too much other writing. */
    fun isHealthPage(screen: String) =
        HEALTH_WORDS.findAll(screen).map { it.value.lowercase().removeSuffix("s") }.distinct().take(2).count() == 2

    private val AFFECTION = setOf("kiss", "flirt", "romance")
    private val STORY = Regex("\\b(cartoons?|animated|animation|children['’]s|fairy ?tales?|puppets?|disney|pixar)\\b", RegexOption.IGNORE_CASE)

    /**
     * [around] is the words around the match. The context model calls a kiss in a cartoon or a children's
     * story explicit, so there "likely" does not raise the everyday words.
     */
    fun inContext(severity: Int, label: String?, word: String = "", around: String = ""): Int = when {
        label == "likely" && word in AFFECTION && STORY.containsMatchIn(around) -> severity
        label == "likely" -> maxOf(severity, HIGH)
        label != "harmless" -> severity
        severity >= 8 -> 5
        severity >= 5 -> 3
        else -> severity
    }
}
