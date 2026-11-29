package com.ossi.launcher

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.KeyEvent
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Launcher settings: language, font, clock, theme, home screen, photos, system. */
class SettingsActivity : Activity() {

    private class Row(val view: LinearLayout, val value: TextView, val refresh: () -> Unit)

    private val rows = ArrayList<Row>()
    private lateinit var list: LinearLayout

    private fun dp(v: Float) = Ui.dp(this, v)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.init(this)
        build(savedInstanceState?.getInt("focus") ?: 0)
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putInt("focus", focusedIndex())
    }

    override fun onResume() {
        super.onResume()
        rows.forEach { it.refresh() }   // e.g. Home-button status after returning from system settings
    }

    private fun focusedIndex(): Int = rows.indexOfFirst { it.view.hasFocus() }.coerceAtLeast(0)

    private fun build(focus: Int) {
        rows.clear()
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF0B1020.toInt())
            val p = dp(48f)
            setPadding(p, dp(26f), p, 0)
        }
        Ui.direction(page)
        page.addView(Ui.text(this, T.s("ls_title"), 28f, bold = true))
        page.addView(Ui.text(this, T.s("ls_hint"), 13f, color = 0x99FFFFFF.toInt()).apply {
            setPadding(0, dp(4f), 0, dp(10f))
        })
        list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, dp(60f))
        }
        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(list)
        }
        page.addView(scroll, LinearLayout.LayoutParams(dp(620f), -1))
        setContentView(page)
        Ui.hideSystemUi(page)

        // ---------- General ----------
        section("sec_general")
        option("o_lang", "lang_idx", listOf("العربية", "Deutsch", "English"),
            get = { Prefs.LANGS.indexOf(Prefs.lang).coerceAtLeast(0) },
            set = { Prefs.lang = Prefs.LANGS[it]; recreateKeepingFocus() })
        option("o_font", "font", listOf("v_system", "v_light", "v_mediumf", "v_condensed", "v_serif", "v_mono", "v_tajawal", "v_almarai", "v_amiri").map(T::s),
            set = { Prefs.setInt("font", it); if (!Fonts.available(Prefs.font)) Ui.toast(this, T.s("font_missing")); recreateKeepingFocus() })
        option("o_text", "textSize", sizes(), def = 1, set = { Prefs.setInt("textSize", it); recreateKeepingFocus() })

        // ---------- Clock ----------
        section("sec_clock")
        option("o_c24", "clock24", listOf(T.s("v_24"), T.s("v_12")))
        option("o_csec", "clockSec", listOf(T.s("v_no"), T.s("v_yes")))
        option("o_csize", "clockSize", sizes(), def = 1)
        option("o_date", "showDate", onOff())
        option("o_cpos", "clockPos", listOf(T.s("v_top"), T.s("v_center")))

        // ---------- Theme ----------
        section("sec_theme")
        option("o_accent", "accent", listOf("v_cyan", "v_gold", "v_green", "v_purple", "v_red", "v_white").map(T::s),
            set = { Prefs.setInt("accent", it); recreateKeepingFocus() }, colorOf = { Prefs.ACCENTS[it] })
        option("o_bg", "bg", listOf("v_night", "v_sunset", "v_ocean", "v_forest", "v_black").map(T::s))
        option("o_istyle", "iconStyle", listOf("v_glass", "v_colored", "v_plain").map(T::s))
        option("o_isize", "iconSize", sizes(), def = 1)
        option("o_labels", "labels", onOff())

        // ---------- Home ----------
        section("sec_home")
        option("o_greet", "greeting", onOff())
        action("o_name", value = { Prefs.userName.ifBlank { T.s("v_none") } }) { editName() }
        option("o_hero", "heroBtn", onOff())

        // ---------- Photos ----------
        section("sec_photos")
        val secs = listOf(10, 20, 30, 60, 300)
        option("o_interval", "interval_idx", secs.map { if (it < 60) T.f("v_sec", it) else T.f("v_min", it / 60) },
            get = { secs.indexOf(Photos.intervalSec(this)).let { i -> if (i < 0) 1 else i } },
            set = { Photos.setIntervalSec(this, secs[it]) })
        option("o_order", "photoOrder", listOf(T.s("v_seq"), T.s("v_random")))
        option("o_motion", "photoMotion", listOf(T.s("v_fade"), T.s("v_zoom")), def = 1)
        option("o_dim", "dim", listOf(T.s("v_no"), T.s("v_weak"), T.s("v_medium")), def = 0)

        // ---------- System ----------
        section("sec_system")
        action("o_home", value = { if (homeActive()) T.s("v_active") else T.s("v_inactive") }) {
            if (!homeActive()) Ui.toast(this, T.s("inactive_help"))
            open(Settings.ACTION_ACCESSIBILITY_SETTINGS)
        }
        action("o_boot", value = { if (bootAllowed()) T.s("v_active") else T.s("v_inactive") }) {
            if (!bootAllowed()) Ui.toast(this, T.s("inactive_help"))
        }
        action("o_sys", value = { T.s("v_open") }) { open(Settings.ACTION_SETTINGS) }
        action("o_upd", value = { T.s("v_check") }) {
            Updater.check(this, force = true) { rel ->
                if (rel == null) Ui.toast(this, T.s("update_none"))
                else { setResult(RESULT_OK); finish() }   // home screen shows the update button
            }
        }
        action("o_ver", value = { Updater.installedName(this) }) { }

        list.post {
            val r = rows.getOrNull(focus) ?: rows.firstOrNull()
            r?.view?.requestFocus()
        }
    }

    private fun sizes() = listOf(T.s("v_small"), T.s("v_medium"), T.s("v_large"))
    private fun onOff() = listOf(T.s("v_on"), T.s("v_off"))

    private fun recreateKeepingFocus() {
        val f = focusedIndex()
        list.removeAllViews()
        build(f)
    }

    private fun section(key: String) {
        list.addView(Ui.text(this, T.s(key), 14f, bold = true, color = Ui.accent).apply {
            setPadding(dp(6f), dp(18f), dp(6f), dp(6f))
            letterSpacing = 0.05f
        })
    }

    private fun rowView(titleKey: String): Pair<LinearLayout, TextView> {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16f), dp(11f), dp(16f), dp(11f))
            isFocusable = true; isClickable = true
        }
        fun bg(f: Boolean) = GradientDrawable().apply {
            cornerRadius = dp(12f).toFloat()
            setColor(if (f) 0x33FFFFFF else 0x14FFFFFF)
            if (f) setStroke(dp(2f), Ui.accent)
        }
        row.background = bg(false)
        row.setOnFocusChangeListener { v, has -> v.background = bg(has) }
        row.addView(Ui.text(this, T.s(titleKey), 16f), LinearLayout.LayoutParams(0, -2, 1f))
        val value = Ui.text(this, "", 16f, bold = true)
        row.addView(value)
        list.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6f) })
        return row to value
    }

    /** A setting with a fixed list of choices. OK / → = next, ← = previous. */
    private fun option(
        titleKey: String, prefKey: String, labels: List<String>, def: Int = 0,
        get: () -> Int = { Prefs.int(prefKey, def).coerceIn(0, labels.size - 1) },
        set: (Int) -> Unit = { Prefs.setInt(prefKey, it) },
        colorOf: ((Int) -> Int)? = null,
    ) {
        val (row, value) = rowView(titleKey)
        val refresh = {
            val i = get()
            value.text = "‹  ${labels[i]}  ›"
            value.setTextColor(colorOf?.invoke(i) ?: 0xFFFFFFFF.toInt())
        }
        refresh()
        fun step(d: Int) {
            val n = (get() + d + labels.size) % labels.size
            set(n)
            if (rows.isNotEmpty() && row.isAttachedToWindow) refresh()
        }
        row.setOnClickListener { step(1) }
        row.setOnKeyListener { _, code, ev ->
            if (ev.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            when (code) {
                KeyEvent.KEYCODE_DPAD_RIGHT -> { step(if (Prefs.rtl) -1 else 1); true }
                KeyEvent.KEYCODE_DPAD_LEFT -> { step(if (Prefs.rtl) 1 else -1); true }
                else -> false
            }
        }
        rows += Row(row, value, refresh)
    }

    private fun action(titleKey: String, value: () -> String, onOk: () -> Unit) {
        val (row, tv) = rowView(titleKey)
        val refresh = { tv.text = value() }
        refresh()
        row.setOnClickListener { onOk(); refresh() }
        rows += Row(row, tv, refresh)
    }

    private fun editName() {
        val input = EditText(this).apply {
            setText(Prefs.userName)
            hint = T.s("name_hint")
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
            setSingleLine()
        }
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(T.s("o_name"))
            .setView(input)
            .setPositiveButton(T.s("save")) { _, _ -> Prefs.userName = input.text.toString(); rows.forEach { it.refresh() } }
            .setNegativeButton(T.s("cancel"), null)
            .show()
    }

    private fun homeActive(): Boolean = try {
        Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            ?.contains(packageName) == true
    } catch (_: Throwable) { false }

    private fun bootAllowed(): Boolean = Settings.canDrawOverlays(this)

    private fun open(action: String) {
        try { startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        catch (_: Throwable) { Ui.toast(this, T.s("settings_cant")) }
    }

}
