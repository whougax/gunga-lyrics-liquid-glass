package com.example.lyricsoverlay

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import java.io.File
import java.security.MessageDigest

// Small album-art posters kept on disk so song lists can show the picture
// next to each song name, online or offline.
object Posters {
    private val cache = LruCache<String, Bitmap>(64)

    private fun dir(c: Context): File = File(c.filesDir, "posters").apply { mkdirs() }

    private fun key(artist: String, title: String): String =
        "${artist.trim().lowercase()}|${title.trim().lowercase()}"

    private fun hash(artist: String, title: String): String =
        MessageDigest.getInstance("SHA-1").digest(key(artist, title).toByteArray())
            .joinToString("") { "%02x".format(it) }

    private fun fileFor(c: Context, artist: String, title: String): File =
        File(dir(c), "${hash(artist, title)}.jpg")

    fun save(c: Context, artist: String, title: String, art: Bitmap?) {
        if (art == null || title.isBlank()) return
        try {
            val max = 192
            val w = art.width
            val h = art.height
            val bmp = if (w > max || h > max) {
                val scale = max.toFloat() / maxOf(w, h).toFloat()
                Bitmap.createScaledBitmap(art, (w * scale).toInt().coerceAtLeast(1), (h * scale).toInt().coerceAtLeast(1), true)
            } else art
            val f = fileFor(c, artist, title)
            f.outputStream().use { out -> bmp.compress(Bitmap.CompressFormat.JPEG, 84, out) }
            cache.put(hash(artist, title), bmp)
        } catch (e: Throwable) { }
    }

    fun load(c: Context, artist: String, title: String): Bitmap? {
        val k = hash(artist, title)
        cache.get(k)?.let { return it }
        return try {
            val f = fileFor(c, artist, title)
            if (!f.exists()) return null
            val b = BitmapFactory.decodeFile(f.absolutePath) ?: return null
            cache.put(k, b)
            b
        } catch (e: Throwable) { null }
    }

    fun deleteAll(c: Context) {
        try {
            dir(c).listFiles()?.forEach { it.delete() }
            cache.evictAll()
        } catch (e: Throwable) { }
    }
}
