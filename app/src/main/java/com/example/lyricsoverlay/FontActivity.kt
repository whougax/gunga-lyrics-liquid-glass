package com.example.lyricsoverlay

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class FontActivity : Activity() {
    private val marks = mutableListOf<TextView>()
    private lateinit var preview: TextView
    private val pickReq = 42

    private fun d(v: Int) = Ui.dp(this, v)

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        Ui.applyWindow(this)
        preview = Ui.text(this, "Every word, right on the beat.", 26f)
        val previewCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.card(this@FontActivity)
            setPadding(d(20), d(22), d(20), d(22))
            addView(preview)
        }
        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.card(this@FontActivity)
            setPadding(d(16), d(4), d(16), d(4))
        }
        Fonts.all.forEachIndexed { i, name -> list.addView(fontRow(i, name)) }

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(d(20), d(60), d(20), d(40))
            addView(Ui.topBar(this@FontActivity, "Font") { finish() })
            addView(previewCard, LinearLayout.LayoutParams(-1, -2).apply { topMargin = d(20) })
            addView(Ui.section(this@FontActivity, "Fonts") { addView(list) })
            addView(Ui.toggle(this@FontActivity, "Bold", "bold", true) { refresh() }.apply {
                setPadding(d(16), 0, d(16), 0)
            })
            addView(Ui.button(this@FontActivity, "Import font file") { pickFont() })
        }
        setContentView(ScrollView(this).apply {
            background = Ui.pageBg(this@FontActivity)
            addView(col)
        })
        refresh()
    }

    private fun fontRow(i: Int, name: String): LinearLayout {
        val label = Ui.text(this, name, 18f).apply { typeface = Fonts.typeface(this@FontActivity, i, false) }
        val mark = Ui.text(this, "", 14f, muted = true).apply { gravity = Gravity.END }
        marks.add(mark)
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, d(12), 0, d(12))
            addView(label, LinearLayout.LayoutParams(0, -2, 1f))
            addView(mark)
            Ui.press(this)
            setOnClickListener { choose(i) }
        }
    }

    private fun choose(i: Int) {
        if (i == Fonts.CUSTOM && !Style.customFile(this).exists()) { pickFont(); return }
        Style.prefs(this).edit().putInt("font", i).apply()
        refresh()
    }

    private fun pickFont() {
        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }, pickReq)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data ?: return
        if (requestCode == pickReq && resultCode == RESULT_OK) {
            contentResolver.openInputStream(uri)?.use { input ->
                Style.customFile(this).outputStream().use { input.copyTo(it) }
            }
            Style.prefs(this).edit().putInt("font", Fonts.CUSTOM).apply()
            refresh()
        }
    }

    private fun refresh() {
        val s = Style.load(this)
        preview.typeface = s.typeface(this)
        preview.setTextColor(Ui.fg(this))
        marks.forEachIndexed { i, m -> m.text = if (s.font == i) "\u25CF" else "" }
    }
}
