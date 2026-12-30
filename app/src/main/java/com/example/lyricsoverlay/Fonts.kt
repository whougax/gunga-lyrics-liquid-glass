package com.example.lyricsoverlay

import android.content.Context
import android.graphics.Typeface
import java.io.File

object Fonts {
    const val CUSTOM = 4
    const val BUILTIN_START = 5
    private val families = listOf("sans-serif", "serif", "monospace", "casual")

    val builtin: List<Pair<String, Int>> = listOf(
        "Annabel" to R.font.annabel,
        "Aqila" to R.font.aqila_demo,
        "Bebas Neue" to R.font.bebas_neue,
        "Blacklisted" to R.font.blacklisted,
        "Edition" to R.font.edition,
        "Ghastly Panic" to R.font.ghastly_panic,
        "Hamston" to R.font.hamston,
        "Go3" to R.font.go3v2,
        "Harry P" to R.font.harry_p,
        "Hugh Is Life" to R.font.hugh_is_life,
        "Jujutsu Kaisen" to R.font.jujutsu_kaisen,
        "JoeJack" to R.font.joejack,
        "Martyric" to R.font.martyric,
        "Over There" to R.font.over_there,
        "Sons of Pain" to R.font.sons_of_pain,
        "Social Shapes" to R.font.social_shapes,
        "Zenzai Itacha" to R.font.zenzai_itacha,
        "Zenzai Itacha 1" to R.font.zenzai_itacha_1,
        "Zenzai Itache" to R.font.zenzai_itache,
        "Zenzai Itache 1" to R.font.zenzai_itache_1,
        "Cowboy Movie" to R.font.cowboy_movie,
        "Cloister Black" to R.font.cloister_black,
        "God of War" to R.font.god_of_war,
        "Melons" to R.font.melons,
        "Shaxizor" to R.font.shaxizor,
        "AmazDooM Left" to R.font.amazdoom_left,
        "AmazDooM Left 2" to R.font.amazdoom_left2,
        "AmazDooM Left Outline" to R.font.amazdoom_left_outline,
        "AmazDooM Right" to R.font.amazdoom_right,
        "AmazDooM Right 2" to R.font.amazdoom_right2,
        "AmazDooM Right Outline" to R.font.amazdoom_right_outline,
        "Metrim Letter" to R.font.metrim_letter,
        "Loverine" to R.font.loverine,
        "Love" to R.font.love,
        "Autography" to R.font.autography
    )

    val all: List<String>
        get() = listOf("Sans", "Serif", "Mono", "Casual", "Custom file") + builtin.map { it.first }

    fun typeface(c: Context, index: Int, bold: Boolean): Typeface {
        if (index == CUSTOM) {
            try { return Typeface.createFromFile(File(c.filesDir, "custom_font.ttf")) } catch (e: Exception) { }
        } else if (index >= BUILTIN_START) {
            val id = builtin.getOrNull(index - BUILTIN_START)?.second
            if (id != null) {
                try { return c.resources.getFont(id) } catch (e: Exception) { }
            }
        }
        val family = families.getOrElse(index) { families[0] }
        return Typeface.create(family, if (bold) Typeface.BOLD else Typeface.NORMAL)
    }
}
