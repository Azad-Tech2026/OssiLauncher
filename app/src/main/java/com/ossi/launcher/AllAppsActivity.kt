package com.ossi.launcher

import android.app.Activity
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Installed apps on the Fire TV.
 * - Pick mode (from the "+" in the dock): OK adds/removes the app from the dock (✓ = in the dock).
 * - Normal mode (from "My apps"): OK opens the app, long-press OK / ☰ adds or removes it.
 */
class AllAppsActivity : Activity() {

    companion object { const val EXTRA_PICK = "pick" }

    private fun dp(v: Float) = Ui.dp(this, v)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.init(this)
        val pick = intent.getBooleanExtra(EXTRA_PICK, false)
        AppRepo.refreshIfChanged(this)

        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF0B1020.toInt())
            setPadding(dp(40f), dp(26f), dp(40f), 0)
        }
        Ui.direction(page)
        page.addView(Ui.text(this, T.s(if (pick) "add_app" else "all_apps"), 28f, bold = true))
        page.addView(Ui.text(this, T.s(if (pick) "pick_hint" else "all_apps_hint"), 14f, color = 0xAAFFFFFF.toInt()).apply {
            setPadding(0, dp(4f), 0, 0)
        })

        val grid = GridLayout(this).apply {
            columnCount = 5
            clipChildren = false; clipToPadding = false
            setPadding(0, dp(14f), 0, dp(40f))
        }
        // Ossi TV not on this Fire TV yet: first tile = install it
        if (!OssiTvInstall.installed(this)) {
            val cell = FrameLayout(this).apply { clipChildren = false }
            cell.addView(Ui.tile(this, T.s("otv_install"), null, getDrawable(R.drawable.ossitv_icon),
                onClick = { OssiTvInstall.start(this) }, onMenu = { OssiTvInstall.start(this) }))
            cell.addView(TextView(this).apply {
                text = "⬇"; gravity = Gravity.CENTER; setTextColor(0xFF0B1020.toInt()); textSize = 13f
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Ui.accent) }
                elevation = dp(20f).toFloat()
            }, FrameLayout.LayoutParams(dp(24f), dp(24f), Gravity.TOP or Gravity.END))
            grid.addView(cell)
        }
        for (app in AppRepo.all(this)) {
            val cell = FrameLayout(this).apply { clipChildren = false }
            val badge = TextView(this).apply {
                text = "✓"; gravity = Gravity.CENTER
                setTextColor(0xFF0B1020.toInt()); textSize = 14f
                typeface = Fonts.get(true)
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Ui.accent) }
                elevation = dp(20f).toFloat()
            }
            val refreshBadge = {
                badge.visibility = if (AppRepo.isPinned(this, app.pkg)) View.VISIBLE else View.GONE
            }
            val toggle = {
                val now = AppRepo.togglePin(this, app.pkg)
                refreshBadge()
                Ui.toast(this, T.f(if (now) "pinned_added" else "pinned_removed", app.label))
            }
            val t = Ui.tile(this, app.label, app.banner, app.icon,
                onClick = { if (pick) toggle() else AppRepo.launch(this, app.pkg) },
                onMenu = { toggle() })
            cell.addView(t)
            cell.addView(badge, FrameLayout.LayoutParams(dp(24f), dp(24f), Gravity.TOP or Gravity.END))
            refreshBadge()
            grid.addView(cell)
        }
        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            clipChildren = false; clipToPadding = false
            addView(grid)
        }
        page.addView(scroll, LinearLayout.LayoutParams(-1, -1))
        setContentView(page)
        Ui.hideSystemUi(page)
        grid.post { (grid.getChildAt(0) as? FrameLayout)?.getChildAt(0)?.requestFocus() }
    }

    override fun onResume() {
        super.onResume()
        // Ossi TV just got installed from here: rebuild so the install tile turns into the app
        if (OssiTvInstall.installed(this) && getSharedPreferences("ossi", MODE_PRIVATE).getBoolean("otvReady", false)) {
            OssiTvInstall.afterInstall(this); recreate()
        }
    }
}
