package com.example.lyricsoverlay

import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class AnimationActivity : Activity() {
    private val names = listOf(
        "Fade", "Rise", "Pop", "Typewriter", "Slide",
        "Bounce drop", "Zoom in", "Flip", "Swing", "Spring pop"
    )
    private val handler = Handler(Looper.getMainLooper())
    private val previews = mutableListOf<KaraokeView>()
    private val labels = mutableListOf<TextView>()
    private fun d(v: Int) = Ui.dp(this, v)

    private val loop = object : Runnable {
        override fun run() {
            previews.forEach { k ->
                k.setLine(sample())
                k.setTime(5000L)
            }
            handler.postDelayed(this, 1800)
        }
    }

    private fun sample() = listOf(
        LyricsFetcher.SyncWord(0, 400, "Every"),
        LyricsFetcher.SyncWord(400, 800, "word"),
        LyricsFetcher.SyncWord(800, 1200, "counts")
    )

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        Ui.applyWindow(this)
        val st = Style.load(this)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(d(20), d(60), d(20), d(40))
        }
        col.addView(Ui.topBar(this, "Animation") { finish() })
        col.addView(Ui.text(this, "Tap one to use it. Each preview loops.", 14f, muted = true).apply {
            setPadding(0, d(4), 0, d(8))
        })
        names.forEachIndexed { i, name ->
            val label = Ui.text(this, name, 16f, bold = true)
            labels.add(label)
            val k = KaraokeView(this)
            k.setStyle(minOf(st.sp, 26f), st.typeface(this), st.textColor, st.textGrad, st.textMode == 1)
            k.setAnimMode(i)
            previews.add(k)
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = Ui.card(this@AnimationActivity)
                setPadding(d(16), d(14), d(16), d(14))
                addView(label)
                addView(k, LinearLayout.LayoutParams(-1, -2).apply { topMargin = d(8) })
                Ui.press(this)
                setOnClickListener {
                    Style.prefs(this@AnimationActivity).edit().putInt("anim", i).apply()
                    showSelected()
                }
            }
            col.addView(card, LinearLayout.LayoutParams(-1, -2).apply { topMargin = d(12) })
        }
        setContentView(ScrollView(this).apply {
            background = Ui.pageBg(this@AnimationActivity)
            addView(col)
        })
        showSelected()
    }

    private fun showSelected() {
        val cur = Style.prefs(this).getInt("anim", 0)
        labels.forEachIndexed { i, l -> l.text = if (i == cur) "\u25CF  ${names[i]}" else names[i] }
    }

    override fun onResume() {
        super.onResume()
        handler.removeCallbacks(loop)
        handler.post(loop)
    }

    override fun onPause() {
        handler.removeCallbacks(loop)
        super.onPause()
    }
}
