package com.example.stayaccountable.ui

import android.content.Context
import android.graphics.drawable.GradientDrawable
import androidx.core.content.ContextCompat
import com.example.stayaccountable.R

/** The word for a stretch without monitoring. Kept in one place: it has been changed before. */
const val MISSING = "Missing"

fun Context.color(id: Int) = ContextCompat.getColor(this, id)

fun Context.px(dp: Int) = (dp * resources.displayMetrics.density).toInt()

fun Context.box(fill: Int, radiusDp: Int, strokeColor: Int? = null, strokeDp: Int = 1) = GradientDrawable().apply {
    setColor(color(fill))
    cornerRadius = px(radiusDp).toFloat()
    strokeColor?.let { setStroke(px(strokeDp), color(it)) }
}

/** How a missing spell looks everywhere: on the week bars, in the key and on its tag. */
fun Context.missingDrawable(radiusDp: Int = 3, fill: Int = R.color.missing_fill) = box(fill, radiusDp, R.color.missing_edge, 3)

/** The little label at the start of a row. */
enum class Tag(val label: String, val fill: Int, val text: Int) {
    HIGH("High", R.color.mark_high, R.color.on_primary),
    MEDIUM("Medium", R.color.ask_tint, R.color.ask_text),
    LOW("Low", R.color.mark_low, R.color.low_text),
    GAP(MISSING, R.color.missing_chip, R.color.bad),
    ASK("Ask", R.color.ask_tint, R.color.ask_text);

    companion object {
        fun of(severity: Int) = when {
            severity >= 8 -> HIGH
            severity >= 5 -> MEDIUM
            else -> LOW
        }
    }
}
