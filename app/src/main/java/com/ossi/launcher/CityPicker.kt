package com.ossi.launcher

import android.app.Activity
import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.view.Gravity
import android.view.KeyEvent
import android.view.ViewGroup
import android.view.Window
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView

/** "Choose city": type a name (TV keyboard), search, pick a result — or use the rough location. */
object CityPicker {
    fun show(act: Activity, title: String, accent: Int = Ui.accent, onPick: (Place) -> Unit) {
        val d = Dialog(act)
        d.requestWindowFeature(Window.FEATURE_NO_TITLE)
        fun dp(v: Float) = Ui.dp(act, v)
        val card = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                cornerRadius = dp(24f).toFloat(); setColor(0xFF151B30.toInt()); setStroke(dp(1f), 0x33FFFFFF)
            }
            setPadding(dp(22f), dp(20f), dp(22f), dp(16f))
        }
        Ui.direction(card)
        card.addView(Ui.text(act, title, 20f, bold = true).apply { setPadding(dp(6f), 0, dp(6f), dp(14f)) })

        fun rowBg(f: Boolean) = GradientDrawable().apply {
            cornerRadius = dp(14f).toFloat(); setColor(if (f) 0x2EFFFFFF else 0x0FFFFFFF); if (f) setStroke(dp(2f), accent)
        }
        val line = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val input = EditText(act).apply {
            hint = T.s("city_hint"); setHintTextColor(0x77FFFFFF); setTextColor(Color.WHITE)
            textSize = 18f; setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setPadding(dp(14f), dp(10f), dp(14f), dp(10f))
            background = rowBg(false)
            setOnFocusChangeListener { v, has -> v.background = rowBg(has) }
            typeface = Fonts.get(false)
        }
        val go = Ui.text(act, T.s("search"), 17f, bold = true, color = 0xFF0B1020.toInt()).apply {
            gravity = Gravity.CENTER; setPadding(dp(18f), dp(11f), dp(18f), dp(11f))
            isFocusable = true; isClickable = true
            fun bg(f: Boolean) = GradientDrawable().apply { cornerRadius = dp(14f).toFloat(); setColor(accent); if (f) setStroke(dp(3f), Color.WHITE) }
            background = bg(false)
            setOnFocusChangeListener { v, has -> v.background = bg(has) }
        }
        line.addView(input, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(10f) })
        line.addView(go)
        card.addView(line, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10f) })

        val status = Ui.text(act, "", 14f, color = 0xAAFFFFFF.toInt()).apply { setPadding(dp(6f), 0, dp(6f), dp(6f)) }
        card.addView(status)
        val list = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(act).apply { isVerticalScrollBarEnabled = false; addView(list) }
        card.addView(scroll, LinearLayout.LayoutParams(-1, dp(250f)))

        fun addRow(name: String, sub: String, onClick: () -> Unit): LinearLayout {
            val row = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(16f), dp(11f), dp(16f), dp(11f)); isFocusable = true; isClickable = true
                background = rowBg(false)
                setOnFocusChangeListener { v, has -> v.background = rowBg(has) }
                setOnClickListener { onClick() }
            }
            row.addView(Ui.text(act, name, 17f, bold = true), LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(12f) })
            row.addView(Ui.text(act, sub, 13f, color = 0x99FFFFFF.toInt()).apply { maxLines = 1 }, LinearLayout.LayoutParams(0, -2, 1f))
            list.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(4f) })
            return row
        }
        fun pick(p: Place) { d.dismiss(); onPick(p) }
        fun approxRow() = addRow("📍 " + T.s("city_auto"), T.s("city_auto_sub")) {
            status.text = T.s("loading")
            Weather.approximate { p -> if (p != null) pick(p) else status.text = T.s("net_error") }
        }
        approxRow()

        fun search() {
            val q = input.text.toString().trim()
            if (q.length < 2) return
            status.text = T.s("loading")
            Weather.search(q) { res ->
                list.removeAllViews()
                when {
                    res == null -> status.text = T.s("net_error")
                    res.isEmpty() -> status.text = T.s("city_none")
                    else -> {
                        status.text = ""
                        val first = res.map { p -> addRow(p.name, p.country) { pick(p) } }.firstOrNull()
                        first?.requestFocus()
                    }
                }
                approxRow()
            }
        }
        go.setOnClickListener { search() }
        input.setOnEditorActionListener { _, a, ev ->
            if (a == EditorInfo.IME_ACTION_SEARCH || a == EditorInfo.IME_ACTION_DONE ||
                (ev != null && ev.keyCode == KeyEvent.KEYCODE_ENTER && ev.action == KeyEvent.ACTION_DOWN)) { search(); true } else false
        }
        d.setContentView(card)
        d.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(dp(520f), ViewGroup.LayoutParams.WRAP_CONTENT)
            setDimAmount(0.6f)
        }
        d.setOnShowListener { input.requestFocus() }
        d.show()
    }
}
