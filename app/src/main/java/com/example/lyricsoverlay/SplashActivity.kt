package com.example.lyricsoverlay

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Bundle
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

// Opening: a starfield warps out from the centre, the logo lands with shockwaves,
// particles burst outward, then the name types in letter by letter with a glitch flicker
// and a light sweep. Tap anywhere to skip.
class SplashActivity : Activity() {
    private var moved = false

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.statusBarColor = Color.BLACK
        window.navigationBarColor = Color.BLACK
        val view = SplashView(this)
        setContentView(view)
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 4600
            interpolator = LinearInterpolator()
            addUpdateListener { view.t = it.animatedValue as Float; view.invalidate() }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: Animator) = next()
            })
            start()
        }
        view.setOnClickListener { next() }
    }

    private fun next() {
        if (moved) return
        moved = true
        val cls = if (Perms.all(this)) MainActivity::class.java else WizardActivity::class.java
        startActivity(Intent(this, cls))
        finish()
    }
}

class SplashView(c: Context) : View(c) {
    var t = 0f  // 0..1 across the whole opening

    private class Star(val x: Float, val y: Float, val size: Float, val phase: Float)
    private class Part(val angle: Float, val reach: Float, val phase: Float)

    private val dens = resources.displayMetrics.density
    private val title = "Gunga Lyrics"
    private val face: Typeface = resources.getFont(R.font.shaxizor)
    private val mark: Bitmap = BitmapFactory.decodeResource(resources, R.drawable.logo_mark)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val stars = List(170) {
        Star(Random.nextFloat() - 0.5f, Random.nextFloat() - 0.5f, 0.6f + Random.nextFloat() * 2.2f, Random.nextFloat())
    }
    private val parts = List(64) {
        Part(Random.nextFloat() * 2f * PI.toFloat(), 0.8f + Random.nextFloat() * 0.8f, Random.nextFloat())
    }
    private val colours = intArrayOf(Color.WHITE, Color.rgb(158, 231, 255), Color.rgb(199, 184, 255), Color.rgb(255, 214, 170))

    private fun clamp01(v: Float) = v.coerceIn(0f, 1f)
    private fun easeOut(v: Float): Float { val x = 1f - clamp01(v); return 1f - x * x * x }
    private fun easeBack(v: Float): Float { val x = clamp01(v) - 1f; return 1f + 2.7f * x * x * x + 1.7f * x * x }

    override fun onDraw(cv: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w == 0f || h == 0f) return
        cv.drawColor(Color.BLACK)
        val cx = w / 2f
        val cy = h * 0.40f
        val unit = min(w, h) / 2f
        val logoSize = 120f * dens
        val logoScale = easeBack(clamp01((t - 0.10f) / 0.22f))

        // Starfield: warps outward from the centre and twinkles.
        val zoom = 0.25f + 0.75f * easeOut(clamp01(t / 0.25f))
        for (s in stars) {
            val tw = 0.5f + 0.5f * sin(t * 26f + s.phase * 6.28f)
            paint.shader = null
            paint.style = Paint.Style.FILL
            paint.color = Color.WHITE
            paint.alpha = (clamp01(t / 0.15f) * (60 + 180 * tw)).toInt()
            cv.drawCircle(cx + s.x * w * 1.1f * zoom, cy + s.y * h * 1.1f * zoom,
                s.size * dens * (0.5f + zoom * 0.5f), paint)
        }

        // Glow behind the logo.
        val glowA = clamp01((t - 0.12f) / 0.3f) * (1f - clamp01((t - 0.75f) / 0.25f))
        if (glowA > 0f) {
            paint.shader = RadialGradient(cx, cy, unit * 0.9f,
                intArrayOf(Color.argb((110 * glowA).toInt(), 150, 120, 255), Color.TRANSPARENT),
                null, Shader.TileMode.CLAMP)
            cv.drawRect(0f, 0f, w, h, paint)
            paint.shader = null
        }

        // Shockwaves from the logo.
        for (start in floatArrayOf(0.36f, 0.56f)) {
            val e = clamp01((t - start) / 0.3f)
            if (e > 0f && e < 1f) {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 2f * dens * (1f - e) + 0.5f
                paint.color = Color.WHITE
                paint.alpha = ((1f - e) * 200).toInt()
                cv.drawCircle(cx, cy, logoSize * 0.5f + easeOut(e) * unit * 1.2f, paint)
                paint.style = Paint.Style.FILL
            }
        }

        // Particles: pulled into the logo, then burst outward.
        for (p in parts) {
            val r = if (t < 0.38f) {
                logoSize * 0.3f + p.reach * unit * (1f - easeOut(clamp01(t / 0.38f)))
            } else {
                logoSize * 0.3f + p.reach * unit * easeOut(clamp01((t - 0.38f) / 0.35f))
            }
            val a = p.angle + t * (1.5f + p.phase)
            val fade = if (t < 0.38f) clamp01(t / 0.1f) else 1f - clamp01((t - 0.38f) / 0.5f)
            paint.color = colours[(p.phase * colours.size).toInt() % colours.size]
            paint.alpha = (fade * 230).toInt()
            cv.drawCircle(cx + cos(a) * r, cy + sin(a) * r, (2f + 3f * p.phase) * dens, paint)
        }

        // Logo: white tile with the black mark on top.
        if (logoScale > 0f) {
            val half = logoSize * 0.5f * logoScale
            val radius = 26f * dens * logoScale
            paint.style = Paint.Style.FILL
            paint.color = Color.WHITE
            paint.alpha = 255
            rect.set(cx - half, cy - half, cx + half, cy + half)
            cv.drawRoundRect(rect, radius, radius, paint)
            val pad = 16f * dens * logoScale
            rect.set(cx - half + pad, cy - half + pad, cx + half - pad, cy + half - pad)
            cv.drawBitmap(mark, null, rect, paint)
        }

        // Title: typed letter by letter in shaxizor, with a glitch flicker.
        paint.shader = null
        paint.style = Paint.Style.FILL
        paint.typeface = face
        paint.textSize = 40f * dens
        val total = paint.measureText(title)
        val left = cx - total / 2f
        val baseline = cy + logoSize * 0.5f + 70f * dens
        val glitching = t in 0.5f..0.9f && Random.nextFloat() < 0.12f
        val glitch = if (glitching) (Random.nextFloat() - 0.5f) * 10f * dens else 0f
        for (i in title.indices) {
            val e = clamp01((t - (0.50f + i * 0.025f)) / 0.12f)
            if (e <= 0f) continue
            val x = left + paint.measureText(title, 0, i) + glitch * (if (i % 2 == 0) 1f else -1f)
            val y = baseline + (1f - easeOut(e)) * 28f * dens
            paint.setShadowLayer(18f * dens * e, 0f, 0f, Color.argb((190 * e).toInt(), 170, 150, 255))
            paint.color = Color.WHITE
            paint.alpha = (255 * e).toInt()
            cv.drawText(title[i].toString(), x, y, paint)
        }
        paint.clearShadowLayer()

        // Light sweep across the title.
        val sweep = clamp01((t - 0.86f) / 0.12f)
        if (sweep > 0f && sweep < 1f) {
            val band = 40f * dens
            val sx = left - band + (total + 2 * band) * sweep
            paint.shader = LinearGradient(sx - band, 0f, sx + band, 0f,
                intArrayOf(Color.TRANSPARENT, Color.WHITE, Color.TRANSPARENT), null, Shader.TileMode.CLAMP)
            paint.alpha = 255
            cv.drawText(title, left, baseline, paint)
            paint.shader = null
        }
    }
}
