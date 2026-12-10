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
    private val MS = longArrayOf(5 * 60_000L, 10 * 60_000L, 20 * 60_000L, 30 * 60_000L, 60 * 60_000L, 120 * 60_000L, 240 * 60_000L, NEVER)

    fun labels(): List<String> = listOf("fs_5", "fs_10", "fs_20", "fs_30", "fs_60", "fs_120", "fs_240", "fs_never").map(T::s)

    private fun current(ctx: Context): Long = try { Settings.Secure.getLong(ctx.contentResolver, KEY, -2L) } catch (_: Throwable) { -2L }

    /** chosen option; not chosen yet: what the device has now (20 min by default) */
    fun index(ctx: Context): Int {
        val chosen = Prefs.int("fireSleep", -1)
        if (chosen in MS.indices) return chosen
        val cur = current(ctx)
        if (cur == -2L) return 2
        if (cur <= 0L || cur >= NEVER) return MS.size - 1
        return MS.indices.minByOrNull { Math.abs(MS[it] - cur) } ?: 2
    }

    /** false = no permission to change it */
    fun set(ctx: Context, i: Int): Boolean {
        val ok = write(ctx, MS[i.coerceIn(0, MS.size - 1)])
        if (ok) Prefs.setInt("fireSleep", i)
        return ok
    }

    private fun write(ctx: Context, v: Long): Boolean = try {
        Settings.Secure.putLong(ctx.contentResolver, KEY, v)
    } catch (e: Throwable) { Log.w("OssiSleep", "can't write $KEY: $e"); false }

    /** On launcher start: put the chosen value back if something changed it. */
    fun reapply(ctx: Context) {
        val i = Prefs.int("fireSleep", -1)
        if (i !in MS.indices) return
        if (current(ctx) != MS[i]) write(ctx, MS[i])
    }
}
