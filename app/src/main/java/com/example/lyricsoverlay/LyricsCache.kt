package com.example.lyricsoverlay

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

object LyricsCache {
    data class Entry(val artist: String, val title: String)

    private fun dir(c: Context): File = File(c.filesDir, "lyrics").apply { mkdirs() }

    private fun hash(artist: String, title: String): String {
        val key = "${artist.trim().lowercase()}|${title.trim().lowercase()}"
        return MessageDigest.getInstance("SHA-1").digest(key.toByteArray())
            .joinToString("") { "%02x".format(it) }
    }

    private fun fileFor(c: Context, artist: String, title: String): File = File(dir(c), "${hash(artist, title)}.json")

    fun has(c: Context, artist: String, title: String): Boolean = fileFor(c, artist, title).exists()

    fun save(c: Context, artist: String, title: String, r: LyricsFetcher.Result) {
        val o = JSONObject()
        o.put("artist", artist)
        o.put("title", title)
        o.put("plain", r.plain ?: "")
        val lines = JSONArray()
        for (l in r.lines) {
            val lo = JSONObject().put("s", l.start).put("e", l.end)
            val ws = JSONArray()
            for (w in l.words) ws.put(JSONObject().put("s", w.start).put("e", w.end).put("t", w.text))
            lo.put("w", ws)
            lines.put(lo)
        }
        o.put("lines", lines)
        fileFor(c, artist, title).writeText(o.toString())
    }

    fun load(c: Context, artist: String, title: String): LyricsFetcher.Result? {
        val f = fileFor(c, artist, title)
        if (!f.exists()) return null
        return try {
            val o = JSONObject(f.readText())
            val la = o.getJSONArray("lines")
            val lines = (0 until la.length()).map { i ->
                val lo = la.getJSONObject(i)
                val wa = lo.getJSONArray("w")
                val ws = (0 until wa.length()).map { j ->
                    val w = wa.getJSONObject(j)
                    LyricsFetcher.SyncWord(w.getLong("s"), w.getLong("e"), w.getString("t"))
                }
                LyricsFetcher.SyncLine(lo.getLong("s"), lo.getLong("e"), ws)
            }
            val plain = o.optString("plain").takeIf { it.isNotBlank() }
            if (lines.isEmpty() && plain == null) null else LyricsFetcher.Result(lines, plain)
        } catch (e: Exception) { null }
    }

    // Every saved lyric file, with the artist and title stored inside it.
    fun list(c: Context): List<Entry> {
        val out = mutableListOf<Entry>()
        try {
            dir(c).listFiles()?.forEach { f ->
                if (f.isFile && f.name.endsWith(".json")) {
                    try {
                        val o = JSONObject(f.readText())
                        val a = o.optString("artist")
                        val t = o.optString("title")
                        if (t.isNotBlank()) out.add(Entry(a, t))
                    } catch (e: Exception) { }
                }
            }
        } catch (e: Exception) { }
        return out.sortedBy { it.title.lowercase() }
    }

    // Removes one saved song's lyrics only.
    fun delete(c: Context, artist: String, title: String): Boolean =
        try { fileFor(c, artist, title).delete() } catch (e: Exception) { false }

    fun count(c: Context): Int = dir(c).listFiles()?.count { it.isFile } ?: 0

    fun clear(c: Context) {
        dir(c).listFiles()?.forEach { it.delete() }
    }
}
