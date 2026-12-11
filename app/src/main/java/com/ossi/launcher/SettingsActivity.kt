package com.ossi.launcher

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Launcher settings with tabs at the side. Moving up/down over the tabs switches the
 * panel instantly (no OK needed). Step into the panel to change values with ◀ ▶ or OK.
 * Back in the panel returns to the tabs; Back on the tabs closes settings.
 */
class SettingsActivity : Activity() {

    private class Row(val view: View, val refresh: () -> Unit)
    private class Tab(val titleKey: String, val icon: Int, val fill: () -> Unit)

    private lateinit var tabViews: List<LinearLayout>
    private lateinit var panelTitle: TextView
    private lateinit var rowsBox: LinearLayout
    private lateinit var scroll: ScrollView
    private val rows = ArrayList<Row>()
    private var current = -1
    private var cameFromPanel = false

    private fun dp(v: Float) = Ui.dp(this, v)

    /** Opened from the prayer screen: only the prayer settings, in gold. */
    private val prayerMode by lazy { intent.getStringExtra(EXTRA_MODE) == MODE_PRAYER }
    /** Opened from the radio section: only the radio settings, in cyan (same look as the prayer settings). */
    private val radioMode by lazy { intent.getStringExtra(EXTRA_MODE) == MODE_RADIO }
    private val sectionMode get() = prayerMode || radioMode
    private val sectionAccent: Int? get() = if (prayerMode) Gold.GOLD else if (radioMode) RC.CYAN else null
    private lateinit var panelNote: TextView

    private val tabs by lazy {
        if (prayerMode) listOf(
            Tab("ps_adhan", R.drawable.ic_volume) { fillAdhan() },
            Tab("ps_city", R.drawable.ic_place) { fillPrayerCity() },
            Tab("ps_method", R.drawable.ic_compass) { fillMethod() },
            Tab("ps_adjust", R.drawable.ic_timer) { fillAdjust() },
            Tab("ps_duas", R.drawable.ic_book) { fillDuas() },
            Tab("ps_card", R.drawable.ic_home) { fillPrayerCard() },
        ) else if (radioMode) listOf(
            Tab("rs_stations", R.drawable.ic_queue) { fillRadioStations() },
            Tab("rs_play", R.drawable.ic_play_circle) { fillRadioPlay() },
            Tab("rs_sleep_tab", R.drawable.ic_clock) { fillRadioSleep() },
            Tab("rs_card", R.drawable.ic_home) { fillRadioCard() },
        ) else listOf(
            Tab("sec_general", R.drawable.ic_tune) { fillGeneral() },
            Tab("sec_clock", R.drawable.ic_clock) { fillClock() },
            Tab("sec_theme", R.drawable.ic_palette) { fillTheme() },
            Tab("sec_home", R.drawable.ic_home) { fillHome() },
            Tab("sec_photos", R.drawable.ic_photo) { fillPhotos() },
            Tab("sec_weather", R.drawable.ic_cloud) { fillWeather() },
            Tab("sec_system", R.drawable.ic_info) { fillSystem() },
        )
    }

    companion object {
        const val EXTRA_MODE = "mode"
        const val MODE_PRAYER = "prayer"
        const val MODE_RADIO = "radio"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.init(this)
        if (radioMode) Radio.init(this)
        sectionAccent?.let { Ui.accentOverride = it }
        build(savedInstanceState?.getInt("tab") ?: 0, savedInstanceState?.getInt("row") ?: -1)
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putInt("tab", current.coerceAtLeast(0))
        out.putInt("row", focusedRow())
    }

    override fun onResume() {
        super.onResume()
        sectionAccent?.let { Ui.accentOverride = it }
        rows.forEach { it.refresh() }
    }

    override fun onPause() {
        super.onPause()
        if (sectionMode) Ui.accentOverride = null
        if (prayerMode) Adhan.schedule(this)   // times / adhan settings may have changed
    }

    private fun focusedRow(): Int = rows.indexOfFirst { it.view.hasFocus() }

    // ---------------- layout ----------------

    private fun build(tab: Int, row: Int) {
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = if (prayerMode) getDrawable(R.drawable.prayer_bg) else if (radioMode) getDrawable(R.drawable.radio_bg) else GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xFF0B1020.toInt(), 0xFF121833.toInt(), 0xFF0B1020.toInt()))
            setPadding(dp(36f), dp(30f), dp(36f), dp(30f))
        }
        Ui.direction(page)

        // Tabs column
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            // prayer settings: the tabs get their own dark glass panel so the mosque picture never hides them
            if (prayerMode) {
                background = GradientDrawable().apply { cornerRadius = dp(22f).toFloat(); setColor(0xD90A1736.toInt()); setStroke(dp(1f), 0x55F2C94C) }
                setPadding(dp(14f), dp(18f), dp(14f), dp(14f))
            }
            if (radioMode) {
                background = GradientDrawable().apply { cornerRadius = dp(22f).toFloat(); setColor(RC.PANEL); setStroke(dp(1f), 0x5522D3EE) }
                setPadding(dp(14f), dp(18f), dp(14f), dp(14f))
            }
        }
        if (radioMode) {
            // radio logo + cyan title, like the radio section
            val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(6f), 0, dp(6f), dp(16f)) }
            head.addView(ImageView(this).apply { setImageResource(R.drawable.radio_logo) }, LinearLayout.LayoutParams(dp(44f), dp(44f)).apply { marginEnd = dp(10f) })
            head.addView(Ui.text(this, T.s("radio_settings"), 22f, bold = true, color = RC.CYAN))
            col.addView(head)
            col.addView(View(this).apply { setBackgroundColor(0x4022D3EE) }, LinearLayout.LayoutParams(-1, dp(1f)).apply { bottomMargin = dp(12f) })
        } else if (prayerMode) {
            // logo + gold title, like the prayer screen
            val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(6f), 0, dp(6f), dp(16f)) }
            head.addView(ImageView(this).apply { setImageDrawable(Ui.logo(this@SettingsActivity)) }, LinearLayout.LayoutParams(dp(44f), dp(44f)).apply { marginEnd = dp(10f) })
            head.addView(Ui.text(this, T.s("prayer_settings"), 22f, bold = true, color = 0xFFF2C94C.toInt()))
            col.addView(head)
            col.addView(View(this).apply { setBackgroundColor(0x40F2C94C) }, LinearLayout.LayoutParams(-1, dp(1f)).apply { bottomMargin = dp(12f) })
        } else col.addView(Ui.text(this, T.s("settings"), 28f, bold = true).apply { setPadding(dp(8f), 0, dp(8f), dp(18f)) })
        tabViews = tabs.mapIndexed { i, t -> tabView(i, t).also { col.addView(it) } }
        page.addView(col, LinearLayout.LayoutParams(dp(if (sectionMode) 280f else 250f), -1))

        // Panel
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                cornerRadius = dp(22f).toFloat()
                setColor(if (prayerMode) 0xD90A1736.toInt() else if (radioMode) RC.PANEL else 0x14FFFFFF)
                if (prayerMode) setStroke(dp(1f), 0x55F2C94C)
                if (radioMode) setStroke(dp(1f), 0x4022D3EE)
            }
            setPadding(dp(30f), dp(24f), dp(30f), 0)
        }
        panelTitle = Ui.text(this, "", 24f, bold = true)
        panel.addView(panelTitle)
        panel.addView(Ui.text(this, T.s("ls_hint2"), 13f, color = 0x99FFFFFF.toInt()).apply { setPadding(0, dp(4f), 0, dp(14f)) })
        rowsBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(4f), dp(4f), dp(4f), dp(40f)) }
        scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false; clipToPadding = false; addView(rowsBox) }
        panel.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        // a short note under the options of some tabs
        panelNote = Ui.text(this, "", 13f, color = 0xB3FFFFFF.toInt()).apply {
            visibility = View.GONE; setPadding(dp(4f), dp(12f), dp(4f), dp(18f)); textAlignment = View.TEXT_ALIGNMENT_VIEW_START
        }
        panel.addView(View(this).apply { setBackgroundColor(0x1AFFFFFF); visibility = View.GONE; tag = "noteLine" }, LinearLayout.LayoutParams(-1, dp(1f)))
        panel.addView(panelNote, LinearLayout.LayoutParams(-1, -2))
        page.addView(panel, LinearLayout.LayoutParams(0, -1, 1f).apply { marginStart = dp(26f) })

        setContentView(page)
        Ui.hideSystemUi(page)
        current = -1
        show(tab)
        page.post {
            if (row >= 0 && row < rows.size) rows[row].view.requestFocus() else tabViews[tab].requestFocus()
        }
    }

    private fun tabView(i: Int, t: Tab): LinearLayout {
        val v = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16f), dp(13f), dp(16f), dp(13f))
            isFocusable = true; isClickable = true
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6f) }
        }
        val iv = ImageView(this).apply { setImageResource(t.icon); imageTintList = ColorStateList.valueOf(Ui.accent) }
        v.addView(iv, LinearLayout.LayoutParams(dp(22f), dp(22f)).apply { marginEnd = dp(14f) })
        v.addView(Ui.text(this, T.s(t.titleKey), 17f, bold = true))
        v.setOnFocusChangeListener { _, has ->
            if (has && cameFromPanel && i != current) {
                // Coming back from the options with ◀/▶: land on the tab we were in, don't switch.
                cameFromPanel = false
                tabViews[current].requestFocus()
                return@setOnFocusChangeListener
            }
            if (has) { cameFromPanel = false; show(i) }
            styleTabs()
        }
        v.setOnClickListener { rows.firstOrNull()?.view?.requestFocus() }
        // OK or the arrow towards the options (◀ in Arabic, ▶ in English) → always the FIRST option
        v.setOnKeyListener { _, code, ev ->
            val toward = if (Prefs.rtl) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT
            if (code == toward && ev.action == KeyEvent.ACTION_DOWN) {
                rows.firstOrNull()?.view?.requestFocus(); true
            } else false
        }
        return v
    }

    private fun styleTabs() {
        tabViews.forEachIndexed { i, v ->
            val focused = v.hasFocus()
            val selected = i == current
            v.background = GradientDrawable().apply {
                cornerRadius = dp(14f).toFloat()
                when {
                    focused -> { setColor(0x33FFFFFF); setStroke(dp(2f), Ui.accent) }
                    selected -> setColor((Ui.accent and 0x00FFFFFF) or 0x2E000000)
                    else -> setColor(0x00000000)
                }
            }
        }
    }

    private fun show(i: Int) {
        if (i == current) return
        current = i
        rows.clear()
        rowsBox.removeAllViews()
        panelTitle.text = T.s(tabs[i].titleKey)
        note(null)
        tabs[i].fill()
        lockRows()
        scroll.scrollTo(0, 0)
        if (::tabViews.isInitialized) styleTabs()
    }

    /**
     * ▲ on the first option and ▼ on the last one stay where they are, so the focus never
     * jumps out of the section (to the tabs) by itself; ◀/▶ towards the tabs still goes back.
     */
    private fun lockRows() {
        val vs = rows.map { it.view }
        if (vs.isEmpty()) return
        for (v in vs) if (v.id == View.NO_ID) v.id = View.generateViewId()
        vs.first().nextFocusUpId = vs.first().id
        vs.last().nextFocusDownId = vs.last().id
    }

    /** Rebuild everything (language/font/colour changed), keeping tab and row. */
    private fun rebuild() {
        val r = focusedRow()
        build(current.coerceAtLeast(0), r)
    }

    /** the short note at the bottom of the panel (null = none) */
    private fun note(key: String?) {
        if (!::panelNote.isInitialized) return
        panelNote.visibility = if (key == null) View.GONE else View.VISIBLE
        (panelNote.parent as? LinearLayout)?.findViewWithTag<View>("noteLine")?.visibility = panelNote.visibility
        if (key != null) panelNote.text = T.s(key)
    }

    // ---------------- tab contents ----------------

    private fun sizes() = listOf(T.s("v_small"), T.s("v_medium"), T.s("v_large"))
    private fun onOff() = listOf(T.s("v_on"), T.s("v_off"))

    private fun fillGeneral() {
        option("o_lang", listOf("العربية", "Deutsch", "English"),
            get = { Prefs.LANGS.indexOf(Prefs.lang).coerceAtLeast(0) },
            set = { Prefs.lang = Prefs.LANGS[it]; rebuild() })
        option("o_font", listOf("v_system", "v_light", "v_mediumf", "v_condensed", "v_serif", "v_mono", "v_tajawal", "v_almarai", "v_amiri").map(T::s),
            key = "font", def = 7, set = { Prefs.setInt("font", it); if (!Fonts.available(Prefs.font)) Ui.toast(this, T.s("font_missing")); rebuild() })
        option("o_text", sizes(), key = "textSize", def = 1, set = { Prefs.setInt("textSize", it); rebuild() })
    }

    private fun fillClock() {
        option("o_c24", listOf(T.s("v_24"), T.s("v_12")), key = "clock24")
        option("o_csec", listOf(T.s("v_no"), T.s("v_yes")), key = "clockSec", def = 1)
        option("o_cstyle", listOf("v_cs_light", "v_cs_bold", "v_cs_neon", "v_cs_grad", "v_cs_digital", "v_cs_glass", "v_cs_morph").map(T::s), key = "clockStyle")
        option("o_ccolor", listOf("v_accentc", "v_white", "v_gold", "v_silver").map(T::s), key = "clockColor",
            colorOf = { i -> intArrayOf(Ui.accent, 0xFFFFFFFF.toInt(), 0xFFFFC857.toInt(), 0xFFD7DEE8.toInt())[i] })
        option("o_csize", sizes(), key = "clockSize", def = 1)
        option("o_date", onOff(), key = "showDate")
        option("o_dsize", sizes(), key = "dateSize")
        option("o_dalign", listOf(T.s("v_da_side"), T.s("v_da_center")), key = "dateAlign")
        option("o_dlang", listOf(T.s("v_dl_app"), T.s("v_dl_en"), T.s("v_dl_de")), key = "dateLang", def = 2)
        option("o_dfmt", listOf("v_df_names", "v_df_nums", "v_df_daynums", "v_df_year", "v_df_short").map(T::s), key = "dateFmt", def = 4)
        option("o_dcolor", listOf("v_dc_same", "v_accentc", "v_white", "v_gold", "v_silver").map(T::s), key = "dateColor",
            colorOf = { i -> intArrayOf(Prefs.clockColor, Ui.accent, 0xFFFFFFFF.toInt(), 0xFFFFC857.toInt(), 0xFFD7DEE8.toInt())[i] })
        option("o_cpos", listOf(T.s("v_top"), T.s("v_center")), key = "clockPos")
    }

    private fun fillTheme() {
        option("o_accent", listOf("v_cyan", "v_gold", "v_green", "v_purple", "v_red", "v_white").map(T::s),
            key = "accent", def = 3, set = { Prefs.setInt("accent", it); rebuild() }, colorOf = { Prefs.ACCENTS[it] })
        option("o_bg", listOf("v_night", "v_sunset", "v_ocean", "v_forest", "v_black").map(T::s), key = "bg")
        option("o_istyle", listOf("v_glass", "v_colored", "v_plain").map(T::s), key = "iconStyle")
        option("o_labels", onOff(), key = "labels")
        // own logo from the phone (QR), like "My photos"
        action("o_logo", value = { if (LogoStore.hasCustom(this)) T.s("v_logo_own") else T.s("v_logo_def") }) {
            startActivity(Intent(this, LogoActivity::class.java))
        }
    }

    private fun fillHome() {
        option("o_dock", listOf("v_dock_classic", "v_dock_glass", "v_dock_cards", "v_dock_circles", "v_dock_rows").map(T::s), key = "dockStyle", def = 3)
        // size of the icons and the whole dock (works for every dock look)
        option("o_isize", sizes() + T.s("v_xlarge"), key = "iconSize", def = 1)
        // screensaver: photos + clock/date/weather only, after 5 s … 1 min without a button
        option("o_saver", Prefs.SAVER.map { s ->
                when (s) { 0 -> T.s("v_saver_off"); 60 -> T.f("v_min", 1); in 3..10 -> T.f("v_secs", s); else -> T.f("v_sec", s) }
            },
            key = "saver", def = 4)
        option("o_pcard", onOff(), key = "pCardOn")
        option("o_mcard", onOff(), key = "mCardOn")
        option("o_rcard", onOff(), key = "rCardOn")
        option("o_greet", onOff(), key = "greeting")
        action("o_name", value = { Prefs.userName.ifBlank { T.s("v_none") } }) { editName() }
    }

    private fun fillPhotos() {
        val secs = Photos.INTERVALS
        option("o_interval", secs.map { if (it == 0) T.s("v_fixed") else T.f("v_sec", it) },
            get = { secs.indexOf(Photos.intervalSec(this)).coerceAtLeast(0) },
            set = { Photos.setIntervalSec(this, secs[it]); Prefs.setInt("_ivTouch", Prefs.int("_ivTouch", 0) + 1) })
        option("o_fit", listOf(T.s("v_fit_auto"), T.s("v_fit_fill"), T.s("v_fit_whole")), key = "photoFit")
        option("o_order", listOf(T.s("v_seq"), T.s("v_random")), key = "photoOrder")
        option("o_motion", listOf("v_fade", "v_zoom", "v_zoomout", "v_pan", "v_slide", "v_mix").map(T::s), key = "photoMotion", def = 1)
        option("o_counter", onOff(), key = "photoCounter")
        option("o_dim", listOf(T.s("v_no"), T.s("v_weak"), T.s("v_medium")), key = "dim")
        action("photos", value = { T.s("v_open") }) { startActivity(Intent(this, PhotosActivity::class.java)) }
    }

    private fun fillSystem() {
        val setup = { startActivity(Intent(this, AdbSetupActivity::class.java)) }
        action("adb_row", value = { T.s("v_open") }) { setup() }
        action("o_home", value = { if (homeActive()) T.s("v_active") else T.s("v_inactive") }) { setup() }
        action("o_boot", value = { if (Settings.canDrawOverlays(this)) T.s("v_active") else T.s("v_inactive") }) { setup() }
        // original settings of the device: Fire TV, Xiaomi / Android TV, any Android
        action("o_sys", value = { T.s("v_open") }) { AppRepo.openSystemSettings(this) }
        // how long the Fire TV may stay without a button before it sleeps (never while the radio plays)
        option("o_firesleep", FireSleep.labels(), get = { FireSleep.index(this) },
            set = { if (!FireSleep.set(this, it)) Ui.toast(this, T.s("fs_need")) }, note = T.s("fs_note"))
        action("o_tvsetup", value = { if (TvSetupActivity.isDefaultHome(this)) T.s("v_active") else T.s("v_open") }) {
            startActivity(Intent(this, TvSetupActivity::class.java))
        }
        action("o_upd", value = { T.s("v_check") }) {
            Updater.check(this, force = true) { rel ->
                if (rel == null) Ui.toast(this, T.s("update_none")) else finish()   // home shows the update button
            }
        }
        action("o_ver", value = { Updater.installedName(this) }) { }
    }

    private fun fillWeather() {
        action("o_wcity", value = { Weather.place()?.name ?: T.s("v_auto") }) {
            CityPicker.show(this, T.s("o_wcity")) { p -> Weather.setPlace(p); Net.cache(this).edit().remove("wNow").apply(); rows.forEach { it.refresh() } }
        }
        option("o_wunit", listOf("°C", "°F"), key = "wUnit", set = { Prefs.setInt("wUnit", it); Net.cache(this).edit().remove("wNow").apply() })
        option("o_wshow", onOff(), key = "weatherOn")
        for (i in 0..2) action("o_team${i + 1}", value = { Matches.team(i)?.name ?: T.s("v_pick") }) { pickTeam(i) }
        option("o_mrot", listOf(5, 8, 10).map { T.f("v_sec", it) }, key = "mRotate", def = 0)
        option("o_mcard", onOff(), key = "mCardOn")
    }

    /** League first, then the team (names in the launcher's language, from ESPN). */
    private fun pickTeam(slot: Int) {
        val leagues = Matches.LEAGUES
        val labels = listOf(T.s("v_noteam")) + leagues.map { it.flag + "  " + T.s(it.nameKey) }
        Chooser.show(this, T.s("o_team${slot + 1}"), labels) { li ->
            if (li == 0) { Matches.setTeam(slot, null); Prefs.setInt("mDefaults", 1); rows.forEach { it.refresh() }; return@show }
            val lg = leagues[li - 1]
            Ui.toast(this, T.s("loading"))
            Matches.teamsOf(lg.id) { list ->
                if (list.isNullOrEmpty()) { Ui.toast(this, T.s("net_error")); return@teamsOf }
                val cur = list.indexOfFirst { it.id == Matches.team(slot)?.id }
                Chooser.show(this, T.s(lg.nameKey), list.map { it.name }, cur, icons = list.map { it.logo }) { ti ->
                    Matches.setTeam(slot, list[ti]); Prefs.setInt("mDefaults", 1)
                    Net.cache(this).edit().clear().apply()
                    rows.forEach { it.refresh() }
                }
            }
        }
    }

    // ---- prayer settings (opened from the prayer screen) ----

    private fun fillAdhan() {
        option("pa_auto", onOff(), key = "adhanOn")
        option("pa_where", listOf(T.s("v_where_all"), T.s("v_where_home")), key = "adhanWhere")
        option("pa_vol", listOf("40%", "60%", "80%", "100%"), key = "adhanVol", def = 2)
        option("pa_fajr", listOf(T.s("v_fajr_full"), T.s("v_fajr_short"), T.s("v_fajr_none")), key = "adhanFajr")
        action("pa_test", value = { "▶" }) { AdhanService.preview(this) }
        action("pa_stop", value = { "■" }) { Adhan.stop(this) }
    }

    private fun fillPrayerCity() {
        action("ps_city", value = { Prayer.place()?.label ?: T.s("v_pick") }) {
            CityPicker.show(this, T.s("ps_city"), Gold.GOLD) { p -> Prayer.setPlace(p); rows.forEach { it.refresh() } }
        }
        option("pa_24", listOf(T.s("v_24"), T.s("v_12")), key = "clock24")
    }

    private fun fillMethod() {
        option("ps_method", Prayer.METHODS.map { T.s(it.key) }, key = "pMethod")
        option("ps_asr", listOf(T.s("v_asr_std"), T.s("v_asr_hanafi")), key = "pAsr")
    }

    private fun fillAdjust() {
        val steps = (-10..10).toList()
        for (i in 0..5) option(Prayer.NAMES[i], steps.map { if (it == 0) T.s("v_none") else (if (it > 0) "+" else "") + T.f("v_minutes", it) },
            get = { steps.indexOf(Prefs.int("pAdj$i", 0)).let { k -> if (k < 0) 10 else k } },
            set = { Prefs.setInt("pAdj$i", steps[it]) })
    }

    private fun fillDuas() {
        option("pd_on", onOff(), key = "pDuaOn")
        option("pd_every", listOf(T.f("v_sec", 30), T.s("v_1min"), T.s("v_2min"), T.s("v_5min")), key = "pDuaEvery", def = 1)
    }

    // ---------------- radio (opened from the radio section) ----------------

    private fun refreshAll() = rows.forEach { it.refresh() }

    private fun fillRadioStations() {
        action("rs_restore", value = { val n = Radio.removedCount(); if (n == 0) T.s("v_none") else T.f("rs_n", n) }) {
            if (Radio.removedCount() == 0) Ui.toast(this, T.s("rs_none_deleted"))
            else { Radio.restoreRemoved(); Ui.toast(this, T.s("r_restored")) }
        }
        action("rs_reload", value = { if (Radio.loading) T.s("r_loading") else T.s("v_update") }) {
            Ui.toast(this, T.s("r_updating"))
            Radio.refresh(true) { ok -> if (!isFinishing) { Ui.toast(this, T.s(if (ok) "r_updated" else "r_load_fail")); refreshAll() } }
        }
        action("rs_clear_recent", value = { val n = Radio.ids("recent").size; if (n == 0) T.s("v_none") else T.s("v_clear") }) {
            Radio.clearRecent(); Ui.toast(this, T.s("rs_recent_cleared"))
        }
        note("rs_note_stations")
    }

    private fun fillRadioPlay() {
        option("rs_start", listOf("rs_start_last", "rs_start_first", "rs_start_fav").map(T::s),
            get = { Radio.startMode.coerceIn(0, 2) }, set = { Radio.startMode = it })
        action("rs_fav", value = { Radio.favStation?.let { id -> Radio.byId(id)?.name } ?: T.s("v_none") }) {
            RadioPicker.show(this, RadioPicker.FAV) { refreshAll() }
        }
        action("rs_pkg", value = { Radio.pkgName(Radio.cardPkg) }) {
            RadioPicker.show(this, RadioPicker.PKG) { refreshAll() }
        }
        option("rs_fail", listOf("rs_fail_skip", "rs_fail_retry", "rs_fail_none").map(T::s),
            get = { Radio.failMode.coerceIn(0, 2) }, set = { Radio.failMode = it })
        option("rs_saver", listOf("rs_saver_keep", "rs_saver_stop").map(T::s),
            get = { Radio.saverMode.coerceIn(0, 1) }, set = { Radio.saverMode = it })
        note("rs_note_play")
    }

    private fun fillRadioSleep() {
        val mins = Radio.SLEEP_MIN
        option("r_sleep", mins.map { if (it == 0) T.s("v_off") else T.f("r_min", it) },
            get = { if (Radio.sleepLeft() == 0) 0 else RadioStore.int("sleepIdx", 0).coerceIn(0, mins.size - 1) },
            set = {
                RadioStore.setInt("sleepIdx", it)
                Radio.setSleep(mins[it])
                Ui.toast(this, if (it == 0) T.s("r_sleep_off") else T.f("r_sleep_set", mins[it]))
                refreshAll()
            })
        action("rs_left", value = { val l = Radio.sleepLeft(); if (l == 0) T.s("v_off") else T.f("r_left", l) }) {
            if (Radio.sleepLeft() > 0) { Radio.setSleep(0); Ui.toast(this, T.s("r_sleep_off")); refreshAll() }
        }
        note("rs_note_sleep")
    }

    private fun fillRadioCard() {
        option("o_rcard", onOff(), key = "rCardOn")
        action("rc_open", value = { T.s("v_open") }) { finish() }
        note("rs_note_card")
    }

    private fun fillPrayerCard() {
        option("o_pcard", onOff(), key = "pCardOn")
        action("pc_open", value = { T.s("v_open") }) { finish() }
    }

    // ---------------- rows ----------------

    private fun rowView(titleKey: String): Pair<LinearLayout, TextView> {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(18f), dp(13f), dp(18f), dp(13f))
            isFocusable = true; isClickable = true
        }
        fun bg(f: Boolean) = GradientDrawable().apply {
            cornerRadius = dp(14f).toFloat()
            setColor(if (f) 0x2EFFFFFF else 0x0FFFFFFF)
            if (f) setStroke(dp(2f), Ui.accent)
        }
        row.background = bg(false)
        row.setOnFocusChangeListener { v, has ->
            v.background = bg(has)
            if (has) { cameFromPanel = true; styleTabs() }
        }
        row.addView(Ui.text(this, T.s(titleKey), 17f), LinearLayout.LayoutParams(0, -2, 1f))
        val value = Ui.text(this, "", 17f, bold = true)
        row.addView(value)
        // Back inside the panel -> return to the active tab.
        row.setOnKeyListener { v, code, ev ->
            if (ev.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            when {
                code == KeyEvent.KEYCODE_BACK -> { tabViews[current].requestFocus(); true }
                // fixed inside the section: ▲ on the first and ▼ on the last option stay put
                code == KeyEvent.KEYCODE_DPAD_UP && rows.firstOrNull()?.view === v -> true
                code == KeyEvent.KEYCODE_DPAD_DOWN && rows.lastOrNull()?.view === v -> true
                else -> false
            }
        }
        rowsBox.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8f) })
        return row to value
    }

    /** A setting with a fixed list of choices: ◀ ▶ change it, OK = next. */
    private fun option(
        titleKey: String, labels: List<String>, key: String = "", def: Int = 0,
        get: () -> Int = { Prefs.int(key, def).coerceIn(0, labels.size - 1) },
        set: (Int) -> Unit = { Prefs.setInt(key, it) },
        colorOf: ((Int) -> Int)? = null,
        note: String? = null,
    ) {
        val (row, value) = rowView(titleKey)
        val refresh = {
            val i = get()
            value.text = labels[i] + "  ›"
            value.setTextColor(colorOf?.invoke(i) ?: Ui.accent)
        }
        refresh()
        row.setOnClickListener {
            Chooser.show(this, T.s(titleKey), labels, get(), colorOf, note = note) { picked ->
                if (picked != get()) set(picked)
                if (row.isAttachedToWindow) refresh()
            }
        }
        rows += Row(row, refresh)
    }

    private fun action(titleKey: String, value: () -> String, onOk: () -> Unit) {
        val (row, tv) = rowView(titleKey)
        val refresh = { tv.text = value(); tv.setTextColor(Ui.accent) }
        refresh()
        row.setOnClickListener { onOk(); refresh() }
        rows += Row(row, refresh)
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
            .setView(FrameLayout(this).apply { setPadding(dp(20f), dp(8f), dp(20f), 0); addView(input) })
            .setPositiveButton(T.s("save")) { _, _ -> Prefs.userName = input.text.toString(); rows.forEach { it.refresh() } }
            .setNegativeButton(T.s("cancel"), null)
            .show()
    }

    private fun homeActive(): Boolean = try {
        Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            ?.contains(packageName) == true
    } catch (_: Throwable) { false }

}
