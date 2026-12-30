package com.example.lyricsoverlay

import android.app.AlertDialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.MotionEvent
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

// Spectrum square: hue across, saturation down (white at the bottom). Drag to pick.
class Spectrum(c: Context, private val onPick: (Float, Float) -> Unit) : View(c) {
    var hue = 0f
    var sat = 1f
    private val dens = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ringDark = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 2f * dens; color = Color.BLACK
    }
    private val ringLight = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 2f * dens; color = Color.WHITE
    }

    override fun onDraw(cv: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val hues = IntArray(7) { Color.HSVToColor(floatArrayOf(it * 60f, 1f, 1f)) }
        paint.shader = LinearGradient(0f, 0f, w, 0f, hues, null, Shader.TileMode.CLAMP)
        cv.drawRect(0f, 0f, w, h, paint)
        paint.shader = LinearGradient(0f, 0f, 0f, h, Color.TRANSPARENT, Color.WHITE, Shader.TileMode.CLAMP)
        cv.drawRect(0f, 0f, w, h, paint)
        val x = hue / 360f * w
        val y = (1f - sat) * h
        cv.drawCircle(x, y, 8f * dens, ringDark)
        cv.drawCircle(x, y, 6f * dens, ringLight)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.action == MotionEvent.ACTION_DOWN || e.action == MotionEvent.ACTION_MOVE) {
            hue = (e.x / width * 360f).coerceIn(0f, 359.9f)
            sat = (1f - e.y / height).coerceIn(0f, 1f)
            onPick(hue, sat)
            invalidate()
        }
        return true
    }
}

// A horizontal bar with a round thumb. The paint function draws the bar itself.
class Bar(
    c: Context,
    private val paintBar: (Canvas, Float, Float) -> Unit,
    private val onPick: (Float) -> Unit
) : View(c) {
    var pos = 0f
    private val dens = resources.displayMetrics.density
    private val thumb = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 2f * dens; color = Color.BLACK
    }

    override fun onDraw(cv: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        paintBar(cv, w, h)
        val r = 9f * dens
        val x = (pos * w).coerceIn(r, w - r)
        cv.drawCircle(x, h / 2f, r, thumb)
        cv.drawCircle(x, h / 2f, r, edge)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.action == MotionEvent.ACTION_DOWN || e.action == MotionEvent.ACTION_MOVE) {
            pos = (e.x / width).coerceIn(0f, 1f)
            onPick(pos)
            invalidate()
        }
        return true
    }
}

private fun EditText.onType(f: (String) -> Unit) = addTextChangedListener(object : TextWatcher {
    override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
    override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) { f(s?.toString() ?: "") }
    override fun afterTextChanged(s: Editable?) {}
})

object ColorPicker {
    // Opens the picker. onPicked gets the chosen colour, including its opacity.
    fun show(c: Context, title: String, initial: Int, onPicked: (Int) -> Unit) {
        val dens = c.resources.displayMetrics.density
        fun dp(v: Int) = (v * dens).toInt()

        val hsv = FloatArray(3)
        Color.colorToHSV(initial, hsv)
        var hue = hsv[0]
        var sat = hsv[1]
        var value = hsv[2]
        var alpha = Color.alpha(initial)
        var busy = false
        var refreshFn: () -> Unit = {}

        fun opaque(): Int = Color.HSVToColor(floatArrayOf(hue, sat, value))
        fun current(): Int = (alpha shl 24) or (opaque() and 0xFFFFFF)
        fun setFromColor(col: Int) {
            Color.colorToHSV(col, hsv)
            hue = hsv[0]; sat = hsv[1]; value = hsv[2]
            alpha = Color.alpha(col)
            refreshFn()
        }

        val spectrum = Spectrum(c) { h, s ->
            hue = h; sat = s; value = 1f
            refreshFn()
        }
        val preview = View(c).apply {
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(220))
        }
        val hueBar = Bar(c, { cv, w, h ->
            val p = android.graphics.Paint()
            val cols = IntArray(7) { Color.HSVToColor(floatArrayOf(it * 60f, 1f, 1f)) }
            p.shader = LinearGradient(0f, 0f, w, 0f, cols, null, Shader.TileMode.CLAMP)
            cv.drawRect(0f, 0f, w, h, p)
        }, { p ->
            hue = p * 359.9f
            refreshFn()
        })
        val alphaBar = Bar(c, { cv, w, h ->
            val cell = 8f * dens
            val box = android.graphics.Paint()
            var y = 0f
            var row = 0
            while (y < h) {
                var x = 0f
                var col = 0
                while (x < w) {
                    box.color = if ((row + col) % 2 == 0) Color.WHITE else Color.rgb(200, 200, 205)
                    cv.drawRect(x, y, x + cell, y + cell, box)
                    x += cell
                    col++
                }
                y += cell
                row++
            }
            val p = android.graphics.Paint()
            p.shader = LinearGradient(0f, 0f, w, 0f, Color.TRANSPARENT, opaque(), Shader.TileMode.CLAMP)
            cv.drawRect(0f, 0f, w, h, p)
        }, { p ->
            alpha = (p * 255f).toInt()
            refreshFn()
        })

        val hexEt = EditText(c).apply { inputType = InputType.TYPE_CLASS_TEXT; setSingleLine(true) }
        val rEt = EditText(c).apply { inputType = InputType.TYPE_CLASS_NUMBER; setSingleLine(true) }
        val gEt = EditText(c).apply { inputType = InputType.TYPE_CLASS_NUMBER; setSingleLine(true) }
        val bEt = EditText(c).apply { inputType = InputType.TYPE_CLASS_NUMBER; setSingleLine(true) }
        val aEt = EditText(c).apply { inputType = InputType.TYPE_CLASS_NUMBER; setSingleLine(true) }

        refreshFn = {
            if (!busy) {
                busy = true
                val col = current()
                preview.background = GradientDrawable().apply {
                    cornerRadius = dp(10).toFloat()
                    setColor(col)
                }
                spectrum.hue = hue
                spectrum.sat = sat
                spectrum.invalidate()
                hueBar.pos = hue / 360f
                hueBar.invalidate()
                alphaBar.pos = alpha / 255f
                alphaBar.invalidate()
                if (!hexEt.hasFocus()) hexEt.setText(String.format("#%08X", col))
                if (!rEt.hasFocus()) rEt.setText(Color.red(col).toString())
                if (!gEt.hasFocus()) gEt.setText(Color.green(col).toString())
                if (!bEt.hasFocus()) bEt.setText(Color.blue(col).toString())
                if (!aEt.hasFocus()) aEt.setText((alpha * 100 / 255).toString())
                busy = false
            }
        }

        hexEt.onType { s ->
            if (!busy) {
                val t = s.trim().removePrefix("#")
                val v = t.toLongOrNull(16)
                if (v != null && t.length == 8) setFromColor(v.toInt())
                else if (v != null && t.length == 6) setFromColor((0xFF000000L or v).toInt())
            }
        }
        val rgbWatch: (String) -> Unit = {
            if (!busy) {
                val r = rEt.text.toString().toIntOrNull()?.coerceIn(0, 255)
                val g = gEt.text.toString().toIntOrNull()?.coerceIn(0, 255)
                val b = bEt.text.toString().toIntOrNull()?.coerceIn(0, 255)
                if (r != null && g != null && b != null) setFromColor((alpha shl 24) or (r shl 16) or (g shl 8) or b)
            }
        }
        rEt.onType(rgbWatch)
        gEt.onType(rgbWatch)
        bEt.onType(rgbWatch)
        aEt.onType { s ->
            if (!busy) {
                val pct = s.toIntOrNull()?.coerceIn(0, 100)
                if (pct != null) {
                    alpha = pct * 255 / 100
                    refreshFn()
                }
            }
        }

        fun row(label: String, edit: View): LinearLayout = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, dp(4))
            addView(edit, LinearLayout.LayoutParams(dp(150), -2))
            addView(TextView(c).apply { text = label; textSize = 15f; setPadding(dp(12), 0, 0, 0) })
        }

        val top = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(spectrum, LinearLayout.LayoutParams(dp(260), dp(220)))
            addView(preview, LinearLayout.LayoutParams(dp(44), dp(220)).apply { leftMargin = dp(12) })
        }
        val body = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(10), dp(18), dp(8))
            addView(top)
            addView(hueBar, LinearLayout.LayoutParams(dp(300), dp(22)).apply { topMargin = dp(16) })
            addView(alphaBar, LinearLayout.LayoutParams(dp(300), dp(22)).apply { topMargin = dp(12) })
            addView(TextView(c).apply { text = "RGB"; textSize = 15f; setPadding(0, dp(14), 0, dp(6)) })
            addView(hexEt, LinearLayout.LayoutParams(dp(200), -2))
            addView(row("Red", rEt))
            addView(row("Green", gEt))
            addView(row("Blue", bEt))
            addView(row("Opacity %", aEt))
        }
        refreshFn()

        AlertDialog.Builder(c)
            .setTitle(title)
            .setView(ScrollView(c).apply { addView(body) })
            .setPositiveButton("Done") { _, _ -> onPicked(current()) }
            .setNegativeButton("Cancel", null)
            .show()
    }
}
