package com.example.lyricsoverlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import kotlin.math.sin

// Animated fluid blob background: several large, soft, organically moving gradient
// blobs drifting slowly behind every glass surface. The motion is purely sinusoidal so it
// loops seamlessly with no abrupt jumps, and nothing stops when the UI is idle.
class FluidBackground(c: Context) : View(c) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var t = 0f
    private val interpolator = AccelerateDecelerateInterpolator()
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())

    private data class Blob(
        val cx: Float, val cy: Float, val rx: Float, val ry: Float,
        val speedX: Float, val speedY: Float, val phase: Float, val col: Int
    )

    private val blobs = listOf(
        Blob(0.25f, 0.18f, 0.55f, 0.34f, 0.06f, 0.04f, 0.0f, Color.rgb(10, 132, 255)),
        Blob(0.75f, 0.62f, 0.60f, 0.40f, 0.05f, 0.03f, 2.0f, Color.rgb(255, 64, 160)),
        Blob(0.10f, 0.80f, 0.50f, 0.30f, 0.04f, 0.05f, 4.0f, Color.rgb(127, 119, 221)),
        Blob(0.90f, 0.15f, 0.45f, 0.35f, 0.07f, 0.04f, 6.0f, Color.rgb(0, 229, 255)),
        Blob(0.55f, 0.45f, 0.50f, 0.30f, 0.05f, 0.03f, 8.0f, Color.rgb(250, 160, 60))
    )

    private val step = object : Runnable {
        override fun run() {
            t += 0.003f
            if (t > 6.28f) t -= 6.28f
            invalidate()
            handler.postDelayed(this, 16)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        handler.post(step)
    }

    override fun onDetachedFromWindow() {
        handler.removeCallbacks(step)
        super.onDetachedFromWindow()
    }

    override fun onDraw(cv: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        // Deep atmospheric base so the blobs have depth to refract against.
        cv.drawColor(Color.rgb(8, 8, 14))

        for (b in blobs) {
            val s = interpolator.getInterpolation(kotlin.math.sin(t * b.speedX + b.phase) * 0.5f + 0.5f)
            val s2 = interpolator.getInterpolation(kotlin.math.sin(t * b.speedY + b.phase + 1.0f) * 0.5f + 0.5f)
            val cx = (b.cx + 0.18f * s) * w
            val cy = (b.cy + 0.18f * s2) * h
            val rx = b.rx * w
            val ry = b.ry * h
            paint.shader = LinearGradient(
                cx - rx, cy - ry, cx + rx, cy + ry,
                intArrayOf(withAlpha(b.col, 40), withAlpha(b.col, 0)),
                floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
            cv.drawCircle(cx, cy, maxOf(rx, ry), paint)
            paint.shader = null
        }
    }

    private fun withAlpha(col: Int, a: Int) = Color.argb(a, Color.red(col), Color.green(col), Color.blue(col))
}