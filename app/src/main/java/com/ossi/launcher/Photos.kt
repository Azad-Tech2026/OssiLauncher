package com.ossi.launcher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File

/** Background photos uploaded from the phone, stored privately in the app. */
object Photos {
    private const val PREFS = "ossi"
    private const val KEY_INTERVAL = "interval"

    fun dir(ctx: Context): File = File(ctx.filesDir, "photos").apply { mkdirs() }

    fun list(ctx: Context): List<File> =
        (dir(ctx).listFiles { f -> f.isFile && f.length() > 0 && f.name.endsWith(".jpg") } ?: emptyArray())
            .sortedBy { it.name }

    fun safeName(name: String?): String? {
        if (name.isNullOrBlank()) return null
        if (!name.matches(Regex("[A-Za-z0-9_.-]{1,80}"))) return null
        if (name.contains("..")) return null
        return name
    }

    fun intervalSec(ctx: Context): Int =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_INTERVAL, 20)

    fun setIntervalSec(ctx: Context, s: Int) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putInt(KEY_INTERVAL, s.coerceIn(5, 3600)).apply()
    }

    /** Decodes a photo scaled down to roughly the screen size to keep memory low and fades smooth. */
    fun decode(file: File, maxW: Int, maxH: Int): Bitmap? = try {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, o)
        var sample = 1
        while (o.outWidth / (sample * 2) >= maxW && o.outHeight / (sample * 2) >= maxH) sample *= 2
        BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.RGB_565
        })
    } catch (_: Throwable) { null }
}
