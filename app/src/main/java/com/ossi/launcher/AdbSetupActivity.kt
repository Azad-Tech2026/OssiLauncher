package com.ossi.launcher

import android.app.Activity
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import dadb.AdbKeyPair
import dadb.Dadb
import java.io.File
import kotlin.concurrent.thread

/**
 * Sends the one-time setup commands to the Fire TV's own ADB (127.0.0.1:5555),
 * so no PC or third-party app is needed. The Fire TV asks once to allow the connection.
 */
class AdbSetupActivity : Activity() {

    private val main = Handler(Looper.getMainLooper())
    private lateinit var status: TextView
    private val marks = ArrayList<TextView>()
    @Volatile private var busy = false

    private fun dp(v: Float) = Ui.dp(this, v)

    private val pkg get() = packageName
    private val service get() = "$pkg/$pkg.HomeWatchService"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.init(this)
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xFF0B1020.toInt(), 0xFF121833.toInt(), 0xFF0B1020.toInt()))
            setPadding(dp(60f), dp(34f), dp(60f), dp(20f))
        }
        Ui.direction(page)
        page.addView(Ui.text(this, T.s("adb_title"), 28f, bold = true))
        page.addView(Ui.text(this, T.s("adb_intro"), 16f, color = 0xCCFFFFFF.toInt()).apply { setPadding(0, dp(10f), 0, dp(16f)) })

        for (k in listOf("adb_s1", "adb_s2", "adb_s3", "adb_s4", "adb_s5")) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(16f), dp(9f), dp(16f), dp(9f))
                background = GradientDrawable().apply { cornerRadius = dp(12f).toFloat(); setColor(0x0FFFFFFF) }
            }
            val mark = Ui.text(this, "○", 18f, bold = true, color = 0x88FFFFFF.toInt())
            row.addView(mark, LinearLayout.LayoutParams(dp(34f), -2))
            row.addView(Ui.text(this, T.s(k), 16f))
            marks += mark
            page.addView(row, LinearLayout.LayoutParams(dp(560f), -2).apply { bottomMargin = dp(6f) })
        }

        status = Ui.text(this, "", 17f, bold = true).apply { setPadding(0, dp(14f), 0, dp(10f)) }
        page.addView(status)

        val buttons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; clipChildren = false; clipToPadding = false; setPadding(0, dp(6f), 0, dp(6f)) }
        val start = Ui.navChip(this, T.s("adb_start"), getDrawable(R.drawable.ic_check)) { runSetup() }
        buttons.addView(start)
        buttons.addView(Ui.navChip(this, T.s("adb_open_dev"), getDrawable(R.drawable.ic_settings)) {
            try { startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            catch (_: Throwable) { try { startActivity(Intent(Settings.ACTION_SETTINGS)) } catch (_: Throwable) { } }
        })
        buttons.addView(Ui.navChip(this, T.s("adb_off"), getDrawable(R.drawable.ic_info)) { turnOffAdb() })
        page.addView(buttons)

        setContentView(page)
        Ui.hideSystemUi(page)
        start.post { start.requestFocus() }
    }

    override fun onResume() {
        super.onResume()
        if (!busy) showAdbState()
    }

    private fun adbEnabled(): Boolean =
        try { Settings.Global.getInt(contentResolver, Settings.Global.ADB_ENABLED, 0) == 1 } catch (_: Throwable) { true }

    private fun showAdbState() {
        if (!adbEnabled()) { status.text = T.s("adb_need"); status.setTextColor(0xFFFFC857.toInt()) }
        else if (status.text.isNullOrEmpty() || status.currentTextColor == 0xFFFFC857.toInt()) status.text = ""
    }

    private fun mark(i: Int, ok: Boolean?) = main.post {
        marks.getOrNull(i)?.apply {
            text = when (ok) { null -> "…"; true -> "✓"; false -> "✗" }
            setTextColor(when (ok) { null -> 0xFFFFC857.toInt(); true -> 0xFF3DDC84.toInt(); false -> 0xFFFF5370.toInt() })
        }
    }

    private fun say(s: String, color: Int) = main.post { status.text = s; status.setTextColor(color) }

    private fun keyPair(): AdbKeyPair {
        val priv = File(filesDir, "adbkey")
        val pub = File(filesDir, "adbkey.pub")
        if (!priv.exists() || !pub.exists()) AdbKeyPair.generate(priv, pub)
        return AdbKeyPair.read(priv, pub)
    }

    private fun runSetup() {
        if (busy) return
        if (!adbEnabled()) { showAdbState(); return }
        busy = true
        marks.indices.forEach { i -> mark(i, null) }
        say(T.s("adb_connecting"), 0xFFFFC857.toInt())
        thread(isDaemon = true) {
            try {
                Dadb.create("127.0.0.1", 5555, keyPair()).use { adb ->
                    fun sh(cmd: String) = adb.shell(cmd)

                    // 1) start after boot (overlay permission lets the boot receiver open the launcher)
                    mark(0, sh("appops set $pkg SYSTEM_ALERT_WINDOW allow").exitCode == 0)

                    // 2) add our Home-button service, keeping any other enabled services
                    val current = sh("settings get secure enabled_accessibility_services").output.trim()
                    val list = current.split(':').map { it.trim() }
                        .filter { it.isNotEmpty() && it != "null" && it != service }
                    val merged = (list + service).joinToString(":")
                    mark(1, sh("settings put secure enabled_accessibility_services $merged").exitCode == 0)

                    // 3) accessibility on
                    mark(2, sh("settings put secure accessibility_enabled 1").exitCode == 0)

                    // 4) allow self-updates without asking
                    mark(3, sh("appops set $pkg REQUEST_INSTALL_PACKAGES allow").exitCode == 0)

                    // 5) Wi-Fi name on the Wi-Fi screen
                    mark(4, sh("pm grant $pkg android.permission.ACCESS_FINE_LOCATION").exitCode == 0)
                }
                say(T.s("adb_ok"), 0xFF3DDC84.toInt())
            } catch (e: Throwable) {
                say(T.f("adb_fail", e.message ?: e.javaClass.simpleName), 0xFFFF5370.toInt())
            } finally {
                busy = false
            }
        }
    }

    private fun turnOffAdb() {
        if (busy) return
        if (!adbEnabled()) { say(T.s("adb_off_done"), 0xFF3DDC84.toInt()); return }
        busy = true
        thread(isDaemon = true) {
            try {
                Dadb.create("127.0.0.1", 5555, keyPair()).use { it.shell("settings put global adb_enabled 0") }
            } catch (_: Throwable) {
                // The connection drops as soon as ADB turns off; that's expected.
            }
            busy = false
            main.postDelayed({
                if (!adbEnabled()) say(T.s("adb_off_done"), 0xFF3DDC84.toInt())
                else say(T.f("adb_fail", "adb"), 0xFFFF5370.toInt())
            }, 800)
        }
    }
}
