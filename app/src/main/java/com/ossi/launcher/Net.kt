package com.ossi.launcher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Executors

/** Small helpers for the free web services (weather, cities, football). Results come back on the main thread. */
object Net {
    private val pool = Executors.newFixedThreadPool(3)
    private val main = Handler(Looper.getMainLooper())

    fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    fun getText(url: String, timeoutMs: Int = 10000): String? = try {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = timeoutMs; c.readTimeout = timeoutMs
        c.setRequestProperty("User-Agent", "OssiLauncher/1.0 (Fire TV)")
        c.setRequestProperty("Accept", "application/json")
        try {
            if (c.responseCode in 200..299) c.inputStream.bufferedReader().use { it.readText() } else null
        } finally { c.disconnect() }
    } catch (_: Throwable) { null }

    /** GET JSON in the background, answer on the main thread (null = failed). */
    fun json(url: String, done: (JSONObject?) -> Unit) {
        pool.execute {
            val o = getText(url)?.let { try { JSONObject(it) } catch (_: Throwable) { null } }
            main.post { done(o) }
        }
    }

    /** Small image (team logo) with a file cache. */
    fun bitmap(ctx: Context, url: String, key: String, done: (Bitmap?) -> Unit) {
        val f = File(File(ctx.cacheDir, "img").apply { mkdirs() }, key.replace(Regex("[^A-Za-z0-9_.-]"), "_") + ".png")
        pool.execute {
            var b: Bitmap? = if (f.isFile) BitmapFactory.decodeFile(f.path) else null
            if (b == null) try {
                val c = URL(url).openConnection() as HttpURLConnection
                c.connectTimeout = 8000; c.readTimeout = 8000
                val bytes = c.inputStream.use { it.readBytes() }
                c.disconnect()
                val opts = BitmapFactory.Options().apply { inSampleSize = 1 }
                var raw = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
                if (raw != null && raw.width > 160) raw = Bitmap.createScaledBitmap(raw, 160, 160 * raw.height / raw.width, true)
                if (raw != null) { f.outputStream().use { raw.compress(Bitmap.CompressFormat.PNG, 100, it) } }
                b = raw
            } catch (_: Throwable) { }
            main.post { done(b) }
        }
    }

    /** Small cache that does not touch the settings (so screens are not rebuilt). */
    fun cache(ctx: Context) = ctx.getSharedPreferences("ossi_cache", Context.MODE_PRIVATE)
}
