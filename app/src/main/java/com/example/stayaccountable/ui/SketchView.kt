package com.example.stayaccountable.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.StaticLayout
import android.text.TextPaint
import android.view.View
import com.example.stayaccountable.R
import com.stayaccountable.engine.Box
import com.stayaccountable.engine.Sketch
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Draws a [Sketch]: grey shapes where things sat, and the snippets where the flagged words were. */
@SuppressLint("ViewConstructor")
class SketchView(context: Context, sketch: String, spots: List<Pair<String, String>>) : View(context) {
    private val decoded = Sketch.decode(sketch)
    private val spots = spots.mapNotNull { (spot, text) -> Sketch.box(spot)?.let { it to text } }
    private val density = resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = density
        color = context.getColor(R.color.outline)
    }
    private val words = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 10 * resources.displayMetrics.scaledDensity
        color = context.getColor(R.color.text)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = min(MeasureSpec.getSize(widthMeasureSpec), ((if (decoded.first < 1) 360 else 240) * density).roundToInt())
        setMeasuredDimension(width, (width * decoded.first).roundToInt())
    }

    private fun place(box: Box) =
        RectF(box.left * width / 64f, box.top * height / 64f, box.right * width / 64f, box.bottom * height / 64f)

    override fun onDraw(canvas: Canvas) {
        val round = 4 * density
        canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), round * 4, round * 4, edge)
        fill.color = context.getColor(R.color.sketch_block)
        for (block in decoded.second) {
            val area = place(block).apply { inset(density / 2, density / 2) }
            canvas.drawRoundRect(area, round, round, fill)
        }
        fill.color = context.getColor(R.color.sketch_hit)
        for ((box, text) in spots) {
            val area = place(box)
            val line = words.fontSpacing
            area.bottom = max(area.bottom, area.top + line)
            // Narrow things, such as a button, are widened enough to read.
            area.right = min(width.toFloat(), max(area.right, area.left + 90 * density))
            area.left = max(0f, min(area.left, area.right - 90 * density))
            canvas.drawRoundRect(area, round, round, fill)
            val layout = StaticLayout.Builder.obtain(text, 0, text.length, words, (area.width() - round).toInt()).build()
            canvas.save()
            canvas.clipRect(area)
            canvas.translate(area.left + round / 2, area.top)
            layout.draw(canvas)
            canvas.restore()
        }
    }
}
