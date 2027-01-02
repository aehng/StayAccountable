package com.example.stayaccountable.ui

import com.example.stayaccountable.data.Event
import com.stayaccountable.engine.Formula
import com.stayaccountable.engine.ImageCheck
import com.stayaccountable.engine.Sensitivity

/**
 * A partner's picture level applies to flags already recorded, from the score each one kept. Pictures that
 * scored under the level in use at the time were never recorded. Kept the same as backend/web/rejudge.js.
 * The flag as it counts at [level], or null if nothing on it counts any more. The record is not changed.
 */
fun rejudge(event: Event, level: Sensitivity): Event? {
    if (event.kind != "detection") return event
    val picture = event.items.firstOrNull { it.context == "picture" }
    val score = (if (event.items.isEmpty()) event.score.takeIf { event.context == "picture" } else picture?.score) ?: return event
    // A faint picture counts only when words backed it up. Older records do not say, so their own words decide.
    val supported = picture?.supported ?: event.supported
        ?: ImageCheck.supports(event.items.filter { it !== picture }.map { it.word })
    val severity = ImageCheck.severity(score.toFloat(), level, supported)
    // A quiet one was saved while under the level: it counts for nothing until a level takes it in.
    val quiet = picture?.quiet ?: event.quiet
    if (severity == (picture?.severity ?: event.severity) && !quiet) return event
    if (picture == null) return severity?.let { event.copy(severity = it, quiet = false) }
    val left = event.items.mapNotNull { if (it !== picture) it else severity?.let { level -> it.copy(severity = level, quiet = false) } }
    if (left.isEmpty()) return null
    val judged = event.copy(items = left, severity = Formula.score(left.map { Formula.Part(it.severity, it.context, it.health, it.word) }))
    if (severity != null) return judged.copy(quiet = false, picture = judged.word != "picture")
    val screens = event.screens.map { it.copy(words = it.words - "picture") }.filter { it.words.isNotEmpty() }
    return judged.copy(picture = false, screens = screens)
}
