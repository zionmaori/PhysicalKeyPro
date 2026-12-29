package com.zion.physicalkeypro

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Voice notes, saved as text in a private file on this phone. No sound is kept. */
class NoteStore(context: Context) {

    data class Note(val text: String, val time: Long)

    private val path = File(context.filesDir, "voice_notes.json")
    private val file = AtomicFile(path) // a crash while saving never loses the notes already there

    /** Newest first. */
    fun all(): List<Note> = read().sortedByDescending { it.time }

    /** Returns false if the note couldn't be saved. */
    fun add(text: String): Boolean = write(read() + Note(text, System.currentTimeMillis()))

    fun remove(note: Note): Boolean = write(read() - note)

    private fun read(): List<Note> {
        if (!path.exists()) return emptyList()
        return try {
            val arr = JSONArray(String(file.readFully()))
            (0 until arr.length()).map { i -> arr.getJSONObject(i).let { Note(it.getString("t"), it.getLong("at")) } }
        } catch (t: Throwable) {
            Log.e("PhysicalKeyPro", "voice notes", t)
            // Unreadable: set it aside rather than overwrite it with the next note.
            path.renameTo(File(path.path + ".damaged"))
            emptyList()
        }
    }

    private fun write(notes: List<Note>): Boolean = try {
        val arr = JSONArray()
        notes.forEach { arr.put(JSONObject().put("t", it.text).put("at", it.time)) }
        val out = file.startWrite()
        try { out.write(arr.toString().toByteArray()); file.finishWrite(out) } catch (t: Throwable) { file.failWrite(out); throw t }
        true
    } catch (t: Throwable) { Log.e("PhysicalKeyPro", "save voice note", t); false }
}
