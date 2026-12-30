package com.example.stayaccountable.ui

import com.example.stayaccountable.data.Event
import com.example.stayaccountable.data.Item

/** One flagged screen on a day's bar. Kept the same as backend/web/day.js. */
data class Screenful(val event: Event, val id: String, val at: Long, val sketch: String, val items: List<Item>, val severity: Int) {
    val picture get() = items.isNotEmpty() && items.all { it.word == "picture" || it.context == "picture" }
}

/**
 * The screens one entry holds. The first is the entry's own sketch; the rest are later ones that turned
 * up something new, each with its sketch and the words first seen there.
 */
fun screensOf(event: Event): List<Screenful> {
    val items = event.items.ifEmpty {
        listOf(Item(event.word, event.severity, 1, event.snippet, event.spot, context = event.context.ifEmpty { null }, nearby = event.nearby))
    }
    val moved = event.screens.flatMapTo(HashSet()) { it.words }
    val screens = listOf(Triple(event.at, event.sketch, items.filterNot { it.word in moved })) +
        event.screens.map { screen -> Triple(screen.at, screen.sketch, items.filter { it.word in screen.words }) }
    // A screen left with nothing on it, its picture no longer counting, is not shown.
    val shown = screens.filter { it.third.isNotEmpty() }.ifEmpty { screens }
    return shown.mapIndexed { n, (at, sketch, found) ->
        // An entry with one screen shows the score it was given, which counts everything on it.
        val severity = if (shown.size == 1) event.severity else found.maxOfOrNull { it.severity } ?: 0
        Screenful(event, "${event.id}:$n", at, sketch, found, severity)
    }
}
