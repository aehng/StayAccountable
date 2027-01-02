package com.stayaccountable.engine

/** Puts a screen's score, and why a partner was or was not alerted, into words. The web has the same. */
object Formula {
    /** One item as recorded: the level it counted at, and the context model's label if there was one. */
    data class Part(val severity: Int, val context: String?, val health: Boolean = false, val word: String = "")

    val PRESETS = listOf("relaxed" to "Low", "balanced" to "Medium", "strict" to "High", "off" to "Off")

    /** The items strongest first, each with what it added to the score. */
    fun roles(parts: List<Part>): List<Pair<Part, String>> {
        val ranked = parts.sortedByDescending { it.severity }
        var counted = 0
        return ranked.mapIndexed { i, part ->
            part to when {
                i == 0 -> "strongest, counts in full"
                part.context == "harmless" -> "adds nothing, it looks harmless"
                ++counted == 1 -> "second, counts half"
                counted == 2 -> "third, counts a quarter"
                else -> "adds nothing, only three count"
            }
        }
    }

    fun arithmetic(parts: List<Part>): String {
        val ranked = parts.sortedByDescending { it.severity }
        if (ranked.isEmpty()) return ""
        val added = listOf(ranked[0]) + ranked.drop(1).filterNot { it.context == "harmless" }.take(2)
        val quarters = added.mapIndexed { i, part -> part.severity * (4 shr i) }.sum()
        val terms = added.mapIndexed { i, part -> "${part.severity}${listOf("", "÷2", "÷4")[i]}" }.joinToString(" + ")
        val total = "${quarters / 4}${listOf("", ".25", ".5", ".75")[quarters % 4]}"
        val end = when {
            together(parts) -> ", raised to 8 because the words and the picture agree"
            ranked.any { it.health } && quarters > Severity.HEALTH_CAP * 4 -> ", held at 7 on a health or anatomy page"
            quarters > 40 -> ", capped at 10"
            quarters > Severity.ceiling(ranked[0].severity) * 4 -> ranked[0].severity.let {
                ", held at ${Severity.ceiling(it)} because nothing here is ${if (it < 5) "Medium" else "High"} by itself"
            }
            quarters % 4 > 0 -> ", rounded down to ${quarters / 4}"
            else -> ""
        }
        return if (added.size == 1) terms else "$terms = $total$end"
    }

    /** A medium word and a suspicious picture on a screen that would otherwise be Medium. As [ScreenEntry]. */
    private fun together(parts: List<Part>) = plain(parts) in 5..7 &&
        parts.any { it.context == "picture" && it.severity >= 5 } &&
        parts.any { it.severity in 5..7 && it.context != "harmless" && Severity.backsPicture(it.word) }

    fun score(parts: List<Part>): Int = if (together(parts)) 8 else plain(parts)

    private fun plain(parts: List<Part>): Int {
        val ranked = parts.sortedByDescending { it.severity }
        if (ranked.isEmpty()) return 0
        val added = listOf(ranked[0]) + ranked.drop(1).filterNot { it.context == "harmless" }.take(2)
        val most = if (ranked.any { it.health }) Severity.HEALTH_CAP else Severity.ceiling(ranked[0].severity)
        return minOf(added.mapIndexed { i, part -> part.severity * (4 shr i) }.sum() / 4, most)
    }

    fun context(label: String?) = when (label) {
        "likely" -> "context looks explicit"
        "harmless" -> "context looks harmless"
        "unclear" -> "context is unclear"
        "picture" -> "picture check"
        "site" -> "known adult website"
        else -> "context not checked"
    }

    fun rule(preset: String) = when (preset) {
        "strict" -> "Alert for anything worth a look: a screen scoring 5 or more, or 3 flagged screens of any score in one visit."
        "balanced" -> "Alert for explicit screens, scoring 8 or more, and when a visit has 3 screens scoring 5 or more."
        "off" -> "No alerts and no daily summary for flags. Everything is still in the record."
        else -> "Alert only for the most explicit screens, scoring 9 or more."
    }

    const val VISITS = "Screens in the same app, less than 5 minutes apart, are one visit. You get one alert for a visit, " +
        "another only if it scores higher, and one follow-up when it ends. Other screens scoring 5 or more (8 or more on Low) go in the daily summary."

    /** What the server recorded on a flag, in words. */
    fun why(what: String, preset: String, why: String?): String {
        val name = PRESETS.firstOrNull { it.first == preset }?.second ?: "Low"
        return when (what) {
            "now" -> when (why) {
                "higher" -> "Alerted again: it scored higher than what you had already been alerted about."
                "single" -> "Alerted: a screen scored ${mapOf("strict" to 5, "balanced" to 8)[preset] ?: 9} or more ($name)."
                else -> "Alerted: enough screens in one visit ($name). ${rule(preset)}"
            }
            "more" -> "No alert of its own: you had already been alerted about this visit. It is counted in the follow-up when the visit ends."
            "day" -> "No alert: it did not meet your $name rule. ${rule(preset)} It is in your daily summary."
            "none" -> "No alert: it did not meet your $name rule, so it is only recorded. ${rule(preset)}"
            else -> "No alert: your flag alerts were off."
        }
    }
}
