package com.example.stayaccountable.ui

import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import com.example.stayaccountable.BuildConfig
import com.example.stayaccountable.R
import com.example.stayaccountable.data.Allowed
import com.example.stayaccountable.data.Event
import com.example.stayaccountable.data.Repo
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.stayaccountable.engine.Feedback
import com.stayaccountable.engine.Word
import com.stayaccountable.engine.WordList

internal val LEVELS = listOf("Off", "Low", "Medium", "High")
internal val LEVEL_SEVERITY = listOf(0, 2, 5, 9)

fun level(severity: Int) = when {
    severity <= 0 -> 0
    severity < 5 -> 1
    severity < 8 -> 2
    else -> 3
}

/** The app, and the website when it was a browser. */
fun inApp(event: Event) = if (event.site.isEmpty()) event.app else "${event.app} · ${event.site}"

fun flagWhat(event: Event) = when {
    event.context == "picture" -> "picture"
    event.context == "site" -> "adult website"
    event.picture -> "words and picture"
    event.items.size > 1 -> "words"
    else -> "word"
}

/** Pieces shared by the screens about someone else. */
abstract class PartnerScreen : Screen() {
    private val baseWords: List<Word> by lazy {
        WordList.parse(assets.open("default.csv").bufferedReader().use { it.readText() })
    }

    /** The built-in words, and the levels they have before any partner changes them. */
    protected fun defaultWords() = baseWords

    protected fun ask(title: String, hint: String, value: String, action: String, onText: (String) -> Unit) {
        val input = EditText(this).apply { this.hint = hint; setText(value); inputType = InputType.TYPE_CLASS_TEXT }
        MaterialAlertDialogBuilder(this).setTitle(title).setView(input)
            .setPositiveButton(action) { _, _ -> onText(input.text.toString()) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    /** Asks whether a flag was right, when that is turned on. Pressing the chosen answer clears it. */
    protected fun LinearLayout.feedback(data: PersonData, event: Event) {
        if (!BuildConfig.FLAG_FEEDBACK) return
        muted("Was this flag right?", size = 13f)
        val chosen = when (event.answer) {
            true -> 0
            false -> 1
            null -> -1
        }
        choices(listOf("Right", "Wrong"), chosen, 4) {
            Repo.setAnswer(data.uid, event, Feedback.press(event.answer, it == 0)).addOnFailureListener(::failed)
        }
    }

    /** One request with whatever its partner can still do about it. */
    protected fun LinearLayout.requestCard(data: PersonData, entry: Allowed) {
        val card = card()
        card.text(entry.name, bold = true, top = 0)
        if (entry.reason.isNotEmpty()) card.muted("Reason: \"${entry.reason}\".")
        card.muted(requestState(entry, partnerView = true))
        fun decide(approved: Boolean) {
            Repo.decideAllowed(data.uid, entry.id, approved).addOnFailureListener(::failed)
        }
        if (entry.approved == null && !entry.withdrawn) {
            card.button("Approve") { decide(true) }
            card.button("Decline", Kind.OUTLINED, 4) { decide(false) }
        } else if (entry.approved == true && !entry.ended) {
            card.button("Stop allowing", Kind.OUTLINED) { Repo.endAllowed(data.uid, entry.id).addOnFailureListener(::failed) }
        }
    }
}
