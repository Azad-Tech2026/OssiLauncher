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
    private val cards = ArrayList<Triple<LinearLayout, TextView, TextView>>()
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

    private fun build() {
        builtVersion = Prefs.version
        cards.clear()
        val root = FrameLayout(this)
        Ui.direction(root)
        root.background = MosqueDrawable(true)

        // top row: logo · (title + city, centred) · buttons (settings, refresh, back)
        val top = FrameLayout(this)
        top.addView(ImageView(this).apply { setImageResource(R.drawable.logo) }, FrameLayout.LayoutParams(dp(54f), dp(54f), Gravity.START or Gravity.CENTER_VERTICAL))
        val btns = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val settingsBtn = roundButton("⚙") {
            startActivity(Intent(this, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_MODE, SettingsActivity.MODE_PRAYER))
        }
        btns.addView(settingsBtn)
        btns.addView(roundButton("⟳") { refresh() })
        btns.addView(roundButton(if (Prefs.rtl) "→" else "←") { finish() })
        top.addView(btns, FrameLayout.LayoutParams(-2, -2, Gravity.END or Gravity.CENTER_VERTICAL))
        val head = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        head.line(Ui.text(this, "", 28f, bold = true).apply {
            text = android.text.SpannableString(T.s("prayer_title_a") + " " + T.s("prayer_title_b")).also {
                it.setSpan(android.text.style.ForegroundColorSpan(Gold.LIGHT), T.s("prayer_title_a").length + 1, it.length, 0)
            }
        })
        place = Prayer.place()
        head.line(Ui.text(this, "📍 " + (place?.label ?: T.s("city_choose")), 13f, color = 0xE6FFFFFF.toInt()).apply { maxLines = 1 })
        top.addView(head, FrameLayout.LayoutParams(dp(520f), -2, Gravity.CENTER))
        root.addView(top, FrameLayout.LayoutParams(-1, -2, Gravity.TOP).apply { setMargins(dp(30f), dp(14f), dp(30f), 0) })

        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }

        // main card: next prayer | now
        val mainCard = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply { cornerRadius = dp(26f).toFloat(); setColor(0xCC0C1A3A.toInt()); setStroke(dp(1f), 0x33FFFFFF) }
            setPadding(dp(10f), dp(14f), dp(10f), dp(14f))
        }
        val nextCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER }
        nextCol.line(Ui.text(this, T.s("p_next"), 14f, bold = true, color = Gold.SKY))
        nextName = Ui.text(this, "", 32f, bold = true)
        nextCol.line(nextName)
        countdown = Ui.text(this, "", 22f, bold = true).apply {
            background = Gold.pill(dp(16f).toFloat()); setPadding(dp(26f), dp(2f), dp(26f), dp(4f))
            textDirection = View.TEXT_DIRECTION_LTR
        }
        nextCol.line(countdown, 6f)
        val nowCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER }
        nowCol.line(Ui.text(this, "🕓 " + T.s("p_now"), 12f, color = 0xD9FFFFFF.toInt()))
        nowTime = Ui.text(this, "", 42f, bold = true).apply { includeFontPadding = false; textDirection = View.TEXT_DIRECTION_LTR }
        nowCol.line(nowTime)
        dateG = Ui.text(this, "", 12.5f, color = 0xE6FFFFFF.toInt()); nowCol.line(dateG, 2f)
        dateH = Ui.text(this, "", 12.5f, color = 0xE6FFFFFF.toInt()); nowCol.line(dateH)
        mainCard.addView(nextCol, LinearLayout.LayoutParams(0, -2, 1f))
        mainCard.addView(View(this).apply { setBackgroundColor(0x33FFFFFF) }, LinearLayout.LayoutParams(dp(1f), dp(90f)))
        mainCard.addView(nowCol, LinearLayout.LayoutParams(0, -2, 1f))
        col.addView(mainCard, LinearLayout.LayoutParams(dp(560f), -2).apply { bottomMargin = dp(18f) })

        // the six times
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val icons = listOf("☾", "☀", "☀", "☀", "☀", "☾")
        for (i in 0..5) {
            val c = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
                setPadding(0, dp(10f), 0, dp(10f))
            }
            val ic = Ui.text(this, icons[i], 18f, color = Gold.LIGHT)
            c.line(ic)
            c.line(Ui.text(this, T.s(Prayer.NAMES[i]), 15f, bold = true))
            val t = Ui.text(this, "--:--", 28f, bold = true).apply { textDirection = View.TEXT_DIRECTION_LTR }
            c.line(t)
            row.addView(c, LinearLayout.LayoutParams(0, dp(108f), 1f).apply { marginStart = dp(5f); marginEnd = dp(5f) })
            cards += Triple(c, ic, t)
        }
        col.addView(row, LinearLayout.LayoutParams(-1, -2).apply { marginStart = dp(30f); marginEnd = dp(30f) })
        root.addView(col, FrameLayout.LayoutParams(-1, -2, Gravity.TOP).apply { topMargin = dp(84f) })

        // dua strip
        val dua = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            background = GradientDrawable().apply { cornerRadius = dp(40f).toFloat(); setColor(0xE60A1630.toInt()); setStroke(dp(1.5f), Gold.GOLD) }
            setPadding(dp(30f), dp(8f), dp(30f), dp(10f))
            visibility = if (Prefs.int("pDuaOn", 0) == 0) View.VISIBLE else View.GONE
        }
        duaSrc = Ui.text(this, "", 10f, color = Gold.GOLD)
        duaText = Ui.text(this, "", 19f, bold = true).apply { maxLines = 2 }
        dua.line(duaSrc); dua.line(duaText)
        root.addView(dua, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { setMargins(dp(40f), 0, dp(40f), dp(18f)) })

        setContentView(root)
        Ui.hideSystemUi(root)
        settingsBtn.requestFocus()
        if (place == null) CityPicker.show(this, T.s("city_choose"), Gold.GOLD) { p -> Prayer.setPlace(p); Adhan.schedule(this); build() }
        refresh()
        showDua()
    }

    private fun roundButton(sym: String, onClick: () -> Unit): TextView = Ui.text(this, sym, 18f, bold = true).apply {
        gravity = Gravity.CENTER; isFocusable = true; isClickable = true
        fun bg(f: Boolean) = GradientDrawable().apply {
            shape = GradientDrawable.OVAL; setColor(if (f) 0x33D6B26A else 0x14FFFFFF); setStroke(dp(if (f) 2.5f else 1f), if (f) Gold.LIGHT else 0x44FFFFFF)
        }
        background = bg(false)
        setOnFocusChangeListener { v, has -> v.background = bg(has) }
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(dp(42f), dp(42f)).apply { marginStart = dp(10f) }
    }

    private fun refresh() {
        val p = place ?: return
        val tz = TimeZone.getTimeZone(p.tz)
        times = Prayer.times(Calendar.getInstance(tz), p)
        val (idx, at) = Prayer.next(p)
        nextAt = at
        nextName.text = (if (idx == 0 || idx == 5) "☾ " else "☀ ") + T.s(Prayer.NAMES[idx])
        // current time slot: the last time that has already begun (before Fajr: still Isha)
        val now0 = System.currentTimeMillis()
        val current = (5 downTo 0).firstOrNull { times[it] <= now0 } ?: 5
        cards.forEachIndexed { i, (c, ic, t) ->
            t.text = Gold.clock(times[i], tz)
            val on = i == current
            c.background = if (on) GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xFFD4AD62.toInt(), Gold.DARK)).apply {
                cornerRadius = dp(16f).toFloat(); setStroke(dp(2f), Gold.LIGHT)
            } else GradientDrawable().apply { cornerRadius = dp(16f).toFloat(); setColor(0xD90D1D40.toInt()); setStroke(dp(1f), 0x2EFFFFFF) }
            ic.setTextColor(if (on) Color.WHITE else Gold.LIGHT)
            c.scaleX = if (on) 1.05f else 1f; c.scaleY = c.scaleX
        }
        val now = System.currentTimeMillis()
        val g = when (Prefs.lang) { "ar" -> "EEEE، d MMMM yyyy"; "de" -> "EEEE, d. MMMM yyyy"; else -> "EEEE, d MMMM yyyy" }
        dateG.text = SimpleDateFormat(g, T.locale()).apply { timeZone = tz }.format(Date(now))
        dateH.text = Gold.hijri(now)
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
        duaSrc.text = "— " + d.source + " —"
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
