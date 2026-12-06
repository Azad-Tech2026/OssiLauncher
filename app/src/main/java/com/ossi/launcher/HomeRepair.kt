package com.ossi.launcher

import android.Manifest
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Log

/**
 * Keeps the Home button fast.
 *
 * Android lets an accessibility service open a screen right after Home (no 5-second block) only
 * because it is exempted when the system BINDS the service (AccessibilityServiceConnection.bindLocked →
 * setAllowAppSwitches). If Ossi's process dies (memory, an app-op change such as
 * REQUEST_INSTALL_PACKAGES, a crash), the service is restarted automatically but the exemption
 * is dropped (onServiceDisconnected) and never given back → Home takes 5 seconds again.
 *
 * With WRITE_SECURE_SETTINGS (granted once via ADB) Ossi switches its own service off and on:
 * a fresh bind, so the exemption is back. It also switches the service on again by itself after
 * an update or a reset, so no ADB command is needed any more.
 */
object HomeRepair {
    private const val TAG = "OssiHome"
    private const val PREFS = "ossi_home"
    private const val GUARD = 20_000L
    private val main = Handler(Looper.getMainLooper())

    fun canWrite(ctx: Context) =
        ctx.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    private fun me(ctx: Context) = ComponentName(ctx, HomeWatchService::class.java)

    private fun enabledList(ctx: Context): MutableList<String> =
        (Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: "")
            .split(':').map { it.trim() }.filter { it.isNotEmpty() }.toMutableList()

    private fun isMe(ctx: Context, s: String) = ComponentName.unflattenFromString(s) == me(ctx)

    fun isEnabled(ctx: Context) = try { enabledList(ctx).any { isMe(ctx, it) } } catch (_: Throwable) { false }

    /**
     * Puts the Home service back in the enabled list if it is missing (after an update, a reset…).
     * Not in the 1.5 s right after our own "off" (that would undo the re-bind) unless [force].
     */
    fun ensureEnabled(ctx: Context, force: Boolean = false): Boolean {
        if (!canWrite(ctx)) return false
        if (!force && sinceRebind(ctx) in 0L..1400L) return true
        return try {
            val cr = ctx.contentResolver
            val list = enabledList(ctx)
            if (list.none { isMe(ctx, it) }) {
                list += me(ctx).flattenToString()
                Settings.Secure.putString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, list.joinToString(":"))
                Log.i(TAG, "repair: Home service switched on")
            }
            if (Settings.Secure.getInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 0) != 1)
                Settings.Secure.putInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
            true
        } catch (t: Throwable) { Log.w(TAG, "repair failed: $t"); false }
    }

    private fun sinceRebind(ctx: Context): Long =
        System.currentTimeMillis() - ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong("rebindAt", 0)

    /** True for ~20 s after our own off/on (the next connect is that one: nothing more to do). */
    fun justRebound(ctx: Context): Boolean = sinceRebind(ctx) in 0L..GUARD

    /** Service off and on again = fresh bind = Home without the 5 seconds. At most every 20 s. */
    fun rebind(ctx: Context, why: String) {
        val app = ctx.applicationContext
        if (!canWrite(app) || justRebound(app)) return
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putLong("rebindAt", System.currentTimeMillis()).commit()
        try {
            val others = enabledList(app).filterNot { isMe(app, it) }
            Settings.Secure.putString(app.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, others.joinToString(":"))
            Log.i(TAG, "repair: re-binding the Home service ($why)")
        } catch (t: Throwable) { Log.w(TAG, "repair failed: $t"); return }
        // On again in 1.5 s; the alarm is a safety net in case this process is paused or killed meanwhile.
        main.postDelayed({ ensureEnabled(app, force = true) }, 1500)
        try {
            val am = app.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val pi = PendingIntent.getBroadcast(app, 9, Intent(app, RepairReceiver::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            am.setExact(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + 3000, pi)
        } catch (_: Throwable) { }
    }
}

/** Switches the Home service back on: safety alarm after a re-bind, and after every update of Ossi. */
class RepairReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        HomeRepair.ensureEnabled(ctx, force = true)
    }
}
