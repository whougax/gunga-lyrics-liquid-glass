package com.example.lyricsoverlay

import android.app.Activity
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView

// Every theme. Each card has a live preview of its effect (or its glass), and the
// text colour and gradient colour for that theme. Tap the card to use the theme.
class ThemesActivity : Activity() {
    private fun d(v: Int) = Ui.dp(this, v)

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        Ui.applyWindow(this)
        val prefs = Style.prefs(this)
        val cur = Themes.index(this)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(d(20), d(60), d(20), d(40))
        }
        col.addView(Ui.topBar(this, "Themes") { finish() })
        col.addView(Ui.text(this, "Tap a theme to use it. Change its colours inside its card.", 14f, muted = true)
            .apply { setPadding(0, d(4), 0, d(8)) })
        col.addView(Ui.choice(this, "UI fill", "ui_fill", listOf("Solid", "Gradient"), 0))

        Themes.all.forEachIndexed { i, t ->
            val textCol = if (i == 0) Ui.fg(this) else prefs.getInt("tc_$i", t.lyric)
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = Ui.card(this@ThemesActivity)
                setPadding(d(16), d(14), d(16), d(14))
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = d(12) }
                Ui.press(this)
                setOnClickListener {
                    prefs.edit().putInt("theme", i).apply()
                    finish()
                }
            }
            val header = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val label = Ui.text(this, (if (i == cur) "\u25CF  " else "") + t.name, 18f, bold = true)
            if (i > 0) label.setTextColor(textCol)
            header.addView(label, LinearLayout.LayoutParams(0, -2, 1f))
            header.addView(swatches(t, i))
            card.addView(header)

            if (t.particle != "none") card.addView(effectPreview(t, textCol))
            else if (t.glass) card.addView(glassPreview(textCol))

            if (i > 0) {
                card.addView(Ui.colorRow(this, "Text colour", "tc_$i", t.lyric) { recreate() })
                card.addView(Ui.colorRow(this, "Gradient colour", "tc2_$i", t.lyric2) { recreate() })
            }
            col.addView(card)
        }

        setContentView(ScrollView(this).apply {
            background = Ui.pageBg(this@ThemesActivity)
            addView(col)
        })
    }

    private fun swatches(t: Theme, i: Int): LinearLayout {
        val cols = if (i == 0) listOf(Ui.bg(this), Ui.surface(this), Ui.fg(this))
            else listOf(t.bg, t.surface, t.lyric)
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            cols.forEach { addView(dot(it)) }
        }
    }

    // The theme's real effect, running on a sample line. Particles fall from the text.
    private fun effectPreview(t: Theme, textCol: Int): FrameLayout {
        val box = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                cornerRadius = d(14).toFloat()
                setColor(t.bg)
            }
            clipToOutline = true
            layoutParams = LinearLayout.LayoutParams(-1, d(120)).apply { topMargin = d(12) }
        }
        val label = Ui.text(this, "Every word", 20f, bold = true).apply {
            setTextColor(textCol)
            gravity = Gravity.CENTER
        }
        box.addView(label, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
        val fx = ParticleView(this, t.particle, t.pColor).apply { ambient = true }
        box.addView(fx, FrameLayout.LayoutParams(-1, -1))
        fx.post {
            fx.sweepX = fx.width / 2f
            fx.sweepY = fx.height * 0.35f
            fx.burst(0)
        }
        return box
    }

    // The liquid glass theme's sample: the shared glass, with real refraction on Android 13+.
    private fun glassPreview(textCol: Int): FrameLayout {
        val label = Ui.text(this, "Every word", 20f, bold = true).apply {
            setTextColor(textCol)
            gravity = Gravity.CENTER
        }
        val box = GlassKit.card(this, Ui.dark(this), 18, 14, label)
        box.layoutParams = LinearLayout.LayoutParams(-1, d(120)).apply { topMargin = d(12) }
        return box
    }

    private fun dot(col: Int) = View(this).apply {
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(col)
        }
        layoutParams = LinearLayout.LayoutParams(d(18), d(18)).apply { leftMargin = d(5) }
    }
}
