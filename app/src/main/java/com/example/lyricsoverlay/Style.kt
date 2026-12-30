package com.example.lyricsoverlay

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import java.io.File

data class Style(
    val sp: Float, val textColor: Int, val textGrad: Int, val textMode: Int,
    val font: Int, val bold: Boolean, val widthDp: Int, val heightDp: Int,
    val x: Int, val y: Int, val idleSec: Int, val locked: Boolean, val permanent: Boolean,
    val outline: Boolean, val outlineCol: Int, val outlineDp: Float,
    val shadow: Boolean, val shadowCol: Int, val shadowDp: Float,
    val hlWord: String, val hlCol: Int,
    val anim: Int, val autoScale: Boolean,
    val bgCustom: Boolean, val bgBlur: Boolean,
    val cardStyle: Int, val blurDp: Float
) {
    fun typeface(c: Context): Typeface = Fonts.typeface(c, font, bold)

    companion object {
        fun prefs(c: Context) = c.getSharedPreferences("style", Context.MODE_PRIVATE)
        fun customFile(c: Context) = File(c.filesDir, "custom_font.ttf")
        // Text colour: the theme's own colour, unless you changed it on the theme's page.
        fun themeText(c: Context, second: Boolean): Int {
            val th = Themes.themed(c) ?: return prefs(c).getInt(if (second) "tcol2" else "tcol",
                if (second) Color.rgb(127, 119, 221) else Color.WHITE)
            val ti = Themes.index(c)
            val pal = if (th.glass || Ui.dark(c)) th else Themes.lightOf(ti)
            val def = if (th.glass && !Ui.dark(c)) Color.rgb(20, 20, 28) else if (second) pal.lyric2 else pal.lyric
            return prefs(c).getInt((if (second) "tc2_" else "tc_") + ti, def)
        }

        fun land(c: Context) = c.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

        fun load(c: Context): Style = prefs(c).run {
            val l = land(c)
            Style(
                sp = getInt("sp", 28).toFloat(),
                textColor = themeText(c, false),
                textGrad = themeText(c, true),
                textMode = getInt("tm", 0),
                font = getInt("font", 0),
                bold = getBoolean("bold", true),
                widthDp = getInt("w", 340),
                heightDp = getInt("h", 200),
                x = getInt(if (l) "xl" else "x", 40),
                y = getInt(if (l) "yl" else "y", 200),
                idleSec = getInt("idle", 15),
                locked = getBoolean("locked", false),
                permanent = getBoolean("permanent", false),
                outline = getBoolean("outline", false),
                outlineCol = getInt("outlineCol", Color.BLACK),
                outlineDp = getInt("outlineDp", 2).toFloat(),
                shadow = getBoolean("shadow", false),
                shadowCol = getInt("shadowCol", Color.argb(160, 0, 0, 0)),
                shadowDp = getInt("shadowDp", 4).toFloat(),
                hlWord = getString("hlWord", "") ?: "",
                hlCol = getInt("hlCol", Color.YELLOW),
                anim = getInt("anim", 0),
                autoScale = getBoolean("autoScale", false),
                bgCustom = getBoolean("bgCustom", false),
                bgBlur = getBoolean("bgBlur", false),
                cardStyle = getInt("cardStyle", 0),
                blurDp = getInt("blurDp", 28).toFloat()
            )
        }
    }
}
