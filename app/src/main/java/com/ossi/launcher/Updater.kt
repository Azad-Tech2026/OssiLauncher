package com.ossi.launcher

import android.app.Activity
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.Settings
import android.widget.Toast
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Self-update from GitHub Releases, same idea as Ossi TV:
 * every build is a release tagged b<versionCode>; if the latest tag is newer
 * than the installed version, the APK is downloaded and the installer is opened.
 */
object Updater {
    const val REPO = "Azad-Tech2026/OssiLauncher"
    private const val PREFS = "ossi"
    private val main = Handler(Looper.getMainLooper())

    data class Release(val code: Long, val name: String, val apkUrl: String)

    fun installedCode(ctx: Context): Long {
        val pi = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        return if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode else @Suppress("DEPRECATION") pi.versionCode.toLong()
    }

    fun installedName(ctx: Context): String =
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: ""

    /** Checks at most every [minMinutes] minutes unless [force]. Calls back on the main thread with a newer release or null. */
    fun check(ctx: Context, force: Boolean = false, minMinutes: Int = 5, cb: (Release?) -> Unit) {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (!force && now - p.getLong("lastCheck", 0) < minMinutes * 60_000L) {
            cb(cached(ctx)); return
        }
        val app = ctx.applicationContext
        Thread {
            var rel: Release? = null
            try {
                val c = URL("https://api.github.com/repos/$REPO/releases/latest").openConnection() as HttpURLConnection
                c.connectTimeout = 10000; c.readTimeout = 15000
                c.setRequestProperty("Accept", "application/vnd.github+json")
                if (c.responseCode == 200) {
                    val j = JSONObject(c.inputStream.bufferedReader().readText())
                    val code = j.optString("tag_name").filter { it.isDigit() }.toLongOrNull() ?: 0
                    val assets = j.optJSONArray("assets")
                    var url: String? = null
                    if (assets != null) for (i in 0 until assets.length()) {
                        val a = assets.getJSONObject(i)
                        if (a.optString("name").endsWith(".apk")) { url = a.optString("browser_download_url"); break }
                    }
                    if (url != null) rel = Release(code, j.optString("name"), url)
                }
                c.disconnect()
                val ed = p.edit().putLong("lastCheck", now)
                val r = rel
                if (r != null) ed.putLong("relCode", r.code).putString("relName", r.name).putString("relUrl", r.apkUrl)
                ed.apply()
            } catch (_: Throwable) { }
            val newer = rel?.takeIf { it.code > installedCode(app) }
            main.post { cb(newer) }
        }.start()
    }

    private fun cached(ctx: Context): Release? {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val code = p.getLong("relCode", 0)
        val url = p.getString("relUrl", null) ?: return null
        return if (code > installedCode(ctx)) Release(code, p.getString("relName", "") ?: "", url) else null
    }

    fun apkFile(ctx: Context) = File(ctx.cacheDir, "update.apk")

    /** Downloads the APK (following GitHub's redirects), reporting percent on the main thread; 100 = ready to install, -2 = failed. */
    fun downloadAndInstall(act: Activity, rel: Release, file: File = apkFile(act), progress: (Int) -> Unit) {
        Thread {
            var ok = false
            try {
                var u = rel.apkUrl
                var c: HttpURLConnection? = null
                for (hop in 0 until 6) {
                    val cc = URL(u).openConnection() as HttpURLConnection
                    cc.instanceFollowRedirects = false
                    cc.connectTimeout = 15000; cc.readTimeout = 30000
                    val code = cc.responseCode
                    if (code in 300..399) { u = cc.getHeaderField("Location"); cc.disconnect(); continue }
                    if (code != 200) throw Exception("HTTP $code")
                    c = cc; break
                }
                val conn = c ?: throw Exception("redirects")
                val total = conn.contentLength.toLong()
                val f = file
                conn.inputStream.use { inp ->
                    f.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024)
                        var done = 0L; var last = -1
                        while (true) {
                            val n = inp.read(buf); if (n < 0) break
                            out.write(buf, 0, n); done += n
                            val pct = if (total > 0) minOf(99, (done * 100 / total).toInt()) else -1
                            if (pct != last) { last = pct; main.post { progress(pct) } }
                        }
                    }
                }
                conn.disconnect()
                ok = true
            } catch (_: Throwable) { }
            main.post {
                if (ok) progress(100) else {
                    progress(-2)
                    Toast.makeText(act, T.s("update_fail"), Toast.LENGTH_LONG).show()
                }
            }
        }.start()
    }

    fun install(act: Activity, name: String = "update.apk", permMsg: String = T.s("update_perm")) {
        val f = File(act.cacheDir, name)
        if (!f.exists()) return
        if (Build.VERSION.SDK_INT >= 26 && !act.packageManager.canRequestPackageInstalls()) {
            Toast.makeText(act, permMsg, Toast.LENGTH_LONG).show()
            try {
                act.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + act.packageName)))
            } catch (_: Throwable) {
                try { act.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS)) } catch (_: Throwable) { }
            }
            return
        }
        try {
            val uri = Uri.parse("content://${act.packageName}.apk/$name")
            act.startActivity(Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            })
        } catch (e: Throwable) {
            Toast.makeText(act, T.s("installer_fail") + ": " + e.message, Toast.LENGTH_LONG).show()
        }
    }
}

/** Serves only the downloaded update APK to the system installer (no AndroidX needed). */
class ApkProvider : ContentProvider() {
    /** only these two files are ever handed to the installer */
    private val FILES = setOf("update.apk", OssiTvInstall.FILE)
    override fun onCreate() = true
    override fun getType(uri: Uri) = "application/vnd.android.package-archive"
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
        val ctx = context ?: return null
        val name = uri.lastPathSegment ?: return null
        if (name !in FILES) return null
        return ParcelFileDescriptor.open(File(ctx.cacheDir, name), ParcelFileDescriptor.MODE_READ_ONLY)
    }
    override fun query(uri: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? {
        val ctx = context ?: return null
        val name = uri.lastPathSegment?.takeIf { it in FILES } ?: return null
        val f = File(ctx.cacheDir, name)
        return android.database.MatrixCursor(arrayOf("_display_name", "_size")).apply { addRow(arrayOf<Any>(name, f.length())) }
    }
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<out String>?) = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<out String>?) = 0
}
