package com.ossi.launcher

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.TextView
import java.util.Collections

/**
 * The radio section, same as the radio of Ossi TV: packages on one side, the stations in the middle,
 * the spinning record and the station info on the other side. Plus the Quran: Quran radios and
 * reciters with all their surahs (a surah that ends goes on to the next one by itself).
 *
 * OK plays / stops · OK held or ☰ on a station: move / favourite / delete · ⏪ ⏩ the station before / after.
 */
class RadioActivity : Activity() {

    private class Item(val kind: Int, val st: Station? = null, val rc: Reciter? = null, val n: Int = 0) {
        val id: String get() = when (kind) { ST -> st!!.id; RCI -> rc!!.id; SURAH -> "n$n"; else -> "allrc" }
    }

    companion object {
        private const val ST = 0
        private const val RCI = 1
        private const val SURAH = 2
        private const val ALLRC = 3
        private val MEDIA = setOf(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE,
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_REWIND, KeyEvent.KEYCODE_MEDIA_PREVIOUS)
    }

    private fun dp(v: Float) = Ui.dp(this, v)
    private val main = Handler(Looper.getMainLooper())
    private val towardCats get() = if (Prefs.rtl) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT
    private val towardList get() = if (Prefs.rtl) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT

    private lateinit var subtitle: TextView
    private lateinit var search: EditText
    private lateinit var searchBox: LinearLayout
    private lateinit var catBox: LinearLayout
    private val catRows = ArrayList<LinearLayout>()
    private val catCounts = ArrayList<TextView>()
    private var cats: List<Radio.Cat> = emptyList()
    private var curCat = 0
    private lateinit var list: ListView
    private lateinit var adapter: ItemAdapter
    private lateinit var listHead: LinearLayout
    private lateinit var headTitle: TextView
    private lateinit var headBack: TextView
    private lateinit var empty: TextView
    private lateinit var moveBar: TextView
    private lateinit var prevCard: FrameLayout
    private lateinit var disc: DiscView
    private lateinit var emblem: QuranEmblem
    private lateinit var pName: TextView
    private lateinit var pSub: TextView
    private lateinit var pStatus: TextView
    private lateinit var pEq: EqView
    private lateinit var pBarBox: LinearLayout
    private lateinit var pBar: ProgressLine
    private lateinit var pElapsed: TextView
    private lateinit var pTotal: TextView
    private lateinit var info: LinearLayout
    private lateinit var iTitle: TextView
    private lateinit var iMeta: TextView
    private lateinit var iExtra: TextView
    private lateinit var iSleep: TextView
    private lateinit var iHint: TextView

    private var items: MutableList<Item> = mutableListOf()
    private var sub: Reciter? = null
    private var allRc = false
    private var query = ""
    private var settingText = false
    private var moving: Item? = null
    private var moveOrig: List<Item>? = null
    private var lastPlaying: String? = null
    private var builtVersion = -1
    private var quranLook = false

    private val listener: () -> Unit = { onRadio() }
    private val ticker = object : Runnable {
        override fun run() { progress(); main.postDelayed(this, 500) }
    }
    private var pendingCat = -1
    private val catSel = Runnable { if (pendingCat >= 0) selectCat(pendingCat, false) }
    /** inside a reciter the search looks for surahs, in "all reciters" for reciters, else for stations */
    private val applySearch = Runnable {
        val q = search.text.toString().trim()
        if (q != query) { query = q; refill(); styleCats() }
    }

    // ------------------------------------------------------------------ build

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.init(this)
        Radio.init(this)
        builtVersion = Prefs.version
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
        build()
    }

    private fun panelBg(gold: Boolean = false) = GradientDrawable().apply {
        cornerRadius = dp(20f).toFloat(); setColor(RC.PANEL)
        setStroke(dp(1f), if (gold) 0x4DF2C94C else 0x2622D3EE)
    }

    private fun build() {
        val root = FrameLayout(this)
        root.background = getDrawable(R.drawable.radio_bg)
        Ui.direction(root)
        val page = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(26f), dp(16f), dp(26f), dp(20f)) }

        // header: logo + title (start), buttons (end)
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(ImageView(this).apply { setImageResource(R.drawable.radio_logo) }, LinearLayout.LayoutParams(dp(54f), dp(54f)).apply { marginEnd = dp(12f) })
        val hcol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        hcol.addView(Ui.text(this, T.s("radio"), 26f, bold = true, shadow = true))
        subtitle = Ui.text(this, "", 13f, color = 0xB3FFFFFF.toInt(), shadow = true)
        hcol.addView(subtitle)
        head.addView(hcol, LinearLayout.LayoutParams(0, -2, 1f))
        // the round buttons grow a bit with the focus: nothing around them may cut their frame
        root.clipChildren = false; page.clipChildren = false; page.clipToPadding = false
        head.clipChildren = false; head.clipToPadding = false
        val btns = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            clipChildren = false; clipToPadding = false; setPadding(dp(6f), dp(6f), dp(6f), dp(6f))
        }
        fun add(v: View) = btns.addView(v, LinearLayout.LayoutParams(dp(44f), dp(44f)).apply { marginStart = dp(12f) })
        add(radioRoundButton(this, R.drawable.ic_back, T.s("back"), RC.CYAN) { finish() })
        add(radioRoundButton(this, R.drawable.ic_refresh, T.s("r_reload"), RC.CYAN) { reload() })
        add(radioRoundButton(this, R.drawable.ic_settings, T.s("r_settings"), RC.CYAN) {
            startActivity(Intent(this, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_MODE, SettingsActivity.MODE_RADIO))
        })
        head.addView(btns)
        page.addView(head, LinearLayout.LayoutParams(-1, -2))

        val body = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }

        // ---- categories (with the search on top)
        val catsPanel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = panelBg(); setPadding(dp(10f), dp(10f), dp(10f), dp(10f)) }
        searchBox = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(12f), 0, dp(12f), 0) }
        searchBox.addView(ImageView(this).apply { setImageResource(R.drawable.ic_search); imageTintList = ColorStateList.valueOf(0x99FFFFFF.toInt()) },
            LinearLayout.LayoutParams(dp(18f), dp(18f)).apply { marginEnd = dp(8f) })
        search = EditText(this).apply {
            background = null; setSingleLine(); setPadding(0, 0, 0, 0)
            hint = T.s("r_search"); setHintTextColor(0x80FFFFFF.toInt()); setTextColor(Color.WHITE)
            textSize = 14f * Prefs.textScale; typeface = Fonts.get(false)
            imeOptions = EditorInfo.IME_ACTION_SEARCH; inputType = InputType.TYPE_CLASS_TEXT
            textAlignment = View.TEXT_ALIGNMENT_VIEW_START
        }
        searchBox.addView(search, LinearLayout.LayoutParams(0, -1, 1f))
        fun searchBg(f: Boolean) = GradientDrawable().apply {
            cornerRadius = dp(22f).toFloat(); setColor(if (f) 0x29FFFFFF else 0x14FFFFFF)
            setStroke(dp(if (f) 2f else 1f), if (f) RC.CYAN else 0x1FFFFFFF)
        }
        searchBox.background = searchBg(false)
        search.setOnFocusChangeListener { _, has -> searchBox.background = searchBg(has) }
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (settingText) return
                main.removeCallbacks(applySearch); main.postDelayed(applySearch, 300)
            }
        })
        search.setOnEditorActionListener { _, _, _ ->
            main.removeCallbacks(applySearch); applySearch.run()
            hideKeyboard()
            if (items.isNotEmpty()) list.requestFocus()
            true
        }
        search.setOnKeyListener { _, code, ev ->
            if (ev.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            when (code) {
                towardList -> { if (items.isNotEmpty()) { hideKeyboard(); list.requestFocus() }; true }
                KeyEvent.KEYCODE_DPAD_DOWN -> { catRows.getOrNull(curCat.coerceAtLeast(0))?.requestFocus(); true }
                KeyEvent.KEYCODE_DPAD_UP -> true   // the search is the top of the column: ▲ stays
                else -> false
            }
        }
        catsPanel.addView(searchBox, LinearLayout.LayoutParams(-1, dp(44f)).apply { bottomMargin = dp(10f) })
        catBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val catScroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false; isFillViewport = true; addView(catBox) }
        catsPanel.addView(catScroll, LinearLayout.LayoutParams(-1, 0, 1f))
        body.addView(catsPanel, LinearLayout.LayoutParams(dp(216f), -1))

        // ---- the list
        val listPanel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = panelBg(); setPadding(dp(10f), dp(10f), dp(10f), dp(10f)) }
        listHead = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6f), 0, dp(6f), dp(8f)); visibility = View.GONE
        }
        listHead.addView(ImageView(this).apply { setImageResource(R.drawable.ic_mic); imageTintList = ColorStateList.valueOf(RC.GOLD) },
            LinearLayout.LayoutParams(dp(20f), dp(20f)).apply { marginEnd = dp(8f) })
        headTitle = Ui.text(this, "", 15f, bold = true).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        listHead.addView(headTitle, LinearLayout.LayoutParams(0, -2, 1f))
        headBack = Ui.text(this, "", 12f, color = 0xB3FFFFFF.toInt()).apply {
            setPadding(dp(10f), dp(5f), dp(10f), dp(5f))
            background = GradientDrawable().apply { cornerRadius = dp(14f).toFloat(); setColor(0x14FFFFFF) }
        }
        listHead.addView(headBack)
        listPanel.addView(listHead, LinearLayout.LayoutParams(-1, -2))
        list = radioList(this) { restyle() }
        adapter = ItemAdapter()
        list.adapter = adapter
        list.setOnItemClickListener { _, _, pos, _ -> activate(pos) }
        list.setOnItemLongClickListener { _, _, pos, _ -> if (moving == null) options(pos); true }
        list.setOnKeyListener { _, code, ev -> listKey(code, ev) }
        val lframe = FrameLayout(this)
        lframe.addView(list, FrameLayout.LayoutParams(-1, -1))
        empty = Ui.text(this, "", 15f, color = 0xB3FFFFFF.toInt()).apply { gravity = Gravity.CENTER; setPadding(dp(20f), 0, dp(20f), 0); visibility = View.GONE }
        lframe.addView(empty, FrameLayout.LayoutParams(-1, -1))
        listPanel.addView(lframe, LinearLayout.LayoutParams(-1, 0, 1f))
        moveBar = Ui.text(this, T.s("r_move_hint"), 13f, bold = true, color = RC.CYAN).apply {
            gravity = Gravity.CENTER; setPadding(0, dp(8f), 0, 0); visibility = View.GONE
        }
        listPanel.addView(moveBar, LinearLayout.LayoutParams(-1, -2))
        body.addView(listPanel, LinearLayout.LayoutParams(0, -1, 1f).apply { marginStart = dp(14f) })

        // ---- the record / the Quran emblem, and the info
        val rcol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        prevCard = FrameLayout(this).apply { isFocusable = true; isClickable = true }
        val pcol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        val art = FrameLayout(this)
        disc = DiscView(this)
        emblem = QuranEmblem(this).apply { visibility = View.GONE }
        art.addView(disc, FrameLayout.LayoutParams(-1, -1)); art.addView(emblem, FrameLayout.LayoutParams(-1, -1))
        pcol.addView(art, LinearLayout.LayoutParams(dp(148f), dp(148f)))
        pName = Ui.text(this, "", 21f, bold = true).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END; gravity = Gravity.CENTER; setPadding(dp(14f), dp(10f), dp(14f), 0) }
        pcol.addView(pName, LinearLayout.LayoutParams(-1, -2))
        pSub = Ui.text(this, "", 13f, color = RC.CREAM).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END; gravity = Gravity.CENTER; setPadding(dp(14f), dp(2f), dp(14f), 0) }
        pcol.addView(pSub, LinearLayout.LayoutParams(-1, -2))
        pStatus = Ui.text(this, "", 13f, bold = true).apply { gravity = Gravity.CENTER; setPadding(0, dp(6f), 0, 0) }
        pcol.addView(pStatus, LinearLayout.LayoutParams(-1, -2))
        pEq = EqView(this, 10)
        pcol.addView(pEq, LinearLayout.LayoutParams(dp(110f), dp(22f)).apply { topMargin = dp(6f) })
        pBarBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        pBar = ProgressLine(this)
        pBarBox.addView(pBar, LinearLayout.LayoutParams(-1, dp(5f)))
        val trow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; Ui.direction(this) }
        pElapsed = Ui.text(this, "", 11f, color = 0xB3FFFFFF.toInt()).apply { textDirection = View.TEXT_DIRECTION_LTR }
        pTotal = Ui.text(this, "", 11f, color = 0xB3FFFFFF.toInt()).apply { textDirection = View.TEXT_DIRECTION_LTR }
        trow.addView(pElapsed, LinearLayout.LayoutParams(0, -2, 1f))
        trow.addView(pTotal)
        pBarBox.addView(trow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4f) })
        pcol.addView(pBarBox, LinearLayout.LayoutParams(dp(230f), -2).apply { topMargin = dp(10f) })
        prevCard.addView(pcol, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
        prevCard.setOnClickListener { if (Radio.cur == null) activate(list.selectedItemPosition.coerceAtLeast(0)) else Radio.toggle() }
        prevCard.setOnFocusChangeListener { _, _ -> stylePreview() }
        rcol.addView(prevCard, LinearLayout.LayoutParams(-1, dp(272f)))

        info = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18f), dp(14f), dp(18f), dp(12f)) }
        iTitle = Ui.text(this, "", 18f, bold = true).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END; textAlignment = View.TEXT_ALIGNMENT_VIEW_START }
        info.addView(iTitle, LinearLayout.LayoutParams(-1, -2))
        info.addView(View(this).apply { setBackgroundColor(0x26FFFFFF) }, LinearLayout.LayoutParams(-1, dp(1f)).apply { topMargin = dp(8f); bottomMargin = dp(8f) })
        iMeta = Ui.text(this, "", 13f, color = 0xD9FFFFFF.toInt()).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END; textAlignment = View.TEXT_ALIGNMENT_VIEW_START }
        info.addView(iMeta, LinearLayout.LayoutParams(-1, -2))
        iExtra = Ui.text(this, "", 13f, bold = true, color = RC.GOLD).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END; textAlignment = View.TEXT_ALIGNMENT_VIEW_START }
        info.addView(iExtra, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(5f) })
        iSleep = Ui.text(this, "", 13f, bold = true, color = RC.WAIT).apply {
            textAlignment = View.TEXT_ALIGNMENT_VIEW_START; compoundDrawablePadding = dp(6f)
        }
        getDrawable(R.drawable.ic_moon)?.mutate()?.let { d -> d.setTint(RC.WAIT); d.setBounds(0, 0, dp(15f), dp(15f)); iSleep.setCompoundDrawablesRelative(d, null, null, null) }
        info.addView(iSleep, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(5f) })
        iHint = Ui.text(this, "", 11.5f, color = 0x99FFFFFF.toInt()).apply { textAlignment = View.TEXT_ALIGNMENT_VIEW_START; setLineSpacing(0f, 1.15f) }
        info.addView(View(this), LinearLayout.LayoutParams(1, 0, 1f))
        info.addView(iHint, LinearLayout.LayoutParams(-1, -2))
        rcol.addView(info, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(12f) })
        body.addView(rcol, LinearLayout.LayoutParams(dp(336f), -1).apply { marginStart = dp(14f) })

        page.addView(body, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(14f) })
        root.addView(page, FrameLayout.LayoutParams(-1, -1))
        setContentView(root)
        Ui.hideSystemUi(root)

        buildCats()
        val want = RadioStore.str("lastCat") ?: "all"
        curCat = cats.indexOfFirst { it.id == want }.takeIf { it >= 0 } ?: cats.indexOfFirst { it.id == "all" }.coerceAtLeast(0)
        if (cats.getOrNull(curCat)?.count == 0) curCat = cats.indexOfFirst { it.id == "all" }.coerceAtLeast(0)
        lastPlaying = Radio.cur?.id
        refill()
        styleCats()
        updateAll()
        root.post { if (items.isNotEmpty()) list.requestFocus() else catRows.getOrNull(curCat)?.requestFocus() }
    }

    // ------------------------------------------------------------------ categories

    private fun section(text: String, gold: Boolean): View {
        val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(10f), dp(8f), dp(10f), dp(4f)) }
        if (gold) r.addView(ImageView(this).apply { setImageResource(R.drawable.ic_quran); imageTintList = ColorStateList.valueOf(RC.GOLD) },
            LinearLayout.LayoutParams(dp(13f), dp(13f)).apply { marginEnd = dp(6f) })
        r.addView(Ui.text(this, text, 11.5f, bold = true, color = if (gold) RC.GOLD else RC.GREY))
        r.addView(View(this).apply { setBackgroundColor(if (gold) 0x4DF2C94C else 0x22FFFFFF) }, LinearLayout.LayoutParams(0, dp(1f), 1f).apply { marginStart = dp(8f) })
        return r
    }

    private fun isGold(c: Radio.Cat) = c.type == Radio.C_QURAN || c.type == Radio.C_RECITERS

    private fun buildCats() {
        val focusedId = catRows.indexOfFirst { it.hasFocus() }.takeIf { it >= 0 }?.let { cats.getOrNull(it)?.id }
        val curId = cats.getOrNull(curCat)?.id
        cats = Radio.cats()
        catBox.removeAllViews(); catRows.clear(); catCounts.clear()
        var number = 0
        cats.forEachIndexed { i, c ->
            if (c.type == Radio.C_QURAN) catBox.addView(section(T.s("q_title"), true))
            val r = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(10f), 0, dp(10f), 0); isFocusable = true; isClickable = true
            }
            val icon = when (c.type) {
                Radio.C_RECENT -> R.drawable.ic_history to RC.CYAN
                Radio.C_FAV -> R.drawable.ic_heart to RC.HOT
                Radio.C_ALL -> R.drawable.ic_flag to RC.CYAN
                Radio.C_PACK -> R.drawable.ic_radio to (if (c.id == "de") RC.WAIT else 0xFFFF8A65.toInt())
                Radio.C_QURAN -> R.drawable.ic_radio to RC.GOLD
                Radio.C_RECITERS -> R.drawable.ic_mic to RC.GOLD
                else -> null
            }
            if (icon != null) r.addView(ImageView(this).apply { setImageResource(icon.first); imageTintList = ColorStateList.valueOf(icon.second) },
                LinearLayout.LayoutParams(dp(18f), dp(18f)).apply { marginEnd = dp(10f) })
            else {
                number++
                r.addView(Ui.text(this, number.toString(), 11f, bold = true).apply {
                    gravity = Gravity.CENTER
                    background = GradientDrawable().apply { cornerRadius = dp(7f).toFloat(); setColor(0x1AFFFFFF) }
                }, LinearLayout.LayoutParams(dp(22f), dp(22f)).apply { marginEnd = dp(10f) })
            }
            r.addView(Ui.text(this, c.name, 15f, bold = true).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(0, -2, 1f))
            val cnt = Ui.text(this, c.count.toString(), 12f, color = 0x88FFFFFF.toInt())
            r.addView(cnt)
            r.setOnFocusChangeListener { _, has ->
                if (has && moving == null) { pendingCat = i; main.removeCallbacks(catSel); main.postDelayed(catSel, 140) }
                styleCats()
            }
            r.setOnClickListener { main.removeCallbacks(catSel); selectCat(i, true) }
            r.setOnKeyListener { _, code, ev ->
                if (ev.action != KeyEvent.ACTION_DOWN) false
                else if (code == towardList) { main.removeCallbacks(catSel); if (pendingCat == i) selectCat(i, false); if (items.isNotEmpty()) list.requestFocus(); true }
                else code == KeyEvent.KEYCODE_DPAD_DOWN && i == cats.size - 1   // ▼ on the last package stays
            }
            // the countries sit under "Kurdistan radios", a little indented
            catBox.addView(r, LinearLayout.LayoutParams(-1, dp(if (c.type == Radio.C_CC) 36f else 42f)).apply {
                bottomMargin = dp(3f); if (c.type == Radio.C_CC) marginStart = dp(14f)
            })
            catRows += r; catCounts += cnt
        }
        if (curId != null) cats.indexOfFirst { it.id == curId }.takeIf { it >= 0 }?.let { curCat = it }
        if (focusedId != null) cats.indexOfFirst { it.id == focusedId }.takeIf { it >= 0 }?.let { catRows[it].requestFocus() }
        styleCats()
    }

    private fun styleCats() {
        catRows.forEachIndexed { i, r ->
            val c = cats.getOrNull(i) ?: return@forEachIndexed
            val tint = if (isGold(c)) RC.GOLD else RC.CYAN
            val active = i == curCat && query.isEmpty()
            val f = r.hasFocus()
            r.background = GradientDrawable().apply {
                cornerRadius = dp(12f).toFloat()
                setColor(when { f -> 0x2EFFFFFF; active -> (tint and 0x00FFFFFF) or 0x29000000; else -> 0 })
                if (f) setStroke(dp(2f), tint)
            }
            catCounts[i].setTextColor(if (active) tint else 0x88FFFFFF.toInt())
        }
    }

    private fun selectCat(i: Int, toList: Boolean) {
        if (moving != null || i !in cats.indices) return
        val changed = i != curCat || sub != null || allRc || query.isNotEmpty()
        curCat = i
        RadioStore.setStr("lastCat", cats[i].id)
        if (changed) {
            sub = null; allRc = false
            if (query.isNotEmpty()) clearQuery(refillToo = false)
            refill()
        }
        styleCats()
        if (toList && items.isNotEmpty()) list.requestFocus()
    }

    private fun clearQuery(refillToo: Boolean = true) {
        query = ""
        settingText = true; search.setText(""); settingText = false
        main.removeCallbacks(applySearch)
        if (refillToo) { refill(); styleCats() }
    }

    // ------------------------------------------------------------------ list

    private fun stationItems(ids: List<String>): List<Item> = ids.mapNotNull { id ->
        when {
            id.startsWith("r|") -> Radio.reciter(id.substring(2))?.let { Item(RCI, rc = it) }
            id.startsWith("s|") -> null
            else -> Radio.byId(id)?.let { Item(ST, st = it) }
        }
    }

    private fun buildItems(): List<Item> {
        val c = cats.getOrNull(curCat)
        val rc = sub
        val q = RadioData.norm(query)
        return when {
            rc != null -> rc.surahs.filter { query.isEmpty() || RadioData.surahMatches(it, query) }.map { Item(SURAH, rc = rc, n = it) }
            allRc -> (Radio.reciters ?: emptyList()).filter { q.isEmpty() || RadioData.norm(it.name).contains(q) }.map { Item(RCI, rc = it) }
            q.isNotEmpty() -> (Radio.stations + Radio.quran()).filter { RadioData.norm(it.name).contains(q) }.map { Item(ST, st = it) } +
                RadioData.MAIN.filter { RadioData.norm(it.name).contains(q) }.map { Item(RCI, rc = it) }
            c == null -> emptyList()
            c.type == Radio.C_RECENT -> stationItems(Radio.ids("recent"))
            c.type == Radio.C_FAV -> stationItems(Radio.ids("fav"))
            c.type == Radio.C_RECITERS -> Radio.mainReciters().map { Item(RCI, rc = it) } + Item(ALLRC)
            c.type == Radio.C_ALL -> Radio.pkgStations("all").map { Item(ST, st = it) }
            c.type == Radio.C_QURAN -> Radio.pkgStations("quran").map { Item(ST, st = it) }
            else -> Radio.pkgStations(c.id).map { Item(ST, st = it) }   // countries, German, Arabic
        }
    }

    /** id of the list row that belongs to what is playing now */
    private fun playingKey(): String? {
        val s = Radio.cur ?: return null
        if (!s.isSurah) return s.id
        return if (sub?.key == s.reciter?.key) "n${s.surah}" else s.reciter?.id
    }

    private fun refill(keep: String? = null) {
        items = buildItems().toMutableList()
        adapter.notifyDataSetChanged()
        val want = keep ?: playingKey()
        val i = items.indexOfFirst { it.id == want }
        list.setSelection(if (i >= 0) i else 0)
        updateHead(); updateEmpty(); updateInfo()
        main.post { restyle() }
    }

    private fun isPlaying(it: Item): Boolean {
        val s = Radio.cur ?: return false
        return when (it.kind) {
            ST -> s.id == it.st!!.id
            RCI -> s.isSurah && s.reciter?.key == it.rc!!.key
            SURAH -> s.isSurah && s.reciter?.key == it.rc!!.key && s.surah == it.n
            else -> false
        }
    }

    private fun focusedRow(pos: Int) = list.hasFocus() && pos == list.selectedItemPosition

    private inner class ItemAdapter : BaseAdapter() {
        override fun getCount() = items.size
        override fun getItem(p: Int): Any = items[p]
        override fun getItemId(p: Int) = p.toLong()
        override fun getViewTypeCount() = 2
        override fun getItemViewType(p: Int) = if (items.getOrNull(p)?.kind == ALLRC) 1 else 0

        override fun getView(pos: Int, cv: View?, parent: ViewGroup?): View {
            val it = items[pos]
            if (it.kind == ALLRC) {
                val v = cv as? LinearLayout ?: allRow()
                (v.getChildAt(1) as? TextView)?.text = Radio.reciters?.let { l -> T.f("q_all_n", l.distinctBy { r -> r.name }.size) } ?: T.s("q_all_more")
                styleAll(v, focusedRow(pos))
                return v
            }
            val h = cv?.tag as? RowHolder ?: RowHolder(this@RadioActivity, false)
            val playing = isPlaying(it)
            when (it.kind) {
                ST -> {
                    val s = it.st!!
                    h.numberSlot(true)
                    h.av.bindStation(s)
                    h.title.text = s.name
                    h.sub.text = RC.meta(s)
                    h.marks((pos + 1).toString(), playing, Radio.isFav(s.id), quran = s.isQuran)
                }
                RCI -> {
                    val r = it.rc!!
                    h.numberSlot(true)
                    h.av.bindLetter(r.letter, true)
                    h.title.text = r.name
                    h.sub.text = r.style + " · " + T.f("q_surahs", r.surahs.size)
                    h.marks((pos + 1).toString(), playing, Radio.isFav(r.id), quran = true)
                }
                SURAH -> {
                    h.numberSlot(false)
                    h.av.bindLetter(it.n.toString(), true)
                    h.title.text = RadioData.surahName(it.n)
                    h.sub.text = RadioData.surahInfo(it.n)
                    h.marks("", playing, null, quran = true, endDotOnly = true)
                }
            }
            h.style(focusedRow(pos), playing, it.kind != ST || it.st!!.isQuran, moving?.id == it.id)
            return h.root
        }
    }

    private fun allRow(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
        layoutParams = AbsListView.LayoutParams(-1, dp(58f))
        addView(ImageView(context).apply { setImageResource(R.drawable.ic_mic); imageTintList = ColorStateList.valueOf(RC.GOLD) },
            LinearLayout.LayoutParams(dp(20f), dp(20f)).apply { marginEnd = dp(10f) })
        addView(Ui.text(context, "", 15f, bold = true, color = RC.GOLD))
    }

    private fun styleAll(v: View, f: Boolean) {
        v.background = GradientDrawable().apply {
            cornerRadius = dp(14f).toFloat(); setColor(if (f) 0x33FFFFFF else 0x12FFFFFF)
            if (f) setStroke(dp(2.5f), RC.GOLD)
        }
    }

    private fun restyle() {
        if (!::list.isInitialized) return
        for (i in 0 until list.childCount) {
            val v = list.getChildAt(i)
            val pos = list.firstVisiblePosition + i
            val it = items.getOrNull(pos) ?: continue
            if (it.kind == ALLRC) { styleAll(v, focusedRow(pos)); continue }
            val h = v.tag as? RowHolder ?: continue
            h.style(focusedRow(pos), isPlaying(it), it.kind != ST || it.st!!.isQuran, moving?.id == it.id)
        }
        if (Radio.cur == null) updateInfo()
    }

    private fun updateHead() {
        val rc = sub
        when {
            rc != null -> { listHead.visibility = View.VISIBLE; headTitle.text = rc.name + " · " + rc.style; headBack.text = T.s("q_back_rc") }
            allRc -> { listHead.visibility = View.VISIBLE; headTitle.text = T.s("q_all"); headBack.text = T.s("q_back_rc") }
            query.isNotEmpty() -> { listHead.visibility = View.VISIBLE; headTitle.text = T.f("r_results", query); headBack.text = T.s("r_back_clear") }
            else -> listHead.visibility = View.GONE
        }
        (listHead.getChildAt(0) as? ImageView)?.setImageResource(if (query.isNotEmpty() && rc == null && !allRc) R.drawable.ic_search else R.drawable.ic_mic)
    }

    private fun updateEmpty() {
        val c = cats.getOrNull(curCat)
        empty.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
        empty.text = when {
            allRc && Radio.recitersLoading -> T.s("r_loading")
            allRc -> T.s("q_rc_fail")
            query.isNotEmpty() -> T.s("r_no_results")
            c?.type == Radio.C_RECENT -> T.s("r_empty_recent")
            c?.type == Radio.C_FAV -> T.s("r_empty_fav")
            Radio.loading && Radio.stations.isEmpty() -> T.s("r_loading")
            Radio.loadFailed -> T.s("r_load_fail")
            else -> T.s("r_empty")
        }
    }

    // ------------------------------------------------------------------ actions

    private fun activate(pos: Int) {
        if (moving != null) return
        val it = items.getOrNull(pos) ?: return
        when (it.kind) {
            ST -> {
                val s = it.st!!
                if (Radio.cur?.id == s.id) { Radio.toggle(); return }
                Radio.play(s, items.mapNotNull { x -> x.st })
                val c = cats.getOrNull(curCat)
                if (c != null && query.isEmpty() && sub == null && !allRc) when (c.type) {
                    Radio.C_FAV -> Radio.cardPkg = "fav"
                    Radio.C_ALL -> Radio.cardPkg = "all"
                    Radio.C_QURAN -> Radio.cardPkg = "quran"
                    Radio.C_CC, Radio.C_PACK -> Radio.cardPkg = c.id
                }
            }
            RCI -> openReciter(it.rc!!)
            SURAH -> {
                val rc = it.rc!!
                if (isPlaying(it) || (Radio.cur?.id == rc.surah(it.n).id)) Radio.toggle() else Radio.play(rc.surah(it.n))
            }
            ALLRC -> openAll()
        }
    }

    private fun openReciter(rc: Reciter) {
        sub = rc
        if (query.isNotEmpty()) clearQuery(refillToo = false)
        val cur = Radio.cur
        val n = if (cur?.isSurah == true && cur.reciter?.key == rc.key) cur.surah else Radio.lastSurah(rc)
        refill(keep = if (n > 0) "n$n" else null)
        list.requestFocus()
    }

    private fun openAll() {
        allRc = true
        refill()
        Radio.loadReciters(false) { ok ->
            if (isFinishing) return@loadReciters
            if (allRc) { refill(); if (!ok) Ui.toast(this, T.s("q_rc_fail")) }
        }
    }

    private fun reload() {
        Ui.toast(this, T.s("r_updating"))
        Radio.refresh(true) { ok -> if (!isFinishing) Ui.toast(this, T.s(if (ok) "r_updated" else "r_load_fail")) }
        if (allRc) Radio.loadReciters(true) { if (allRc && !isFinishing) refill() }
    }

    private fun canOrder(): Boolean {
        val c = cats.getOrNull(curCat) ?: return false
        return moving == null && query.isEmpty() && sub == null && !allRc && c.type != Radio.C_RECENT &&
            items.count { it.kind != ALLRC } > 1
    }

    private fun options(pos: Int) {
        val it = items.getOrNull(pos) ?: return
        val menu = ArrayList<OptionsMenu.Item>()
        var title = T.s("radio")
        var gold = false
        when (it.kind) {
            ST -> {
                val s = it.st!!
                title = s.name; gold = s.isQuran
                if (canOrder()) menu += OptionsMenu.Item(R.drawable.ic_move, T.s("r_move"), RC.CYAN) { startMove(pos) }
                val fav = Radio.isFav(s.id)
                menu += OptionsMenu.Item(if (fav) R.drawable.ic_heart else R.drawable.ic_heart_line, T.s(if (fav) "r_fav_del" else "r_fav_add"), RC.HOT) { toggleFav(s.id) }
                menu += OptionsMenu.Item(R.drawable.ic_trash, T.s("r_delete"), RC.ERR) { askDelete(s) }
            }
            RCI -> {
                val r = it.rc!!
                title = r.name + " · " + r.style; gold = true
                if (canOrder()) menu += OptionsMenu.Item(R.drawable.ic_move, T.s("r_move_rc"), RC.CYAN) { startMove(pos) }
                val fav = Radio.isFav(r.id)
                menu += OptionsMenu.Item(if (fav) R.drawable.ic_heart else R.drawable.ic_heart_line, T.s(if (fav) "r_fav_del" else "r_fav_add"), RC.HOT) { toggleFav(r.id) }
            }
        }
        val left = Radio.sleepLeft()
        menu += OptionsMenu.Item(R.drawable.ic_timer, T.s("r_sleep") + if (left > 0) "  (" + T.f("r_left", left) + ")" else "", RC.WAIT) { OptionsMenu.sleep(this) }
        OptionsMenu.show(this, title, menu, if (gold) RC.GOLD else RC.CYAN)
    }

    private fun toggleFav(id: String) {
        val on = Radio.toggleFav(id)
        Ui.toast(this, T.s(if (on) "r_fav_added" else "r_fav_removed"))
    }

    private fun askDelete(s: Station) {
        OptionsMenu.confirm(this, T.f("r_del_q", s.name), T.s("r_delete")) {
            val pos = list.selectedItemPosition
            Radio.remove(s.id)
            Ui.toast(this, T.s("r_deleted"))
            refill(keep = items.getOrNull(pos + 1)?.id ?: items.getOrNull(pos - 1)?.id)
        }
    }

    // ---- move: ▲ ▼ move it, OK puts it there, Back cancels
    private fun startMove(pos: Int) {
        val it = items.getOrNull(pos) ?: return
        moving = it
        moveOrig = items.toList()
        moveBar.visibility = View.VISIBLE
        list.requestFocus()
        list.setSelection(pos)
        adapter.notifyDataSetChanged()
    }

    private fun moveBy(d: Int) {
        val i = list.selectedItemPosition
        val j = i + d
        if (i < 0 || j < 0 || j >= items.size || items[j].kind == ALLRC) return
        Collections.swap(items, i, j)
        adapter.notifyDataSetChanged()
        list.setSelection(j)
    }

    private fun endMove(save: Boolean) {
        val m = moving ?: return
        moving = null
        moveBar.visibility = View.GONE
        if (save) {
            val c = cats.getOrNull(curCat)
            if (c != null) {
                Radio.saveOrder(c.id, items.filter { it.kind == ST || it.kind == RCI }.map { it.id })
                Ui.toast(this, T.s("r_order_saved"))
            }
        } else moveOrig?.let { items = it.toMutableList() }
        moveOrig = null
        adapter.notifyDataSetChanged()
        val i = items.indexOfFirst { it.id == m.id }
        if (i >= 0) list.setSelection(i)
    }

    private fun listKey(code: Int, ev: KeyEvent): Boolean {
        if (moving != null) {
            when (code) {
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                    if (ev.action == KeyEvent.ACTION_DOWN) moveBy(if (code == KeyEvent.KEYCODE_DPAD_UP) -1 else 1)
                    return true
                }
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                    if (ev.action == KeyEvent.ACTION_UP) endMove(true)
                    return true
                }
                KeyEvent.KEYCODE_BACK -> { if (ev.action == KeyEvent.ACTION_UP) endMove(false); return true }
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_MENU -> return true
            }
            return false
        }
        if (code == KeyEvent.KEYCODE_MENU) {
            if (ev.action == KeyEvent.ACTION_UP) options(list.selectedItemPosition)
            return true
        }
        if (ev.action != KeyEvent.ACTION_DOWN) return false
        if (code == towardCats) {
            catRows.getOrNull(curCat)?.requestFocus() ?: search.requestFocus()
            return true
        }
        // fixed inside the list: ▲ on the first and ▼ on the last station stay put
        if (code == KeyEvent.KEYCODE_DPAD_UP && list.selectedItemPosition <= 0) return true
        if (code == KeyEvent.KEYCODE_DPAD_DOWN && list.selectedItemPosition >= items.size - 1) return true
        return false
    }

    // ------------------------------------------------------------------ radio state on screen

    private fun onRadio() {
        if (isFinishing) return
        // new stations / counts
        val fresh = Radio.cats()
        if (fresh.map { it.id } != cats.map { it.id }) buildCats()
        else { cats = fresh; fresh.forEachIndexed { i, c -> catCounts.getOrNull(i)?.text = c.count.toString() } }
        if (moving == null) {
            val now = buildItems()
            val selId = items.getOrNull(list.selectedItemPosition)?.id
            val pk = playingKey()
            if (now.map { it.id } != items.map { it.id }) {
                items = now.toMutableList()
                adapter.notifyDataSetChanged()
                val i = items.indexOfFirst { it.id == selId }
                list.setSelection(if (i >= 0) i else 0)
                updateHead(); updateEmpty()
            } else adapter.notifyDataSetChanged()
            // the radio went on to another station / surah by itself: the list follows it
            val cur = Radio.cur?.id
            if (cur != lastPlaying) {
                val oldKey = lastPlaying
                if (selId != null && pk != null && (selId == oldKey || items.getOrNull(list.selectedItemPosition)?.let { isPlayingId(it, oldKey) } == true)) {
                    val i = items.indexOfFirst { it.id == pk }
                    if (i >= 0) list.setSelection(i)
                }
                lastPlaying = cur
            }
        }
        updateAll()
    }

    private fun isPlayingId(it: Item, id: String?): Boolean = id != null && when (it.kind) {
        ST -> it.st!!.id == id
        SURAH -> id == it.rc!!.surah(it.n).id
        else -> false
    }

    private fun updateAll() {
        subtitle.text = T.f("r_sub", Radio.stations.size + Radio.quran().size)
        stylePreview()
        updateInfo()
        progress()
        main.post { restyle() }
    }

    private fun stylePreview() {
        val s = Radio.cur
        val q = s?.isQuran == true
        val st = Radio.state
        quranLook = q
        disc.visibility = if (q) View.GONE else View.VISIBLE
        emblem.visibility = if (q) View.VISIBLE else View.GONE
        disc.spin(!q && st == Radio.PLAYING)
        val f = prevCard.hasFocus()
        prevCard.background = (if (q) GradientDrawable().apply {
            gradientType = GradientDrawable.RADIAL_GRADIENT; gradientRadius = dp(260f).toFloat(); setGradientCenter(0.5f, 0.36f)
            colors = intArrayOf(0xFF1D4A3A.toInt(), 0xFF0C241C.toInt(), 0xFF06130F.toInt())
        } else GradientDrawable().apply {
            gradientType = GradientDrawable.RADIAL_GRADIENT; gradientRadius = dp(260f).toFloat(); setGradientCenter(0.5f, 0.36f)
            colors = intArrayOf(0xFF2A1550.toInt(), 0xFF0D0B24.toInt(), 0xFF05050F.toInt())
        }).apply {
            cornerRadius = dp(20f).toFloat()
            setStroke(dp(if (f) 2.5f else 1f), when { f -> if (q) RC.GOLD else RC.CYAN; q -> 0x73F2C94C; else -> 0x4022D3EE })
        }
        pName.text = s?.name ?: T.s("r_card_title")
        val surah = s?.isSurah == true
        pSub.visibility = if (q) View.VISIBLE else View.GONE
        if (s != null && q) pSub.text = if (surah) s.reciter!!.name + " · " + s.reciter.style else RadioData.quranSub(s)
        pBarBox.visibility = if (surah) View.VISIBLE else View.GONE
        pStatus.visibility = if (surah && st == Radio.PLAYING) View.GONE else View.VISIBLE
        pEq.visibility = if (q) View.GONE else View.VISIBLE
        pEq.playing = st == Radio.PLAYING
        when {
            s == null -> { pStatus.text = T.s("r_pick"); pStatus.setTextColor(RC.GREY) }
            st == Radio.PLAYING -> { pStatus.text = "● " + T.s("r_live"); pStatus.setTextColor(if (q) RC.GOLD else RC.CYAN) }
            else -> {
                pStatus.text = Radio.statusText()
                pStatus.setTextColor(when {
                    st == Radio.LOADING -> RC.WAIT
                    st == Radio.ERROR -> RC.ERR
                    Radio.adhanPaused -> RC.GOLD
                    else -> RC.GREY
                })
            }
        }
        info.background = GradientDrawable().apply {
            cornerRadius = dp(20f).toFloat(); setColor(RC.PANEL)
            setStroke(dp(1f), if (q) 0x4DF2C94C else 0x2622D3EE)
        }
    }

    private fun updateInfo() {
        val s = Radio.cur ?: items.getOrNull(list.selectedItemPosition)?.let { it.st ?: if (it.kind == SURAH) it.rc!!.surah(it.n) else null }
        val left = Radio.sleepLeft()
        iSleep.visibility = if (left > 0) View.VISIBLE else View.GONE
        if (left > 0) iSleep.text = T.f("r_sleep_left", left)
        if (s == null) {
            iTitle.text = T.s("radio"); iMeta.text = T.s("r_pick"); iExtra.visibility = View.GONE
            iHint.text = T.s("r_hint"); return
        }
        iTitle.text = s.name
        iMeta.text = RC.meta(s, long = true)
        when {
            s.isSurah -> {
                val n = s.reciter!!.next(s.surah, 1)
                iExtra.visibility = if (n != null) View.VISIBLE else View.GONE
                if (n != null) iExtra.text = T.f("q_next", RadioData.surahName(n))
                iHint.text = T.s("r_hint_surah")
            }
            s.isQuran -> { iExtra.visibility = View.VISIBLE; iExtra.text = T.s("q_live24"); iHint.text = T.s("r_hint_qradio") }
            else -> { iExtra.visibility = View.GONE; iHint.text = T.s("r_hint") }
        }
    }

    private fun progress() {
        val s = Radio.cur ?: return
        if (!s.isSurah) return
        val pos = Radio.position(); val dur = Radio.duration()
        pBar.value = if (dur > 0) pos.toFloat() / dur else 0f
        pElapsed.text = RC.time(pos)
        pTotal.text = if (dur > 0) RC.time(dur) else ""
    }

    // ------------------------------------------------------------------ keys / life

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        if (e.keyCode in MEDIA) {
            if (e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0 && moving == null) when (e.keyCode) {
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE ->
                    if (Radio.cur == null) activate(list.selectedItemPosition.coerceAtLeast(0))
                    else if (e.keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE || (e.keyCode == KeyEvent.KEYCODE_MEDIA_PLAY) != Radio.busy) Radio.toggle()
                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, KeyEvent.KEYCODE_MEDIA_NEXT -> Radio.step(1)
                else -> Radio.step(-1)
            }
            return true
        }
        return super.dispatchKeyEvent(e)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
            moving != null -> endMove(false)
            query.isNotEmpty() -> { clearQuery(); if (items.isNotEmpty()) list.requestFocus() }
            sub != null -> { val k = sub!!.id; sub = null; refill(keep = k); list.requestFocus() }
            allRc -> { allRc = false; refill(keep = "allrc"); list.requestFocus() }
            else -> @Suppress("DEPRECATION") super.onBackPressed()
        }
    }

    private fun hideKeyboard() {
        try { (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(search.windowToken, 0) } catch (_: Throwable) { }
    }

    override fun onResume() {
        super.onResume()
        if (Prefs.version != builtVersion) { recreate(); return }
        Ui.hideSystemUi(window.decorView)
        Radio.listen(listener)
        onRadio()
        main.removeCallbacks(ticker); main.post(ticker)
    }

    override fun onPause() {
        super.onPause()
        Radio.unlisten(listener)
        main.removeCallbacks(ticker)
        main.removeCallbacks(catSel)
        if (moving != null) endMove(false)
    }

    override fun onDestroy() {
        disc.spin(false)
        super.onDestroy()
    }
}
