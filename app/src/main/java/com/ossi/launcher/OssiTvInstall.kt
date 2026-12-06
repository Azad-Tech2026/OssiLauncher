package com.ossi.launcher

import android.app.Activity
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import org.json.JSONArray
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * On a new Fire TV: while Ossi TV is not installed, the dock and "My apps" show an
 * "Install Ossi TV" card. It downloads the newest Ossi TV APK from GitHub and opens the installer.
 */
object OssiTvInstall {
    const val PKG = Matches.OSSI_TV
    const val FILE = "ossitv.apk"
    private const val REPO = "Azad-Tech2026/ossitv"
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var busy = false

    fun installed(ctx: Context) = try { ctx.packageManager.getPackageInfo(PKG, 0); true } catch (_: Throwable) { false }

    private fun file(ctx: Context) = File(ctx.cacheDir, FILE)

    /** Once installed: put Ossi TV first in the dock (only the first time) and drop the downloaded file. */
    fun afterInstall(ctx: Context) {
        if (!installed(ctx)) return
        val p = ctx.getSharedPreferences("ossi", Context.MODE_PRIVATE)
        if (p.getBoolean("otvReady", false)) {
            p.edit().putBoolean("otvReady", false).apply()
            file(ctx).delete()
            val list = AppRepo.pinned(ctx)
            if (PKG !in list) { list.add(0, PKG); AppRepo.savePinned(ctx, list) }
        }
    }

    fun start(act: Activity) {
        if (busy) return
        val p = act.getSharedPreferences("ossi", Context.MODE_PRIVATE)
        // already downloaded (e.g. the install permission was just granted): straight to the installer
        if (p.getBoolean("otvReady", false) && file(act).length() > 0) { install(act); return }
        busy = true
        val pill = pill(act, T.s("otv_dl0"))
        Thread {
            val url = try { apkUrl() } catch (_: Throwable) { null }
            main.post {
                if (url == null) { done(pill); Ui.toast(act, T.s("otv_fail")); return@post }
                Updater.downloadAndInstall(act, Updater.Release(0, "Ossi TV", url), file(act)) { pct ->
                    when {
                        pct == 100 -> { done(pill); p.edit().putBoolean("otvReady", true).apply(); install(act) }
                        pct == -2 -> done(pill)
                        pct >= 0 -> pill.text = T.f("otv_dl", pct)
                    }
                }
            }
        }.start()
    }

    private fun install(act: Activity) = Updater.install(act, FILE, T.s("otv_perm"))

    /** Newest release that carries an APK (the newest release may be the Windows one). */
    private fun apkUrl(): String? {
        val c = URL("https://api.github.com/repos/$REPO/releases?per_page=10").openConnection() as HttpURLConnection
        c.connectTimeout = 10000; c.readTimeout = 15000
        c.setRequestProperty("Accept", "application/vnd.github+json")
        try {
            if (c.responseCode != 200) return null
            val rels = JSONArray(c.inputStream.bufferedReader().readText())
            for (i in 0 until rels.length()) {
                val assets = rels.getJSONObject(i).optJSONArray("assets") ?: continue
                for (k in 0 until assets.length()) {
                    val a = assets.getJSONObject(k)
                    if (a.optString("name").endsWith(".apk")) return a.optString("browser_download_url")
                }
            }
            return null
        } finally { c.disconnect() }
    }

    /** Small progress pill at the bottom of the screen ("Ossi TV downloading 45%"). */
    private fun pill(act: Activity, text: String): TextView {
        val tv = Ui.text(act, text, 18f, bold = true).apply {
            setPadding(Ui.dp(act, 26f), Ui.dp(act, 12f), Ui.dp(act, 26f), Ui.dp(act, 12f))
            background = GradientDrawable().apply {
                cornerRadius = Ui.dp(act, 26f).toFloat(); setColor(0xF0101830.toInt()); setStroke(Ui.dp(act, 2f), Ui.accent)
            }
            elevation = Ui.dp(act, 30f).toFloat()
        }
        (act.window.decorView as ViewGroup).addView(tv, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_HORIZONTAL or Gravity.BOTTOM).apply {
            bottomMargin = Ui.dp(act, 150f)
        })
        return tv
    }

    private fun done(pill: TextView) {
        busy = false
        (pill.parent as? ViewGroup)?.removeView(pill)
    }
}
