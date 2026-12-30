package com.zion.physicalkeypro

import android.Manifest
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.PersistableBundle
import android.provider.Settings
import android.util.Log
import android.view.inputmethod.InputMethodManager

/**
 * Keeps PhysicalKeyPro as the selected keyboard.
 *
 * Android only lets an app change the keyboard after a one-time adb grant:
 *   adb shell pm grant com.zion.physicalkeypro android.permission.WRITE_SECURE_SETTINGS
 * With it, we switch back whenever another keyboard (usually Kika) takes over: a few seconds
 * after the keyboard is closed by the system, after restart/unlock/update, every 15 minutes,
 * and when the settings screen opens. Voice keyboards are left alone, since you picked those.
 * Every takeover is logged so the cause is visible in Settings › Stay selected.
 */
object KeepSelected {
    private const val TAG = "PhysicalKeyPro"
    private const val JOB_CHECK_SOON = 1001
    private const val JOB_PERIODIC = 1002
    private const val LOG_KEY = "takeover_log"

    fun myId(context: Context) = ComponentName(context, KeyboardService::class.java).flattenToShortString()

    fun canRestore(context: Context) =
        context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    fun currentId(context: Context): String? = try {
        Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
    } catch (t: Throwable) {
        Log.e(TAG, "current keyboard", t)
        // The keyboard in use is always running, so this still tells whether it's us.
        if (KeyboardService.instance != null) myId(context) else null
    }

    fun isSelected(context: Context) = currentId(context) == myId(context)

    /**
     * Keyboards turned on in Android's list. Asked from the input method service: reading the
     * setting itself throws a SecurityException on Android 14+ (except in Android Studio builds).
     */
    private fun enabledIds(context: Context): List<String> = try {
        context.getSystemService(InputMethodManager::class.java)?.enabledInputMethodList?.map { it.id }.orEmpty()
    } catch (t: Throwable) { Log.e(TAG, "enabled keyboards", t); emptyList() }

    fun isEnabled(context: Context) = myId(context) in enabledIds(context)

    /** True for Google voice typing and other voice-only keyboards. */
    fun isVoiceKeyboard(id: String?) = id != null && (id.contains("voice", ignoreCase = true) ||
        id.startsWith("com.google.android.googlequicksearchbox"))

    /** Is another, non-voice keyboard enabled (e.g. Kika)? It's what Android falls back to. */
    fun otherKeyboards(context: Context): List<String> =
        enabledIds(context).filter { it != myId(context) && !isVoiceKeyboard(it) }

    /** Check now: log a takeover and switch back if allowed. Returns true if we're selected afterwards. */
    fun check(context: Context, reason: String): Boolean {
        val prefs = Prefs(context)
        val current = currentId(context)
        if (current == myId(context)) return true
        if (current == null || isVoiceKeyboard(current)) {
            log(context, current, restored = false, reason = "$reason · voice keyboard, left alone")
            return false
        }
        val restored = prefs.autoSwitchBack && restore(context)
        log(context, current, restored, reason)
        return restored
    }

    /** Make PhysicalKeyPro enabled and selected. */
    fun restore(context: Context): Boolean {
        if (!canRestore(context)) return false
        return try {
            val cr = context.contentResolver
            val me = myId(context)
            val enabled = enabledIds(context)
            if (me !in enabled) {
                // An empty list means it couldn't be read: don't risk turning the other keyboards off.
                if (enabled.isEmpty()) return false
                Settings.Secure.putString(cr, Settings.Secure.ENABLED_INPUT_METHODS, (enabled + me).joinToString(":"))
            }
            Settings.Secure.putString(cr, Settings.Secure.DEFAULT_INPUT_METHOD, me)
            true
        } catch (t: Throwable) {
            Log.e(TAG, "auto-restore failed", t)
            false
        }
    }

    // ----- scheduling -----

    /** Called when the keyboard service is torn down: look again in a few seconds. */
    fun checkSoon(context: Context, reason: String) {
        val extras = PersistableBundle().apply { putString("reason", reason) }
        val job = JobInfo.Builder(JOB_CHECK_SOON, ComponentName(context, TakeoverJob::class.java))
            .setMinimumLatency(3_000).setOverrideDeadline(10_000).setExtras(extras).build()
        try { context.getSystemService(JobScheduler::class.java)?.schedule(job) } catch (t: Throwable) { Log.e(TAG, "schedule", t) }
    }

    /** A gentle safety net every 15 minutes (the shortest Android allows). */
    fun schedulePeriodic(context: Context) {
        val js = context.getSystemService(JobScheduler::class.java) ?: return
        if (js.getPendingJob(JOB_PERIODIC) != null) return
        val extras = PersistableBundle().apply { putString("reason", "Periodic check") }
        val job = JobInfo.Builder(JOB_PERIODIC, ComponentName(context, TakeoverJob::class.java))
            .setPeriodic(15 * 60 * 1000L).setPersisted(true).setExtras(extras).build()
        try { js.schedule(job) } catch (t: Throwable) { Log.e(TAG, "schedule periodic", t) }
    }

    // ----- takeover log -----

    data class Entry(val time: Long, val by: String, val restored: Boolean, val reason: String)

    private fun log(context: Context, by: String?, restored: Boolean, reason: String) {
        val prefs = Prefs(context)
        val line = listOf(System.currentTimeMillis(), friendlyName(context, by), if (restored) 1 else 0, reason.replace('|', '/')).joinToString("|")
        val lines = (listOf(line) + prefs.sp.getString(LOG_KEY, "").orEmpty().lines().filter { it.isNotBlank() }).take(12)
        prefs.sp.edit().putString(LOG_KEY, lines.joinToString("\n")).apply()
    }

    fun entries(context: Context): List<Entry> =
        Prefs(context).sp.getString(LOG_KEY, "").orEmpty().lines().mapNotNull { l ->
            val p = l.split('|')
            if (p.size < 4) null else Entry(p[0].toLongOrNull() ?: 0, p[1], p[2] == "1", p[3])
        }

    /** "com.kika…/…Service" → the app's label, e.g. "Kika Keyboard". */
    fun friendlyName(context: Context, id: String?): String {
        if (id.isNullOrEmpty()) return "No keyboard"
        val pkg = id.substringBefore('/')
        return try {
            val pm = context.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
        } catch (t: Throwable) { pkg }
    }
}

/** Runs a takeover check off the main keyboard process. */
class TakeoverJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        KeepSelected.check(this, params.extras.getString("reason") ?: "Check")
        return false
    }
    override fun onStopJob(params: JobParameters) = false
}

/** After a restart, after unlock and after the app is updated (e.g. from Android Studio). */
class KeepSelectedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val reason = when (intent.action) {
            Intent.ACTION_LOCKED_BOOT_COMPLETED, Intent.ACTION_BOOT_COMPLETED -> "After restart"
            Intent.ACTION_USER_UNLOCKED -> "After unlock"
            Intent.ACTION_MY_PACKAGE_REPLACED -> "After app update"
            else -> "Check"
        }
        KeepSelected.check(context, reason)
        if (KeepSelected.canRestore(context)) KeepSelected.schedulePeriodic(context)
    }
}
