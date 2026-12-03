package com.movepad

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.View

/**
 * Single-finger XY surface drawn as an LCD plot. Touch-down fires onStart (caller sends Note On);
 * movement fires onMove with x,y in 0..1 (y = 0 at the top); lift fires onEnd.
 */
class XYPadView(context: Context) : View(context) {

    var onStart: () -> Unit = {}
    var onMove: (x: Float, y: Float) -> Unit = { _, _ -> }
    var onEnd: () -> Unit = {}
    var header: String = ""
        set(v) { if (v != field) { field = v; invalidate() } }

    private var pid = -1
    private var active = false
    private var tx = 0.5f
    private var ty = 1f

    private val bezel = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#151517") }
    private val paint = Paint()
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = LcdView.INK; style = Paint.Style.STROKE }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    }
    private val rect = RectF()

    private fun update(x: Float, y: Float) {
        tx = (x / width).coerceIn(0f, 1f)
        ty = (y / height).coerceIn(0f, 1f)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (!active) {
                    pid = e.getPointerId(0)
                    active = true
                    update(e.getX(0), e.getY(0))
                    onStart()
                    onMove(tx, ty)
                    invalidate()
                }
            }
            MotionEvent.ACTION_MOVE -> {
                val i = e.findPointerIndex(pid)
                if (active && i >= 0) {
                    update(e.getX(i), e.getY(i))
                    onMove(tx, ty)
                    invalidate()
                }
            }
            MotionEvent.ACTION_POINTER_UP -> if (e.getPointerId(e.actionIndex) == pid) releaseTouch()
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> releaseTouch()
        }
        return true
    }

    fun releaseTouch() {
        if (active) {
            active = false
            tx = 0.5f; ty = 1f
            onEnd()
            invalidate()
        }
    }

    override fun onDraw(c: Canvas) {
        val d = resources.displayMetrics.density
        rect.set(0f, 0f, width.toFloat(), height.toFloat())
        c.drawRoundRect(rect, 6f * d, 6f * d, bezel)

        val l = 5f * d
        val t = 5f * d
        val r = width - 5f * d
        val b = height - 5f * d
        paint.color = LcdView.BG
        c.drawRect(l, t, r, b, paint)

        val lineH = (b - t) / 7f
        text.textSize = minOf(lineH * 0.78f, (r - l - 8f * d) / (28 * 0.6f))
        paint.color = LcdView.INK
        c.drawRect(l, t, r, t + lineH, paint)
        text.color = LcdView.BG
        c.drawText(header, l + 4f * d, t + lineH * 0.76f, text)

        val bend = ((tx - 0.5f) * 2f * 8191f).toInt()
        val at = ((1f - ty) * 127f).toInt().coerceIn(0, 127)
        text.color = LcdView.INK
        val readout = String.format("X:BEND %+05d  Y:AFT %03d", bend, at)
        c.drawText(readout, l + 4f * d, b - lineH * 0.24f, text)

        val px0 = l + 8f * d
        val py0 = t + lineH + 6f * d
        val px1 = r - 8f * d
        val py1 = b - lineH - 4f * d
        ink.strokeWidth = d
        ink.pathEffect = null
        c.drawRect(px0, py0, px1, py1, ink)
        ink.pathEffect = DashPathEffect(floatArrayOf(3f * d, 4f * d), 0f)
        c.drawLine((px0 + px1) / 2f, py0, (px0 + px1) / 2f, py1, ink)
        c.drawLine(px0, (py0 + py1) / 2f, px1, (py0 + py1) / 2f, ink)
        ink.pathEffect = null

        if (active) {
            val cx = px0 + (px1 - px0) * tx
            val cy = py0 + (py1 - py0) * ty
            ink.strokeWidth = 1.5f * d
            c.drawLine(cx, py0, cx, py1, ink)
            c.drawLine(px0, cy, px1, cy, ink)
            paint.color = LcdView.INK
            c.drawRect(cx - 5f * d, cy - 5f * d, cx + 5f * d, cy + 5f * d, paint)
        }
    }
}
