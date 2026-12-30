package com.example.lyricsoverlay

import android.app.Activity
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class HistoryActivity : Activity() {
    private fun d(v: Int) = Ui.dp(this, v)
    private var busy = false
    private var shownCount = -1

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        Ui.applyWindow(this)
        shownCount = LyricsCache.count(this)
        val arr = History.load(this)
        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.card(this@HistoryActivity)
            setPadding(d(14), d(4), d(16), d(4))
        }
        if (arr.length() == 0) {
            list.addView(Ui.text(this, "Nothing played yet", 15f, muted = true).apply { setPadding(0, d(14), 0, d(14)) })
        }
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val title = o.optString("t")
            val artist = o.optString("a")
            val dur = o.optInt("d")
            val saved = LyricsCache.has(this, artist, title)
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, d(10), 0, d(10))
            }
            row.addView(Ui.poster(this, artist, title, 46))
            row.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                addView(Ui.text(this@HistoryActivity, title, 16f, bold = true))
                addView(Ui.text(this@HistoryActivity,
                    "$artist  \u00B7  ${if (saved) "Saved offline" else "Not saved"}", 13f, muted = true))
            }, LinearLayout.LayoutParams(0, -2, 1f))
            if (!saved) {
                row.addView(pill("Save") { saveAll(listOf(Triple(artist, title, dur))) })
            }
            list.addView(row)
        }

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(d(20), d(60), d(20), d(40))
            addView(Ui.topBar(this@HistoryActivity, "History") { finish() })
            addView(Ui.text(this@HistoryActivity,
                "${LyricsCache.count(this@HistoryActivity)} songs saved offline", 14f, muted = true)
                .apply { setPadding(0, d(4), 0, d(8)) })
            addView(list, LinearLayout.LayoutParams(-1, -2).apply { topMargin = d(12) })
            addView(Ui.button(this@HistoryActivity, "Save all lyrics for offline") { saveAll(unsaved()) })
            addView(Ui.outlineButton(this@HistoryActivity, "Delete lyrics") {
                startActivity(Intent(this@HistoryActivity, LyricsManagerActivity::class.java)
                    .putExtra(LyricsManagerActivity.MODE, LyricsManagerActivity.MODE_HISTORY))
            })
            addView(Ui.outlineButton(this@HistoryActivity, "Downloaded songs' lyrics") {
                startActivity(Intent(this@HistoryActivity, LyricsManagerActivity::class.java)
                    .putExtra(LyricsManagerActivity.MODE, LyricsManagerActivity.MODE_DOWNLOADED))
            })
            addView(Ui.button(this@HistoryActivity, "Clear history") {
                History.clear(this@HistoryActivity)
                recreate()
            })
        }
        setContentView(ScrollView(this).apply {
            background = Ui.pageBg(this@HistoryActivity)
            addView(col)
        })
    }

    override fun onResume() {
        super.onResume()
        if (shownCount >= 0 && LyricsCache.count(this) != shownCount) recreate()
    }

    private fun pill(label: String, onClick: () -> Unit) = TextView(this).apply {
        text = label
        textSize = 13f
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(Ui.fg(this@HistoryActivity))
        background = Ui.card(this@HistoryActivity)
        setPadding(d(14), d(8), d(14), d(8))
        Ui.press(this)
        setOnClickListener { onClick() }
    }

    private fun unsaved(): List<Triple<String, String, Int>> {
        val arr = History.load(this)
        val out = mutableListOf<Triple<String, String, Int>>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val t = o.optString("t")
            val a = o.optString("a")
            if (!LyricsCache.has(this, a, t)) out.add(Triple(a, t, o.optInt("d")))
        }
        return out
    }

    // Downloads lyrics in the background, then refreshes the page.
    private fun saveAll(items: List<Triple<String, String, Int>>) {
        if (busy || items.isEmpty()) return
        busy = true
        Thread {
            for ((artist, title, dur) in items) {
                try {
                    if (!LyricsCache.has(this, artist, title)) {
                        LyricsFetcher.fetch(this, artist, title, dur)?.let { LyricsCache.save(this, artist, title, it) }
                    }
                } catch (e: Exception) { }
            }
            runOnUiThread {
                busy = false
                recreate()
            }
        }.start()
    }
}
