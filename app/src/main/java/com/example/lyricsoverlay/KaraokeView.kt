package com.example.lyricsoverlay

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.SpannableString
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.ForegroundColorSpan
import android.view.View
import android.view.animation.BounceInterpolator
import android.view.animation.OvershootInterpolator
import kotlin.math.max
import kotlin.math.min

class KaraokeView(context: Context) : View(context) {
    private var text = ""
    private var spanned: CharSequence = ""
    private var words: List<LyricsFetcher.SyncWord> = emptyList()
    private var offsets = IntArray(0)
    private var progress = 0f
    private var builtW = -1
    private var dimLayout: StaticLayout? = null
    private var brightLayout: StaticLayout? = null
    private var outlineLayout: StaticLayout? = null
    private val dimPaint = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val brightPaint = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val outlinePaint = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private var c1 = Color.WHITE
    private var c2 = Color.WHITE
    private var gradient = false
    private var baseSp = 30f
    private var tf: Typeface = Typeface.DEFAULT
    private var outline = false
    private var outlineCol = Color.BLACK
    private var outlineW = 2f
    private var shadow = false
    private var shadowCol = Color.BLACK
    private var shadowDp = 4f
    private var hlWord = ""
    private var hlCol = Color.YELLOW
    private var anim = 0
    private var reveal = 1f
    private var revealAnim: ValueAnimator? = null
    private var autoScale = true
    private val dens = resources.displayMetrics.density
    var maxTextWidth = 0
    var maxLines = 2
    private var maxHeightPx = 0

    private fun dpf(v: Float) = v * dens

    private fun applyPaints() {
        val px = baseSp * resources.displayMetrics.scaledDensity
        for (p in listOf(dimPaint, brightPaint, outlinePaint)) {
            p.typeface = tf
            p.textSize = px
        }
        outlinePaint.style = Paint.Style.STROKE
        outlinePaint.strokeWidth = dpf(outlineW)
        outlinePaint.strokeJoin = Paint.Join.ROUND
        outlinePaint.color = outlineCol
        val r = if (shadow) dpf(shadowDp) else 0f
        val off = dpf(shadowDp * 0.35f)
        dimPaint.setShadowLayer(r, 0f, off, shadowCol)
        brightPaint.setShadowLayer(r, 0f, off, shadowCol)
    }

    fun setStyle(sp: Float, typeface: Typeface, color1: Int, color2: Int, grad: Boolean) {
        baseSp = sp
        tf = typeface
        c1 = color1
        c2 = color2
        gradient = grad
        dimPaint.color = (color1 and 0xFFFFFF) or (90 shl 24)
        brightPaint.color = color1
        applyPaints()
        invalidateLayouts()
    }

    fun setEffects(outlineOn: Boolean, outlineColor: Int, outlineDp: Float, shadowOn: Boolean, shadowColor: Int, shadowStrength: Float) {
        outline = outlineOn
        outlineCol = outlineColor
        outlineW = outlineDp
        shadow = shadowOn
        shadowCol = shadowColor
        shadowDp = shadowStrength
        applyPaints()
        invalidateLayouts()
    }

    fun setHighlight(word: String, col: Int) {
        hlWord = word.trim()
        hlCol = col
        rebuildSpanned()
        invalidateLayouts()
    }

    fun setAnimMode(mode: Int) { anim = mode }

    fun setAutoScale(on: Boolean) {
        autoScale = on
        invalidateLayouts()
    }

    fun setLine(ws: List<LyricsFetcher.SyncWord>) {
        if (ws === words) return
        words = ws
        offsets = IntArray(ws.size)
        val sb = StringBuilder()
        ws.forEachIndexed { i, w ->
            if (i > 0) sb.append(' ')
            offsets[i] = sb.length
            sb.append(w.text)
        }
        text = sb.toString()
        rebuildSpanned()
        invalidateLayouts()
        enter()
    }

    fun setStatic(t: String) {
        if (words.isEmpty() && text == t) return
        words = emptyList()
        offsets = IntArray(0)
        text = t
        rebuildSpanned()
        invalidateLayouts()
        enter()
    }

    // x of the sung edge in view coordinates; -1 when no word is being sung.
    fun sweepX(): Float {
        val bl = brightLayout ?: return -1f
        if (words.isEmpty() || text.isEmpty() || progress >= 1e6f) return -1f
        val idx = progress.toInt().coerceIn(0, text.length)
        return bl.getPrimaryHorizontal(idx)
    }

    // Largest height the lyric may use. The text shrinks to fit inside it.
    fun setMaxHeight(px: Int) {
        maxHeightPx = px
        invalidateLayouts()
    }

    // Bottom of the line being sung, in view coordinates; -1 when no word is being sung.
    fun sweepBottomY(): Float {
        val bl = brightLayout ?: return -1f
        val dl = dimLayout ?: return -1f
        if (words.isEmpty() || text.isEmpty() || progress >= 1e6f) return -1f
        val idx = progress.toInt().coerceIn(0, text.length)
        val line = bl.getLineForOffset(idx)
        val oy = ((height - dl.height) / 2f).coerceAtLeast(0f)
        return oy + bl.getLineBottom(line)
    }

    fun setTime(t: Long) {
        val p = charAt(t)
        if (p != progress) {
            progress = p
            invalidate()
        }
    }

    private fun charAt(t: Long): Float {
        if (words.isEmpty()) return Float.MAX_VALUE
        var idx = -1
        for (i in words.indices) { if (words[i].start <= t) idx = i else break }
        if (idx < 0) return 0f
        val w = words[idx]
        val frac = if (t >= w.end) 1f
            else ((t - w.start).toFloat() / max(1L, w.end - w.start).toFloat()).coerceIn(0f, 1f)
        return offsets[idx] + frac * w.text.length
    }

    // Colours only the words you picked (comma separated). Nothing is chosen automatically.
    private fun rebuildSpanned() {
        val s = SpannableString(text)
        val picks = hlWord.split(',')
            .map { it.lowercase().filter { ch -> ch.isLetterOrDigit() || ch == '\'' } }
            .filter { it.isNotEmpty() }
            .toSet()
        if (picks.isNotEmpty()) {
            words.forEachIndexed { i, w ->
                val key = w.text.lowercase().filter { ch -> ch.isLetterOrDigit() || ch == '\'' }
                if (key in picks) {
                    s.setSpan(ForegroundColorSpan(hlCol), offsets[i], offsets[i] + w.text.length,
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            }
        }
        spanned = s
    }

    private fun invalidateLayouts() {
        builtW = -1
        requestLayout()
        invalidate()
    }

    // Entry animation whenever the line changes. anim = 0..9, see AnimationActivity.
    private fun enter() {
        animate().cancel()
        revealAnim?.cancel()
        reveal = if (anim == 3) 0f else 1f
        rotation = 0f; rotationX = 0f; translationX = 0f; translationY = 0f
        scaleX = 1f; scaleY = 1f; alpha = 1f
        val d = 420L
        when (anim) {
            1 -> { alpha = 0f; translationY = dpf(18f); animate().alpha(1f).translationY(0f).setDuration(d).start() }
            2 -> { alpha = 0f; scaleX = 0.8f; scaleY = 0.8f; animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(d).start() }
            3 -> {
                alpha = 1f
                revealAnim = ValueAnimator.ofFloat(0f, 1f).apply {
                    duration = 900
                    addUpdateListener { reveal = it.animatedValue as Float; invalidate() }
                    start()
                }
            }
            4 -> { alpha = 0f; translationX = -dpf(40f); animate().alpha(1f).translationX(0f).setDuration(d).start() }
            5 -> {
                alpha = 0f; translationY = -dpf(40f)
                animate().alpha(1f).translationY(0f).setDuration(d).setInterpolator(BounceInterpolator()).start()
            }
            6 -> { alpha = 0f; scaleX = 1.6f; scaleY = 1.6f; animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(d).start() }
            7 -> { alpha = 0f; rotationX = 90f; animate().alpha(1f).rotationX(0f).setDuration(d).start() }
            8 -> {
                alpha = 0f; rotation = -12f; translationX = dpf(30f)
                animate().alpha(1f).rotation(0f).translationX(0f).setDuration(d)
                    .setInterpolator(OvershootInterpolator(2f)).start()
            }
            9 -> {
                alpha = 0f; scaleX = 0.4f; scaleY = 0.4f
                animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(d)
                    .setInterpolator(OvershootInterpolator(2.5f)).start()
            }
            else -> { alpha = 0f; animate().alpha(1f).setDuration(d).start() }
        }
    }

    private fun layoutFor(p: TextPaint, w: Int): StaticLayout =
        StaticLayout.Builder.obtain(spanned, 0, spanned.length, p, w)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .build()

    private fun scalePaints(f: Float) {
        for (p in listOf(dimPaint, brightPaint, outlinePaint)) p.textSize = p.textSize * f
    }

    // Auto font size: shrink until the lyric fits in at most two lines.
    private fun build(w: Int) {
        if (w <= 0 || (w == builtW && dimLayout != null)) return
        builtW = w
        if (text.isEmpty()) {
            dimLayout = null
            brightLayout = null
            outlineLayout = null
            return
        }
        applyPaints()
        val minPx = 12f * resources.displayMetrics.scaledDensity
        var layout = layoutFor(dimPaint, w)
        var steps = 0
        while (autoScale && (layout.lineCount > maxLines || (maxHeightPx > 0 && layout.height > maxHeightPx))
            && dimPaint.textSize > minPx && steps < 25) {
            scalePaints(0.93f)
            layout = layoutFor(dimPaint, w)
            steps++
        }
        dimLayout = layout
        brightLayout = layoutFor(brightPaint, w)
        outlineLayout = if (outline) layoutFor(outlinePaint, w) else null
        brightPaint.shader = if (gradient && hlWord.isEmpty())
            LinearGradient(0f, 0f, w.toFloat(), 0f, c1, c2, Shader.TileMode.CLAMP) else null
    }

    override fun onMeasure(wSpec: Int, hSpec: Int) {
        val avail = MeasureSpec.getSize(wSpec)
        val cap = if (maxTextWidth > 0) min(avail, maxTextWidth) else avail
        var natural = cap
        if (text.isNotEmpty() && MeasureSpec.getMode(wSpec) != MeasureSpec.EXACTLY) {
            val probe = layoutFor(dimPaint, cap)
            var widest = 0f
            for (i in 0 until probe.lineCount) widest = max(widest, probe.getLineWidth(i))
            natural = min(cap, Math.ceil(widest.toDouble()).toInt())
        }
        val w = resolveSize(natural, wSpec)
        build(w)
        setMeasuredDimension(w, resolveSize(dimLayout?.height ?: 0, hSpec))
    }

    override fun onDraw(c: Canvas) {
        val dl = dimLayout ?: return
        val bl = brightLayout ?: return
        c.save()
        c.translate(0f, ((height - dl.height) / 2f).coerceAtLeast(0f))
        if (reveal < 1f) c.clipRect(0f, -1000f, width * reveal, 3000f)
        dl.draw(c)
        outlineLayout?.draw(c)
        val p = progress
        for (i in 0 until bl.lineCount) {
            val ls = bl.getLineStart(i)
            val le = bl.getLineEnd(i)
            val right = when {
                p >= le -> width.toFloat()
                p < ls -> 0f
                else -> {
                    val idx = p.toInt().coerceIn(ls, le)
                    val xa = bl.getPrimaryHorizontal(idx)
                    val xb = bl.getPrimaryHorizontal((idx + 1).coerceAtMost(le))
                    xa + (xb - xa) * (p - idx).coerceIn(0f, 1f)
                }
            }
            if (right <= 0f) continue
            c.save()
            c.clipRect(0f, bl.getLineTop(i).toFloat(), right, bl.getLineBottom(i).toFloat())
            bl.draw(c)
            c.restore()
        }
        c.restore()
    }
}
