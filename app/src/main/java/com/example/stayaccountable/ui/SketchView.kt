package com.example.stayaccountable.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.view.View
import com.example.stayaccountable.R
import com.stayaccountable.engine.Box
import com.stayaccountable.engine.Sketch
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Draws a [Sketch]: shapes where things sat, and the snippets where the flagged words were. */
@SuppressLint("ViewConstructor")
class SketchView(context: Context, sketch: String, spots: List<Pair<String, String>>, private val tallest: Int = Int.MAX_VALUE) : View(context) {
    private val decoded = Sketch.decode(sketch)
    private val spots = spots.mapNotNull { (spot, text) -> Sketch.box(spot)?.let { it to text } }
    private val density = resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = density
        color = context.getColor(R.color.outline)
    }
    private val faint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.sketch_card) }
    private val words = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 10 * resources.displayMetrics.scaledDensity
        color = context.getColor(R.color.text)
    }

    /** Text is drawn as lines, a picture with hills in it, a field as an empty box, a card as an outline. */
    private fun draw(canvas: Canvas, block: Box, area: RectF) {
        val round = 3 * density
        fill.color = context.getColor(R.color.sketch_block)
        when (block.kind) {
            Sketch.CARD -> {
                canvas.drawRoundRect(area, round * 2, round * 2, faint)
                canvas.drawRoundRect(area, round * 2, round * 2, edge)
            }
            Sketch.FIELD -> canvas.drawRoundRect(area, round * 2, round * 2, edge)
            Sketch.BUTTON -> {
                fill.color = context.getColor(R.color.sketch_button)
                val half = min(10 * density, min(area.width(), area.height()) / 2)
                canvas.drawRoundRect(area, half, half, fill)
            }
            Sketch.PICTURE -> {
                canvas.drawRoundRect(area, round, round, fill)
                val hills = Path().apply {
                    moveTo(area.left, area.bottom)
                    lineTo(area.left + area.width() * 0.35f, area.top + area.height() * 0.45f)
                    lineTo(area.left + area.width() * 0.55f, area.top + area.height() * 0.7f)
                    lineTo(area.left + area.width() * 0.72f, area.top + area.height() * 0.55f)
                    lineTo(area.right, area.bottom)
                    close()
                }
                fill.color = context.getColor(R.color.sketch_button)
                canvas.drawPath(hills, fill)
                val sun = min(area.width(), area.height()) * 0.09f
                canvas.drawCircle(area.left + area.width() * 0.75f, area.top + area.height() * 0.28f, sun, fill)
            }
            Sketch.PLAIN -> canvas.drawRoundRect(area, round, round, fill)
            else -> {
                fill.color = context.getColor(R.color.sketch_text)
                // Four lines stands for four or more: as many as fit at the usual spacing.
                val counted = block.kind / 3 + 1
                val lines = if (counted < 4) counted else max(4, (area.height() / (height / 40f)).roundToInt())
                val pitch = area.height() / lines
                val bar = pitch * 0.55f
                for (i in 0 until lines) {
                    val share = if (i == lines - 1) (block.kind % 3 + 1) / 3f else 1f
                    val top = area.top + pitch * i + (pitch - bar) / 2
                    canvas.drawRoundRect(area.left, top, area.left + area.width() * share, top + bar, bar / 2, bar / 2, fill)
                }
            }
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val wide = min(MeasureSpec.getSize(widthMeasureSpec), ((if (decoded.first < 1) 360 else 240) * density).roundToInt())
        val width = if (decoded.first > 0) min(wide, (tallest / decoded.first).toInt()) else wide
        setMeasuredDimension(width, (width * decoded.first).roundToInt())
    }

    private fun place(box: Box) =
        RectF(box.left * width / 64f, box.top * height / 128f, box.right * width / 64f, box.bottom * height / 128f)

    override fun onDraw(canvas: Canvas) {
        val round = 4 * density
        canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), round * 4, round * 4, edge)
        for (block in decoded.second) draw(canvas, block, place(block).apply { inset(density / 2, density / 2) })
        fill.color = context.getColor(R.color.sketch_hit)
        // Each note sits where its words were, moved down (or up, at the bottom) just enough not to cover another.
        val placed = ArrayList<RectF>()
        fun clash(area: RectF) = placed.firstOrNull { RectF.intersects(it, area) }
        for ((box, text) in spots.sortedBy { it.first.top }) {
            val at = place(box)
            // Wide enough to read, however narrow the thing the words were on.
            val wide = min(width.toFloat(), max(at.width(), width * 0.84f))
            val left = max(0f, min(at.left, width - wide))
            val layout = StaticLayout.Builder.obtain(text, 0, text.length, words, (wide - round).toInt())
                .setMaxLines(4).setEllipsize(TextUtils.TruncateAt.END).build()
            val tall = layout.height.toFloat()
            val area = RectF(left, 0f, left + wide, 0f)
            fun move(top: Float) = area.apply { this.top = top; bottom = top + tall }
            move(min(at.top, height - tall))
            while (true) move((clash(area) ?: break).bottom + 1)
            if (area.bottom > height) {
                move(height - tall)
                while (area.top > 0) move((clash(area) ?: break).top - tall - 1)
            }
            if (area.top < 0) move(0f)
            placed.add(area)
            canvas.drawRoundRect(area, round, round, fill)
            canvas.save()
            canvas.translate(area.left + round / 2, area.top)
            layout.draw(canvas)
            canvas.restore()
        }
    }
}
