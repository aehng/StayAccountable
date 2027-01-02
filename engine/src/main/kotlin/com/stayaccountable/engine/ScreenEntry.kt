package com.stayaccountable.engine

/**
 * Everything found on one screen, recorded as one entry. It scores the strongest item, plus half the
 * second and a quarter of the third, up to the top of the strongest item's level. A repeat adds nothing, and
 * neither does an item judged harmless unless it is the strongest thing there.
 *
 * A screen of health or anatomy writing is held at Medium: the words it uses plainly count 7 at most, and so
 * does the screen, unless something else there counts 5 or more (another word, or a picture).
 *
 * Words and picture are scored together: a medium word ([Severity.backsPicture]) on a screen whose picture was
 * also suspicious is High, which neither is alone.
 */
class ScreenEntry {
    private class Item(val word: String, val severity: Int, val listed: Int, var count: Int, val detail: Map<String, Any>) {
        val harmless get() = detail["context"] == "harmless"
        val plain get() = detail["health"] == true && Severity.isClinical(word)
        val picture get() = detail["context"] == PICTURE
    }

    private val found = LinkedHashMap<String, Item>()

    /** The screen as it was at the first find, as [Sketch] writes it. */
    var sketch: String? = null

    /** A later screen that turned up something the ones before it had not, with its own [Sketch]. */
    private class Later(val at: Long, val sketch: String, val words: List<String>)

    private val later = ArrayList<Later>()

    /** Keeps the sketch of the screen on which [words] were first seen, when that was not the first screen. */
    fun screen(at: Long, sketch: String, words: Collection<String>) {
        if (words.isNotEmpty()) later.add(Later(at, sketch, words.toList()))
    }

    fun has(word: String) = word in found

    fun add(word: String, severity: Int, listed: Int, count: Int, detail: Map<String, Any>) {
        found[word] = Item(word, severity, listed, count, detail)
    }

    /** Whether a later use of [word] could count for more: it looked harmless, or it was on a health page and this is not. */
    fun opensTo(word: String, health: Boolean): Boolean {
        val item = found[word] ?: return false
        return item.harmless || (item.plain && !health)
    }

    /** Such a use takes over if it counts for more, or is not harmless, or is off the health page. */
    fun offer(word: String, severity: Int, listed: Int, detail: Map<String, Any>) {
        val item = found[word] ?: return
        val surer = (item.harmless && detail["context"] != "harmless") || (item.plain && detail["health"] != true)
        val better = severity > item.severity || (surer && severity == item.severity)
        if (better) found[word] = Item(word, severity, listed, item.count, detail)
    }

    /** Read again: the count is the most seen at once, so scrolling and re-reading do not inflate it. */
    fun seen(word: String, count: Int) {
        found[word]?.let { it.count = maxOf(it.count, count) }
    }

    /**
     * Several checks of the same screen are one item, at the surest of them. A [quiet] one scored under the
     * partner's level: it is kept, with its score, so that a more sensitive level can bring it back, but it
     * alerts nobody and adds nothing to the score meanwhile.
     */
    fun picture(severity: Int, score: Double, quiet: Boolean = false, supported: Boolean = true, nearby: String? = null) {
        val before = found[PICTURE]
        // A picture that counts is never replaced by a quiet one, however much higher that one scored.
        val better = before == null || if (before.quiet == quiet) score > (before.detail["score"] as Double) else before.quiet
        if (better) {
            val detail = mutableMapOf<String, Any>("context" to PICTURE, "score" to score, "supported" to supported)
            if (nearby != null) detail["nearby"] = nearby
            if (quiet) detail["quiet"] = true
            add(PICTURE, severity, severity, before?.count ?: 0, detail)
        }
        found.getValue(PICTURE).count++
    }

    private val Item.quiet get() = detail["quiet"] == true

    private val held get() = found.values.any { it.plain } && found.values.none { !it.plain && it.severity >= 5 }

    private val Item.counts get() = if (held) minOf(severity, Severity.HEALTH_CAP) else severity

    private val ranked get() = found.values.sortedByDescending { it.counts }

    val severity: Int
        get() {
            // An entry that is nothing but a quiet picture keeps its own score, for when it is brought back.
            val counted = ranked.filterNot { it.quiet }.ifEmpty { ranked }
            val top = counted.firstOrNull() ?: return 0
            val more = counted.drop(1).filterNot { it.harmless }
            val quarters = top.counts * 4 + (more.getOrNull(0)?.counts ?: 0) * 2 + (more.getOrNull(1)?.counts ?: 0)
            val score = minOf(quarters / 4, Severity.ceiling(top.counts))
            val together = score in 5..7 && counted.any { it.picture && !it.quiet && it.counts >= 5 } &&
                counted.any { it.counts in 5..7 && !it.harmless && Severity.backsPicture(it.word) }
            return if (together) 8 else score
        }

    /** Mild words alone, and medium ones the model judged harmless, are not worth a record. */
    val worthRecording: Boolean get() = severity >= MIN_RECORDED

    /** `health` is recorded only when it held the score down, so a reader can say so. */
    private fun Item.recorded() = if (held) detail else detail - "health"

    // The worst of the later screens, as many as there is room for, in the order they were seen.
    private val kept get() = later.sortedByDescending { screen -> screen.words.maxOfOrNull { found[it]?.counts ?: 0 } ?: 0 }
        .take(MAX_SCREENS - 1).sortedBy { it.at }

    // A word whose screen there was no room for has no sketch to be placed on.
    private val unplaced get() = (later - kept.toSet()).flatMapTo(HashSet()) { it.words }

    fun items(): List<Map<String, Any>> = ranked.map { item ->
        val recorded = if (item.word in unplaced) item.recorded() - "spot" else item.recorded()
        recorded + mapOf("word" to item.word, "severity" to item.counts, "count" to item.count) +
            (if (item.listed != item.counts) mapOf("listed" to item.listed) else emptyMap())
    }

    /** The record: led by the strongest word, so a reader that knows nothing of lists still shows it. */
    fun fields(): Map<String, Any> {
        val lead = ranked.firstOrNull { !it.picture } ?: ranked.first()
        val fields = LinkedHashMap<String, Any>(lead.recorded())
        fields["word"] = lead.word
        fields["severity"] = severity
        if (found.size > 1 || (!lead.picture && lead.count > 1)) fields["items"] = items()
        if (!lead.picture && found[PICTURE]?.quiet == false) fields["picture"] = true
        // Shown as the list's level when context alone moved the score.
        if (found.size == 1 && lead.listed != lead.counts) fields["listed"] = lead.listed
        sketch?.let { fields["sketch"] = it }
        if (later.isNotEmpty()) fields["screens"] = kept.map { mapOf("at" to it.at, "sketch" to it.sketch, "words" to it.words) }
        return fields
    }

    companion object {
        /**
         * The most screens one entry keeps a sketch of, the first included. All are kept for now. Lower it
         * (10, say) if storage gets tight: the worst are kept, and the words of the rest are still recorded.
         */
        const val MAX_SCREENS = Int.MAX_VALUE
        private const val PICTURE = "picture"
        private const val MIN_RECORDED = 4
    }
}
