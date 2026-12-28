package com.example.stayaccountable.ui

import android.widget.LinearLayout
import android.widget.TextView
import com.example.stayaccountable.R
import com.example.stayaccountable.data.Event
import com.google.android.material.card.MaterialCardView

/** The word itself is hidden until the row is tapped, so reading the record is not a second exposure. */
fun LinearLayout.showEvents(events: List<Event>) {
    removeAllViews()
    val density = resources.displayMetrics.density
    fun dp(value: Int) = (value * density).toInt()
    fun line(parent: LinearLayout, value: CharSequence, style: Int) =
        TextView(context).also { it.setTextAppearance(style); it.text = value; parent.addView(it) }

    if (events.isEmpty()) line(this, context.getString(R.string.no_activity), R.style.Muted)
    for (event in events) {
        val card = MaterialCardView(context)
        val inner = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(12), dp(18), dp(12))
        }
        card.addView(inner)
        addView(card, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        line(inner, eventTitle(event), com.google.android.material.R.style.TextAppearance_Material3_BodyLarge)
        line(inner, ago(event.at), R.style.Muted)
        if (event.kind == "detection") {
            when (event.context) {
                "likely" -> line(inner, "Context looks explicit", R.style.Muted)
                "harmless" -> line(inner, "Context may be harmless", R.style.Muted)
                "unclear" -> line(inner, "Context is unclear", R.style.Muted)
            }
            val word = line(inner, "Tap to show the word", R.style.Muted)
            card.setOnClickListener {
                word.text = listOf("“${event.word}”", event.snippet, event.where).filter { it.isNotEmpty() }.joinToString("\n")
            }
        }
    }
}
