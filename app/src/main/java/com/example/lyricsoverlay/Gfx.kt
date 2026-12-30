package com.example.lyricsoverlay

import android.app.ActivityManager
import android.content.Context
import android.graphics.Color
import android.opengl.GLES20
import android.os.Build
import android.view.Choreographer
import android.view.View
import javax.microedition.khronos.egl.EGL10
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.egl.EGLContext
import javax.microedition.khronos.egl.EGLDisplay
import javax.microedition.khronos.egl.EGLSurface
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

// Rendering capability tiers. Chosen from real device limits, not just the
// Android version: API level, GPU string, OpenGL ES version, RAM class and a
// live AGSL (RuntimeShader) compile probe.
enum class GfxTier { FULL, MEDIUM, LITE }

object Gfx {
    @Volatile private var tierCache: GfxTier? = null
    @Volatile private var rendererCache: String = "unknown"
    @Volatile private var glesCache: Int = 2
    @Volatile private var agslCache: Boolean? = null
    @Volatile private var probeDone = false

    private data class Gpu(val renderer: String, val gles: Int, val ok: Boolean)

    @Synchronized
    private fun gpu(): Gpu {
        if (probeDone) return Gpu(rendererCache, glesCache, rendererCache != "unknown")
        probeDone = true
        var dpy: EGLDisplay? = null
        var ctx: EGLContext? = null
        var surf: EGLSurface? = null
        val egl = EGLContext.getEGL() as? EGL10
        try {
            if (egl != null) {
                dpy = egl.eglGetDisplay(EGL10.EGL_DEFAULT_DISPLAY)
                val ver = IntArray(2)
                if (egl.eglInitialize(dpy, ver)) {
                    val attribs = intArrayOf(
                        EGL10.EGL_RENDERABLE_TYPE, 4, // EGL_OPENGL_ES2_BIT
                        EGL10.EGL_SURFACE_TYPE, EGL10.EGL_PBUFFER_BIT,
                        EGL10.EGL_RED_SIZE, 8, EGL10.EGL_GREEN_SIZE, 8, EGL10.EGL_BLUE_SIZE, 8,
                        EGL10.EGL_NONE
                    )
                    val num = IntArray(1)
                    val cfg = arrayOfNulls<EGLConfig>(1)
                    val chosen = egl.eglChooseConfig(dpy, attribs, cfg, 1, num)
                    val config = cfg[0]
                    if (chosen && num[0] > 0 && config != null) {
                        val ctxAttribs = intArrayOf(0x3098, 2, EGL10.EGL_NONE)
                        ctx = egl.eglCreateContext(dpy, config, EGL10.EGL_NO_CONTEXT, ctxAttribs)
                        surf = egl.eglCreatePbufferSurface(dpy, config,
                            intArrayOf(EGL10.EGL_WIDTH, 1, EGL10.EGL_HEIGHT, 1, EGL10.EGL_NONE))
                        if (ctx != null && surf != null && egl.eglMakeCurrent(dpy, surf, surf, ctx)) {
                            val r = try { GLES20.glGetString(GLES20.GL_RENDERER) } catch (e: Throwable) { null }
                            val v = try { GLES20.glGetString(GLES20.GL_VERSION) } catch (e: Throwable) { null }
                            if (!r.isNullOrBlank()) {
                                rendererCache = r
                                glesCache = if (v != null && v.contains("OpenGL ES 3")) 3 else 2
                                return Gpu(rendererCache, glesCache, true)
                            }
                        }
                    }
                }
            }
        } catch (e: Throwable) {
            // Fall through to the conservative result.
        } finally {
            try {
                if (egl != null && dpy != null) {
                    egl.eglMakeCurrent(dpy, EGL10.EGL_NO_SURFACE, EGL10.EGL_NO_SURFACE, EGL10.EGL_NO_CONTEXT)
                    if (surf != null) egl.eglDestroySurface(dpy, surf)
                    if (ctx != null) egl.eglDestroyContext(dpy, ctx)
                    egl.eglTerminate(dpy)
                }
            } catch (e: Throwable) { }
        }
        rendererCache = "unknown"
        glesCache = 2
        return Gpu("unknown", 2, false)
    }

    private fun isWeakGpu(renderer: String): Boolean {
        val r = renderer.lowercase()
        val weak = listOf(
            "mali-4", "mali-400", "mali-t", "mali-g31", "mali-g51", "mali-g52",
            "adreno (tm) 4", "adreno (tm) 5", "adreno 4", "adreno 5",
            "powervr ge8", "powervr rogue ge", "tegra"
        )
        return weak.any { r.contains(it) }
    }

    // True when this phone can compile and run Android's AGSL RuntimeShader (API 33+).
    fun agsl(): Boolean {
        agslCache?.let { return it }
        val ok = try {
            if (Build.VERSION.SDK_INT >= 33) {
                android.graphics.RuntimeShader("half4 main(float2 p) { return half4(1.0, 0.0, 0.0, 1.0); }") != null
            } else false
        } catch (e: Throwable) { false }
        agslCache = ok
        return ok
    }

    @Synchronized
    fun detect(c: Context): GfxTier {
        tierCache?.let { return it }
        val app = c.applicationContext
        val am = app.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val lowRam = am?.isLowRamDevice ?: false
        val memClass = am?.memoryClass ?: 256
        val g = gpu()
        val weak = isWeakGpu(g.renderer) || !g.ok
        val sdk = Build.VERSION.SDK_INT
        val t = when {
            lowRam || memClass < 192 || g.gles < 2 -> GfxTier.LITE
            sdk >= 33 && agsl() && !weak && memClass >= 256 -> GfxTier.FULL
            else -> GfxTier.MEDIUM
        }
        tierCache = t
        return t
    }

    fun tier(c: Context): GfxTier = detect(c)

    fun canFullGlass(c: Context): Boolean = detect(c) == GfxTier.FULL

    fun capabilityLabel(c: Context): String = when (detect(c)) {
        GfxTier.FULL -> "full refraction (AGSL lens)"
        GfxTier.MEDIUM -> if (agsl()) "balanced refraction (AGSL, reduced)" else "frosted refraction (GPU blur path)"
        GfxTier.LITE -> "soft glass (lite path)"
    }

    fun summary(c: Context): String {
        val t = detect(c)
        val fps = targetFps(c)
        val hz = refreshRate(c).roundToInt()
        return "${t.name} \u00B7 ${rendererCache} \u00B7 ${hz} Hz \u00B7 ${fps} FPS target"
    }

    fun refreshRate(c: Context): Float {
        return try {
            val d = if (Build.VERSION.SDK_INT >= 30) c.display else null
            if (d != null) d.mode.refreshRate
            else {
                val wm = c.getSystemService(Context.WINDOW_SERVICE) as? android.view.WindowManager
                @Suppress("DEPRECATION")
                wm?.defaultDisplay?.refreshRate ?: 60f
            }
        } catch (e: Throwable) { 60f }
    }

    fun targetFps(c: Context): Int {
        val raw = if (PerfMode.enabled(c)) refreshRate(c) else 60f
        return raw.roundToInt().coerceIn(30, 144)
    }

    // Frame-rate independent smoothing share: covers `share` of the distance
    // in one 60th of a second, the same at any frame rate.
    fun follow(share: Float, dt: Float): Float = 1f - (1f - share.coerceIn(0f, 0.999f)).toDouble().pow(dt * 60.0).toFloat()

    fun lerpColor(a: Int, b: Int, t: Float): Int {
        val f = t.coerceIn(0f, 1f)
        return Color.rgb(
            (Color.red(a) + (Color.red(b) - Color.red(a)) * f).roundToInt().coerceIn(0, 255),
            (Color.green(a) + (Color.green(b) - Color.green(a)) * f).roundToInt().coerceIn(0, 255),
            (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * f).roundToInt().coerceIn(0, 255)
        )
    }

    fun luminance(c: Int): Float =
        (0.299f * Color.red(c) + 0.587f * Color.green(c) + 0.114f * Color.blue(c)) / 255f
}

private fun Double.pow(x: Double): Double = Math.pow(this, x)

// Spring tuning in the SwiftUI convention: response (seconds per cycle) and
// damping ratio (1 = no overshoot). Ported from rust-glass animation.rs.
data class Tuning(val response: Float, val damping: Float) {
    companion object {
        val SNAP = Tuning(0.22f, 1.0f)
        val SMOOTH = Tuning(0.38f, 0.86f)
        val PRESS = Tuning(0.36f, 0.62f)
        val BOUNCY = Tuning(0.48f, 0.68f)
        val TRAVEL = Tuning(0.30f, 0.82f)
        val FOLLOW = Tuning(0.13f, 0.90f)
    }
}

// Damped spring with the exact analytic step. Same result at 60, 90 or 120 Hz,
// stable for long frames, and stops once the remaining motion is invisible.
class Spring(value: Float = 0f) {
    var value: Float = value
    var velocity: Float = 0f
    var started: Boolean = true

    fun step(target: Float, tuning: Tuning, dt: Float): Boolean {
        if (!started) { set(target); return false }
        val x0 = value - target
        val v0 = velocity
        if (x0 == 0f && v0 == 0f) return false
        val d = dt.coerceIn(0f, 0.1f)
        val w = (2.0 * PI / tuning.response.coerceAtLeast(0.01f)).toFloat()
        val z = tuning.damping.coerceIn(0.05f, 1f)
        val x: Float
        val v: Float
        val reach: Float
        if (z > 0.999f) {
            val c = v0 + w * x0
            val e = exp(-w * d)
            x = (x0 + c * d) * e
            v = (v0 - w * c * d) * e
            reach = abs(x) + abs(v + w * x) / (2.7182818f * w)
        } else {
            val wd = w * sqrt(1f - z * z)
            val e = exp(-z * w * d)
            val s = sin(wd * d)
            val cs = cos(wd * d)
            val b = (v0 + z * w * x0) / wd
            x = e * (x0 * cs + b * s)
            v = e * (v0 * cs - (z * w * b + wd * x0) * s)
            reach = sqrt(x * x + ((v + z * w * x) / wd) * ((v + z * w * x) / wd))
        }
        value = target + x
        velocity = v
        if (reach < 0.002f) {
            value = target
            velocity = 0f
            return false
        }
        return true
    }

    fun set(v: Float) { value = v; velocity = 0f; started = true }
}

// Choreographer-driven frame loop that follows the display refresh rate, can
// be capped per view, and stops when the view is not attached or not visible.
class FrameDriver(
    private val view: View,
    private val maxFps: Int = 0,
    private val onFrame: (dt: Float) -> Unit
) : Choreographer.FrameCallback {
    private val choreographer = Choreographer.getInstance()
    private var running = false
    private var attached = false
    private var visible = true
    private var lastNanos = 0L
    private var lastDrawNanos = 0L

    val isRunning get() = running

    fun attach() { attached = true; sync() }
    fun detach() { attached = false; stop() }
    fun visibleChanged(v: Boolean) { if (visible != v) { visible = v; sync() } }

    fun start() {
        if (running) return
        running = true
        lastDrawNanos = 0L
        choreographer.postFrameCallback(this)
    }

    fun stop() {
        if (!running) return
        running = false
        choreographer.removeFrameCallback(this)
    }

    fun sync() {
        if (attached && visible && view.windowVisibility == View.VISIBLE) start() else stop()
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (!running) return
        if (!attached || !visible || !view.isShown) { running = false; return }
        val target = if (maxFps > 0) minOf(maxFps, Gfx.targetFps(view.context)) else Gfx.targetFps(view.context)
        val interval = 1_000_000_000L / target.coerceAtLeast(1)
        if (lastDrawNanos != 0L && frameTimeNanos - lastDrawNanos < interval - interval / 8) {
            choreographer.postFrameCallback(this)
            return
        }
        val dt = if (lastDrawNanos == 0L) 1f / 60f else ((frameTimeNanos - lastDrawNanos) / 1_000_000_000.0).toFloat().coerceIn(0.001f, 0.05f)
        lastDrawNanos = frameTimeNanos
        try { onFrame(dt) } catch (e: Throwable) { }
        if (running) choreographer.postFrameCallback(this)
    }
}
