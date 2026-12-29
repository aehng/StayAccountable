package com.stayaccountable.engine

/**
 * Everything found on one screen, recorded as one entry. It scores the strongest item, plus half the
 * second and a quarter of the third, up to 10. A repeat adds nothing, and neither does an item judged
 * harmless unless it is the strongest thing there.
 */
class ScreenEntry {
    private class Item(val word: String, val severity: Int, val listed: Int, var count: Int, val detail: Map<String, Any>) {
        val harmless get() = detail["context"] == "harmless"
        val picture get() = detail["context"] == PICTURE
    }

    private val found = LinkedHashMap<String, Item>()

    /** The screen as it was at the first find, as [Sketch] writes it. */
    var sketch: String? = null

    fun has(word: String) = word in found

    fun add(word: String, severity: Int, listed: Int, count: Int, detail: Map<String, Any>) {
        found[word] = Item(word, severity, listed, count, detail)
    }

    fun isHarmless(word: String) = found[word]?.harmless == true

    /** Another use of a word judged harmless: it takes over if it counts for more, or is not harmless. */
    fun offer(word: String, severity: Int, listed: Int, detail: Map<String, Any>) {
        val item = found[word] ?: return
        val better = severity > item.severity || (item.harmless && detail["context"] != "harmless" && severity == item.severity)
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

    private val ranked get() = found.values.sortedByDescending { it.severity }

    val severity: Int
        get() {
            val top = ranked.firstOrNull() ?: return 0
            val more = ranked.drop(1).filterNot { it.harmless }
            val quarters = top.severity * 4 + (more.getOrNull(0)?.severity ?: 0) * 2 + (more.getOrNull(1)?.severity ?: 0)
            return minOf(quarters / 4, 10)
        }

    fun items(): List<Map<String, Any>> = ranked.map { item ->
        item.detail + mapOf("word" to item.word, "severity" to item.severity, "count" to item.count) +
            (if (item.listed != item.severity) mapOf("listed" to item.listed) else emptyMap())
    }

    /** The record: led by the strongest word, so a reader that knows nothing of lists still shows it. */
    fun fields(): Map<String, Any> {
        val lead = ranked.firstOrNull { !it.picture } ?: ranked.first()
        val fields = LinkedHashMap<String, Any>(lead.detail)
        fields["word"] = lead.word
        fields["severity"] = severity
        if (found.size > 1 || (!lead.picture && lead.count > 1)) fields["items"] = items()
        if (!lead.picture && has(PICTURE)) fields["picture"] = true
        // Shown as the list's level when context alone moved the score.
        if (found.size == 1 && lead.listed != lead.severity) fields["listed"] = lead.listed
        sketch?.let { fields["sketch"] = it }
        return fields
    }

    private companion object {
        const val PICTURE = "picture"
    }
}
