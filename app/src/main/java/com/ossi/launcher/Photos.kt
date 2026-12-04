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

    /** Originals + crop settings, so a photo can be edited again later from the phone. */
    fun origDir(ctx: Context): File = File(dir(ctx), "orig").apply { mkdirs() }

    /** Deletes a photo together with its original and crop settings. */
    fun delete(ctx: Context, name: String) {
        File(dir(ctx), name).delete()
        File(origDir(ctx), name).delete()
        File(origDir(ctx), name.removeSuffix(".jpg") + ".json").delete()
    }

    fun list(ctx: Context): List<File> =
        (dir(ctx).listFiles { f -> f.isFile && f.length() > 0 && f.name.endsWith(".jpg") } ?: emptyArray())
            .sortedBy { it.name }

    fun safeName(name: String?): String? {
        if (name.isNullOrBlank()) return null
        if (!name.matches(Regex("[A-Za-z0-9_.-]{1,80}"))) return null
        if (name.contains("..")) return null
        return name
    }

    /** Choices for "change photo every": seconds, 0 = fixed (photo stays). */
    val INTERVALS = listOf(1, 3, 5, 10, 0)

    fun intervalSec(ctx: Context): Int {
        val v = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_INTERVAL, 5)
        return if (v in INTERVALS) v else if (v > 10) 10 else 5   // older versions had 20 s, 1 min …
    }

    fun setIntervalSec(ctx: Context, s: Int) {
        if (s !in INTERVALS) return
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY_INTERVAL, s).apply()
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

    /**
     * Fits the photo to the screen according to Settings → Photos → "Show photos":
     * 0 auto (portrait = whole photo on a blurred copy, landscape = fill), 1 fill & crop, 2 always whole photo.
     */
    fun forScreen(src: Bitmap, W: Int, H: Int): Bitmap {
        val mode = Prefs.int("photoFit", 0)
        val portraitish = src.width.toFloat() / src.height < W.toFloat() / H * 0.8f
        val fit = mode == 2 || (mode == 0 && portraitish)
        if (!fit) return src
        val out = Bitmap.createBitmap(W, H, Bitmap.Config.RGB_565)
        val cv = android.graphics.Canvas(out)
        val p = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
        fun rect(sc: Float): android.graphics.RectF {
            val w = src.width * sc; val h = src.height * sc
            return android.graphics.RectF((W - w) / 2, (H - h) / 2, (W + w) / 2, (H + h) / 2)
        }
        val tiny = Bitmap.createScaledBitmap(src, maxOf(1, src.width / 40), maxOf(1, src.height / 40), true)
        cv.drawBitmap(tiny, null, rect(maxOf(W.toFloat() / src.width, H.toFloat() / src.height)), p)
        cv.drawColor(0x66000000)
        cv.drawBitmap(src, null, rect(minOf(W.toFloat() / src.width, H.toFloat() / src.height)), p)
        return out
    }
}
