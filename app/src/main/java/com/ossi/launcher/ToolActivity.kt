package com.ossi.launcher

import android.app.Activity
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import java.util.Locale

/** Shared look for the built-in tools (File manager, Clean device): header, rows, bars, permission note. */
abstract class ToolActivity : Activity() {
    protected val main = Handler(Looper.getMainLooper())
    protected lateinit var body: LinearLayout
    protected lateinit var scroll: ScrollView

    protected fun dp(v: Float) = Ui.dp(this, v)

    protected fun setupPage(title: String, iconRes: Int) {
        Prefs.init(this)
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xFF0B1020.toInt(), 0xFF121833.toInt(), 0xFF0B1020.toInt()))
            setPadding(dp(48f), dp(26f), dp(48f), 0)
        }
        Ui.direction(page)
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(ImageView(this).apply {
            setImageDrawable(getDrawable(iconRes)?.mutate()?.apply { setTint(Ui.accent) })
        }, LinearLayout.LayoutParams(dp(34f), dp(34f)).apply { marginEnd = dp(14f) })
        head.addView(Ui.text(this, title, 28f, bold = true))
        page.addView(head)
        body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false; clipToPadding = false
            setPadding(dp(4f), dp(14f), dp(4f), dp(50f))
        }
        scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false; clipToPadding = false; addView(body) }
        page.addView(scroll, LinearLayout.LayoutParams(-1, -1))
        setContentView(page)
        Ui.hideSystemUi(page)
    }

    /** A focusable row: icon/emoji, title, small detail on the other side. */
    protected fun row(emoji: String, title: String, detail: String = "", into: LinearLayout = body, onClick: (() -> Unit)? = null): LinearLayout {
        val r = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16f), dp(11f), dp(16f), dp(11f))
            isFocusable = onClick != null; isClickable = onClick != null
        }
        fun bg(f: Boolean) = GradientDrawable().apply {
            cornerRadius = dp(12f).toFloat()
            setColor(if (f) 0x2EFFFFFF else 0x0FFFFFFF)
            if (f) setStroke(dp(2f), Ui.accent)
        }
        r.background = bg(false)
        r.setOnFocusChangeListener { v, has -> v.background = bg(has) }
        if (emoji.isNotEmpty()) r.addView(Ui.text(this, emoji, 18f), LinearLayout.LayoutParams(dp(36f), -2))
        r.addView(Ui.text(this, title, 16f).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.MIDDLE },
            LinearLayout.LayoutParams(0, -2, 1f))
        if (detail.isNotEmpty()) r.addView(Ui.text(this, detail, 14f, color = 0xAAFFFFFF.toInt()).apply {
            textDirection = View.TEXT_DIRECTION_LOCALE; setPadding(dp(12f), 0, 0, 0)
        })
        if (onClick != null) r.setOnClickListener { onClick() }
        into.addView(r, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6f) })
        return r
    }

    protected fun iconRow(icon: Drawable?, title: String, detail: String, onClick: () -> Unit): LinearLayout {
        val r = row("", title, detail, body, onClick)
        r.addView(ImageView(this).apply { setImageDrawable(icon) }, 0,
            LinearLayout.LayoutParams(dp(28f), dp(28f)).apply { marginEnd = dp(10f) })
        return r
    }

    /** Label + coloured usage bar. */
    protected fun usageBar(label: String, usedFraction: Float): TextView {
        val t = Ui.text(this, label, 16f, bold = true)
        body.addView(t)
        val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 1000; progress = (usedFraction * 1000).toInt().coerceIn(0, 1000)
            val c = if (usedFraction > 0.9f) 0xFFFF5370.toInt() else if (usedFraction > 0.75f) 0xFFFFC857.toInt() else Ui.accent
            progressTintList = android.content.res.ColorStateList.valueOf(c)
        }
        body.addView(bar, LinearLayout.LayoutParams(-1, dp(10f)).apply { topMargin = dp(6f); bottomMargin = dp(14f) })
        return t
    }

    protected fun section(title: String) {
        body.addView(Ui.text(this, title, 15f, bold = true, color = Ui.accent).apply { setPadding(dp(4f), dp(12f), dp(4f), dp(8f)) })
    }

    /** Shown when a one-time ADB permission is missing. */
    protected fun permissionNote(command: String) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply { cornerRadius = dp(16f).toFloat(); setColor(0x22FFC857); setStroke(dp(1f), 0x66FFC857) }
            setPadding(dp(18f), dp(14f), dp(18f), dp(14f))
        }
        box.addView(Ui.text(this, "⚠ " + T.s("perm_title"), 17f, bold = true, color = 0xFFFFC857.toInt()))
        box.addView(Ui.text(this, T.s("perm_text"), 14f).apply { setPadding(0, dp(6f), 0, dp(8f)) })
        box.addView(Ui.text(this, command, 13f, color = 0xFFD7DEE8.toInt()).apply {
            typeface = android.graphics.Typeface.MONOSPACE; layoutDirection = View.LAYOUT_DIRECTION_LTR; textDirection = View.TEXT_DIRECTION_LTR
        })
        body.addView(box, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14f) })
    }

    protected fun size(b: Long): String = fmtSize(b)

    companion object {
        fun fmtSize(b: Long): String {
            val u = arrayOf("B", "KB", "MB", "GB")
            var v = b.toDouble(); var i = 0
            while (v >= 1024 && i < u.size - 1) { v /= 1024; i++ }
            return String.format(Locale.US, if (i >= 2) "%.1f %s" else "%.0f %s", v, u[i])
        }
    }
}
