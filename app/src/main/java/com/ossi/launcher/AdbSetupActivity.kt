package com.ossi.launcher

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Home-button / autostart setup. Amazon blocks apps from using the Fire TV's own ADB,
 * so the one-time commands must come from another device (laptop or phone).
 * This screen shows what is already active and exactly what to send.
 */
class AdbSetupActivity : Activity() {

    private val checks = ArrayList<Pair<TextView, () -> Boolean>>()

    private fun dp(v: Float) = Ui.dp(this, v)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.init(this)
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xFF0B1020.toInt(), 0xFF121833.toInt(), 0xFF0B1020.toInt()))
            setPadding(dp(44f), dp(28f), dp(44f), dp(20f))
            clipChildren = false
        }
        Ui.direction(page)

        // Status column
        val left = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false }
        left.addView(Ui.text(this, T.s("adb_title"), 26f, bold = true))
        left.addView(Ui.text(this, T.s("adb_why"), 14f, color = 0xBBFFFFFF.toInt()).apply { setPadding(0, dp(8f), 0, dp(14f)) })
        fun check(key: String, test: () -> Boolean) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14f), dp(9f), dp(14f), dp(9f))
                background = GradientDrawable().apply { cornerRadius = dp(12f).toFloat(); setColor(0x0FFFFFFF) }
            }
            val mark = Ui.text(this, "", 18f, bold = true)
            row.addView(mark, LinearLayout.LayoutParams(dp(32f), -2))
            row.addView(Ui.text(this, T.s(key), 16f))
            left.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6f) })
            checks += mark to test
        }
        check("adb_s2") { homeActive() }
        check("adb_s6") { HomeRepair.canWrite(this) }
        check("adb_s1") { Settings.canDrawOverlays(this) }
        check("adb_s4") { Build.VERSION.SDK_INT < 26 || packageManager.canRequestPackageInstalls() }
        check("adb_s5") { checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED }
        check("tool_files") { Build.VERSION.SDK_INT < 30 || android.os.Environment.isExternalStorageManager() }

        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; clipChildren = false; clipToPadding = false
            setPadding(dp(4f), dp(14f), dp(4f), dp(8f))
        }
        val dev = Ui.navChip(this, T.s("adb_open_dev"), getDrawable(R.drawable.ic_settings)) {
            HomeWatchService.allowAmazon()
            try { startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            catch (_: Throwable) { try { startActivity(Intent(Settings.ACTION_SETTINGS)) } catch (_: Throwable) { } }
        }
        buttons.addView(dev)
        left.addView(buttons)
        page.addView(left, LinearLayout.LayoutParams(dp(400f), -1))

        // How-to column
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply { cornerRadius = dp(20f).toFloat(); setColor(0x14FFFFFF) }
            setPadding(dp(24f), dp(18f), dp(24f), dp(18f))
        }
        val ip = PhotoHost.localIp() ?: "?"
        box.addView(Ui.text(this, T.s("adb_pc_title"), 18f, bold = true, color = Ui.accent))
        box.addView(Ui.text(this, T.f("adb_pc_steps", ip), 14.5f, color = 0xE6FFFFFF.toInt()).apply {
            setPadding(0, dp(6f), 0, dp(14f)); setLineSpacing(0f, 1.25f)
        })
        box.addView(Ui.text(this, T.s("adb_phone_title"), 18f, bold = true, color = Ui.accent))
        box.addView(Ui.text(this, T.f("adb_phone_conn", ip), 14.5f, color = 0xE6FFFFFF.toInt()).apply {
            setPadding(0, dp(6f), 0, 0); setLineSpacing(0f, 1.2f)
        })
        // Order matters: REQUEST_INSTALL_PACKAGES restarts the app (Android 11), so the Home service is
        // switched on LAST. WRITE_SECURE_SETTINGS first: from then on Ossi repairs the service itself.
        val cmds = listOf(
            "pm grant $packageName android.permission.WRITE_SECURE_SETTINGS",
            "appops set $packageName REQUEST_INSTALL_PACKAGES allow",
            "appops set $packageName SYSTEM_ALERT_WINDOW allow",
            "appops set $packageName MANAGE_EXTERNAL_STORAGE allow",
            "appops set $packageName GET_USAGE_STATS allow",
            "pm grant $packageName android.permission.ACCESS_FINE_LOCATION",
            "settings put secure enabled_accessibility_services $packageName/$packageName.HomeWatchService",
            "settings put secure accessibility_enabled 1",
        )
        box.addView(Ui.text(this, cmds.joinToString("\n"), 12.5f, color = 0xFFD7DEE8.toInt()).apply {
            typeface = android.graphics.Typeface.MONOSPACE
            layoutDirection = View.LAYOUT_DIRECTION_LTR; textDirection = View.TEXT_DIRECTION_LTR
            setPadding(0, dp(6f), 0, 0); setLineSpacing(0f, 1.2f)
        })
        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false; addView(box) }
        page.addView(scroll, LinearLayout.LayoutParams(0, -1, 1f).apply { marginStart = dp(28f) })

        setContentView(page)
        Ui.hideSystemUi(page)
        dev.post { dev.requestFocus() }
    }

    override fun onResume() {
        super.onResume()
        HomeRepair.ensureEnabled(this)
        for ((mark, test) in checks) {
            val ok = try { test() } catch (_: Throwable) { false }
            mark.text = if (ok) "✓" else "✗"
            mark.setTextColor(if (ok) 0xFF3DDC84.toInt() else 0xFFFF5370.toInt())
        }
    }

    private fun homeActive(): Boolean = try {
        Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            ?.contains(packageName) == true
    } catch (_: Throwable) { false }
}
