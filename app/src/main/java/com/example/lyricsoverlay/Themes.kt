package com.example.lyricsoverlay

import android.content.Context
import android.graphics.Color

data class Theme(
    val name: String, val bg: Int, val surface: Int, val fg: Int,
    val lyric: Int, val lyric2: Int, val particle: String, val pColor: Int,
    val glass: Boolean = false
)

object Themes {
    // Dark palettes: each theme's signature colour on near-black.
    val all = listOf(
        Theme("Default", 0, 0, 0, 0, 0, "none", 0),
        Theme("Petal dance", Color.rgb(10, 28, 14), Color.rgb(20, 46, 24), Color.rgb(232, 245, 232),
            Color.rgb(170, 230, 130), Color.rgb(90, 190, 90), "leaf", Color.rgb(120, 200, 90)),
        Theme("Flame burn", Color.rgb(20, 8, 4), Color.rgb(44, 18, 8), Color.rgb(255, 236, 220),
            Color.rgb(255, 160, 60), Color.rgb(255, 90, 30), "ember", Color.rgb(255, 120, 30)),
        Theme("Magma blitz", Color.rgb(14, 4, 4), Color.rgb(40, 10, 10), Color.rgb(255, 225, 220),
            Color.rgb(255, 70, 50), Color.rgb(255, 140, 40), "drip", Color.rgb(255, 80, 40)),
        Theme("Aquatic hydro", Color.rgb(4, 16, 30), Color.rgb(10, 36, 60), Color.rgb(220, 240, 255),
            Color.rgb(120, 200, 255), Color.rgb(60, 140, 230), "drop", Color.rgb(150, 220, 255)),
        Theme("Liquid glass", Color.rgb(10, 10, 20), Color.rgb(20, 18, 36), Color.rgb(245, 243, 255),
            Color.rgb(214, 204, 255), Color.rgb(255, 150, 196), "none", 0, true),
        Theme("Putki noodle", Color.rgb(28, 18, 8), Color.rgb(48, 32, 14), Color.rgb(255, 240, 220),
            Color.rgb(255, 200, 110), Color.rgb(230, 130, 50), "noodle", Color.rgb(255, 190, 90))
    )

    // White palettes, same order: each theme's signature colour on white.
    val light = listOf(
        Theme("Default", 0, 0, 0, 0, 0, "none", 0),
        Theme("Petal dance", Color.rgb(244, 250, 244), Color.WHITE, Color.rgb(18, 40, 22),
            Color.rgb(40, 130, 60), Color.rgb(110, 190, 100), "leaf", Color.rgb(120, 200, 90)),
        Theme("Flame burn", Color.rgb(252, 246, 240), Color.WHITE, Color.rgb(40, 20, 8),
            Color.rgb(224, 100, 20), Color.rgb(255, 170, 60), "ember", Color.rgb(255, 120, 30)),
        Theme("Magma blitz", Color.rgb(252, 242, 242), Color.WHITE, Color.rgb(40, 10, 10),
            Color.rgb(200, 35, 35), Color.rgb(255, 110, 80), "drip", Color.rgb(255, 80, 40)),
        Theme("Aquatic hydro", Color.rgb(240, 247, 255), Color.WHITE, Color.rgb(10, 30, 52),
            Color.rgb(28, 110, 200), Color.rgb(90, 180, 240), "drop", Color.rgb(150, 220, 255)),
        all[5],
        Theme("Putki noodle", Color.rgb(252, 248, 238), Color.WHITE, Color.rgb(50, 30, 10),
            Color.rgb(190, 120, 40), Color.rgb(240, 180, 80), "noodle", Color.rgb(255, 190, 90))
    )

    fun of(i: Int): Theme = all.getOrElse(i) { all[0] }
    // The palette for white mode.
    fun lightOf(i: Int): Theme = light.getOrElse(i) { all[0] }
    fun index(c: Context): Int = Style.prefs(c).getInt("theme", 0)
    fun themed(c: Context): Theme? = index(c).let { if (it == 0) null else of(it) }
}
