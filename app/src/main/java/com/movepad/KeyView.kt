package com.movepad

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View

/** Raised, light-grey plastic hardware key with a pink LED. Flat-drawn bevel, no assets. */
class KeyView(context: Context, private val label: String) : View(context) {

    var lit: Boolean = false
        set(v) { if (v != field) { field = v; invalidate() } }

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; color = Color.parseColor("#1E1E20")
    }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
        color = Color.parseColor("#1A1A1A")
    }
    private val rect = RectF()

    init { isClickable = true }

    override fun setPressed(pressed: Boolean) {
        super.setPressed(pressed)
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        val d = resources.displayMetrics.density
        val w = width.toFloat()
        val h = height.toFloat()
        val depth = 4f * d
        val down = if (isPressed) 2f * d else 0f
        val rad = 4f * d
        outline.strokeWidth = d

        // darker plastic side wall
        fill.color = Color.parseColor("#8F8D84")
        rect.set(d, d + down, w - d, h - d)
        c.drawRoundRect(rect, rad, rad, fill)
        c.drawRoundRect(rect, rad, rad, outline)

        // key face
        val faceBottom = h - d - depth + down
        fill.color = Color.parseColor(if (isPressed) "#C3C1B8" else "#D8D6CE")
        rect.set(d, d + down, w - d, faceBottom)
        c.drawRoundRect(rect, rad, rad, fill)

        // top highlight
        if (!isPressed) {
            line.color = Color.parseColor("#F7F6F1")
            line.strokeWidth = 2f * d
            c.drawLine(rect.left + 4f * d, rect.top + 2f * d, rect.right - 4f * d, rect.top + 2f * d, line)
        }

        // label
        val maxByWidth = (rect.width() - 8f * d) / (label.length.coerceAtLeast(3) * 0.62f)
        text.textSize = minOf(rect.height() * 0.42f, maxByWidth)
        c.drawText(label, rect.centerX(), rect.centerY() + text.textSize * 0.35f, text)

        // LED
        val lx = rect.right - 7f * d
        val ly = rect.top + 7f * d
        fill.color = Color.parseColor(if (lit) "#FF4FB8" else "#6B4A5E")
        c.drawCircle(lx, ly, 3f * d, fill)
        if (lit) {
            line.color = Color.parseColor("#80FF4FB8")
            line.style = Paint.Style.STROKE
            line.strokeWidth = d
            c.drawCircle(lx, ly, 4.5f * d, line)
        }
    }
}
