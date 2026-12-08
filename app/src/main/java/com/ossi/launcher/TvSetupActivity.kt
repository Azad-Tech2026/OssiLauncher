package com.ossi.launcher

import android.app.Activity
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Xiaomi TVs and any Android TV / Google TV: make Ossi the home screen with one button
 * (Android's own "default home app" question) and switch on the Home-button service if needed.
 * The result is shown right away. If a TV allows neither, the phone code (ADB) is shown too.
 */
class TvSetupActivity : Activity() {

    companion object {
        private const val REQ_HOME = 41

        /** The app Android opens for Home right now (null / "android" = nothing chosen yet). */
        fun currentHome(ctx: Context): ResolveInfo? = try {
            ctx.packageManager.resolveActivity(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY)
        } catch (_: Throwable) { null }

        fun isDefaultHome(ctx: Context) = currentHome(ctx)?.activityInfo?.packageName == ctx.packageName

        val isFireTv get() = Build.MANUFACTURER.equals("Amazon", ignoreCase = true)
    }

    private val checks = ArrayList<Pair<TextView, () -> Boolean>>()
    private lateinit var nowHome: TextView
    private lateinit var result: TextView
    private var waitingForService = false
    private val main = Handler(Looper.getMainLooper())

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

        // ---- status + the two buttons ----
        val left = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false }
        left.addView(Ui.text(this, T.s("tv_title"), 26f, bold = true))
        left.addView(Ui.text(this, T.s("tv_why"), 14f, color = 0xBBFFFFFF.toInt()).apply { setPadding(0, dp(8f), 0, dp(12f)) })
        if (isFireTv) left.addView(Ui.text(this, T.s("tv_fire_note"), 14f, bold = true, color = 0xFFFFC857.toInt()).apply {
            setPadding(0, 0, 0, dp(10f))
        })
        fun check(key: String, test: () -> Boolean) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14f), dp(9f), dp(14f), dp(9f))
                background = GradientDrawable().apply { cornerRadius = dp(12f).toFloat(); setColor(0x0FFFFFFF) }
            }
            val mark = Ui.text(this, "", 18f, bold = true)
            row.addView(mark, LinearLayout.LayoutParams(dp(32f), -2))
            row.addView(Ui.text(this, T.s(key), 16f))
            left.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6f) })
            checks += mark to test
        }
        check("tv_s_home") { isDefaultHome(this) }
        check("tv_s_btn") { HomeRepair.isEnabled(this) }
        check("adb_s1") { Settings.canDrawOverlays(this) }
        nowHome = Ui.text(this, "", 13.5f, color = 0x99FFFFFF.toInt()).apply { setPadding(dp(6f), dp(2f), dp(6f), 0) }
        left.addView(nowHome)

        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; clipChildren = false; clipToPadding = false
            setPadding(dp(4f), dp(16f), dp(4f), dp(6f))
        }
        val actHome = Ui.navChip(this, T.s("tv_act_home"), getDrawable(R.drawable.ic_home)) { activateHome() }
        val actBtn = Ui.navChip(this, T.s("tv_act_btn"), getDrawable(R.drawable.ic_tv)) { activateButton() }
        buttons.addView(actHome); buttons.addView(actBtn)
        left.addView(buttons)
        result = Ui.text(this, "", 16f, bold = true).apply { setPadding(dp(6f), dp(6f), dp(6f), 0) }
        left.addView(result)
        page.addView(left, LinearLayout.LayoutParams(dp(420f), -1))

        // ---- phone code (ADB), if a TV allows neither button ----
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply { cornerRadius = dp(20f).toFloat(); setColor(0x14FFFFFF) }
            setPadding(dp(24f), dp(18f), dp(24f), dp(18f))
        }
        val ip = PhotoHost.localIp() ?: "?"
        box.addView(Ui.text(this, T.s("tv_phone_title"), 17f, bold = true, color = Ui.accent))
        box.addView(Ui.text(this, T.f("tv_phone_conn", ip), 14f, color = 0xE6FFFFFF.toInt()).apply {
            setPadding(0, dp(6f), 0, 0); setLineSpacing(0f, 1.2f)
        })
        val p = packageName
        val cmds = listOf(
            "cmd package set-home-activity $p/$p.MainActivity",
            "pm grant $p android.permission.WRITE_SECURE_SETTINGS",
            "appops set $p SYSTEM_ALERT_WINDOW allow",
            "appops set $p REQUEST_INSTALL_PACKAGES allow",
            "appops set $p GET_USAGE_STATS allow",
            "appops set $p MANAGE_EXTERNAL_STORAGE allow",
            "pm grant $p android.permission.ACCESS_FINE_LOCATION",
            "sleep 3",
            "settings put secure enabled_accessibility_services $p/$p.HomeWatchService",
            "settings put secure accessibility_enabled 1",
        )
        // one line, like the setup command for the Fire TV (typed in the phone's ADB app, without "adb shell")
        box.addView(Ui.text(this, cmds.joinToString("; "), 12.5f, color = 0xFFD7DEE8.toInt()).apply {
            typeface = android.graphics.Typeface.MONOSPACE
            layoutDirection = View.LAYOUT_DIRECTION_LTR; textDirection = View.TEXT_DIRECTION_LTR
            setPadding(0, dp(8f), 0, 0); setLineSpacing(0f, 1.2f)
        })
        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false; addView(box) }
        page.addView(scroll, LinearLayout.LayoutParams(0, -1, 1f).apply { marginStart = dp(28f) })

        setContentView(page)
        Ui.hideSystemUi(page)
        actHome.post { actHome.requestFocus() }
    }

    override fun onResume() {
        super.onResume()
        HomeRepair.ensureEnabled(this)
        refresh()
        if (waitingForService) {
            waitingForService = false
            showResult(HomeRepair.isEnabled(this), "tv_ok_btn", "tv_no_btn")
        }
    }

    private fun refresh() {
        for ((mark, test) in checks) {
            val ok = try { test() } catch (_: Throwable) { false }
            mark.text = if (ok) "✓" else "✗"
            mark.setTextColor(if (ok) 0xFF3DDC84.toInt() else 0xFFFF5370.toInt())
        }
        val h = currentHome(this)
        val name = if (h == null || h.activityInfo?.packageName == "android") T.s("tv_no_default")
                   else (try { h.loadLabel(packageManager).toString() } catch (_: Throwable) { h.activityInfo.packageName })
        nowHome.text = T.f("tv_s_now", name)
    }

    private fun showResult(ok: Boolean, okKey: String, failKey: String) {
        result.text = T.s(if (ok) okKey else failKey)
        result.setTextColor(if (ok) 0xFF3DDC84.toInt() else 0xFFFF5370.toInt())
    }

    /** Android's own question "use Ossi Launcher as home app?" (Android 10+), else the system's home-app page. */
    private fun activateHome() {
        if (isDefaultHome(this)) { showResult(true, "tv_ok_home", "tv_no_home"); return }
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                val rm = getSystemService(RoleManager::class.java)
                if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_HOME)) {
                    startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_HOME), REQ_HOME)
                    return
                }
            } catch (_: Throwable) { }
        }
        for (a in listOf(Settings.ACTION_HOME_SETTINGS, Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) {
            try {
                HomeWatchService.allowAmazon()
                startActivityForResult(Intent(a), REQ_HOME)
                return
            } catch (_: Throwable) { }
        }
        showResult(false, "tv_ok_home", "tv_no_home")
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_HOME) return
        // the default can take a moment to settle
        main.postDelayed({
            refresh()
            showResult(isDefaultHome(this), "tv_ok_home", "tv_no_home")
        }, 400)
    }

    /** Home-button service: on by itself if Ossi may write settings, else the accessibility page. */
    private fun activateButton() {
        if (HomeRepair.isEnabled(this)) { showResult(true, "tv_ok_btn", "tv_no_btn"); return }
        if (HomeRepair.ensureEnabled(this, force = true)) {
            main.postDelayed({ refresh(); showResult(HomeRepair.isEnabled(this), "tv_ok_btn", "tv_no_btn") }, 600)
            return
        }
        Ui.toast(this, T.s("tv_acc_hint"))
        try {
            HomeWatchService.allowAmazon()
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            waitingForService = true
        } catch (_: Throwable) { showResult(false, "tv_ok_btn", "tv_no_btn") }
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        super.onDestroy()
    }
}
