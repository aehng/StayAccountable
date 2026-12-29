package com.stayaccountable.engine

/**
 * Everything found on one screen, recorded as one entry. It scores the strongest item, plus half the
 * second and a quarter of the third, up to 10. A repeat adds nothing, and neither does an item judged
 * harmless unless it is the strongest thing there.
 *
 * A screen of health or anatomy writing is held at Medium: the words it uses plainly count 7 at most, and so
 * does the screen, unless something else there counts 5 or more (another word, or a picture).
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

    /** Several checks of the same screen are one item, at the surest of them. */
    fun picture(severity: Int, score: Double) {
        val before = found[PICTURE]
        val detail = mapOf<String, Any>("context" to PICTURE, "score" to score)
        if (before == null || severity > before.severity) add(PICTURE, severity, severity, before?.count ?: 0, detail)
        found.getValue(PICTURE).count++
    }

    private val held get() = found.values.any { it.plain } && found.values.none { !it.plain && it.severity >= 5 }

    private val Item.counts get() = if (held) minOf(severity, Severity.HEALTH_CAP) else severity

    private val ranked get() = found.values.sortedByDescending { it.counts }

    val severity: Int
        get() {
            val top = ranked.firstOrNull() ?: return 0
            val more = ranked.drop(1).filterNot { it.harmless }
            val quarters = top.counts * 4 + (more.getOrNull(0)?.counts ?: 0) * 2 + (more.getOrNull(1)?.counts ?: 0)
            return minOf(quarters / 4, if (held) Severity.HEALTH_CAP else 10)
        }

    /** `health` is recorded only when it held the score down, so a reader can say so. */
    private fun Item.recorded() = if (held) detail else detail - "health"

    fun items(): List<Map<String, Any>> = ranked.map { item ->
        item.recorded() + mapOf("word" to item.word, "severity" to item.counts, "count" to item.count) +
            (if (item.listed != item.counts) mapOf("listed" to item.listed) else emptyMap())
    }

    /** The record: led by the strongest word, so a reader that knows nothing of lists still shows it. */
    fun fields(): Map<String, Any> {
        val lead = ranked.firstOrNull { !it.picture } ?: ranked.first()
        val fields = LinkedHashMap<String, Any>(lead.recorded())
        fields["word"] = lead.word
        fields["severity"] = severity
        if (found.size > 1 || (!lead.picture && lead.count > 1)) fields["items"] = items()
        if (!lead.picture && has(PICTURE)) fields["picture"] = true
        // Shown as the list's level when context alone moved the score.
        if (found.size == 1 && lead.listed != lead.counts) fields["listed"] = lead.listed
        sketch?.let { fields["sketch"] = it }
        return fields
    }

    private companion object {
        const val PICTURE = "picture"
    }
}
