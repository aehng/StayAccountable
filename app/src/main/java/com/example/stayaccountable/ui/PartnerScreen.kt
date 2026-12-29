package com.example.stayaccountable.ui

import android.text.InputType
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import com.example.stayaccountable.R
import com.example.stayaccountable.data.Allowed
import com.example.stayaccountable.data.Repo
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.stayaccountable.engine.Sensitivity
import com.stayaccountable.engine.Word
import com.stayaccountable.engine.WordList

private val LEVELS = listOf("Off", "Low", "Medium", "High")
private val LEVEL_SEVERITY = listOf(0, 2, 5, 9)

fun level(severity: Int) = when {
    severity <= 0 -> 0
    severity < 5 -> 1
    severity < 8 -> 2
    else -> 3
}

/** Pieces shared by the screens about someone else. */
abstract class PartnerScreen : Screen() {
    private val baseWords: List<Word> by lazy {
        WordList.parse(assets.open("default.csv").bufferedReader().use { it.readText() })
    }

    /** The built-in words, and the levels they have before any partner changes them. */
    protected fun defaultWords() = baseWords

    protected fun ViewGroup.levelPill(level: Int, onClick: () -> Unit) =
        add(android.widget.TextView(context).apply {
            text = LEVELS[level]
            textSize = 14f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            gravity = android.view.Gravity.CENTER
            minWidth = dp(96)
            minHeight = dp(44)
            val (fill, ink) = when (level) {
                3 -> R.color.mark_high to R.color.on_primary
                2 -> R.color.ask_tint to R.color.ask_text
                1 -> R.color.mark_low to R.color.low_text
                else -> R.color.card to R.color.text_muted
            }
            setTextColor(context.color(ink))
            background = context.box(fill, 12, R.color.outline)
            setOnClickListener { onClick() }
        }, 0, ViewGroup.LayoutParams.WRAP_CONTENT)

    /** "Words and weights" for one person. [filter] survives the redraws that live data causes. */
    protected fun LinearLayout.words(data: PersonData, filter: String, onFilter: (String) -> Unit) {
        muted("Tap a level to change it: Off, Low, Medium, High. ${data.name}’s suggestions wait for your yes.")
        for (suggestion in data.suggestions) {
            val card = card()
            card.text("${data.name} suggests: \"${suggestion.word}\" to ${LEVELS[level(suggestion.severity)]}", bold = true, top = 0)
            if (suggestion.reason.isNotEmpty()) card.muted("\"${suggestion.reason}\"")
            card.button("Approve") {
                Repo.setWord(data.uid, suggestion.word, suggestion.severity)
                    .addOnSuccessListener { Repo.dismissSuggestion(data.uid, suggestion.word) }
                    .addOnFailureListener(::failed)
            }
            card.button("Keep", Kind.OUTLINED, 4) { Repo.dismissSuggestion(data.uid, suggestion.word).addOnFailureListener(::failed) }
        }
        val pictures = card()
        pictures.text("Picture checking", bold = true, top = 0)
        for (level in Sensitivity.entries) {
            val (name, about) = when (level) {
                Sensitivity.HIGH -> "Most sensitive" to "Flags most swimwear being worn and much underwear. Wrong more often."
                Sensitivity.MEDIUM -> "Middle" to "Fewer false alarms. Misses some swimwear and revealing pictures."
                Sensitivity.LOW -> "Least sensitive" to "Only what the phone is very sure of. Misses the most."
            }
            val chosen = level == data.pictureSensitivity
            pictures.button(if (chosen) "$name (on)" else name, if (chosen) Kind.FILLED else Kind.OUTLINED, 8) {
                if (!chosen) Repo.setPictureLevel(data.uid, level).addOnFailureListener(::failed)
            }
            pictures.muted(about, size = 13f)
        }
        button("Add a word", Kind.OUTLINED) { addWord(data) }
        button(if (filter.isEmpty()) "Find a word" else "Showing \"$filter\". Find another", Kind.QUIET, 4) {
            ask("Find a word", "Leave empty to show all", filter, "Find") { onFilter(it.trim().lowercase()) }
        }
        val defaults = baseWords.associate { it.word to it.severity }
        // Words a partner changed or added come first, so they are easy to check.
        val all = (data.words.keys + defaults.keys).filter { filter in it }
        val card = card()
        for (word in all) {
            val severity = data.words[word] ?: defaults.getValue(word)
            val row = card.add(LinearLayout(context).apply { gravity = android.view.Gravity.CENTER_VERTICAL }, 4)
            row.addView(android.widget.TextView(context).apply { text = word; textSize = 15f; setTextColor(context.color(R.color.text)) },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row.levelPill(level(severity)) {
                Repo.setWord(data.uid, word, LEVEL_SEVERITY[(level(severity) + 1) % LEVELS.size]).addOnFailureListener(::failed)
            }
        }
        if (all.isEmpty()) card.muted("No word matches.")
    }

    private fun addWord(data: PersonData) = ask("Add a word", "Word or short phrase", "", "Add") {
        val word = it.trim().lowercase()
        // A slash or a comma cannot be stored as a word.
        if (word.isEmpty() || word.length > 40 || '/' in word || ',' in word) return@ask toast("Enter a word or short phrase.")
        Repo.setWord(data.uid, word, 5).addOnFailureListener(::failed)
    }

    protected fun ask(title: String, hint: String, value: String, action: String, onText: (String) -> Unit) {
        val input = EditText(this).apply { this.hint = hint; setText(value); inputType = InputType.TYPE_CLASS_TEXT }
        MaterialAlertDialogBuilder(this).setTitle(title).setView(input)
            .setPositiveButton(action) { _, _ -> onText(input.text.toString()) }
            .setNegativeButton("Cancel", null)
            .show()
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
