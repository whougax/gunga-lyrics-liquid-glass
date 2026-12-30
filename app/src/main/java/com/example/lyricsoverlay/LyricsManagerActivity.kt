package com.example.lyricsoverlay

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

// Songs page for two jobs:
//  - MODE_HISTORY: every song from history, with a bin icon to delete only
//    that song's saved lyrics.
//  - MODE_DOWNLOADED: every song whose lyrics are downloaded/saved offline.
// Both modes end with "Clear all lyrics", which deletes every downloaded lyric.
class LyricsManagerActivity : Activity() {
    companion object {
        const val MODE = "mode"
        const val MODE_HISTORY = "history"
        const val MODE_DOWNLOADED = "downloaded"
    }

    private fun d(v: Int) = Ui.dp(this, v)

    private data class Song(val artist: String, val title: String, val dur: Int, val saved: Boolean)

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        Ui.applyWindow(this)
        val mode = intent.getStringExtra(MODE) ?: MODE_DOWNLOADED
        val songs = load(mode)
        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.card(this@LyricsManagerActivity)
            setPadding(d(14), d(4), d(8), d(4))
        }
        if (songs.isEmpty()) {
            list.addView(Ui.text(this,
                if (mode == MODE_DOWNLOADED) "No downloaded lyrics yet" else "Nothing played yet",
                15f, muted = true).apply { setPadding(0, d(14), 0, d(14)) })
        }
        for (s in songs) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, d(10), 0, d(10))
            }
            row.addView(Ui.poster(this, s.artist, s.title, 46))
            row.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                addView(Ui.text(this@LyricsManagerActivity, s.title, 16f, bold = true))
                addView(Ui.text(this@LyricsManagerActivity, s.artist, 13f, muted = true))
                addView(Ui.text(this@LyricsManagerActivity,
                    if (s.saved) "Saved offline" else "Not downloaded", 12f, muted = true))
            }, LinearLayout.LayoutParams(0, -2, 1f))
            if (s.saved) {
                row.addView(bin {
                    LyricsCache.delete(this, s.artist, s.title)
                    recreate()
                })
            }
            list.addView(row)
        }

        val savedCount = LyricsCache.count(this)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(d(20), d(60), d(20), d(40))
            addView(Ui.topBar(this@LyricsManagerActivity,
                if (mode == MODE_DOWNLOADED) "Downloaded songs' lyrics" else "Delete lyrics") { finish() })
            addView(Ui.text(this@LyricsManagerActivity, "$savedCount songs saved offline", 14f, muted = true)
                .apply { setPadding(0, d(4), 0, d(8)) })
            if (mode == MODE_HISTORY) {
                addView(Ui.text(this@LyricsManagerActivity,
                    "Tap the bin next to a song to delete its saved lyrics only.", 13f, muted = true)
                    .apply { setPadding(0, 0, 0, d(8)) })
            }
            addView(list, LinearLayout.LayoutParams(-1, -2).apply { topMargin = d(8) })
            addView(Ui.button(this@LyricsManagerActivity, "Clear all lyrics") { confirmClearAll() })
        }
        setContentView(ScrollView(this).apply {
            background = Ui.pageBg(this@LyricsManagerActivity)
            addView(col)
        })
    }

    private fun load(mode: String): List<Song> {
        val out = mutableListOf<Song>()
        if (mode == MODE_HISTORY) {
            val arr = History.load(this)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val a = o.optString("a")
                val t = o.optString("t")
                if (t.isBlank()) continue
                out.add(Song(a, t, o.optInt("d"), LyricsCache.has(this, a, t)))
            }
        } else {
            for (e in LyricsCache.list(this)) out.add(Song(e.artist, e.title, 0, true))
        }
        return out
    }

    private fun bin(onClick: () -> Unit) = ImageView(this).apply {
        setImageResource(R.drawable.ic_delete)
        setColorFilter(Color.rgb(255, 96, 96))
        setPadding(d(10), d(10), d(10), d(10))
        layoutParams = LinearLayout.LayoutParams(d(44), d(44))
        Ui.press(this)
        setOnClickListener { onClick() }
    }

    private fun confirmClearAll() {
        if (LyricsCache.count(this) == 0) return
        AlertDialog.Builder(this)
            .setTitle("Clear all lyrics?")
            .setMessage("All downloaded lyrics will be deleted. Your history list stays.")
            .setPositiveButton("Delete all") { _, _ ->
                LyricsCache.clear(this)
                Posters.deleteAll(this)
                recreate()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }
}
