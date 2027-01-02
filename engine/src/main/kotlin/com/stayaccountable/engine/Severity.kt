package com.stayaccountable.engine

/** How context changes a match. Only explicit context makes it High; unclear context holds it at Medium and harmless at Low. */
object Severity {
    private const val HIGH = 8
    private const val MEDIUM = 5

    /**
     * The most a screen can score when [strongest] is the strongest thing on it: the top of its level. Several
     * mild things are still mild, so they never add up to the next level.
     */
    fun ceiling(strongest: Int) = when {
        strongest >= HIGH -> 10
        strongest >= MEDIUM -> HIGH - 1
        else -> MEDIUM - 1
    }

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

    /** Whether a medium word beside a suspicious picture is enough for High. Not health words, clothes or affection. */
    fun backsPicture(word: String) =
        word.isNotEmpty() && word != "picture" && word !in CLINICAL && word !in AFFECTION && word !in ImageCheck.WORN

    /** Two different health words on a screen. One alone turns up in too much other writing. */
    fun isHealthPage(screen: String) =
        HEALTH_WORDS.findAll(screen).map { it.value.lowercase().removeSuffix("s") }.distinct().take(2).count() == 2

    // A sex toy is High wherever it is named, so unclear context does not hold these down.
    private val TOYS = setOf("dildo", "dildos", "vibrator", "vibrators", "sex toy", "sex toys", "butt plug", "butt plugs", "fleshlight")

    private val AFFECTION = setOf("kiss", "flirt", "romance")
    private val STORY = Regex("\\b(cartoons?|animated|animation|children['’]s|fairy ?tales?|puppets?|disney|pixar)\\b", RegexOption.IGNORE_CASE)

    /**
     * [around] is the words around the match. The context model calls a kiss in a cartoon or a children's
     * story explicit, so there "likely" does not raise the everyday words.
     *
     * A weight a partner [chosen] is theirs: unclear context leaves it alone and harmless context lowers it one
     * level. Without a label (the model could not run) the list's level stands.
     */
    /** An encyclopedia article is about its subject, not the thing itself: its words count [HEALTH_CAP] at most. */
    fun onSite(severity: Int, site: String?, chosen: Boolean = false): Int =
        if (!chosen && site != null && (site == "wikipedia.org" || site.endsWith(".wikipedia.org"))) minOf(severity, HEALTH_CAP) else severity

    fun inContext(severity: Int, label: String?, word: String = "", around: String = "", chosen: Boolean = false): Int = when {
        label == "likely" && word in AFFECTION && STORY.containsMatchIn(around) -> severity
        label == "likely" -> maxOf(severity, HIGH)
        label == "unclear" -> if (chosen || word in TOYS) severity else minOf(severity, HIGH - 1)
        label != "harmless" -> severity
        severity >= HIGH -> if (chosen) MEDIUM else MEDIUM - 1
        severity >= MEDIUM -> 3
        else -> severity
    }
}
