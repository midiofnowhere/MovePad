package com.movepad

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View

/** Blue-backlit monochrome LCD readout: an inverted header bar plus text lines. */
class LcdView(context: Context) : View(context) {

    companion object {
        val BG: Int = Color.parseColor("#000A03")
        val INK: Int = Color.parseColor("#00FF41")
    }

    var header: String = ""
        set(v) { if (v != field) { field = v; invalidate() } }
    var lines: List<String> = emptyList()
        set(v) { if (v != field) { field = v; invalidate() } }

    private val bezel = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#151517") }
    private val paint = Paint()
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    }
    private val rect = RectF()

    override fun onDraw(c: Canvas) {
        val d = resources.displayMetrics.density
        rect.set(0f, 0f, width.toFloat(), height.toFloat())
        c.drawRoundRect(rect, 6f * d, 6f * d, bezel)

        val l = 5f * d
        val t = 5f * d
        val r = width - 5f * d
        val b = height - 5f * d
        paint.color = BG
        c.drawRect(l, t, r, b, paint)

        val rows = 1 + maxOf(lines.size, 3)
        val lineH = (b - t) / rows
        val maxLen = maxOf(24, header.length, lines.maxOfOrNull { it.length } ?: 0)
        text.textSize = minOf(lineH * 0.78f, (r - l - 8f * d) / (maxLen * 0.6f))

        paint.color = INK
        c.drawRect(l, t, r, t + lineH, paint)
        text.color = BG
        c.drawText(header, l + 4f * d, t + lineH * 0.76f, text)
        text.color = INK
        for ((i, s) in lines.withIndex()) {
            c.drawText(s, l + 4f * d, t + lineH * (i + 1) + lineH * 0.76f, text)
        }
    }
}
