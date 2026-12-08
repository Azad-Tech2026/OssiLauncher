package com.ossi.launcher

import android.app.Activity
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** Gold colours of the prayer screens. */
object Gold {
    const val GOLD = 0xFFD6B26A.toInt()
    const val LIGHT = 0xFFFFE7A8.toInt()
    const val DARK = 0xFF8A6A2E.toInt()
    const val NAVY = 0xFF0C1A3A.toInt()
    const val SKY = 0xFF9FC2FF.toInt()

    fun pill(r: Float) = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(DARK, GOLD, DARK)).apply { cornerRadius = r }

    /** "hh:mm:ss" left until [at]. */
    fun countdown(at: Long): String {
        val s = ((at - System.currentTimeMillis()) / 1000).coerceAtLeast(0)
        return String.format(Locale.US, "%02d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
    }

    fun clock(t: Long, tz: TimeZone): String =
        SimpleDateFormat(if (Prefs.clock24) "HH:mm" else "h:mm", Locale.US).apply { timeZone = tz }.format(Date(t))

    /** Islamic (Umm al-Qura) date, e.g. "25 جمادى الآخرة 1448". */
    fun hijri(t: Long): String = try {
        val loc = android.icu.util.ULocale((if (Prefs.lang == "ar") "ar" else Prefs.lang) + "@calendar=islamic-umalqura;numbers=latn")
        android.icu.text.SimpleDateFormat("d MMMM y", loc).format(Date(t))
    } catch (_: Throwable) { "" }
}

/** Night sky with stars, a crescent and a mosque silhouette (drawn, no image files). */
class MosqueDrawable(private val full: Boolean) : Drawable() {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stars = List(40) { floatArrayOf(Math.random().toFloat(), Math.random().toFloat() * 0.55f, 0.6f + Math.random().toFloat() * 1.4f) }

    override fun draw(c: Canvas) {
        val b = bounds; val w = b.width().toFloat(); val h = b.height().toFloat()
        if (full) {
            p.shader = RadialGradient(w * 0.7f, h * 0.15f, w * 0.9f, intArrayOf(0xFF16305E.toInt(), 0xFF081631.toInt(), 0xFF040A18.toInt()), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, w, h, p); p.shader = null
            p.color = 0x99FFFFFF.toInt()
            for (s in stars) c.drawCircle(s[0] * w, s[1] * h, s[2], p)
            // crescent
            p.color = Gold.LIGHT
            val cx = w * 0.1f; val cy = h * 0.34f; val r = h * 0.045f
            val moon = Path().apply { addCircle(cx, cy, r, Path.Direction.CW) }
            val cut = Path().apply { addCircle(cx + r * 0.45f, cy - r * 0.25f, r * 0.9f, Path.Direction.CW) }
            moon.op(cut, Path.Op.DIFFERENCE); c.drawPath(moon, p)
        }
        // mosque at the bottom-left (in RTL the far side from the text)
        val base = h
        val s = if (full) h * 0.42f else h * 0.95f
        val x0 = if (full) w * 0.04f else w * 0.02f
        p.shader = LinearGradient(0f, base - s, 0f, base, 0xFF13284F.toInt(), 0xFF07102A.toInt(), Shader.TileMode.CLAMP)
        if (full) p.alpha = 150
        val m = Path()
        val bw = s * 1.25f
        m.addRect(x0 + s * 0.2f, base - s * 0.42f, x0 + s * 0.2f + bw, base, Path.Direction.CW)
        m.addArc(RectF(x0 + s * 0.35f, base - s * 0.85f, x0 + s * 0.35f + bw * 0.75f, base - s * 0.05f), 180f, 180f)
        m.addRect(x0 + s * 0.35f, base - s * 0.46f, x0 + s * 0.35f + bw * 0.75f, base - s * 0.4f, Path.Direction.CW)
        val mw = s * 0.07f
        for (mx in floatArrayOf(x0 + s * 0.08f, x0 + s * 0.2f + bw + s * 0.05f)) {
            m.addRect(mx, base - s * 0.95f, mx + mw, base, Path.Direction.CW)
            m.moveTo(mx, base - s * 0.95f); m.lineTo(mx + mw / 2, base - s * 1.1f); m.lineTo(mx + mw, base - s * 0.95f); m.close()
        }
        c.drawPath(m, p); p.shader = null; p.alpha = 255
        // lit windows
        p.color = if (full) 0x66FFCF7A else 0xCCFFCF7A.toInt()
        val ww = s * 0.05f
        for (k in 0 until 5) {
            val wx = x0 + s * 0.42f + k * s * 0.2f
            c.drawRoundRect(RectF(wx, base - s * 0.3f, wx + ww, base - s * 0.14f), ww / 2, ww / 2, p)
        }
    }

    override fun setAlpha(alpha: Int) { p.alpha = alpha }
    override fun setColorFilter(cf: ColorFilter?) { p.colorFilter = cf }
    @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/** "Prayer times": next prayer with countdown, the six times of today, a rotating dua. */
class PrayerActivity : Activity() {
    private val main = Handler(Looper.getMainLooper())
    private lateinit var nowTime: TextView
    private lateinit var nextName: TextView
    private lateinit var countdown: TextView
    private lateinit var dateG: TextView
    private lateinit var dateH: TextView
    private lateinit var duaText: TextView
    private lateinit var duaSrc: TextView
    private lateinit var duaMeaning: TextView
    private lateinit var nextIcon: ImageView
    private lateinit var adhanState: TextView
    private val cards = ArrayList<Triple<LinearLayout, ImageView, TextView>>()
    private val cardNames = ArrayList<TextView>()
    private var place: Place? = null
    private var times = LongArray(6)
    private var nextAt = 0L
    private var duaIndex = (Math.random() * Prayer.DUAS.size).toInt()
    private var builtVersion = -1

    private fun dp(v: Float) = Ui.dp(this, v)

    /** Adds a line centred in its column (TextViews would otherwise fill the width and stick to one side). */
    private fun LinearLayout.line(v: View, top: Float = 0f): View {
        if (v is TextView) v.gravity = Gravity.CENTER
        addView(v, LinearLayout.LayoutParams(-2, -2).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(top) })
        return v
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.init(this)
        build()
    }

    private fun icon(res: Int, color: Int, size: Float): ImageView = ImageView(this).apply {
        setImageResource(res); setColorFilter(color)
        layoutParams = LinearLayout.LayoutParams(dp(size), dp(size))
    }

    /** Icon + text side by side, centred. */
    private fun iconLine(res: Int, color: Int, size: Float, tv: TextView, gap: Float = 8f): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
            addView(tv)
            addView(icon(res, color, size).apply { (layoutParams as LinearLayout.LayoutParams).marginStart = dp(gap) })
        }

    private fun build() {
        builtVersion = Prefs.version
        cards.clear(); cardNames.clear()
        val root = FrameLayout(this)
        Ui.direction(root)
        // night sky with the lit mosque (Kawa's picture)
        root.background = getDrawable(R.drawable.prayer_bg)
        place = Prayer.place()

        // buttons at the top corner: settings · refresh · back
        val btns = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; layoutDirection = View.LAYOUT_DIRECTION_LTR }
        val settingsBtn = roundButton(R.drawable.ic_settings) {
            startActivity(Intent(this, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_MODE, SettingsActivity.MODE_PRAYER))
        }
        btns.addView(settingsBtn)
        btns.addView(roundButton(R.drawable.ic_refresh) { refresh() })
        btns.addView(roundButton(R.drawable.ic_back) { finish() })
        root.addView(btns, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.LEFT).apply { setMargins(dp(26f), dp(18f), 0, 0) })
        // the launcher's logo at the top right, as on the home screen
        root.addView(ImageView(this).apply { setImageDrawable(Ui.logo(this@PrayerActivity)); scaleType = ImageView.ScaleType.FIT_CENTER },
            FrameLayout.LayoutParams(dp(60f), dp(60f), Gravity.TOP or Gravity.RIGHT).apply { setMargins(0, dp(12f), dp(26f), 0) })

        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        // dome outline, title (first word gold), city with a gold pin
        col.line(ImageView(this).apply { setImageResource(R.drawable.ic_dome) })
        val a1 = T.s("prayer_title_a"); val a2 = T.s("prayer_title_b")
        col.line(Ui.text(this, "", 30f, bold = true).apply {
            includeFontPadding = false
            text = android.text.SpannableString("$a1 $a2").also { it.setSpan(android.text.style.ForegroundColorSpan(0xFFF2C94C.toInt()), 0, a1.length, 0) }
        }, 2f)
        val cityText = place?.let { it.name + " - " + it.country.substringAfterLast(", ").trim() } ?: T.s("city_choose")
        col.line(iconLine(R.drawable.ic_place, 0xFFF2C94C.toInt(), 18f, Ui.text(this, cityText, 15f).apply { maxLines = 1 }, 6f), 4f)

        // main card: next prayer (right) | local time (left)
        val mainCard = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xCC16306A.toInt(), 0xCC0C1A44.toInt())).apply {
                cornerRadius = dp(28f).toFloat(); setStroke(dp(1.5f), 0x8099B4FF.toInt())
            }
            setPadding(dp(10f), dp(12f), dp(10f), dp(12f))
        }
        val nextCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER }
        nextCol.line(Ui.text(this, T.s("p_next"), 14f, bold = true))
        nextName = Ui.text(this, "", 32f, bold = true).apply { includeFontPadding = false }
        nextIcon = icon(R.drawable.ic_moon, 0xFFCFE0FF.toInt(), 30f)
        nextCol.line(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
            addView(nextName); addView(nextIcon.apply { (layoutParams as LinearLayout.LayoutParams).marginStart = dp(12f) })
        }, 2f)
        countdown = Ui.text(this, "", 22f, bold = true).apply { textDirection = View.TEXT_DIRECTION_LTR }
        val pill = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xFFF5C542.toInt(), 0xFFC9930F.toInt())).apply {
                cornerRadius = dp(20f).toFloat(); setStroke(dp(1f), 0x66FFFFFF)
            }
            setPadding(dp(28f), dp(3f), dp(28f), dp(4f))
            addView(icon(R.drawable.ic_timer, Color.WHITE, 20f).apply { (layoutParams as LinearLayout.LayoutParams).marginEnd = dp(10f) })
            addView(countdown)
        }
        nextCol.addView(pill, LinearLayout.LayoutParams(dp(210f), -2).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(6f) })
        adhanState = Ui.text(this, "", 12f, color = 0xE6FFFFFF.toInt())
        nextCol.line(iconLine(R.drawable.ic_volume, 0xE6FFFFFF.toInt(), 14f, adhanState, 6f), 6f)

        val nowCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER }
        nowCol.line(iconLine(R.drawable.ic_timer, Color.WHITE, 16f, Ui.text(this, T.s("p_local"), 14f, bold = true), 6f))
        nowTime = Ui.text(this, "", 46f, bold = true).apply { includeFontPadding = false; textDirection = View.TEXT_DIRECTION_LTR }
        nowCol.line(nowTime, 2f)
        dateG = Ui.text(this, "", 13f)
        dateH = Ui.text(this, "", 13f)
        nowCol.line(iconLine(R.drawable.ic_calendar, 0xE6FFFFFF.toInt(), 15f, dateG), 4f)
        nowCol.line(iconLine(R.drawable.ic_calendar, 0xE6FFFFFF.toInt(), 15f, dateH), 4f)

        mainCard.addView(nextCol, LinearLayout.LayoutParams(0, -2, 1f))
        mainCard.addView(View(this).apply { setBackgroundColor(0x4099B4FF) }, LinearLayout.LayoutParams(dp(1f), dp(120f)))
        mainCard.addView(nowCol, LinearLayout.LayoutParams(0, -2, 1f))
        col.addView(mainCard, LinearLayout.LayoutParams(dp(560f), -2).apply { topMargin = dp(10f); bottomMargin = dp(18f) })

        // the six times, right to left: Fajr on the right, Isha on the left
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; layoutDirection = View.LAYOUT_DIRECTION_RTL
            clipChildren = false; clipToPadding = false; setPadding(0, dp(4f), 0, dp(4f))
        }
        for (i in 0..5) {
            val c = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER }
            val ic = icon(if (i == 0 || i == 5) R.drawable.ic_moon else R.drawable.ic_sun, 0xFFF2C94C.toInt(), 22f)
            c.line(ic)
            val name = Ui.text(this, T.s(Prayer.NAMES[i]), 15f, bold = true)
            c.line(name, 2f)
            val t = Ui.text(this, "--:--", 30f, bold = true).apply { includeFontPadding = false; textDirection = View.TEXT_DIRECTION_LTR }
            c.line(t, 2f)
            row.addView(c, LinearLayout.LayoutParams(0, dp(100f), 1f).apply { marginStart = dp(6f); marginEnd = dp(6f) })
            cards += Triple(c, ic, t); cardNames += name
        }
        col.addView(row, LinearLayout.LayoutParams(-1, -2).apply { marginStart = dp(40f); marginEnd = dp(40f) })
        root.addView(col, FrameLayout.LayoutParams(-1, -2, Gravity.TOP).apply { topMargin = dp(12f) })

        // dua strip: gold frame with pointed ends and a star ornament on each side
        val dua = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            background = DuaFrame(dp(1.8f).toFloat())
            setPadding(dp(90f), dp(6f), dp(90f), dp(8f))
            visibility = if (Prefs.int("pDuaOn", 0) == 0) View.VISIBLE else View.GONE
        }
        duaSrc = Ui.text(this, "", 11f, color = 0xFFF2C94C.toInt())
        duaText = Ui.text(this, "", 21f, bold = true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        duaMeaning = Ui.text(this, "", 12f, color = 0xE6FFFFFF.toInt()).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        dua.line(duaSrc); dua.line(duaText); dua.line(duaMeaning)
        root.addView(dua, FrameLayout.LayoutParams(-1, dp(84f), Gravity.BOTTOM).apply { setMargins(dp(70f), 0, dp(70f), dp(14f)) })

        setContentView(root)
        Ui.hideSystemUi(root)
        settingsBtn.requestFocus()
        if (place == null) CityPicker.show(this, T.s("city_choose"), Gold.GOLD) { p -> Prayer.setPlace(p); Adhan.schedule(this); build() }
        refresh()
        showDua()
    }

    /** Gold outline with pointed left/right ends and an 8-point star ornament at each end. */
    private class DuaFrame(private val stroke: Float) : Drawable() {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        override fun draw(c: Canvas) {
            val b = bounds; val w = b.width().toFloat(); val h = b.height().toFloat()
            val tip = h * 0.45f; val r = h * 0.18f
            val path = Path().apply {
                moveTo(tip, 0f); lineTo(w - tip, 0f); lineTo(w, h / 2); lineTo(w - tip, h); lineTo(tip, h); lineTo(0f, h / 2); close()
            }
            p.style = Paint.Style.FILL; p.color = 0xE60A1740.toInt(); c.drawPath(path, p)
            p.style = Paint.Style.STROKE; p.strokeWidth = stroke; p.color = 0xFFF2C94C.toInt()
            p.setShadowLayer(stroke * 4, 0f, 0f, 0xAAF2C94C.toInt())
            c.drawPath(path, p); p.clearShadowLayer()
            for (cx in floatArrayOf(tip + r * 1.2f, w - tip - r * 1.2f)) {
                val cy = h / 2
                val star = Path()
                for (k in 0 until 16) {
                    val ang = Math.PI * k / 8 - Math.PI / 2
                    val rr = if (k % 2 == 0) r else r * 0.55f
                    val x = cx + (rr * Math.cos(ang)).toFloat(); val y = cy + (rr * Math.sin(ang)).toFloat()
                    if (k == 0) star.moveTo(x, y) else star.lineTo(x, y)
                }
                star.close()
                c.drawPath(star, p)
                c.drawCircle(cx, cy, r * 0.3f, p)
            }
        }
        override fun setAlpha(alpha: Int) {}
        override fun setColorFilter(cf: ColorFilter?) {}
        @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    private fun roundButton(res: Int, onClick: () -> Unit): FrameLayout = FrameLayout(this).apply {
        isFocusable = true; isClickable = true
        fun bg(f: Boolean) = GradientDrawable().apply {
            shape = GradientDrawable.OVAL; setColor(if (f) 0x40F2C94C else 0x1AFFFFFF); setStroke(dp(if (f) 2.5f else 1.2f), if (f) 0xFFF2C94C.toInt() else 0x66FFFFFF)
        }
        background = bg(false)
        addView(ImageView(this@PrayerActivity).apply { setImageResource(res); setColorFilter(Color.WHITE) },
            FrameLayout.LayoutParams(dp(22f), dp(22f), Gravity.CENTER))
        setOnFocusChangeListener { v, has -> v.background = bg(has) }
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(dp(46f), dp(46f)).apply { marginEnd = dp(12f) }
    }

    private fun refresh() {
        val p = place ?: return
        val tz = TimeZone.getTimeZone(p.tz)
        times = Prayer.times(Calendar.getInstance(tz), p)
        val (idx, at) = Prayer.next(p)
        nextAt = at
        nextName.text = T.s(Prayer.NAMES[idx])
        nextIcon.setImageResource(if (idx == 0 || idx == 5) R.drawable.ic_moon else R.drawable.ic_sun)
        adhanState.text = T.s("pa_auto") + " : " + T.s(if (Adhan.auto) "v_running" else "v_stopped")
        // current time slot: the last time that has already begun (before Fajr: still Isha)
        val now0 = System.currentTimeMillis()
        val current = (5 downTo 0).firstOrNull { times[it] <= now0 } ?: 5
        cards.forEachIndexed { i, (c, ic, t) ->
            t.text = Gold.clock(times[i], tz)
            val on = i == current
            // current prayer: a whole yellow card with a clean, unbroken edge (no scaling, so nothing gets cut)
            c.background = if (on) GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xFFFFD54A.toInt(), 0xFFF2B705.toInt())).apply {
                cornerRadius = dp(20f).toFloat(); setStroke(dp(2.5f), 0xFFFFF3C4.toInt())
            } else GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xCC16306A.toInt(), 0xCC0B1A46.toInt())).apply {
                cornerRadius = dp(20f).toFloat(); setStroke(dp(1.2f), 0x7099B4FF)
            }
            ic.setColorFilter(if (on) Color.WHITE else 0xFFF2C94C.toInt())
            c.scaleX = 1f; c.scaleY = 1f
        }
        val now = System.currentTimeMillis()
        val g = when (Prefs.lang) { "ar" -> "EEEE, d MMMM yyyy"; "de" -> "EEEE, d. MMMM yyyy"; else -> "EEEE, d MMMM yyyy" }
        // Arabic month names as in "5 ديسمبر" (Latin digits)
        val loc = if (Prefs.lang == "ar") Locale.forLanguageTag("ar-EG-u-nu-latn") else T.locale()
        dateG.text = SimpleDateFormat(g, loc).apply { timeZone = tz }.format(Date(now))
        dateH.text = Gold.hijri(now) + if (Prefs.lang == "ar") " هـ" else " AH"
        tick()
    }

    private val ticker = object : Runnable {
        override fun run() { tick(); main.postDelayed(this, 1000L - System.currentTimeMillis() % 1000L) }
    }

    private fun tick() {
        val p = place ?: return
        nowTime.text = Gold.clock(System.currentTimeMillis(), TimeZone.getTimeZone(p.tz))
        if (System.currentTimeMillis() >= nextAt) { refresh(); return }
        countdown.text = Gold.countdown(nextAt)
    }

    private val duaRotate = object : Runnable {
        override fun run() { duaIndex++; showDua() }
    }

    private fun showDua() {
        main.removeCallbacks(duaRotate)
        val d = Prayer.DUAS[duaIndex.mod(Prayer.DUAS.size)]
        duaText.text = d.text
        duaSrc.text = d.source
        duaMeaning.text = android.text.SpannableString(T.s("p_meaning") + " " + d.meaning).also {
            it.setSpan(android.text.style.ForegroundColorSpan(0xFFF2C94C.toInt()), 0, T.s("p_meaning").length, 0)
        }
        val sec = intArrayOf(30, 60, 120, 300)[Prefs.int("pDuaEvery", 1).coerceIn(0, 3)]
        main.postDelayed(duaRotate, sec * 1000L)
    }

    override fun onResume() {
        super.onResume()
        if (Prefs.version != builtVersion) build()
        main.post(ticker)
    }

    override fun onPause() {
        super.onPause()
        main.removeCallbacks(ticker)
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        super.onDestroy()
    }
}
