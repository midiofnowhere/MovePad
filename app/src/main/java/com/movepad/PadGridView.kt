package com.movepad

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.View

/**
 * Multi-touch grid of raised grey rubber pads that light pink. Pad 0 is bottom-left, indices run
 * left-to-right then upwards (Move's numbering). Velocity comes from where on the pad you hit
 * (higher = harder) blended with reported pressure; sliding up from the touch-down point streams
 * polyphonic aftertouch for that pad and brightens the pink.
 */
class PadGridView(context: Context, private val cols: Int, private val rows: Int) : View(context) {

    var labelFor: (Int) -> String = { "" }
    var onDown: (pad: Int, velocity: Int) -> Unit = { _, _ -> }
    var onUp: (pad: Int) -> Unit = {}
    var onPressure: (pad: Int, value: Int) -> Unit = { _, _ -> }

    private class Touch(val pad: Int, val downY: Float) { var pressure = 0 }

    private val touches = HashMap<Int, Touch>()
    private val pressed = BooleanArray(cols * rows)
    private val level = FloatArray(cols * rows)

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val hl = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND; color = Color.parseColor("#9C9CA2")
    }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    }
    private val rect = RectF()

    private val edge = Color.parseColor("#2E2E32")
    private val face = Color.parseColor("#6E6E73")
    private val lit = Color.parseColor("#FF4FB8")

    private fun cellW() = width / cols.toFloat()
    private fun cellH() = height / rows.toFloat()

    private fun padAt(x: Float, y: Float): Int {
        if (x < 0 || y < 0 || x >= width || y >= height) return -1
        val col = (x / cellW()).toInt().coerceIn(0, cols - 1)
        val rowTop = (y / cellH()).toInt().coerceIn(0, rows - 1)
        return (rows - 1 - rowTop) * cols + col
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> press(e, e.actionIndex)
            MotionEvent.ACTION_MOVE -> for (i in 0 until e.pointerCount) move(e, i)
            MotionEvent.ACTION_POINTER_UP -> release(e.getPointerId(e.actionIndex))
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> releaseAll()
        }
        return true
    }

    private fun press(e: MotionEvent, i: Int) {
        val y = e.getY(i)
        val pad = padAt(e.getX(i), y)
        if (pad < 0 || pressed[pad]) return
        val rowTop = rows - 1 - pad / cols
        val frac = 1f - ((y - rowTop * cellH()) / cellH()).coerceIn(0f, 1f)
        val p = e.getPressure(i).coerceIn(0f, 1f)
        val vel = (25 + 102 * (0.7f * frac + 0.3f * p)).toInt().coerceIn(1, 127)
        touches[e.getPointerId(i)] = Touch(pad, y)
        pressed[pad] = true
        level[pad] = 0f
        onDown(pad, vel)
        invalidate()
    }

    private fun move(e: MotionEvent, i: Int) {
        val t = touches[e.getPointerId(i)] ?: return
        val v = ((t.downY - e.getY(i)) / (cellH() * 1.5f) * 127f).toInt().coerceIn(0, 127)
        if (v != t.pressure) {
            t.pressure = v
            level[t.pad] = v / 127f
            onPressure(t.pad, v)
            invalidate()
        }
    }

    private fun release(id: Int) {
        val t = touches.remove(id) ?: return
        pressed[t.pad] = false
        level[t.pad] = 0f
        onUp(t.pad)
        invalidate()
    }

    /** Releases every held pad (sends the matching Note Offs). */
    fun releaseAll() {
        for (id in touches.keys.toList()) release(id)
    }

    private fun blend(a: Int, b: Int, t: Float): Int {
        val r = (Color.red(a) + (Color.red(b) - Color.red(a)) * t).toInt()
        val g = (Color.green(a) + (Color.green(b) - Color.green(a)) * t).toInt()
        val bl = (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t).toInt()
        return Color.rgb(r, g, bl)
    }

    override fun onDraw(c: Canvas) {
        val d = resources.displayMetrics.density
        val cw = cellW()
        val ch = cellH()
        val m = 4f * d
        val rad = 6f * d
        val depth = 5f * d
        for (pad in 0 until cols * rows) {
            val col = pad % cols
            val rowTop = rows - 1 - pad / cols
            val l = col * cw + m
            val t = rowTop * ch + m
            val r = (col + 1) * cw - m
            val b = (rowTop + 1) * ch - m
            val down = if (pressed[pad]) 2.5f * d else 0f

            fill.color = edge
            rect.set(l, t + down, r, b)
            c.drawRoundRect(rect, rad, rad, fill)

            val glow = if (pressed[pad]) 0.45f + 0.55f * level[pad] else 0f
            fill.color = blend(face, lit, glow)
            rect.set(l, t + down, r, b - depth + down)
            c.drawRoundRect(rect, rad, rad, fill)

            if (!pressed[pad]) {
                hl.strokeWidth = 2f * d
                c.drawLine(rect.left + rad, rect.top + 2f * d, rect.right - rad, rect.top + 2f * d, hl)
            }

            text.textSize = minOf(cw, ch) * 0.2f
            text.color = if (glow > 0.5f) Color.parseColor("#1A1A1A") else Color.parseColor("#E4E2DA")
            c.drawText(labelFor(pad), rect.centerX(), rect.centerY() + text.textSize / 3f, text)
        }
    }
}
