package com.zion.physicalkeypro

import android.content.Context
import android.os.UserManager
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Clipboard history: the last 30 things you copied, plus any you pin. Stored in a private file
 * on this phone only, readable only after unlock. Copies marked sensitive (passwords) are never kept.
 */
class ClipboardStore(private val context: Context) {

    data class Clip(val text: String, val time: Long, val pinned: Boolean)

    private val clips = ArrayList<Clip>()
    private var loaded = false
    private var stamp = 0L
    private val file get() = File(context.filesDir, "clipboard.json")
    private fun unlocked() = context.getSystemService(UserManager::class.java)?.isUserUnlocked != false

    @Synchronized
    fun load() {
        if (!unlocked()) return
        if (loaded && file.lastModified() == stamp) return // re-read if Settings cleared it
        clips.clear()
        try {
            if (file.exists()) {
                val arr = JSONArray(file.readText())
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    clips.add(Clip(o.getString("t"), o.optLong("at"), o.optBoolean("pin")))
                }
            }
        } catch (t: Throwable) { Log.e("PhysicalKeyPro", "clipboard", t) }
        stamp = file.lastModified()
        loaded = true
    }

    /** Pinned first, then newest. */
    @Synchronized
    fun all(): List<Clip> { load(); return clips.sortedWith(compareBy({ !it.pinned }, { -it.time })) }

    @Synchronized
    fun add(text: String) {
        load()
        val t = text.trim()
        if (t.isEmpty()) return
        val old = clips.firstOrNull { it.text == t }
        clips.removeAll { it.text == t }
        clips.add(Clip(t, System.currentTimeMillis(), old?.pinned == true))
        val unpinned = clips.filter { !it.pinned }.sortedByDescending { it.time }
        if (unpinned.size > MAX) clips.removeAll(unpinned.drop(MAX).toSet())
        save()
    }

    @Synchronized
    fun togglePin(text: String) {
        load()
        val i = clips.indexOfFirst { it.text == text }
        if (i >= 0) { clips[i] = clips[i].copy(pinned = !clips[i].pinned); save() }
    }

    @Synchronized
    fun remove(text: String) { load(); clips.removeAll { it.text == text }; save() }

    /** Clear history; pinned items stay unless [includingPinned]. */
    @Synchronized
    fun clear(includingPinned: Boolean = false) {
        load()
        if (includingPinned) clips.clear() else clips.removeAll { !it.pinned }
        save()
    }

    private fun save() {
        if (!unlocked()) return
        try {
            val arr = JSONArray()
            clips.forEach { arr.put(JSONObject().put("t", it.text).put("at", it.time).put("pin", it.pinned)) }
            file.writeText(arr.toString())
            stamp = file.lastModified()
        } catch (t: Throwable) { Log.e("PhysicalKeyPro", "save clipboard", t) }
    }

    companion object { const val MAX = 30 }
}
