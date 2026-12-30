package com.example.lyricsoverlay

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object History {
    private fun p(c: Context) = c.getSharedPreferences("history", Context.MODE_PRIVATE)

    fun add(c: Context, title: String, artist: String, durSec: Int = 0) {
        val arr = load(c)
        val first = arr.optJSONObject(0)
        if (first != null && first.optString("t") == title && first.optString("a") == artist) return
        val n = JSONArray()
        n.put(JSONObject().put("t", title).put("a", artist).put("d", durSec).put("ts", System.currentTimeMillis()))
        for (i in 0 until minOf(arr.length(), 199)) n.put(arr.get(i))
        p(c).edit().putString("list", n.toString()).apply()
    }

    fun load(c: Context): JSONArray = try {
        JSONArray(p(c).getString("list", "[]"))
    } catch (e: Exception) { JSONArray() }

    fun clear(c: Context) = p(c).edit().remove("list").apply()

    fun fmt(ts: Long): String = SimpleDateFormat("d MMM, HH:mm", Locale.getDefault()).format(Date(ts))
}
