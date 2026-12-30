package com.example.lyricsoverlay

import android.app.Activity
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.ScrollView

// "Exclude overlay from": every installed app that can play media. Turn off the ones to ignore.
class ExcludeActivity : Activity() {
    private fun d(v: Int) = Ui.dp(this, v)

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        Ui.applyWindow(this)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(d(20), d(60), d(20), d(40))
        }
        col.addView(Ui.topBar(this, "Exclude overlay from") { finish() })
        col.addView(Ui.text(this, "Turn off the apps the lyrics should ignore. Music players are on by default.", 14f, muted = true)
            .apply { setPadding(0, d(4), 0, d(8)) })
        val apps = LyricsSources.candidates(this)
        if (apps.isEmpty()) {
            col.addView(Ui.text(this, "No media apps found. Play something in a music app first.", 14f, muted = true))
        } else {
            col.addView(Ui.section(this, "Media apps") {
                apps.forEach { pkg ->
                    addView(Ui.toggle(this@ExcludeActivity, LyricsSources.labelOf(this@ExcludeActivity, pkg),
                        "src_" + pkg, LyricsSources.defaultOn(pkg)))
                }
            })
        }
        setContentView(ScrollView(this).apply {
            background = Ui.pageBg(this@ExcludeActivity)
            addView(col)
        })
    }
}
