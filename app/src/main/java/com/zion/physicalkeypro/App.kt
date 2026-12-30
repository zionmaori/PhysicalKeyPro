package com.zion.physicalkeypro

import android.app.Application
import android.os.Build
import android.util.Log

/** Remembers the error if anything in the app crashes, so Settings can show it next time. */
class App : Application() {
    override fun onCreate() {
        super.onCreate()
        val system = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try { saveError(this, error) } catch (_: Throwable) {}
            system?.uncaughtException(thread, error)
        }
    }

    companion object {
        /** Saved right away (commit, not apply): the app may be closing. Returns what was saved. */
        fun saveError(c: android.content.Context, error: Throwable): String {
            Log.e("PhysicalKeyPro", "error", error)
            val text = "${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (${Build.VERSION.SDK_INT})\n" +
                Log.getStackTraceString(error).take(4000)
            try { Prefs(c).sp.edit().putString("last_error", text).commit() } catch (_: Throwable) {}
            return text
        }
    }
}
