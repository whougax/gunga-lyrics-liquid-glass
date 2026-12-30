package com.example.lyricsoverlay

import android.content.Context
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.math.abs

object LyricsFetcher {
    data class SyncWord(val start: Long, val end: Long, val text: String)
    data class SyncLine(val start: Long, val end: Long, val words: List<SyncWord>)
    data class Result(val lines: List<SyncLine>, val plain: String?)

    // Checkboxes in settings. Order here = lookup order, following BitChord's priority:
    // word-timed sources first, then whole-line, then plain text.
    val names = listOf(
        "lrcred" to "lrc.red (Apple word timing)",
        "bini" to "BiniLyrics (Apple word timing)",
        "betterlyrics" to "BetterLyrics (word timing)",
        "portato" to "BetterLyrics Portato (QQ Music)",
        "lyricsplus" to "LyricsPlus (syllable timing)",
        "unison" to "Unison (listener made)",
        "kugou" to "KuGou (via BetterLyrics)",
        "lrclib" to "LRCLIB",
        "genius" to "Genius (plain text)"
    )

    // Needed if BetterLyrics answers "API key required" for uncached songs. Get one at docs.betterlyrics.org.
    private const val BETTER_LYRICS_KEY = ""

    private val P_RE = Regex("<p([^>]*)>(.*?)</p>", RegexOption.DOT_MATCHES_ALL)
    private val SPAN_RE = Regex("<span([^>]*)>(.*?)</span>", RegexOption.DOT_MATCHES_ALL)
    private val TAGS = Regex("<[^>]+>")
    private val LRC = Regex("\\[(\\d+):(\\d+(?:\\.\\d+)?)\\](.*)")
    private val ISRC_RE = Regex("[A-Z]{2}[A-Z0-9]{3}\\d{7}")
    private val GENIUS_BLOCK = Regex("<div[^>]*data-lyrics-container=\"true\"[^>]*>(.*?)</div>", RegexOption.DOT_MATCHES_ALL)
    private val BR = Regex("<br\\s*/?>", RegexOption.IGNORE_CASE)
    private val LYRICSPLUS_HOSTS = listOf(
        "https://lyricsplus.prjktla.my.id",
        "https://lyricsplus.atomix.one",
        "https://lyricsplus.binimum.org"
    )

    fun fetch(ctx: Context, artist: String, title: String, durSec: Int): Result? {
        val prefs = Style.prefs(ctx)
        for ((id, _) in names) {
            if (!prefs.getBoolean("prov_$id", true)) continue
            val r = try {
                when (id) {
                    "lrcred" -> lrcRed(artist, title, durSec)
                    "bini" -> bini(artist, title, durSec)
                    "betterlyrics" -> betterLyrics(artist, title, durSec)
                    "portato" -> portato(artist, title, durSec)
                    "lyricsplus" -> lyricsPlus(artist, title, durSec)
                    "unison" -> unison(artist, title, durSec)
                    "kugou" -> kugou(artist, title, durSec)
                    "lrclib" -> lrclib(artist, title, durSec)
                    "genius" -> genius(artist, title)
                    else -> null
                }
            } catch (e: Exception) { null }
            if (r != null) return r
        }
        return null
    }

    // lrc.red: search by title and artist, then read the Apple TTML for the matching ISRC.
    private fun lrcRed(artist: String, title: String, dur: Int): Result? {
        val body = http("https://lrc.red/search.json?q=${enc("$title $artist")}") ?: return null
        val hits = JSONObject(body).optJSONArray("hits") ?: return null
        var isrc: String? = null
        for (i in 0 until hits.length()) {
            val h = hits.getJSONObject(i)
            val code = h.optString("isrc")
            if (ISRC_RE.matches(code) && sameTitle(h.optString("title"), title) &&
                durationOk(h.optDouble("duration", Double.NaN), dur)) {
                isrc = code
                break
            }
        }
        val code = isrc ?: return null
        val lines = ttml(http("https://lrc.red/s/$code.ttml") ?: return null)
        return if (lines.isEmpty()) null else Result(lines, null)
    }

    // BiniLyrics: the same Apple timings, matched by title, artist and duration. The TTML sits at lyricsUrl.
    private fun bini(artist: String, title: String, dur: Int): Result? {
        val body = http("https://lyrics-api.binimum.org/?track=${enc(title)}&artist=${enc(artist)}" +
            (if (dur > 0) "&duration=$dur" else "")) ?: return null
        val results = JSONObject(body).optJSONArray("results") ?: return null
        var url: String? = null
        for (i in 0 until results.length()) {
            val r = results.getJSONObject(i)
            val u = r.optString("lyricsUrl")
            if (u.isNotBlank() && sameTitle(r.optString("track_name"), title) &&
                durationOk(r.optDouble("duration", Double.NaN), dur)) {
                url = u
                break
            }
        }
        val lines = ttml(http(url ?: return null) ?: return null)
        return if (lines.isEmpty()) null else Result(lines, null)
    }

    private fun betterLyrics(artist: String, title: String, dur: Int): Result? {
        val body = http("https://api.betterlyrics.org/getLyrics?s=${enc(title)}&a=${enc(artist)}&d=$dur", BETTER_LYRICS_KEY)
            ?: return null
        val lines = ttml(JSONObject(body).optString("ttml"))
        return if (lines.isEmpty()) null else Result(lines, null)
    }

    // BetterLyrics' QQ Music mirror: same query as BetterLyrics, answering with TTML or LRC.
    private fun portato(artist: String, title: String, dur: Int): Result? =
        generic("https://lyrics-api.boidu.dev/qq/getLyrics?s=${enc(title)}&a=${enc(artist)}&d=$dur")

    // LyricsPlus: syllable timing from community mirrors. The first mirror that answers wins.
    private fun lyricsPlus(artist: String, title: String, dur: Int): Result? {
        for (host in LYRICSPLUS_HOSTS) {
            val body = http("$host/v2/lyrics/get?title=${enc(title)}&artist=${enc(artist)}" +
                (if (dur > 0) "&duration=$dur" else "")) ?: continue
            val lines = runCatching { lyricsPlusLines(body) }.getOrDefault(emptyList())
            if (lines.isNotEmpty()) return Result(lines, null)
        }
        return null
    }

    private fun lyricsPlusLines(body: String): List<SyncLine> {
        val arr = JSONObject(body).optJSONArray("lyrics") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val line = arr.getJSONObject(i)
            val start = line.optLong("time", -1L)
            if (start < 0) return@mapNotNull null
            val syl = line.optJSONArray("syllabus")
            val words = if (syl == null) emptyList<SyncWord>() else (0 until syl.length()).mapNotNull { j ->
                val s = syl.getJSONObject(j)
                val t = s.optString("text").trim()
                val st = s.optLong("time", -1L)
                if (t.isEmpty() || st < 0) null else SyncWord(st, st + s.optLong("duration", 0L), t)
            }
            val ws = words.ifEmpty { spread(start, start + line.optLong("duration", 4000L), line.optString("text")) }
            if (ws.isEmpty()) null else SyncLine(start, ws.last().end, ws)
        }
    }

    // Unison: listener-made lyrics. Answers with TTML, LRC, or plain text.
    private fun unison(artist: String, title: String, dur: Int): Result? {
        val body = http("https://unison.boidu.dev/lyrics?song=${enc(title)}&artist=${enc(artist)}" +
            (if (dur > 0) "&duration=$dur" else "")) ?: return null
        val json = JSONObject(body)
        if (!json.optBoolean("success", false)) return null
        val data = json.optJSONObject("data") ?: return null
        val text = data.optString("lyrics").takeIf { it.isNotBlank() } ?: return null
        val format = data.optString("format")
        val sync = data.optString("syncType")
        return when {
            format.equals("ttml", ignoreCase = true) ->
                ttml(text).takeIf { it.isNotEmpty() }?.let { Result(it, null) }
            sync.equals("plain", ignoreCase = true) -> plainText(text)
            else -> lrc(text).takeIf { it.isNotEmpty() }?.let { Result(it, null) }
        }
    }

    private fun kugou(artist: String, title: String, dur: Int): Result? {
        val body = http("https://api.betterlyrics.org/kugou/getLyrics?s=${enc(title)}&a=${enc(artist)}&d=$dur", BETTER_LYRICS_KEY)
            ?: return null
        val lines = lrc(JSONObject(body).optString("lyrics"))
        return if (lines.isEmpty()) null else Result(lines, null)
    }

    private fun lrclib(artist: String, title: String, dur: Int): Result? {
        val direct = http("https://lrclib.net/api/get?track_name=${enc(title)}&artist_name=${enc(artist)}&duration=$dur")
        val json = direct?.let { JSONObject(it) }
            ?: http("https://lrclib.net/api/search?q=${enc("$artist $title")}")?.let { org.json.JSONArray(it).optJSONObject(0) }
            ?: return null
        val lines = lrc(json.optString("syncedLyrics"))
        val plain = json.optString("plainLyrics").takeIf { it.isNotBlank() }
        return if (lines.isEmpty() && plain == null) null else Result(lines, plain)
    }

    // Genius has no timing, so its lyrics come back as plain text. Finds the song page, then reads its lyrics block.
    private fun genius(artist: String, title: String): Result? {
        val body = http("https://genius.com/api/search/multi?q=${enc("$artist $title")}") ?: return null
        val sections = JSONObject(body).optJSONObject("response")?.optJSONArray("sections") ?: return null
        var url: String? = null
        for (i in 0 until sections.length()) {
            val sec = sections.getJSONObject(i)
            if (sec.optString("type") != "song") continue
            val hits = sec.optJSONArray("hits") ?: continue
            for (j in 0 until hits.length()) {
                val result = hits.getJSONObject(j).optJSONObject("result") ?: continue
                if (sameTitle(result.optString("title"), title)) {
                    url = result.optString("url")
                    break
                }
            }
            if (url != null) break
        }
        val page = http(url ?: return null) ?: return null
        return plainText(geniusText(page))
    }

    private fun geniusText(html: String): String =
        GENIUS_BLOCK.findAll(html).joinToString("\n") { m ->
            unescape(m.groupValues[1].replace(BR, "\n").replace(TAGS, ""))
        }

    private fun unescape(s: String) = s.replace("&quot;", "\"").replace("&#x27;", "'")
        .replace("&#39;", "'").replace("&apos;", "'").replace("&lt;", "<")
        .replace("&gt;", ">").replace("&amp;", "&")

    // Answers that are JSON with the lyrics in one field, or the lyrics as the whole body.
    private fun generic(url: String): Result? {
        val body = http(url) ?: return null
        val text = runCatching { JSONObject(body) }.getOrNull()?.let { j ->
            listOf("ttml", "syncedLyrics", "lyrics").map { j.optString(it) }.firstOrNull { it.isNotBlank() }
        } ?: body
        val lrcLines = lrc(text)
        if (lrcLines.isNotEmpty()) return Result(lrcLines, null)
        val ttmlLines = ttml(text)
        return if (ttmlLines.isEmpty()) null else Result(ttmlLines, null)
    }

    private fun plainText(text: String): Result? {
        val cleaned = text.lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n")
        return if (cleaned.isEmpty()) null else Result(emptyList(), cleaned)
    }

    // Line-timed LRC: each word is spread evenly across its line.
    private fun lrc(text: String): List<SyncLine> {
        val raw = text.lines().mapNotNull { l ->
            LRC.find(l.trim())?.let { m ->
                val ms = (m.groupValues[1].toLong() * 60 + m.groupValues[2].toDouble()) * 1000
                ms.toLong() to m.groupValues[3].trim()
            }
        }.sortedBy { it.first }
        return raw.mapIndexedNotNull { i, (s, t) ->
            val e = raw.getOrNull(i + 1)?.first ?: (s + 4000)
            val ws = spread(s, e, t)
            if (ws.isEmpty()) null else SyncLine(s, e, ws)
        }
    }

    // TTML (Apple and BetterLyrics): uses per-word spans when present, true word-by-word timing.
    private fun ttml(body: String): List<SyncLine> = P_RE.findAll(body).mapNotNull { m ->
        val attrs = m.groupValues[1]
        val inner = m.groupValues[2]
        val b = attr(attrs, "begin")?.let(::parseTime) ?: return@mapNotNull null
        val e = attr(attrs, "end")?.let(::parseTime) ?: (b + 4000)
        val spans = SPAN_RE.findAll(inner).mapNotNull { s ->
            val sb = attr(s.groupValues[1], "begin")?.let(::parseTime)
            val se = attr(s.groupValues[1], "end")?.let(::parseTime)
            val t = s.groupValues[2].replace(TAGS, "").trim()
            if (sb == null || se == null || t.isEmpty()) null else SyncWord(sb, se, t)
        }.toList()
        val words = spans.ifEmpty { spread(b, e, inner.replace(TAGS, "").replace("&amp;", "&").trim()) }
        if (words.isEmpty()) null else SyncLine(b, e, words)
    }.toList()

    private fun spread(s: Long, e: Long, text: String): List<SyncWord> {
        val ws = text.split(" ").filter { it.isNotBlank() }
        return ws.mapIndexed { i, w ->
            SyncWord(s + (e - s) * i / ws.size, s + (e - s) * (i + 1) / ws.size, w)
        }
    }

    private fun attr(s: String, name: String): String? =
        Regex("\\b$name=\"([^\"]+)\"").find(s)?.groupValues?.get(1)

    // "00:01.234", "00:01:02.345" -> milliseconds
    private fun parseTime(s: String): Long =
        (s.split(":").map { it.toDouble() }.fold(0.0) { a, v -> a * 60 + v } * 1000).toLong()

    private fun norm(s: String) = s.lowercase().filter { it.isLetterOrDigit() }

    // Titles match when they are equal once punctuation and case are removed, or one starts the other.
    private fun sameTitle(found: String, wanted: String): Boolean {
        val a = norm(found)
        val b = norm(wanted)
        if (a.isEmpty() || b.isEmpty()) return false
        return a == b || (a.length >= 3 && b.length >= 3 && (a.startsWith(b) || b.startsWith(a)))
    }

    // Duration within three seconds. A missing duration never rules a match out.
    private fun durationOk(found: Double, want: Int): Boolean =
        want <= 0 || found.isNaN() || abs(found - want) <= 3.0

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private fun http(url: String, apiKey: String = ""): String? = try {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.setRequestProperty("User-Agent", "GungaLyrics/1.0")
        if (apiKey.isNotEmpty()) conn.setRequestProperty("X-API-Key", apiKey)
        conn.connectTimeout = 8000
        conn.readTimeout = 8000
        if (conn.responseCode == 200) conn.inputStream.bufferedReader().use { it.readText() } else null
    } catch (e: Exception) { null }
}
