package com.example.lyricsoverlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.view.View
import android.widget.FrameLayout
import android.widget.FrameLayout.LayoutParams
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.cos
import kotlin.math.sin

object VelvetColors {
    val DEFAULT_1 = 0xFF8B1028.toInt()
    val DEFAULT_2 = 0xFF123D2B.toInt()
    fun color1(c: Context): Int = Style.prefs(c).getInt("velvet1", DEFAULT_1)
    fun color2(c: Context): Int = Style.prefs(c).getInt("velvet2", DEFAULT_2)
}

/**
 * Cinematic dual-tone liquid-velvet background.
 *
 * GPU path: procedural GLSL ES 2.0 fragment shader on a GLSurfaceView, which
 * runs on every Android phone (including Android 12 devices such as the
 * Galaxy F22 with a Mali-G52 GPU). The motion is driven by a periodic phase,
 * so it loops forever without any visible reset.
 *
 * Colors: two independent colors blend through the folds. Changing either
 * color smooths to the new value frame-rate independently and never restarts
 * the animation.
 */
class LiquidVelvetBackground(c: Context) : FrameLayout(c) {
    private val tier = Gfx.tier(c)

    @Volatile var target1: Int = VelvetColors.DEFAULT_1
    @Volatile var target2: Int = VelvetColors.DEFAULT_2
    @Volatile var cur1: Int = VelvetColors.DEFAULT_1
    @Volatile var cur2: Int = VelvetColors.DEFAULT_2

    private var glView: GLSurfaceView? = null
    private var renderer: VelvetRenderer? = null
    private var canvasView: VelvetCanvasView? = null
    private var failed = false

    var color1: Int
        get() = target1
        set(v) {
            target1 = v
            if (!driver.isRunning) cur1 = v
            invalidate()
        }

    var color2: Int
        get() = target2
        set(v) {
            target2 = v
            if (!driver.isRunning) cur2 = v
            invalidate()
        }

    private val driver = FrameDriver(this) { dt -> onTick(dt) }

    init {
        if (tier != GfxTier.LITE) attachGl() else attachCanvas()
    }

    private fun attachGl() {
        try {
            val gv = GLSurfaceView(context)
            gv.setEGLContextClientVersion(2)
            gv.preserveEGLContextOnPause = true
            val r = VelvetRenderer(this, if (tier == GfxTier.FULL) 1f else 0f)
            gv.setRenderer(r)
            gv.renderMode = GLSurfaceView.RENDERMODE_WHEN_DIRTY
            addView(gv, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            glView = gv
            renderer = r
        } catch (e: Throwable) {
            attachCanvas()
        }
    }

    private fun attachCanvas() {
        val cv = VelvetCanvasView(context, this)
        addView(cv, 0, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        canvasView = cv
    }

    internal fun onGlFailed() {
        post {
            if (failed || !isAttachedToWindow) return@post
            failed = true
            try {
                val gv = glView
                glView = null
                renderer = null
                if (gv != null) {
                    try { gv.onPause() } catch (e: Throwable) { }
                    removeView(gv)
                }
                if (canvasView == null) attachCanvas()
            } catch (e: Throwable) { }
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val gv = glView ?: return
        if (w <= 0 || h <= 0) return
        val scale = when (tier) {
            GfxTier.FULL -> 0.78f
            GfxTier.MEDIUM -> 0.60f
            GfxTier.LITE -> 0.5f
        }
        try {
            gv.holder.setFixedSize((w * scale).toInt().coerceAtLeast(64), (h * scale).toInt().coerceAtLeast(64))
        } catch (e: Throwable) { }
    }

    private fun onTick(dt: Float) {
        val k = Gfx.follow(0.09f, dt)
        cur1 = Gfx.lerpColor(cur1, target1, k)
        cur2 = Gfx.lerpColor(cur2, target2, k)
        if (cur1 == target1) cur1 = target1
        if (cur2 == target2) cur2 = target2
        canvasView?.invalidate()
        glView?.requestRender()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        driver.attach()
        try { glView?.onResume() } catch (e: Throwable) { }
    }

    override fun onDetachedFromWindow() {
        driver.detach()
        try { glView?.onPause() } catch (e: Throwable) { }
        super.onDetachedFromWindow()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        driver.visibleChanged(visibility == View.VISIBLE)
        try {
            if (visibility == View.VISIBLE) glView?.onResume() else glView?.onPause()
        } catch (e: Throwable) { }
    }

    private class VelvetRenderer(
        private val host: LiquidVelvetBackground,
        private val quality: Float
    ) : GLSurfaceView.Renderer {
        @Volatile private var ok = false
        @Volatile private var reportedFail = false
        private var program = 0
        private var aPos = -1
        private var uRes = -1
        private var uPhase = -1
        private var uColA = -1
        private var uColB = -1
        private var uQuality = -1
        private val quad = floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)
        private var buffer: java.nio.FloatBuffer? = null
        private var w = 1
        private var h = 1

        private fun compile(type: Int, src: String): Int {
            val s = GLES20.glCreateShader(type)
            if (s == 0) return 0
            GLES20.glShaderSource(s, src)
            GLES20.glCompileShader(s)
            val status = IntArray(1)
            GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, status, 0)
            if (status[0] == 0) {
                GLES20.glDeleteShader(s)
                return 0
            }
            return s
        }

        override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
            try {
                GLES20.glDisable(GLES20.GL_DEPTH_TEST)
                GLES20.glDisable(GLES20.GL_BLEND)
                val vs = compile(GLES20.GL_VERTEX_SHADER, VelvetShader.VERT)
                val fs = compile(GLES20.GL_FRAGMENT_SHADER, VelvetShader.FRAG)
                if (vs == 0 || fs == 0) { failOnce(); return }
                val p = GLES20.glCreateProgram()
                if (p == 0) { failOnce(); return }
                GLES20.glAttachShader(p, vs)
                GLES20.glAttachShader(p, fs)
                GLES20.glLinkProgram(p)
                val link = IntArray(1)
                GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, link, 0)
                GLES20.glDeleteShader(vs)
                GLES20.glDeleteShader(fs)
                if (link[0] == 0) {
                    GLES20.glDeleteProgram(p)
                    failOnce()
                    return
                }
                program = p
                aPos = GLES20.glGetAttribLocation(program, "aPos")
                uRes = GLES20.glGetUniformLocation(program, "uRes")
                uPhase = GLES20.glGetUniformLocation(program, "uPhase")
                uColA = GLES20.glGetUniformLocation(program, "uColA")
                uColB = GLES20.glGetUniformLocation(program, "uColB")
                uQuality = GLES20.glGetUniformLocation(program, "uQuality")
                val bb = ByteBuffer.allocateDirect(quad.size * 4).order(ByteOrder.nativeOrder())
                val fb = bb.asFloatBuffer()
                fb.put(quad)
                fb.position(0)
                buffer = fb
                ok = true
            } catch (e: Throwable) {
                failOnce()
            }
        }

        private fun failOnce() {
            ok = false
            if (!reportedFail) {
                reportedFail = true
                host.onGlFailed()
            }
        }

        override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
            w = width.coerceAtLeast(1)
            h = height.coerceAtLeast(1)
            try { GLES20.glViewport(0, 0, w, h) } catch (e: Throwable) { }
        }

        override fun onDrawFrame(gl: GL10?) {
            if (!ok || program == 0) return
            try {
                val c1 = host.cur1
                val c2 = host.cur2
                GLES20.glUseProgram(program)
                GLES20.glUniform2f(uRes, w.toFloat(), h.toFloat())
                GLES20.glUniform1f(uPhase, VelvetClock.phase())
                GLES20.glUniform3f(uColA, Color.red(c1) / 255f, Color.green(c1) / 255f, Color.blue(c1) / 255f)
                GLES20.glUniform3f(uColB, Color.red(c2) / 255f, Color.green(c2) / 255f, Color.blue(c2) / 255f)
                GLES20.glUniform1f(uQuality, quality)
                val fb = buffer
                if (fb != null && aPos >= 0) {
                    fb.position(0)
                    GLES20.glEnableVertexAttribArray(aPos)
                    GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 0, fb)
                    GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
                    GLES20.glDisableVertexAttribArray(aPos)
                }
            } catch (e: Throwable) {
                failOnce()
            }
        }
    }

    // Software fallback for very weak devices (LITE tier) or if GL fails.
    private class VelvetCanvasView(c: Context, private val host: LiquidVelvetBackground) : View(c) {
        private val dens = resources.displayMetrics.density
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val grainPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val sparklePaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val colA = FloatArray(3)
        private val colB = FloatArray(3)

        override fun onDraw(cv: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return
            val ph = VelvetClock.phase()
            cv.drawColor(Color.rgb(7, 7, 11))
            val c1 = host.cur1
            val c2 = host.cur2
            colA[0] = Color.red(c1) / 255f; colA[1] = Color.green(c1) / 255f; colA[2] = Color.blue(c1) / 255f
            colB[0] = Color.red(c2) / 255f; colB[1] = Color.green(c2) / 255f; colB[2] = Color.blue(c2) / 255f
            val m = maxOf(w, h)
            val layers = 6
            for (i in 0 until layers) {
                val fi = i.toFloat()
                val f = (i % 2).toFloat()
                val cx = (0.5f + 0.22f * sin(ph + fi * 1.3f)) * w
                val cy = (0.5f + 0.22f * cos(2f * ph + fi * 1.1f)) * h
                val r = (0.34f + 0.10f * sin(ph + fi)) * m
                val r0 = (colA[0] + (colB[0] - colA[0]) * f)
                val g0 = (colA[1] + (colB[1] - colA[1]) * f)
                val b0 = (colA[2] + (colB[2] - colA[2]) * f)
                val a = (90 + 40 * sin(2f * ph + fi * 0.7f)).toInt().coerceIn(40, 150)
                paint.shader = RadialGradient(cx, cy, r,
                    intArrayOf(Color.argb(a, (r0 * 255).toInt().coerceIn(0, 255), (g0 * 255).toInt().coerceIn(0, 255), (b0 * 255).toInt().coerceIn(0, 255)), Color.TRANSPARENT),
                    floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
                cv.drawCircle(cx, cy, r, paint)
            }
            paint.shader = null
            // dark, low-contrast centre
            paint.shader = RadialGradient(w * 0.5f, h * 0.48f, m * 0.55f,
                intArrayOf(Color.argb(190, 6, 6, 10), Color.argb(0, 0, 0, 0)), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
            cv.drawRect(0f, 0f, w, h, paint)
            paint.shader = null
            // caustic folds
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 1.4f * dens
            for (i in 0 until 4) {
                val fi = i.toFloat()
                val r = (0.26f + 0.12f * sin(ph + fi)) * m
                val ox = (0.5f + 0.24f * sin(2f * ph + fi * 2f)) * w
                val oy = (0.5f + 0.22f * cos(ph + fi * 1.7f)) * h
                paint.color = Color.argb(26, 255, 240, 235)
                cv.drawCircle(ox, oy, r, paint)
            }
            paint.style = Paint.Style.FILL
            // film grain
            grainPaint.color = Color.argb(16, 255, 255, 255)
            val count = ((w * h) / 16000f).toInt().coerceIn(30, 220)
            for (i in 0 until count) {
                val gx = ((i * 97 + (ph * 130).toInt()) % w.toInt().coerceAtLeast(1)).toFloat()
                val gy = ((i * 131 + (ph * 71).toInt()) % h.toInt().coerceAtLeast(1)).toFloat()
                cv.drawCircle(gx, gy, 0.6f * dens, grainPaint)
            }
            // sparse white sparkles
            sparklePaint.color = Color.WHITE
            val sc = 30
            for (i in 0 until sc) {
                val rnd = ((i * 9301 + 49297) % 233280) / 233280f
                if (rnd < 0.75f) continue
                val rate = 1 + (i % 5)
                val tw = (sin(ph * rate + rnd * 62.8f) * 0.5f + 0.5f)
                val bright = Math.pow(tw.toDouble(), 14.0).toFloat()
                if (bright < 0.05f) continue
                val sx = (((i * 193) % 1000) / 1000f + 0.1f * sin(ph + i)) * w
                val sy = (((i * 271) % 1000) / 1000f + 0.1f * cos(ph + i * 2)) * h
                sparklePaint.alpha = (bright * 230f).toInt().coerceIn(0, 255)
                cv.drawCircle(sx, sy, (1.1f + bright) * dens, sparklePaint)
            }
        }
    }
}
