package com.ossi.launcher

import android.content.Context
import android.provider.Settings
import android.util.Log

/**
 * Sleep of the Fire TV (System → "Fire TV sleep"): how long it may stay without a button before it
 * goes to sleep. Written to the device setting sleep_timeout (needs WRITE_SECURE_SETTINGS, which the
 * Home-button setup grants once). The launcher puts it back by itself if Fire OS changes it.
 * While the radio plays the screen stays on anyway.
 */
object FireSleep {
    private const val KEY = "sleep_timeout"
    /** "never" = the same huge value Fire OS uses for its own "never" screen timeout */
    private const val NEVER = 2147460000L
    /** only a few choices (small window): 30 min, 1 h, 4 h, never */
    private val MS = longArrayOf(30 * 60_000L, 60 * 60_000L, 240 * 60_000L, NEVER)
    private val OLD = longArrayOf(5 * 60_000L, 10 * 60_000L, 20 * 60_000L, 30 * 60_000L, 60 * 60_000L, 120 * 60_000L, 240 * 60_000L, NEVER)
    private const val PREF = "fireSleep2"

    fun labels(): List<String> = listOf("fs_30", "fs_60", "fs_240", "fs_never").map(T::s)

    private fun nearest(v: Long) = MS.indices.minByOrNull { Math.abs(MS[it] - v) } ?: 1

    /** the chosen option (also from 1.1.20, which had more choices); -1 = never chosen */
    private fun chosen(): Int {
        val c = Prefs.int(PREF, -1)
        if (c in MS.indices) return c
        val old = Prefs.int("fireSleep", -1)
        return if (old in OLD.indices) nearest(OLD[old]) else -1
    }

    private fun current(ctx: Context): Long = try { Settings.Secure.getLong(ctx.contentResolver, KEY, -2L) } catch (_: Throwable) { -2L }

    /** chosen option; not chosen yet: what the device has now (20 min by default) */
    fun index(ctx: Context): Int {
        val c = chosen()
        if (c >= 0) return c
        val cur = current(ctx)
        if (cur == -2L) return 0
        if (cur <= 0L || cur >= NEVER) return MS.size - 1
        return nearest(cur)
    }

    /** false = no permission to change it */
    fun set(ctx: Context, i: Int): Boolean {
        val ok = write(ctx, MS[i.coerceIn(0, MS.size - 1)])
        if (ok) Prefs.setInt(PREF, i)
        return ok
    }

    private fun write(ctx: Context, v: Long): Boolean = try {
        Settings.Secure.putLong(ctx.contentResolver, KEY, v)
    } catch (e: Throwable) { Log.w("OssiSleep", "can't write $KEY: $e"); false }

    /** On launcher start: put the chosen value back if something changed it. */
    fun reapply(ctx: Context) {
        val i = chosen()
        if (i !in MS.indices) return
        if (current(ctx) != MS[i]) write(ctx, MS[i])
    }
}
