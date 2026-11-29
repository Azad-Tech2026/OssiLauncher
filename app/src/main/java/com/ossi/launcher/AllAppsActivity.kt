package com.ossi.launcher

import android.app.Activity
import android.os.Bundle
import android.view.View
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast

/** Every installed app. OK opens it, long-press OK (or Menu) pins/unpins it on the home row. */
class AllAppsActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val ctx = this
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setBackgroundColor(0xFF0B1020.toInt())
            val p = Ui.dp(ctx, 40f)
            setPadding(p, Ui.dp(ctx, 28f), p, 0)
        }
        page.addView(Ui.text(this, "كل التطبيقات", 30f, bold = true))
        page.addView(Ui.text(this, "OK للفتح · ضغطة طويلة على OK أو زر ☰ للإضافة/الإزالة من الرئيسية", 15f,
            color = 0xAAFFFFFF.toInt()))

        val grid = GridLayout(this).apply {
            columnCount = 5
            clipChildren = false
            clipToPadding = false
            setPadding(0, Ui.dp(ctx, 16f), 0, Ui.dp(ctx, 40f))
        }
        for (app in AppRepo.all(this)) {
            val pinned = AppRepo.isPinned(this, app.pkg)
            val label = if (pinned) "★ " + app.label else app.label
            val t = Ui.tile(this, label, app.banner, app.icon, 210f, 118f,
                onClick = { AppRepo.launch(ctx, app.pkg) },
                onMenu = {
                    val now = AppRepo.togglePin(ctx, app.pkg)
                    Toast.makeText(ctx, if (now) "انضاف للرئيسية: ${app.label}" else "انشال من الرئيسية: ${app.label}",
                        Toast.LENGTH_SHORT).show()
                })
            grid.addView(t)
        }
        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            clipChildren = false
            clipToPadding = false
            addView(grid)
        }
        page.addView(scroll, LinearLayout.LayoutParams(-1, -1))
        setContentView(page)
        Ui.hideSystemUi(page)
        grid.post { grid.getChildAt(0)?.requestFocus() }
    }
}
