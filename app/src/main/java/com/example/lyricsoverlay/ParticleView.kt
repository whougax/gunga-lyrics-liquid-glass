package com.example.lyricsoverlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Path
import android.graphics.Paint
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.view.View
import kotlin.math.sin
import kotlin.random.Random

// Effects that come off the word being sung.
// ember = fire drops with flicker, trail and glow; drip = heavy lava blobs that cool;
// leaf = grass leaves swaying down; drop = water droplets that splash into ripples.
class ParticleView(c: Context, private val kind: String, private val color: Int) : View(c) {
    private class P(
        var x: Float, var y: Float, var vx: Float, var vy: Float,
        var rot: Float, val vr: Float, var size: Float, var life: Int, val max: Int,
        val tint: Int, var phase: Float
    ) {
        val trail = ArrayList<FloatArray>()
    }

    private class Ripple(val x: Float, val y: Float, var age: Int, val max: Int)

    private val ps = mutableListOf<P>()
    private val ripples = mutableListOf<Ripple>()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val handler = Handler(Looper.getMainLooper())
    private val dens = resources.displayMetrics.density

    // Lyric text area in this view's coordinates (empty = whole view).
    val src = RectF()
    // x of the word being sung in this view's coordinates; -1 = none.
    var sweepX = -1f
    var sweepY = -1f
    var ambient = false
    private var noodleT = 0f

    private val fire = intArrayOf(Color.rgb(255, 240, 120), Color.rgb(255, 170, 40), Color.rgb(255, 90, 20), Color.rgb(200, 40, 20))
    private val lava = intArrayOf(Color.rgb(255, 160, 60), Color.rgb(230, 80, 30), Color.rgb(150, 30, 20))
    private val grass = intArrayOf(Color.rgb(150, 225, 100), Color.rgb(100, 180, 70), Color.rgb(200, 240, 120))
    private val water = intArrayOf(Color.rgb(200, 240, 255), Color.rgb(120, 200, 245), Color.rgb(60, 140, 230))

    private fun palette(): IntArray = when (kind) {
        "ember" -> fire
        "drip" -> lava
        "leaf" -> grass
        "drop" -> water
        else -> intArrayOf(color)
    }

    private fun rate(): Float = when (kind) {
        "ember" -> 0.5f
        "drip" -> 0.3f
        "leaf" -> 0.25f
        "drop" -> 0.35f
        else -> 0f
    }

    private fun impactY(): Float = height - 12f * dens

    private val step = object : Runnable {
        override fun run() {
            if (ambient && sweepX >= 0f && Random.nextFloat() < rate()) spawnOne()
            noodleT += 0.02f
            val impact = impactY()
            for (p in ps) {
                p.phase += 0.12f
                when (kind) {
                    "leaf" -> { p.x += p.vx + sin(p.phase) * 0.9f * dens; p.y += p.vy }
                    "ember" -> { p.vy += 0.05f * dens; p.x += p.vx + sin(p.phase) * 0.3f * dens; p.y += p.vy }
                    "drip" -> { p.vy += 0.03f * dens; p.y += p.vy; p.size *= 1.004f }
                    "drop" -> {
                        p.vy += 0.14f * dens
                        p.y += p.vy
                        if (p.y >= impact && p.life > 0) {
                            ripples.add(Ripple(p.x, impact, 0, 26))
                            p.life = 0
                        }
                    }
                    else -> p.y += p.vy
                }
                p.rot += p.vr
                p.trail.add(floatArrayOf(p.x, p.y))
                if (p.trail.size > 6) p.trail.removeAt(0)
                p.life--
            }
            for (r in ripples) r.age++
            ps.removeAll { it.life <= 0 || it.y < -80f * dens || it.y > height + 80f * dens }
            ripples.removeAll { it.age >= it.max }
            invalidate()
            if (ps.isNotEmpty() || ripples.isNotEmpty() || ambient || (kind == "noodle" && sweepX >= 0f)) handler.postDelayed(this, 16)
        }
    }

    fun burst(n: Int = 3) {
        if (kind == "none" || width == 0 || height == 0) return
        if (kind == "noodle") { handler.removeCallbacks(step); handler.post(step); return }
        repeat(n) { spawnOne() }
        handler.removeCallbacks(step)
        handler.post(step)
    }

    private fun spawnOne() {
        val r = if (src.isEmpty) RectF(0f, 0f, width.toFloat(), height.toFloat()) else RectF(src)
        r.intersect(0f, 0f, width.toFloat(), height.toFloat())
        val x = if (sweepX >= 0f) sweepX + (Random.nextFloat() - 0.5f) * 14f * dens
            else r.left + Random.nextFloat() * r.width()
        val baseY = if (sweepY >= 0f) sweepY else r.top + r.height() * 0.5f
        val y = baseY - Random.nextFloat() * 10f * dens
        val pal = palette()
        val tint = pal[Random.nextInt(pal.size)]
        val life = when (kind) {
            "leaf" -> 220 + Random.nextInt(120)
            "drop" -> 120 + Random.nextInt(40)
            else -> 130 + Random.nextInt(60)
        }
        val size = when (kind) {
            "leaf" -> (5f + Random.nextFloat() * 4f) * dens
            "drip" -> (6f + Random.nextFloat() * 5f) * dens
            "drop" -> (2.5f + Random.nextFloat() * 2f) * dens
            else -> (3f + Random.nextFloat() * 3f) * dens
        }
        val vy = when (kind) {
            "leaf" -> (0.6f + Random.nextFloat() * 0.6f) * dens
            "drip" -> (0.3f + Random.nextFloat() * 0.4f) * dens
            "drop" -> (1.5f + Random.nextFloat()) * dens
            else -> (1.2f + Random.nextFloat() * 1.2f) * dens
        }
        val vx = when (kind) {
            "leaf" -> (Random.nextFloat() - 0.5f) * 0.6f * dens
            "drop" -> (Random.nextFloat() - 0.5f) * 0.4f * dens
            else -> (Random.nextFloat() - 0.5f) * 1.0f * dens
        }
        ps.add(P(x, y, vx, vy, Random.nextFloat() * 360f, (Random.nextFloat() - 0.5f) * 6f,
            size, life, life, tint, Random.nextFloat() * 6.28f))
    }

    override fun onDraw(cv: Canvas) {
        if (kind == "noodle") drawNoodle(cv)
        paint.style = Paint.Style.FILL
        for (r in ripples) {
            val f = r.age.toFloat() / r.max
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 1.5f * dens
            paint.color = water[0]
            paint.alpha = ((1f - f) * 200).toInt().coerceIn(0, 255)
            cv.drawCircle(r.x, r.y, f * 14f * dens, paint)
        }
        for (p in ps) {
            val a = (p.life.toFloat() / p.max).coerceIn(0f, 1f)
            val n = p.trail.size.coerceAtLeast(1)
            paint.style = Paint.Style.FILL
            when (kind) {
                "ember" -> {
                    for ((i, pt) in p.trail.withIndex()) {
                        paint.color = p.tint
                        paint.alpha = (a * 80 * (i + 1) / n).toInt().coerceIn(0, 255)
                        cv.drawCircle(pt[0], pt[1], p.size * 0.6f * (i + 1) / n, paint)
                    }
                    val flicker = 0.85f + 0.15f * sin(p.phase * 2f)
                    paint.color = p.tint
                    paint.alpha = (a * 80).toInt().coerceIn(0, 255)
                    cv.drawCircle(p.x, p.y, p.size * 2.4f * flicker, paint)
                    paint.alpha = (a * 255).toInt().coerceIn(0, 255)
                    cv.drawCircle(p.x, p.y, p.size * flicker, paint)
                }
                "drip" -> {
                    paint.color = p.tint
                    paint.alpha = (a * 60).toInt().coerceIn(0, 255)
                    cv.drawCircle(p.x, p.y, p.size * 2f, paint)
                    paint.alpha = (a * 255).toInt().coerceIn(0, 255)
                    rect.set(p.x - p.size * 0.55f, p.y - p.size * 1.7f, p.x + p.size * 0.55f, p.y + p.size * 0.9f)
                    cv.drawOval(rect, paint)
                }
                "leaf" -> {
                    cv.save()
                    cv.rotate(p.rot, p.x, p.y)
                    paint.color = p.tint
                    paint.alpha = (a * 255).toInt().coerceIn(0, 255)
                    rect.set(p.x - p.size, p.y - p.size * 0.5f, p.x + p.size, p.y + p.size * 0.5f)
                    cv.drawOval(rect, paint)
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = 1f * dens
                    paint.color = Color.argb(120, 20, 60, 20)
                    cv.drawLine(p.x - p.size * 0.8f, p.y, p.x + p.size * 0.8f, p.y, paint)
                    cv.restore()
                }
                "drop" -> {
                    for ((i, pt) in p.trail.withIndex()) {
                        paint.color = p.tint
                        paint.alpha = (a * 70 * (i + 1) / n).toInt().coerceIn(0, 255)
                        cv.drawCircle(pt[0], pt[1], p.size * 0.5f * (i + 1) / n, paint)
                    }
                    paint.color = p.tint
                    paint.alpha = (a * 255).toInt().coerceIn(0, 255)
                    cv.drawCircle(p.x, p.y, p.size, paint)
                }
                else -> {
                    paint.color = p.tint
                    paint.alpha = (a * 230).toInt().coerceIn(0, 255)
                    cv.drawCircle(p.x, p.y, p.size * 0.5f, paint)
                }
            }
        }
    }

    // Putki noodle: thin strands hang from the sung word, sway slowly, and stay short.
    private fun drawNoodle(cv: Canvas) {
        if (sweepX < 0f || sweepY < 0f) return
        val strands = 7
        val spread = 150f * dens
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        for (i in 0 until strands) {
            val x = sweepX + (i.toFloat() / (strands - 1) - 0.5f) * spread
            val len = (26f + 14f * sin(i * 1.7f)) * dens
            val ctrl = sin(noodleT * 0.8f + i * 0.9f) * 6f * dens
            val end = sin(noodleT * 0.6f + i * 0.7f) * 10f * dens
            val path = Path()
            path.moveTo(x, sweepY)
            path.quadTo(x + ctrl, sweepY + len * 0.5f, x + end, sweepY + len)
            paint.color = color
            paint.alpha = 70
            paint.strokeWidth = 5f * dens
            cv.drawPath(path, paint)
            paint.alpha = 220
            paint.strokeWidth = 2f * dens
            cv.drawPath(path, paint)
            paint.style = Paint.Style.FILL
            cv.drawCircle(x + end, sweepY + len, 2f * dens, paint)
            paint.style = Paint.Style.STROKE
        }
        paint.strokeCap = Paint.Cap.BUTT
        paint.style = Paint.Style.FILL
    }

    override fun onDetachedFromWindow() {
        handler.removeCallbacks(step)
        super.onDetachedFromWindow()
    }
}
