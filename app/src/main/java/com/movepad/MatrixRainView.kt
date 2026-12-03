package com.movepad

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.View
import android.view.animation.LinearInterpolator
import java.util.Random

/**
 * Startup overlay: falling green 0s and 1s over black, a typed-out title, then a fade to the app.
 * Tap anywhere to skip. It swallows touches while running so pads can't fire underneath.
 */
class MatrixRainView(context: Context) : View(context) {

    var onFinished: () -> Unit = {}

    private val totalMs = 3600L
    private val fadeMs = 500L
    private val titleStartMs = 1300L

    private val green = Color.parseColor("#00FF41")
    private val headColor = Color.parseColor("#D2FFDC")
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        textAlign = Paint.Align.LEFT
    }
    private val fill = Paint()
    private val bounds = Rect()

    private var cols = 0
    private var rows = 0
    private var charW = 0f
    private var charH = 0f
    private var speeds = FloatArray(0)
    private var offsets = FloatArray(0)
    private var trails = IntArray(0)
    private var done = false

    private val animator = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = totalMs
        interpolator = LinearInterpolator()
        addUpdateListener { invalidate() }
        addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(a: Animator) { finish() }
        })
    }

    fun start() { animator.start() }

    private fun finish() {
        if (done) return
        done = true
        onFinished()
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        val d = resources.displayMetrics.density
        paint.textSize = 14f * d
        charW = paint.measureText("0")
        charH = paint.fontSpacing
        cols = (w / charW).toInt() + 1
        rows = (h / charH).toInt() + 1
        val rnd = Random(1999)
        speeds = FloatArray(cols) { 9f + rnd.nextFloat() * 14f }
        offsets = FloatArray(cols) { -rnd.nextFloat() * 24f }
        trails = IntArray(cols) { 8 + rnd.nextInt(12) }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) animator.cancel()
        return true
    }

    override fun onDraw(c: Canvas) {
        if (cols == 0) return
        val elapsed = animator.currentPlayTime
        val fade = if (elapsed > totalMs - fadeMs) ((totalMs - elapsed).toFloat() / fadeMs).coerceIn(0f, 1f) else 1f
        val a = (fade * 255).toInt()

        c.drawColor(Color.argb(a, 0, 0, 0))

        val sec = elapsed / 1000f
        val tick = (elapsed / 90).toInt()
        val span = rows + 20
        for (col in 0 until cols) {
            val head = ((offsets[col] + speeds[col] * sec) % span + span) % span
            val trail = trails[col]
            for (i in 0 until trail) {
                val row = head.toInt() - i
                if (row < 0 || row >= rows) continue
                val h = (col * 73856093) xor (row * 19349663) xor ((tick + i / 4) * 83492791)
                val ch = if ((h ushr 7) and 1 == 0) "0" else "1"
                val base = if (i == 0) headColor else green
                val alpha = ((1f - i.toFloat() / trail) * 255 * fade).toInt().coerceIn(0, 255)
                paint.color = Color.argb(alpha, Color.red(base), Color.green(base), Color.blue(base))
                c.drawText(ch, col * charW, (row + 1) * charH, paint)
            }
        }

        if (elapsed > titleStartMs) {
            val d = resources.displayMetrics.density
            val title = "MOVEPAD 2000"
            val shown = ((elapsed - titleStartMs) / 70).toInt().coerceIn(0, title.length)
            paint.textSize = 30f * d
            paint.getTextBounds(title, 0, title.length, bounds)
            val cx = width / 2f
            val cy = height / 2f
            val tw = paint.measureText(title)
            fill.color = Color.argb((fade * 235).toInt(), 0, 0, 0)
            c.drawRect(cx - tw / 2f - 18f * d, cy - 40f * d, cx + tw / 2f + 18f * d, cy + 34f * d, fill)
            paint.color = Color.argb(a, 0, 255, 65)
            c.drawText(title.substring(0, shown) + if (shown < title.length) "_" else "", cx - tw / 2f, cy + bounds.height() / 2f, paint)
            paint.textSize = 12f * d
            val sub = "ABLETON MOVE CONTROLLER"
            paint.color = Color.argb((a * 0.8f).toInt(), 0, 255, 65)
            if (shown >= title.length) {
                c.drawText(sub, cx - paint.measureText(sub) / 2f, cy + 26f * d, paint)
            }
            paint.textSize = 14f * d
        }
    }
}
