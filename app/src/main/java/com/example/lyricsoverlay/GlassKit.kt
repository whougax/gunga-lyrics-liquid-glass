package com.example.lyricsoverlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.os.Build
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Liquid Glass engine for the app.
 *
 * FULL tier (Android 13+, capable GPU): an AGSL RuntimeShader bends the
 * backdrop with a rounded-rect bevel lens (port of rust-glass glass.wgsl),
 * blurs it with a 5-tap kernel, splits red/blue at the rim (dispersion),
 * adds adaptive tint, Fresnel edge light, specular rim, inner shadow, sheen
 * and press glow. Over velvet it samples the same procedural velvet as the
 * background, so the glass really refracts what is behind it.
 *
 * MEDIUM / LITE (Android 12, weak GPUs such as the Galaxy F22's Mali-G52):
 * a layered Canvas renderer with a soft procedural backdrop, adaptive tint,
 * top sheen, inner bevel, gradient rim, chromatic fringe and press glow.
 * No shader compile is attempted, so it cannot crash or black-screen.
 */
object GlassKit {
    const val MODE_DOTS = 0f
    const val MODE_VELVET = 1f

    private fun newGlass(c: Context, dark: Boolean, radiusPx: Float, mode: Float, animate: Boolean): LiquidGlassView {
        return LiquidGlassView(c).apply {
            this.dark = dark
            this.cornerRadius = radiusPx
            this.backdropMode = mode
            this.animate = animate && Gfx.tier(c) == GfxTier.FULL
        }
    }

    // A glass panel with [child] inside it, inset from the edges by insetDp.
    fun card(c: Context, dark: Boolean, radiusDp: Int, insetDp: Int, child: View): FrameLayout {
        val dens = c.resources.displayMetrics.density
        val inset = (insetDp * dens).toInt()
        val box = FrameLayout(c)
        val glass = newGlass(c, dark, radiusDp * dens, MODE_DOTS, true)
        (child.parent as? android.view.ViewGroup)?.removeView(child)
        glass.addView(child, LinearLayout.LayoutParams(-1, -1))
        box.addView(glass, FrameLayout.LayoutParams(-1, -1).apply {
            setMargins(inset, inset, inset, inset)
        })
        return box
    }

    // A capsule glass surface for a floating bar, refracting the live velvet backdrop.
    fun pill(c: Context, dark: Boolean, child: View): LiquidGlassView {
        val dens = c.resources.displayMetrics.density
        val glass = newGlass(c, dark, 9999f * dens, MODE_VELVET, true)
        glass.pressEnabled = true
        (child.parent as? android.view.ViewGroup)?.removeView(child)
        glass.addView(child, LinearLayout.LayoutParams(-1, -1))
        return glass
    }

    // A glass container that can host rows directly (used by Ui.section).
    fun panel(c: Context, dark: Boolean, radiusDp: Int): LiquidGlassView {
        val dens = c.resources.displayMetrics.density
        return newGlass(c, dark, radiusDp * dens, MODE_DOTS, true)
    }

    fun glassPanel(c: Context, dark: Boolean, radiusDp: Int, insetDp: Int, child: View): FrameLayout =
        card(c, dark, radiusDp, insetDp, child)
}

class LiquidGlassView(c: Context) : LinearLayout(c) {
    var cornerRadius: Float = 44f * resources.displayMetrics.density
    var dark: Boolean = Ui.dark(c)
    var backdropMode: Float = GlassKit.MODE_DOTS
    var animate: Boolean = false
    var pressEnabled: Boolean = false

    private val dens = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val loc = IntArray(2)
    private var ags: RuntimeShader? = null
    private var shaderChecked = false
    private var shaderOk = false
    private val pressSpring = Spring(0f)
    private var pressTarget = 0f
    private var pressAmount = 0f

    private val driver = FrameDriver(this, 60) { dt -> tick(dt) }

    init {
        orientation = VERTICAL
        setWillNotDraw(false)
        clipToPadding = false
    }

    private fun ensureShader() {
        if (shaderChecked) return
        shaderChecked = true
        if (Build.VERSION.SDK_INT < 33) return
        if (Gfx.tier(context) != GfxTier.FULL) return
        if (!Gfx.agsl()) return
        try {
            ags = RuntimeShader(GlassShaderSource.GLASS)
            shaderOk = true
        } catch (e: Throwable) {
            ags = null
            shaderOk = false
        }
    }

    private fun radiusFor(w: Float, h: Float): Float {
        if (cornerRadius <= 0f) return 0f
        return min(cornerRadius, min(w, h) * 0.5f)
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) {
            super.onDraw(canvas)
            return
        }
        val r = radiusFor(w, h)
        GlassPainter.drawShadow(canvas, w, h, r, dens, pressAmount)
        ensureShader()
        if (shaderOk && ags != null) {
            drawAgs(canvas, w, h, r)
        } else {
            val c1 = VelvetColors.color1(context)
            val c2 = VelvetColors.color2(context)
            val ph = if (animate) VelvetClock.phase() else 0f
            GlassPainter.draw(canvas, w, h, r, dens, dark, backdropMode, c1, c2, ph, pressAmount, Gfx.tier(context) == GfxTier.LITE)
        }
        super.onDraw(canvas)
    }

    private fun drawAgs(canvas: Canvas, w: Float, h: Float, r: Float) {
        val s = ags ?: return
        try {
            getLocationInWindow(loc)
            val rv = rootView
            val sw = if (rv != null && rv.width > 0) rv.width.toFloat() else resources.displayMetrics.widthPixels.toFloat()
            val sh = if (rv != null && rv.height > 0) rv.height.toFloat() else resources.displayMetrics.heightPixels.toFloat()
            val c1 = VelvetColors.color1(context)
            val c2 = VelvetColors.color2(context)
            s.setFloatUniform("uSize", w, h)
            s.setFloatUniform("uOffset", loc[0].toFloat(), loc[1].toFloat())
            s.setFloatUniform("uScreen", sw, sh)
            s.setFloatUniform("uRadius", r)
            s.setFloatUniform("uPhase", VelvetClock.phase())
            s.setFloatUniform("uColA", Color.red(c1) / 255f, Color.green(c1) / 255f, Color.blue(c1) / 255f)
            s.setFloatUniform("uColB", Color.red(c2) / 255f, Color.green(c2) / 255f, Color.blue(c2) / 255f)
            s.setFloatUniform("uDark", if (dark) 1f else 0f)
            s.setFloatUniform("uPress", pressAmount.coerceIn(0f, 1.2f))
            s.setFloatUniform("uMode", backdropMode)
            s.setFloatUniform("uQuality", 1f)
            s.setFloatUniform("uDotStep", 22f * dens)
            s.setFloatUniform("uDotR", 1.25f * dens)
            paint.shader = s
            paint.alpha = 255
            canvas.drawRect(0f, 0f, w, h, paint)
            paint.shader = null
        } catch (e: Throwable) {
            // If the shader path fails at runtime, fall back silently to canvas glass.
            shaderOk = false
            ags = null
            invalidate()
        }
    }

    private fun tick(dt: Float) {
        var moving = false
        if (pressTarget != 0f || pressSpring.value != 0f || pressSpring.velocity != 0f) {
            val was = pressSpring.value
            pressSpring.step(pressTarget, if (pressTarget > 0f) Tuning.PRESS else Tuning.SMOOTH, dt)
            pressAmount = pressSpring.value
            if (was != pressAmount || pressTarget != 0f) {
                moving = true
                val sc = 1f - 0.014f * pressAmount.coerceIn(0f, 1.2f)
                scaleX = sc
                scaleY = sc
            }
        }
        if (animate) {
            invalidate()
            return
        }
        if (moving) {
            invalidate()
        } else {
            driver.stop()
        }
    }

    private fun startPress() {
        if (!pressEnabled) return
        pressTarget = 1f
        driver.start()
    }

    private fun endPress() {
        if (!pressEnabled) return
        pressTarget = 0f
        driver.start()
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (pressEnabled) {
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> startPress()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> endPress()
            }
        }
        return super.dispatchTouchEvent(ev)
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

// Canvas glass used by MEDIUM and LITE tiers. Still dimensional: soft liquid
// backdrop, adaptive tint, top sheen, inner bevel, rim light, chromatic
// fringe and press glow.
object GlassPainter {
    fun drawShadow(cv: Canvas, w: Float, h: Float, r: Float, dens: Float, press: Float) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val layers = 3
        for (i in 0 until layers) {
            val grow = (i + 1) * 2.4f * dens
            val a = (20 - i * 5).coerceAtLeast(4)
            p.color = Color.argb(a, 0, 0, 0)
            p.style = Paint.Style.FILL
            cv.drawRoundRect(-grow, -grow + 3f * dens, w + grow, h + grow + 3f * dens, r + grow, r + grow, p)
        }
    }

    fun draw(
        cv: Canvas, w: Float, h: Float, r: Float, dens: Float, dark: Boolean,
        mode: Float, col1: Int, col2: Int, phase: Float, press: Float, lite: Boolean
    ) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val path = Path().apply { addRoundRect(RectF(0f, 0f, w, h), r, r, Path.Direction.CW) }
        val save = cv.save()
        cv.clipPath(path)

        // 1. Backdrop seen through the glass.
        if (mode > 0.5f) {
            val base = LinearGradient(0f, 0f, w, h,
                intArrayOf(darkColor(col1), darkColor(col2)), null, Shader.TileMode.CLAMP)
            p.shader = base
            cv.drawRect(0f, 0f, w, h, p)
            val m = maxOf(w, h)
            for (i in 0 until 3) {
                val fi = i.toFloat()
                val cx = w * (0.5f + 0.34f * sin(phase + fi * 2.1f + 0.4f))
                val cy = h * (0.5f + 0.34f * cos(phase + fi * 1.7f))
                val rad = m * (0.62f + 0.08f * sin(phase + fi))
                val cc = if (i % 2 == 0) col1 else col2
                p.shader = RadialGradient(cx, cy, rad,
                    intArrayOf(withA(cc, 150), withA(cc, 0)), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
                cv.drawRect(0f, 0f, w, h, p)
            }
        } else {
            p.shader = null
            p.color = if (dark) Color.rgb(13, 13, 19) else Color.rgb(233, 234, 242)
            cv.drawRect(0f, 0f, w, h, p)
            val m = maxOf(w, h)
            for (i in 0 until 2) {
                val fi = i.toFloat()
                val cx = w * (0.5f + 0.30f * sin(phase * 0.5f + fi * 2.4f + 0.3f))
                val cy = h * (0.5f + 0.30f * cos(phase * 0.5f + fi * 1.9f))
                val rad = m * 0.70f
                val cc = if (i == 0) col1 else col2
                p.shader = RadialGradient(cx, cy, rad,
                    intArrayOf(withA(cc, if (dark) 130 else 110), withA(cc, 0)), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
                cv.drawRect(0f, 0f, w, h, p)
            }
            // Dot grid: refraction has texture to bend.
            p.shader = null
            val step = 22f * dens
            val rad = 1.25f * dens
            p.color = if (dark) Color.argb(70, 255, 255, 255) else Color.argb(55, 0, 0, 0)
            var y = step * 0.5f
            while (y < h) {
                var x = step * 0.5f
                while (x < w) {
                    cv.drawCircle(x, y, rad, p)
                    x += step
                }
                y += step
            }
        }
        p.shader = null

        // 2. Adaptive tint: follows what is behind the glass.
        val lum = (Gfx.luminance(col1) + Gfx.luminance(col2)) * 0.5f
        val bright = lum > 0.5f
        val tintAlpha = if (dark) (if (bright) 120 else 92) else (if (bright) 138 else 170)
        p.color = if (dark) Color.argb(tintAlpha, 12, 12, 18) else Color.argb(tintAlpha, 248, 249, 255)
        cv.drawRect(0f, 0f, w, h, p)

        // 3. Top sheen.
        p.shader = LinearGradient(0f, 0f, 0f, h * 0.72f,
            intArrayOf(Color.argb(if (dark) 58 else 130, 255, 255, 255), Color.argb(0, 255, 255, 255)),
            floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
        cv.drawRect(0f, 0f, w, h, p)
        p.shader = null

        // 4. Inner bevel light (top-left) and inner shadow (bottom-right).
        val band = 7f * dens
        p.shader = LinearGradient(0f, 0f, w, h,
            intArrayOf(Color.argb(110, 255, 255, 255), Color.argb(0, 255, 255, 255), Color.argb(70, 0, 0, 0)),
            floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        p.style = Paint.Style.STROKE
        p.strokeWidth = band
        cv.drawRoundRect(0f, 0f, w, h, r, r, p)
        p.strokeWidth = 1.2f * dens
        p.color = Color.argb(if (dark) 26 else 20, 0, 0, 0)
        cv.drawRoundRect(2.2f * dens, 2.2f * dens, w - 2.2f * dens, h - 2.2f * dens, r, r, p)

        // 5. Chromatic fringe just inside the rim (red left, blue right).
        if (!lite) {
            val inset = 2.4f * dens
            p.strokeWidth = 1.1f * dens
            p.shader = null
            p.color = Color.argb(46, 255, 70, 90)
            cv.save(); cv.translate(-0.8f * dens, 0f)
            cv.drawRoundRect(inset, inset, w - inset, h - inset, r, r, p)
            cv.restore()
            p.color = Color.argb(46, 80, 140, 255)
            cv.save(); cv.translate(0.8f * dens, 0f)
            cv.drawRoundRect(inset, inset, w - inset, h - inset, r, r, p)
            cv.restore()
        }

        // 6. Specular rim with directional gradient.
        p.style = Paint.Style.STROKE
        p.strokeWidth = 1.35f * dens
        val inset = 0.8f * dens
        p.shader = LinearGradient(0f, 0f, w, h,
            intArrayOf(Color.argb(if (dark) 190 else 235, 255, 255, 255),
                Color.argb(if (dark) 46 else 70, 255, 255, 255),
                Color.argb(if (dark) 96 else 140, 255, 255, 255)),
            floatArrayOf(0f, 0.52f, 1f), Shader.TileMode.CLAMP)
        cv.drawRoundRect(inset, inset, w - inset, h - inset, r, r, p)
        p.shader = null
        p.style = Paint.Style.FILL

        // 7. Press light.
        if (press > 0.01f) {
            p.color = Color.argb((26 * press).toInt().coerceIn(0, 255), 255, 255, 255)
            cv.drawRect(0f, 0f, w, h, p)
        }

        cv.restoreToCount(save)
    }

    private fun withA(c: Int, a: Int) = Color.argb(a, Color.red(c), Color.green(c), Color.blue(c))

    private fun darkColor(c: Int): Int {
        val f = 0.30f
        return Color.rgb((Color.red(c) * f).toInt(), (Color.green(c) * f).toInt(), (Color.blue(c) * f).toInt())
    }
}

// Layered glass background drawable for ordinary cards and buttons: adaptive
// tint, sheen, rim light and inner highlight, light and dark aware.
class GlassSurfaceDrawable(
    private val context: Context,
    private val radiusDp: Int,
    private val prominent: Boolean
) : Drawable() {
    private val dens = context.resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val rect = RectF()

    override fun draw(canvas: Canvas) {
        val b = bounds
        val w = b.width().toFloat()
        val h = b.height().toFloat()
        if (w <= 0f || h <= 0f) return
        val r = radiusDp * dens
        val dk = Ui.dark(context)
        val save = canvas.save()
        canvas.translate(b.left.toFloat(), b.top.toFloat())
        rect.set(0f, 0f, w, h)
        path.reset()
        path.addRoundRect(rect, r, r, Path.Direction.CW)
        canvas.clipPath(path)

        val a = when {
            dk && prominent -> 176
            dk -> 128
            prominent -> 218
            else -> 172
        }
        paint.shader = null
        paint.color = if (dk) Color.argb(a, 20, 20, 26) else Color.argb(a, 250, 250, 254)
        canvas.drawRect(0f, 0f, w, h, paint)

        paint.shader = LinearGradient(0f, 0f, 0f, h,
            intArrayOf(Color.argb(if (dk) 50 else 130, 255, 255, 255),
                Color.argb(0, 255, 255, 255),
                Color.argb(if (dk) 10 else 18, 255, 255, 255)),
            floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, h, paint)

        paint.style = Paint.Style.STROKE
        val inset = 0.8f * dens
        paint.strokeWidth = 1.15f * dens
        paint.shader = LinearGradient(0f, 0f, w, h,
            intArrayOf(Color.argb(if (dk) 170 else 225, 255, 255, 255),
                Color.argb(if (dk) 34 else 56, 255, 255, 255),
                Color.argb(if (dk) 86 else 130, 255, 255, 255)),
            floatArrayOf(0f, 0.52f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRoundRect(inset, inset, w - inset, h - inset, r, r, paint)
        paint.strokeWidth = 1f * dens
        paint.shader = LinearGradient(0f, 0f, w, 0f,
            intArrayOf(Color.argb(if (dk) 60 else 130, 255, 255, 255), Color.argb(0, 255, 255, 255)),
            null, Shader.TileMode.CLAMP)
        canvas.drawRoundRect(2.2f * dens, 2.2f * dens, w - 2.2f * dens, h - 2.2f * dens, r, r, paint)
        paint.style = Paint.Style.FILL
        paint.shader = null
        canvas.restoreToCount(save)
    }

    override fun setAlpha(alpha: Int) { paint.alpha = alpha }
    override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter }
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
