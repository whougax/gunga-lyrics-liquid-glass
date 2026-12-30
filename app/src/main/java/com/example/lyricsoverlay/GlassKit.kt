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

    // The velvet page background when it is on screen in the same window.
    // Glass over it refracts the same animation at the exact same position,
    // so the background stays behind the glass instead of playing inside it.
    @Volatile var velvetHost: android.view.View? = null

    private fun newGlass(c: Context, dark: Boolean, radiusPx: Float, mode: Float, animate: Boolean): LiquidGlassView {
        return LiquidGlassView(c).apply {
            this.dark = dark
            this.cornerRadius = radiusPx
            this.backdropMode = mode
            this.animate = false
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

    // Apple toneMatrix (optics/color.ts): rows of (r, g, b, bias).
    fun toneMatrix(white: Float, black: Float, saturation: Float, veil: Float): FloatArray {
        val lw = floatArrayOf(0.2126f, 0.7152f, 0.0722f)
        val keep = 1f - veil
        val m = FloatArray(12)
        for (row in 0 until 3) {
            for (col in 0 until 3) {
                m[row * 4 + col] = keep * (lw[col] * (white - black - saturation) + if (row == col) saturation else 0f)
            }
            m[row * 4 + 3] = keep * black + veil
        }
        return m
    }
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
            val dens = resources.displayMetrics.density
            val pixel = 1f / dens
            val wCss = w / dens
            val hCss = h / dens
            val side = min(wCss, hCss)
            val large = ((side - 64f) / 96f).coerceIn(0f, 1f)
            val dk = dark
            s.setFloatUniform("uSize", w, h)
            s.setFloatUniform("uRadius", r / dens)
            s.setFloatUniform("uPixel", pixel)
            s.setFloatUniform("uPress", pressAmount.coerceIn(0f, 1.2f))
            // Apple regular-material recipe (optics/recipe.ts), side in dp.
            s.setFloatUniform("uInnerAmount", -min(side / 2f, 60f))
            s.setFloatUniform("uInnerHeight", min(side / 4f, 20f))
            s.setFloatUniform("uOuterAmount", maxOf(16f, side / 4f))
            s.setFloatUniform("uOuterHeight", maxOf(16f, side / 5f))
            s.setFloatUniform("uOuterOpacity", 0.6f)
            s.setFloatUniform("uMaxLuma", if (dk) maxOf(0.35f, 0.6f * (1f - large)) else 0.94f)
            val face = GlassKit.toneMatrix(
                if (dk) 1.125f else 1.03f,
                if (dk) 0.125f else 0.4f,
                if (dk) 1.3f else 1.2f,
                if (dk) 0f else 0.2f
            )
            s.setFloatUniform("uFace0", face[0], face[1], face[2], face[3])
            s.setFloatUniform("uFace1", face[4], face[5], face[6], face[7])
            s.setFloatUniform("uFace2", face[8], face[9], face[10], face[11])
            val small = pixel < 0.5f
            val rimH = if (small) 1.6f * pixel else pixel
            s.setFloatUniform("uRimAmount", 0.4f)
            s.setFloatUniform("uRimHeight", rimH)
            s.setFloatUniform("uRimOffset", -rimH)
            s.setFloatUniform("uRimBias", if (small) -0.3f else -0.25f)
            val rimSpread = if (dk) 5f * Math.PI.toFloat() / 12f else 106f * Math.PI.toFloat() / 180f
            s.setFloatUniform("uRimSpread", rimSpread)
            val hs = (80f * Math.PI.toFloat() / 180f) + (Math.PI.toFloat() / 2f - 80f * Math.PI.toFloat() / 180f) * ((side - 96f) / 96f).coerceIn(0f, 1f)
            s.setFloatUniform("uHighlight", 1f)
            s.setFloatUniform("uHighlightSpread", hs)
            s.setFloatUniform("uHighlightSaturation", 1.1765f)
            s.setFloatUniform("uHighlightGain", 0.9118f)
            s.setFloatUniform("uHighlightLift", 0.1471f)
            // Only sample the page's velvet backdrop when it is in this window.
            var ox = 0f; var oy = 0f; var sw = 1f; var sh = 1f; var velvet = 0f
            val host = GlassKit.velvetHost
            if (host != null && host.isAttachedToWindow && host.windowToken != null &&
                host.windowToken === windowToken && host.width > 0 && host.height > 0) {
                val a = IntArray(2)
                val b = IntArray(2)
                getLocationInWindow(a)
                host.getLocationInWindow(b)
                ox = (a[0] - b[0]).toFloat()
                oy = (a[1] - b[1]).toFloat()
                sw = host.width.toFloat()
                sh = host.height.toFloat()
                velvet = 1f
            }
            val c1 = VelvetColors.color1(context)
            val c2 = VelvetColors.color2(context)
            s.setFloatUniform("uOffset", ox, oy)
            s.setFloatUniform("uScreen", sw, sh)
            s.setFloatUniform("uPhase", if (velvet > 0.5f) VelvetClock.phase() else 0f)
            s.setFloatUniform("uColA", Color.red(c1) / 255f, Color.green(c1) / 255f, Color.blue(c1) / 255f)
            s.setFloatUniform("uColB", Color.red(c2) / 255f, Color.green(c2) / 255f, Color.blue(c2) / 255f)
            s.setFloatUniform("uVelvet", velvet)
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
        val overVelvet = animate && velvetReady()
        if (overVelvet) {
            invalidate()
            return
        }
        if (moving) {
            invalidate()
        } else {
            driver.stop()
        }
    }

    private fun velvetReady(): Boolean {
        val h = GlassKit.velvetHost ?: return false
        return h.isAttachedToWindow && h.windowToken != null && h.windowToken === windowToken && h.width > 0 && h.height > 0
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

        // Clear glass on Canvas tiers: no fill and no sheen. Only the rims draw,
        // so the live background behind stays fully visible (like the reference).
        p.shader = null

        // 1. Soft dark inner edge on the shadow side (bottom-right).
        val band = 3.5f * dens
        p.style = Paint.Style.STROKE
        p.strokeWidth = band
        p.shader = LinearGradient(w, h, 0f, 0f,
            intArrayOf(Color.argb(if (dark) 120 else 70, 0, 0, 0), Color.argb(0, 0, 0, 0)),
            floatArrayOf(0f, 0.6f), Shader.TileMode.CLAMP)
        cv.drawRoundRect(band * 0.5f, band * 0.5f, w - band * 0.5f, h - band * 0.5f, r, r, p)

        // 2. Chromatic fringe at the rim: warm top-left, cool bottom-right.
        if (!lite) {
            val inset = 1.6f * dens
            p.shader = null
            p.strokeWidth = 1.1f * dens
            p.color = Color.argb(72, 255, 150, 40)
            cv.drawRoundRect(inset, inset, w - inset, h - inset, r, r, p)
            p.color = Color.argb(72, 70, 130, 255)
            cv.save(); cv.translate(1.4f * dens, 1.4f * dens)
            cv.drawRoundRect(inset, inset, w - inset, h - inset, r, r, p)
            cv.restore()
        }

        // 2b. Water-drop depth and reflection (rims only, no fill).
        if (!lite) {
            val cInset = 3.2f * dens
            val cRad = (r - cInset).coerceAtLeast(0f)
            p.shader = LinearGradient(0f, 0f, w, h,
                intArrayOf(Color.argb(90, 255, 255, 255), Color.argb(0, 255, 255, 255), Color.argb(26, 0, 0, 0)),
                floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
            p.strokeWidth = 1.6f * dens
            cv.drawRoundRect(cInset, cInset, w - cInset, h - cInset, cRad, cRad, p)
            val glintR = 9f * dens
            val gx = r * 0.55f
            val gy = 5f * dens
            p.style = Paint.Style.FILL
            p.shader = RadialGradient(gx, gy, glintR,
                intArrayOf(Color.argb(120, 255, 255, 255), Color.argb(0, 255, 255, 255)),
                floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
            cv.drawCircle(gx, gy, glintR, p)
        }

        // 3. Bright specular rim with a directional gradient.
        p.style = Paint.Style.STROKE
        p.strokeWidth = 1.3f * dens
        val inset = 0.7f * dens
        p.shader = LinearGradient(0f, 0f, w, h,
            intArrayOf(Color.argb(if (dark) 230 else 245, 255, 255, 255),
                Color.argb(if (dark) 60 else 90, 255, 255, 255),
                Color.argb(if (dark) 150 else 190, 255, 255, 255)),
            floatArrayOf(0f, 0.52f, 1f), Shader.TileMode.CLAMP)
        cv.drawRoundRect(inset, inset, w - inset, h - inset, r, r, p)
        p.shader = null
        p.style = Paint.Style.FILL

        // 4. Press light.
        if (press > 0.01f) {
            p.color = Color.argb((24 * press).toInt().coerceIn(0, 255), 255, 255, 255)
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

        // Fully transparent body: no fill and no sheen, only the glass rims.
        paint.shader = null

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
        // Inner refraction arc and water-drop glint.
        paint.strokeWidth = 1.5f * dens
        paint.shader = LinearGradient(0f, 0f, w, h,
            intArrayOf(Color.argb(if (dk) 80 else 110, 255, 255, 255), Color.argb(0, 255, 255, 255), Color.argb(if (dk) 30 else 22, 0, 0, 0)),
            floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRoundRect(3.2f * dens, 3.2f * dens, w - 3.2f * dens, h - 3.2f * dens, (r - 3.2f * dens).coerceAtLeast(0f), (r - 3.2f * dens).coerceAtLeast(0f), paint)
        paint.style = Paint.Style.FILL
        val glintR = 8f * dens
        val gx = minOf(r * 0.55f, w * 0.4f)
        val gy = 5f * dens
        paint.shader = RadialGradient(gx, gy, glintR,
            intArrayOf(Color.argb(if (dk) 110 else 130, 255, 255, 255), Color.argb(0, 255, 255, 255)),
            floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
        canvas.drawCircle(gx, gy, glintR, paint)
        paint.style = Paint.Style.FILL
        paint.shader = null
        canvas.restoreToCount(save)
    }

    override fun setAlpha(alpha: Int) { paint.alpha = alpha }
    override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter }
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
