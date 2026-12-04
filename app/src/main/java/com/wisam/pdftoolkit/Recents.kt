package com.wisam.pdftoolkit

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject

/** The list of recently opened PDF files (kept on this device only). */
object Recents {
    class Entry(val uri: String, val name: String, val time: Long)

    private const val KEY = "list"
    private const val MAX = 15

    private fun prefs(ctx: Context) =
        ctx.applicationContext.getSharedPreferences("recents", Context.MODE_PRIVATE)

    fun list(ctx: Context): List<Entry> {
        val raw = prefs(ctx).getString(KEY, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map {
                val o = arr.getJSONObject(it)
                Entry(o.getString("uri"), o.getString("name"), o.optLong("time"))
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun save(ctx: Context, items: List<Entry>) {
        val arr = JSONArray()
        items.forEach {
            arr.put(JSONObject().put("uri", it.uri).put("name", it.name).put("time", it.time))
        }
        prefs(ctx).edit().putString(KEY, arr.toString()).apply()
    }

    fun add(ctx: Context, uri: Uri, name: String) {
        // Results created by this app live in the cache and are removed after a day: do not list them.
        if (uri.authority == ctx.packageName + ".fileprovider") return
        val s = uri.toString()
        val items = list(ctx).filter { it.uri != s }.toMutableList()
        items.add(0, Entry(s, name, System.currentTimeMillis()))
        save(ctx, items.take(MAX))
    }

    fun remove(ctx: Context, uri: String) {
        save(ctx, list(ctx).filter { it.uri != uri })
    }

    fun clear(ctx: Context) {
        prefs(ctx).edit().remove(KEY).apply()
    }
}
