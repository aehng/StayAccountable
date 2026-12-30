package com.example.stayaccountable.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.View
import com.example.stayaccountable.R
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The marks of a day's flagged screens, evenly spaced and shaded by session: taller and redder is worse.
 * Each session's start time is written under it where there is room. It can be tapped or dragged; the
 * slider below does the same job for anyone who cannot.
 */
@SuppressLint("ViewConstructor")
class ScrubView(
    context: Context,
    private val screens: List<Pair<Long, Int>>,
    private val sessions: List<Int>,
    private val pick: (Int) -> Unit,
) : View(context) {
    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val words = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 13 * resources.displayMetrics.scaledDensity
        color = context.getColor(R.color.text)
    }
    private var selected = 0
    // The slider's thumb stops this far from each end.
    private val inset = 16 * density
    private val tall = 36 * density

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun select(index: Int) {
        selected = index
        invalidate()
    }

    private fun x(index: Float) =
        if (screens.size < 2) width / 2f else inset + index / (screens.size - 1) * (width - 2 * inset)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) =
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), (tall + 8 * density + words.fontSpacing).roundToInt())

    override fun onDraw(canvas: Canvas) {
        var first = 0
        val current = sessions.indices.firstOrNull { i -> selected < sessions.take(i + 1).sum() } ?: 0
        val spans = sessions.map { size -> (first to first + size - 1).also { first += size } }
        for ((i, span) in spans.withIndex()) {
            paint.color = context.getColor(if (i == current) R.color.selected else R.color.mark_low)
            val left = (x(span.first - 0.45f)).coerceAtLeast(0f)
            val right = (x(span.second + 0.45f)).coerceAtMost(width.toFloat())
            canvas.drawRoundRect(left, 0f, right, tall, 6 * density, 6 * density, paint)
        }
        for ((i, screen) in screens.withIndex()) {
            val tag = Tag.of(screen.second)
            val height = (if (tag == Tag.HIGH) 30 else if (tag == Tag.MEDIUM) 22 else 14) * density
            val mark = RectF(x(i.toFloat()) - 2.5f * density, tall - 3 * density - height, x(i.toFloat()) + 2.5f * density, tall - 3 * density)
            paint.color = context.getColor(if (tag == Tag.HIGH) R.color.mark_high else if (tag == Tag.MEDIUM) R.color.warn else R.color.text_muted)
            canvas.drawRoundRect(mark, 3 * density, 3 * density, paint)
            if (i == selected) {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 2.5f * density
                paint.color = context.getColor(R.color.primary)
                mark.inset(-3 * density, -3 * density)
                canvas.drawRoundRect(mark, 5 * density, 5 * density, paint)
                paint.style = Paint.Style.FILL
            }
        }
        // The current session's time first, then any other that does not run into one already written.
        val taken = ArrayList<ClosedFloatingPointRange<Float>>()
        for (i in listOf(current) + spans.indices.filter { it != current }) {
            val label = clock(screens[spans[i].first].first)
            words.typeface = if (i == current) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            val size = words.measureText(label)
            val left = (x((spans[i].first + spans[i].second) / 2f) - size / 2).coerceIn(0f, (width - size).coerceAtLeast(0f))
            if (taken.any { left < it.endInclusive + 8 * density && left + size > it.start - 8 * density }) continue
            taken.add(left..left + size)
            canvas.drawText(label, left, tall + 8 * density - words.ascent(), words)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.action != MotionEvent.ACTION_DOWN && event.action != MotionEvent.ACTION_MOVE) return true
        parent.requestDisallowInterceptTouchEvent(true)
        pick((0 until screens.size).minByOrNull { abs(x(it.toFloat()) - event.x) } ?: 0)
        return true
    }
}
