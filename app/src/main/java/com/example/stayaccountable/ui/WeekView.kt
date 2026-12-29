package com.example.stayaccountable.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import com.example.stayaccountable.R
import com.stayaccountable.engine.Day
import com.stayaccountable.engine.Mark
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

/** Seven days as bars: solid where covered, a hole where missing, a dot for each flag. */
@SuppressLint("ViewConstructor")
class WeekView(context: Context, private val days: List<Day>, private val onPick: (String) -> Unit) : View(context) {
    private val label = context.px(40).toFloat()
    private val bar = context.px(24).toFloat()
    private val gap = context.px(8).toFloat()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val hole = context.missingDrawable()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), (days.size * (bar + gap) + context.px(16)).toInt())
    }

    private fun x(fraction: Float) = label + fraction * (width - label)

    override fun onDraw(canvas: Canvas) {
        val names = SimpleDateFormat("EEE", Locale.getDefault())
        val radius = context.px(5).toFloat()
        days.forEachIndexed { row, day ->
            val top = row * (bar + gap)
            paint.color = context.color(R.color.text_muted)
            paint.textSize = context.px(13).toFloat()
            paint.textAlign = Paint.Align.LEFT
            canvas.drawText(if (row == days.lastIndex) "Today" else names.format(Date(day.start)), 0f, top + bar * 0.68f, paint)
            // Pale for time with nothing to show: before the record starts, and still to come.
            paint.color = context.color(R.color.mark_low)
            canvas.drawRoundRect(RectF(label, top, width.toFloat(), top + bar), radius, radius, paint)
            if (day.to > day.from) {
                paint.color = context.color(R.color.covered)
                canvas.drawRoundRect(RectF(x(day.from), top, x(day.to), top + bar), radius, radius, paint)
            }
            for (mark in day.marks) {
                if (mark.severity == null) {
                    hole.setBounds(x(mark.from).toInt(), top.toInt(), maxOf(x(mark.to), x(mark.from) + context.px(6)).toInt(), (top + bar).toInt())
                    hole.draw(canvas)
                }
            }
            for (mark in day.marks) {
                val severity = mark.severity ?: continue
                paint.color = context.color(R.color.on_primary)
                canvas.drawCircle(x(mark.from), top + bar / 2, context.px(7).toFloat(), paint)
                paint.color = context.color(
                    if (severity >= 8) R.color.mark_high else if (severity >= 5) R.color.mark_medium else R.color.mark_low,
                )
                canvas.drawCircle(x(mark.from), top + bar / 2, context.px(5).toFloat(), paint)
            }
        }
        paint.color = context.color(R.color.text_muted)
        paint.textSize = context.px(12).toFloat()
        val bottom = days.size * (bar + gap) + context.px(10)
        listOf("12a", "6a", "12p", "6p", "12a").forEachIndexed { i, text ->
            paint.textAlign = if (i == 0) Paint.Align.LEFT else if (i == 4) Paint.Align.RIGHT else Paint.Align.CENTER
            canvas.drawText(text, x(i / 4f), bottom, paint)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_UP) pick(event.x, event.y)
        return true
    }

    private fun pick(px: Float, py: Float) {
        val day = days.getOrNull((py / (bar + gap)).toInt()) ?: return
        fun distance(mark: Mark) =
            if (mark.severity == null && px in x(mark.from)..x(mark.to)) 0f else abs(px - x((mark.from + mark.to) / 2))
        day.marks.minByOrNull(::distance)?.takeIf { distance(it) < context.px(24) }?.let { onPick(it.id) }
    }
}
