package com.example.lyricsoverlay

import android.app.Activity
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

// Every card and text style with a preview on the plain background. Tap one to use it.
class StyleActivity : Activity() {
    private fun d(v: Int) = Ui.dp(this, v)
    private val sample = "Make me feel like I am breathing"

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        Ui.applyWindow(this)
        val prefs = Style.prefs(this)
        val st = Style.load(this)
        val cardCur = prefs.getInt("cardStyle", 0)
        val textCur = prefs.getInt("tm", 0)

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(d(20), d(60), d(20), d(40))
        }
        col.addView(Ui.topBar(this, "Style") { finish() })
        col.addView(Ui.text(this, "Tap one to use it.", 14f, muted = true).apply { setPadding(0, d(4), 0, 0) })
        col.addView(Ui.text(this, "Glass on this phone: " + Gfx.capabilityLabel(this), 13f, muted = true).apply { setPadding(0, d(6), 0, 0) })

        col.addView(header("Card styles"))
        listOf("Liquid glass", "Gradient", "Solid").forEachIndexed { i, name ->
            col.addView(option(name, cardCur == i) {
                prefs.edit().putInt("cardStyle", i).apply()
                recreate()
            }.apply { addView(cardPreview(i)) })
        }

        col.addView(header("Text styles"))
        listOf("Solid text", "Gradient text").forEachIndexed { i, name ->
            col.addView(option(name, textCur == i) {
                prefs.edit().putInt("tm", i).apply()
                recreate()
            }.apply { addView(textPreview(i == 1, st)) })
        }

        setContentView(ScrollView(this).apply {
            background = Ui.pageBg(this@StyleActivity)
            addView(col)
        })
    }

    private fun header(t: String) = Ui.text(this, t.uppercase(), 11f, muted = true).apply {
        letterSpacing = 0.12f
        setPadding(d(6), d(22), 0, 0)
    }

    private fun option(title: String, selected: Boolean, onTap: () -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = Ui.card(this@StyleActivity)
        setPadding(d(16), d(14), d(16), d(14))
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = d(12) }
        addView(Ui.text(this@StyleActivity, (if (selected) "\u25CF  " else "") + title, 16f, bold = true))
        Ui.press(this)
        setOnClickListener { onTap() }
    }

    // 0 = liquid glass (real refraction on Android 13+, blur on 12), 1 = gradient, 2 = solid.
    private fun cardPreview(kind: Int): FrameLayout {
        val dk = Ui.dark(this)
        val label = Ui.text(this, sample, 15f, bold = true).apply {
            setTextColor(if (dk) Color.WHITE else Color.rgb(20, 20, 22))
            gravity = Gravity.CENTER
        }
        val root = FrameLayout(this).apply {
            clipToOutline = true
            background = GradientDrawable().apply {
                cornerRadius = d(16).toFloat()
                setColor(if (dk) Color.rgb(14, 14, 18) else Color.rgb(232, 232, 238))
            }
            layoutParams = LinearLayout.LayoutParams(-1, d(110)).apply { topMargin = d(12) }
        }
        if (kind == 0) {
            root.addView(GlassKit.card(this, dk, 14, 12, label), FrameLayout.LayoutParams(-1, -1))
        } else {
            val panel = FrameLayout(this).apply {
                background = if (kind == 1) GradientDrawable(GradientDrawable.Orientation.TL_BR,
                    intArrayOf(Color.rgb(196, 110, 48), Color.rgb(60, 30, 16))).apply { cornerRadius = d(14).toFloat() }
                else GradientDrawable().apply {
                    cornerRadius = d(14).toFloat()
                    setColor(if (dk) Color.rgb(28, 28, 34) else Color.WHITE)
                }
            }
            panel.addView(label, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))
            root.addView(panel, FrameLayout.LayoutParams(-1, -1).apply { setMargins(d(12), d(12), d(12), d(12)) })
        }
        return root
    }

    private fun textPreview(gradient: Boolean, st: Style): FrameLayout {
        val root = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                cornerRadius = d(16).toFloat()
                setColor(if (Ui.dark(this@StyleActivity)) Color.rgb(14, 14, 18) else Color.rgb(232, 232, 238))
            }
            layoutParams = LinearLayout.LayoutParams(-1, d(90)).apply { topMargin = d(12) }
        }
        val label: TextView = if (gradient) gradientLabel(sample, st.textColor, st.textGrad)
            else Ui.text(this, sample, 22f, bold = true).apply { setTextColor(st.textColor) }
        label.gravity = Gravity.CENTER
        root.addView(label, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
        return root
    }

    private fun gradientLabel(t: String, c1: Int, c2: Int): TextView {
        val tv = Ui.text(this, t, 22f, bold = true)
        tv.addOnLayoutChangeListener { _, l, _, r, _, _, _, _, _ ->
            tv.paint.shader = LinearGradient(0f, 0f, (r - l).toFloat(), 0f, c1, c2, Shader.TileMode.CLAMP)
            tv.invalidate()
        }
        return tv
    }
}
