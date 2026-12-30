package com.example.lyricsoverlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.tanh

/**
 * Apple-style liquid glass slider for the bottom island.
 *
 * - A refractive capsule thumb that lifts into a clear lens while held,
 *   widens into a capsule, and stretches with acceleration (spring driven,
 *   ported from rust-glass thumb.rs / slider.rs).
 * - Smooth dragging with rubber-band past the ends, live preview seeks and
 *   a final committed seek on release.
 * - Follows external playback progress with a spring, and snaps correctly
 *   after an external seek or track change.
 */
class LiquidSlider(c: Context) : View(c) {
    var onSeekPreview: (Float) -> Unit = {}
    var onSeekCommit: (Float) -> Unit = {}
    var dark: Boolean = true
    var accent: Int = Color.rgb(214, 235, 255)

    private val dens = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    private var target = 0f
    private var hasDuration = false
    private var dragging = false
    private var dragOverPx = 0f
    private var grab = 0f
    private var downX = 0f
    private var downY = 0f

    private val pos = Spring(0f)
    private val lift = Spring(0f)
    private val chase = Spring(0f)
    private val softFollow = Tuning(0.20f, 0.92f)

    private val driver = FrameDriver(this) { dt -> tick(dt) }

    init {
        contentDescription = "Seek"
        isClickable = true
        setWillNotDraw(false)
    }

    private fun x0(w: Float) = 16f * dens
    private fun x1(w: Float) = (w - 16f * dens).coerceAtLeast(x0(w) + 1f)
    private fun travel(w: Float) = (x1(w) - x0(w)).coerceAtLeast(1f)

    private fun ensureDriving() {
        if (!driver.isRunning) driver.start()
    }

    private fun rubberBand(d: Float, limit: Float): Float {
        if (d == 0f) return 0f
        val sign = if (d > 0f) 1f else -1f
        return sign * limit * (1f - 1f / (abs(d) / limit * 0.55f + 1f))
    }

    // Called every frame by the overlay with the playback clock.
    fun setPlayback(fraction: Float, hasDur: Boolean) {
        hasDuration = hasDur
        if (!hasDur || dragging) return
        val f = fraction.coerceIn(0f, 1f)
        if (f != target) {
            target = f
            dragOverPx = 0f
            ensureDriving()
        }
    }

    fun resetTo(fraction: Float) {
        target = fraction.coerceIn(0f, 1f)
        pos.set(target)
        dragOverPx = 0f
        invalidate()
    }

    private fun updateDrag(x: Float, w: Float) {
        val tx = x - grab
        val lo = x0(w)
        val hi = x1(w)
        val inside = tx.coerceIn(lo, hi)
        dragOverPx = rubberBand(tx - inside, 10f * dens)
        target = ((inside - lo) / travel(w)).coerceIn(0f, 1f)
        ensureDriving()
        onSeekPreview(target)
        invalidate()
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val w = width.toFloat()
        if (w <= 0f) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                downX = e.x
                downY = e.y
                dragging = true
                val thumbX = x0(w) + pos.value * travel(w)
                grab = if (abs(e.x - thumbX) < 24f * dens) e.x - thumbX else 0f
                lift.started = true
                ensureDriving()
                updateDrag(e.x, w)
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging) return true
                updateDrag(e.x, w)
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (!dragging) return true
                if (e.actionMasked == MotionEvent.ACTION_CANCEL) {
                    dragging = true
                }
                dragging = false
                dragOverPx = 0f
                // Commit the final seek position.
                onSeekCommit(target)
                lift.started = true
                ensureDriving()
                invalidate()
                if (e.actionMasked == MotionEvent.ACTION_UP) performClick()
                return true
            }
        }
        return super.onTouchEvent(e)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun tick(dt: Float) {
        val w = width.toFloat().coerceAtLeast(1f)
        val posTarget = target + dragOverPx / travel(w)
        val tuning = when {
            dragging -> Tuning.FOLLOW
            abs(posTarget - pos.value) > 0.07f -> Tuning.TRAVEL
            else -> softFollow
        }
        val movingPos = pos.step(posTarget, tuning, dt)
        val liftTarget = if (dragging) 1f else 0f
        val liftTuning = if (dragging) Tuning(0.27f, 0.72f) else Tuning(0.36f, 0.76f)
        val movingLift = lift.step(liftTarget, liftTuning, dt)
        val movingChase = chase.step(abs(pos.velocity), Tuning(0.628f, 0.5f), dt)
        invalidate()
        if (!dragging && !movingPos && !movingLift && !movingChase) {
            driver.stop()
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = (36f * dens).toInt()
        setMeasuredDimension(resolveSize(w, widthMeasureSpec), resolveSize(h, heightMeasureSpec))
    }

    private fun fillEnd(c: Float, trackL: Float, trackR: Float, x0: Float, x1: Float, half: Float): Float {
        val gap = (trackR - x1).coerceAtLeast(0f)
        val nearX = if (c - x0 < x1 - c) x0 else x1
        val nearEdge = if (c - x0 < x1 - c) trackL else trackR
        val g = nearEdge - nearX
        val span = (nearEdge + half * (if (g >= 0f) 1f else -1f) - nearX)
        val u = if (abs(span) < 1f) 1f else ((c - nearX) / span).coerceIn(0f, 1f)
        val e = if ((c - nearX) * (if (g >= 0f) 1f else -1f) <= 0f) nearEdge
        else c - g * (1f - u) * (1f - u)
        return e.coerceIn(trackL, trackR)
    }

    override fun onDraw(cv: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val lo = x0(w)
        val hi = x1(w)
        val tr = travel(w)
        val cy = h * 0.5f
        val trackH = 7f * dens
        val liftV = lift.value.coerceIn(0f, 1f)
        val frac = (target + dragOverPx / tr).coerceIn(-0.05f, 1.05f)
        val tx = lo + frac * tr
        val active = hasDuration || dragging

        // Track: recessed glass channel with inner shadow and bottom rim light.
        val top = cy - trackH * 0.5f
        val bot = cy + trackH * 0.5f
        rect.set(lo, top, hi, bot)
        paint.shader = null
        paint.style = Paint.Style.FILL
        paint.color = Color.argb(60, 0, 0, 0)
        cv.drawRoundRect(lo, top + 1.2f * dens, hi, bot + 1.2f * dens, trackH * 0.5f, trackH * 0.5f, paint)
        paint.color = if (dark) Color.argb(64, 255, 255, 255) else Color.argb(46, 0, 0, 0)
        cv.drawRoundRect(rect, trackH * 0.5f, trackH * 0.5f, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 0.8f * dens
        paint.color = if (dark) Color.argb(54, 0, 0, 0) else Color.argb(40, 0, 0, 0)
        cv.drawRoundRect(lo + 0.4f * dens, top + 0.4f * dens, hi - 0.4f * dens, bot - 0.4f * dens, trackH * 0.5f, trackH * 0.5f, paint)
        paint.style = Paint.Style.FILL

        // Refractive thumb geometry with lift and velocity flex.
        val restH = 18f * dens
        val liftedW = 32f * dens
        val liftedH = 21f * dens
        val baseW = restH + (liftedW - restH) * liftV
        val baseH = restH + (liftedH - restH) * liftV
        val flexAmt = 0.16f * tanh(chase.velocity / (2600f * dens)).toFloat()
        val flex = 1f + flexAmt * (0.35f + 0.65f * liftV)
        val tw = baseW * flex
        val th = baseH / flex
        val halfThumb = tw * 0.5f

        // Filled portion up to the thumb center, easing at the track ends.
        val fe = fillEnd(tx, lo, hi, lo, hi, halfThumb)
        if (active && fe - lo > 0.5f) {
            val fillR = min(trackH * 0.5f, (fe - lo) * 0.5f)
            val a = if (dark) 235 else 220
            val hiCol = Color.argb(a, Color.red(accent), Color.green(accent), Color.blue(accent))
            val loCol = Color.argb(a, 255, 255, 255)
            paint.shader = LinearGradient(lo, 0f, hi, 0f, intArrayOf(loCol, hiCol, accent), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
            cv.drawRoundRect(lo, top, fe, bot, fillR, fillR, paint)
            paint.shader = null
            // Gloss line on the fill.
            paint.color = Color.argb(120, 255, 255, 255)
            cv.drawRoundRect(lo + trackH * 0.5f, top + 1.1f * dens, (fe - 1f * dens).coerceAtLeast(lo + trackH * 0.5f), top + 2.1f * dens, 0.5f * dens, 0.5f * dens, paint)
            // Soft glow while held.
            if (liftV > 0.05f) {
                paint.color = Color.argb((40 * liftV).toInt(), Color.red(accent), Color.green(accent), Color.blue(accent))
                cv.drawRoundRect(lo, top - 2.2f * dens, fe, bot + 2.2f * dens, trackH * 0.5f + 2f * dens, trackH * 0.5f + 2f * dens, paint)
            }
        }

        // Thumb shadow (soft contact + drop).
        rect.set(tx - halfThumb, cy - th * 0.5f, tx + halfThumb, cy + th * 0.5f)
        paint.color = Color.argb(90, 0, 0, 0)
        cv.drawRoundRect(tx - halfThumb + 0.5f * dens, cy - th * 0.5f + 3.2f * dens, tx + halfThumb + 0.5f * dens, cy + th * 0.5f + 3.2f * dens, th * 0.5f, th * 0.5f, paint)
        paint.color = Color.argb(40, 0, 0, 0)
        cv.drawRoundRect(tx - halfThumb - 2f * dens, cy - th * 0.5f + 1f * dens, tx + halfThumb + 2f * dens, cy + th * 0.5f + 3f * dens, th * 0.5f + 2f * dens, th * 0.5f + 2f * dens, paint)

        // Thumb body: glass droplet that turns clearer when lifted.
        val rr = th * 0.5f
        val cL = Color.rgb(250, 252, 255)
        val cM = if (dark) Color.rgb(176, 196, 220) else Color.rgb(205, 214, 228)
        val cE = Color.argb(if (liftV > 0.5f) 150 else 235, Color.red(accent), Color.green(accent), Color.blue(accent))
        thumbPaint.shader = RadialGradient(
            tx - tw * 0.22f, cy - th * 0.34f, th * 1.35f,
            intArrayOf(Color.argb(255, 255, 255, 255), cM, cE),
            floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP
        )
        cv.drawRoundRect(rect, rr, rr, thumbPaint)
        thumbPaint.shader = null

        // Inner refraction band: dark lower edge, light upper edge.
        val saveT = cv.save()
        rect.set(tx - halfThumb + 0.6f * dens, cy - th * 0.5f + 0.6f * dens, tx + halfThumb - 0.6f * dens, cy + th * 0.5f - 0.6f * dens)
        val clipPath = android.graphics.Path().apply { addRoundRect(rect, rr, rr, android.graphics.Path.Direction.CW) }
        cv.clipPath(clipPath)
        thumbPaint.style = Paint.Style.STROKE
        thumbPaint.strokeWidth = 2.4f * dens
        thumbPaint.shader = LinearGradient(0f, cy - th * 0.5f, 0f, cy + th * 0.5f,
            intArrayOf(Color.argb(0, 0, 0, 0), Color.argb(90, 0, 0, 0)), null, Shader.TileMode.CLAMP)
        cv.drawRoundRect(rect, rr, rr, thumbPaint)
        thumbPaint.shader = null
        thumbPaint.style = Paint.Style.FILL
        // Top-left specular crescent.
        rect.set(tx - tw * 0.34f, cy - th * 0.40f, tx + tw * 0.10f, cy - th * 0.06f)
        thumbPaint.color = Color.argb(205, 255, 255, 255)
        cv.drawOval(rect, thumbPaint)
        cv.restoreToCount(saveT)

        // Chromatic fringe at the lifted edge (red left, blue right).
        if (liftV > 0.15f) {
            val fr = (liftV * 44f).toInt().coerceIn(0, 255)
            thumbPaint.style = Paint.Style.STROKE
            thumbPaint.strokeWidth = 1.1f * dens
            thumbPaint.color = Color.argb(fr, 255, 80, 100)
            cv.save(); cv.translate(-0.9f * dens, 0f)
            rect.set(tx - halfThumb + 1.4f * dens, cy - th * 0.5f + 1.4f * dens, tx + halfThumb - 1.4f * dens, cy + th * 0.5f - 1.4f * dens)
            cv.drawRoundRect(rect, rr, rr, thumbPaint); cv.restore()
            thumbPaint.color = Color.argb(fr, 80, 140, 255)
            cv.save(); cv.translate(0.9f * dens, 0f)
            cv.drawRoundRect(rect, rr, rr, thumbPaint); cv.restore()
            thumbPaint.style = Paint.Style.FILL
        }

        // Specular rim.
        thumbPaint.style = Paint.Style.STROKE
        thumbPaint.strokeWidth = 1.1f * dens
        thumbPaint.shader = LinearGradient(tx - halfThumb, cy - th * 0.5f, tx + halfThumb, cy + th * 0.5f,
            intArrayOf(Color.argb(255, 255, 255, 255), Color.argb(60, 255, 255, 255), Color.argb(150, 255, 255, 255)),
            floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        rect.set(tx - halfThumb + 0.5f * dens, cy - th * 0.5f + 0.5f * dens, tx + halfThumb - 0.5f * dens, cy + th * 0.5f - 0.5f * dens)
        cv.drawRoundRect(rect, rr, rr, thumbPaint)
        thumbPaint.shader = null
        thumbPaint.style = Paint.Style.FILL

        // Tiny center glint.
        if (liftV < 0.6f) {
            thumbPaint.color = Color.argb(110, 255, 255, 255)
            cv.drawCircle(tx, cy, 1.6f * dens, thumbPaint)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        driver.attach()
    }

    override fun onDetachedFromWindow() {
        driver.detach()
        super.onDetachedFromWindow()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        driver.visibleChanged(visibility == View.VISIBLE)
    }
}
