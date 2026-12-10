package com.ossi.launcher

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.Window
import android.view.animation.LinearInterpolator
import android.widget.AdapterView
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.TextView
import java.util.Locale

/** Colours of the radio (neon: cyan / purple / pink; the Quran: green and gold). */
object RC {
    const val CYAN = 0xFF22D3EE.toInt()
    const val PURPLE = 0xFFA83CFF.toInt()
    const val PINK = 0xFFD946EF.toInt()
    const val HOT = 0xFFFF4D94.toInt()
    const val GOLD = 0xFFF2C94C.toInt()
    const val GOLD2 = 0xFFE0A83A.toInt()
    const val CREAM = 0xFFE8D9A8.toInt()
    const val GREY = 0xFF9FB0D4.toInt()
    const val WAIT = 0xFFFFD23F.toInt()
    const val ERR = 0xFFFF6B8A.toInt()
    const val PANEL = 0xD90B1026.toInt()
    const val CARD = 0xFF151B30.toInt()
    const val GREEN = 0xFF1F5A45.toInt()
    const val GREEN_D = 0xFF0D2C22.toInt()

    fun time(ms: Int): String {
        val s = (ms / 1000).coerceAtLeast(0)
        return if (s >= 3600) String.format(Locale.US, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
        else String.format(Locale.US, "%d:%02d", s / 60, s % 60)
    }

    /** "Iraq | Kurdistan · MP3 · 128k" */
    fun meta(s: Station, long: Boolean = false): String = when {
        s.isSurah -> s.reciter!!.name + " · " + s.reciter.style
        s.isQuran -> RadioData.quranSub(s)
        else -> listOf(Radio.ccLabel(s.cc), s.codec, if (s.br > 0) (if (long) "${s.br} kbps" else "${s.br}k") else "")
            .filter { it.isNotBlank() }.joinToString(" · ")
    }

    fun letter(s: Station): String = if (s.id == "q-sa" && Prefs.lang == "ar") "ق" else s.name.trim().take(1)
}

/** Spinning record (turns while the radio plays). */
class DiscView(ctx: Context, private val emoji: Boolean = true) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private var anim: ObjectAnimator? = null

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val r = minOf(w, h) / 2f; val cx = w / 2f; val cy = h / 2f
        if (r <= 0f) return
        p.style = Paint.Style.FILL
        p.shader = RadialGradient(cx, cy, r, intArrayOf(0xFF20203A.toInt(), 0xFF0B0B16.toInt(), 0xFF050509.toInt()), floatArrayOf(0f, 0.72f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, r, p)
        p.shader = null
        // grooves
        p.style = Paint.Style.STROKE; p.strokeWidth = maxOf(1f, r / 110f); p.color = 0x16FFFFFF
        var rr = r * 0.40f
        while (rr < r * 0.95f) { c.drawCircle(cx, cy, rr, p); rr += r * 0.032f }
        // light on the vinyl
        p.style = Paint.Style.FILL
        p.shader = SweepGradient(cx, cy, intArrayOf(0x00FFFFFF, 0x24FFFFFF, 0x00FFFFFF, 0x00FFFFFF, 0x24FFFFFF, 0x00FFFFFF),
            floatArrayOf(0f, 0.1f, 0.22f, 0.5f, 0.6f, 0.72f))
        c.drawCircle(cx, cy, r * 0.96f, p)
        p.shader = null
        // thin neon rim
        p.style = Paint.Style.STROKE; p.strokeWidth = r * 0.022f; p.color = 0x8C22D3EE.toInt()
        c.drawCircle(cx, cy, r - p.strokeWidth / 2f, p)
        // label
        p.style = Paint.Style.FILL
        val lr = r * 0.34f
        p.shader = LinearGradient(cx - lr, cy - lr, cx + lr, cy + lr, intArrayOf(RC.CYAN, RC.PURPLE, RC.PINK), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, lr, p)
        p.shader = null
        if (emoji) {
            tp.textSize = r * 0.3f
            c.drawText("🎶", cx, cy + tp.textSize * 0.36f, tp)
        } else { p.color = 0xFF0B0B18.toInt(); c.drawCircle(cx, cy, r * 0.05f, p) }
    }

    fun spin(on: Boolean) {
        if (on) {
            if (anim?.isRunning == true) return
            setLayerType(LAYER_TYPE_HARDWARE, null)
            anim = ObjectAnimator.ofFloat(this, View.ROTATION, rotation % 360f, rotation % 360f + 360f).apply {
                duration = 7000; repeatCount = ValueAnimator.INFINITE; interpolator = LinearInterpolator(); start()
            }
        } else {
            anim?.cancel(); anim = null
            setLayerType(LAYER_TYPE_NONE, null)
        }
    }

    override fun onDetachedFromWindow() { anim?.cancel(); anim = null; super.onDetachedFromWindow() }
}

/** Gold eight-pointed star with the open book: the Quran's picture (no music picture). */
class QuranEmblem(ctx: Context) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val book = ctx.getDrawable(R.drawable.ic_quran)?.mutate()?.apply { setTint(RC.GOLD) }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val r = minOf(w, h) / 2f; val cx = w / 2f; val cy = h / 2f
        if (r <= 0f) return
        p.style = Paint.Style.FILL
        p.shader = RadialGradient(cx, cy, r, intArrayOf(RC.GREEN, RC.GREEN_D), floatArrayOf(0f, 0.75f), Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, r, p)
        p.shader = null
        p.style = Paint.Style.STROKE
        p.strokeWidth = r * 0.03f; p.color = 0x8CF2C94C.toInt()
        c.drawCircle(cx, cy, r - p.strokeWidth / 2f, p)
        // the star: two squares, one turned by 45°
        p.strokeWidth = r * 0.045f; p.color = 0xE6F2C94C.toInt()
        val s = r * 0.58f
        c.drawRect(cx - s, cy - s, cx + s, cy + s, p)
        c.save(); c.rotate(45f, cx, cy); c.drawRect(cx - s, cy - s, cx + s, cy + s, p); c.restore()
        // inner circle with the book
        val ir = r * 0.44f
        p.style = Paint.Style.FILL; p.color = 0xFF0B2219.toInt()
        c.drawCircle(cx, cy, ir, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = r * 0.025f; p.color = RC.GOLD
        c.drawCircle(cx, cy, ir, p)
        book?.let {
            val b = (ir * 0.62f).toInt()
            it.setBounds((cx - b).toInt(), (cy - b).toInt(), (cx + b).toInt(), (cy + b).toInt())
            it.draw(c)
        }
    }
}

/** Faint star for the Quran card's background. */
class StarMark(ctx: Context) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    override fun onDraw(c: Canvas) {
        val r = minOf(width, height) / 2f; val cx = width / 2f; val cy = height / 2f
        if (r <= 0f) return
        p.strokeWidth = r * 0.05f; p.color = RC.GOLD
        val s = r * 0.62f
        c.drawRect(cx - s, cy - s, cx + s, cy + s, p)
        c.save(); c.rotate(45f, cx, cy); c.drawRect(cx - s, cy - s, cx + s, cy + s, p); c.restore()
        c.drawCircle(cx, cy, r * 0.42f, p)
    }
}

/** Little equaliser bars (move while the radio plays). */
class EqView(ctx: Context, private val bars: Int = 10) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    var playing = false
        set(v) { if (field != v) { field = v; invalidate() } }
    var gold = false
        set(v) { if (field != v) { field = v; p.shader = null; invalidate() } }

    override fun onDraw(c: Canvas) {
        val h = height.toFloat(); val w = width.toFloat()
        if (h <= 0f || w <= 0f) return
        if (p.shader == null) p.shader = LinearGradient(0f, 0f, 0f, h,
            if (gold) intArrayOf(RC.GOLD, RC.GOLD2) else intArrayOf(RC.PINK, RC.CYAN), null, Shader.TileMode.CLAMP)
        val bw = w / (bars * 2 - 1)
        val t = System.currentTimeMillis() / 1000.0
        for (i in 0 until bars) {
            val k = if (playing) 0.22f + 0.78f * Math.abs(Math.sin(t * (2.1 + i * 0.37) + i * 1.3)).toFloat() else 0.18f + (i % 3) * 0.06f
            val bh = h * k
            rect.set(i * bw * 2, h - bh, i * bw * 2 + bw, h)
            c.drawRoundRect(rect, bw / 2, bw / 2, p)
        }
        if (playing && isShown) postInvalidateDelayed(70)
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { p.shader = null; super.onSizeChanged(w, h, ow, oh) }
}

/** Thin progress line (surah), filled from the right in Arabic. */
class ProgressLine(ctx: Context) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    var value = 0f
        set(v) { val n = v.coerceIn(0f, 1f); if (n != field) { field = n; invalidate() } }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        p.shader = null; p.color = 0x26FFFFFF
        rect.set(0f, 0f, w, h); c.drawRoundRect(rect, h / 2, h / 2, p)
        if (value <= 0f) return
        val fw = w * value
        if (Prefs.rtl) rect.set(w - fw, 0f, w, h) else rect.set(0f, 0f, fw, h)
        p.shader = LinearGradient(rect.left, 0f, rect.right, 0f, RC.GOLD, RC.GOLD2, Shader.TileMode.CLAMP)
        c.drawRoundRect(rect, h / 2, h / 2, p)
    }
}

/** Round station picture: the logo if there is one, else coloured initials; Quran items: gold letter on green. */
class Avatar(ctx: Context, sizeDp: Float) : FrameLayout(ctx) {
    private val size = Ui.dp(ctx, sizeDp)
    private val label = Ui.text(ctx, "", sizeDp * 0.3f, bold = true, scaled = false).apply { gravity = Gravity.CENTER }
    private val img = ImageView(ctx).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
    private var url: String? = null

    init {
        addView(label, LayoutParams(-1, -1))
        addView(img, LayoutParams(-1, -1))
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, o: Outline) { o.setOval(0, 0, view.width, view.height) }
        }
        clipToOutline = true
    }

    fun bindStation(s: Station) {
        if (s.isQuran) { bindLetter(RC.letter(s), true); return }
        background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(RadioData.colorOf(s)) }
        label.text = RadioData.initials(s.name); label.setTextColor(Color.WHITE)
        label.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, size * 0.3f)
        val u = s.logo
        url = u
        img.setImageDrawable(null)
        if (u != null) Net.bitmap(context, u, "rlogo_" + u.hashCode()) { b -> if (b != null && url == u) img.setImageBitmap(b) }
    }

    fun bindLetter(t: String, quran: Boolean) {
        url = null
        img.setImageDrawable(null)
        background = if (quran) GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            gradientType = GradientDrawable.RADIAL_GRADIENT; gradientRadius = size / 2f
            colors = intArrayOf(RC.GREEN, RC.GREEN_D)
            setStroke(Ui.dp(context, 2f), RC.GOLD)
        } else GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xFF2A3352.toInt()) }
        label.text = t
        label.setTextColor(if (quran) RC.GOLD else Color.WHITE)
        label.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, size * (if (t.length > 2) 0.3f else 0.4f))
    }
}

/**
 * One row of a station / reciter / surah list:  number · picture · name and second line · heart or dot.
 * Rows live in a ListView, so styling happens through [style] (selected row = focus frame).
 */
class RowHolder(private val ctx: Context, compact: Boolean) {
    private fun dp(v: Float) = Ui.dp(ctx, v)
    val root = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(12f), 0, dp(12f), 0)
        layoutParams = AbsListLp(-1, dp(if (compact) 50f else 58f))
    }
    val no: TextView = Ui.text(ctx, "", 13f, color = 0x99FFFFFF.toInt()).apply { gravity = Gravity.CENTER }
    private val dot = View(ctx).apply { background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(RC.HOT) } }
    private val noBox = FrameLayout(ctx)
    val av = Avatar(ctx, if (compact) 34f else 40f)
    val title: TextView = Ui.text(ctx, "", if (compact) 15f else 16f, bold = true).apply {
        maxLines = 1; ellipsize = TextUtils.TruncateAt.END; textAlignment = View.TEXT_ALIGNMENT_VIEW_START
    }
    val sub: TextView = Ui.text(ctx, "", 12f, color = 0x99FFFFFF.toInt()).apply {
        maxLines = 1; ellipsize = TextUtils.TruncateAt.END; textAlignment = View.TEXT_ALIGNMENT_VIEW_START
    }
    val end = ImageView(ctx)
    private val endDot = View(ctx)

    init {
        noBox.addView(no, FrameLayout.LayoutParams(-1, -1))
        noBox.addView(dot, FrameLayout.LayoutParams(dp(10f), dp(10f), Gravity.CENTER))
        root.addView(noBox, LinearLayout.LayoutParams(dp(26f), -1).apply { marginEnd = dp(8f) })
        val a = dp(if (compact) 34f else 40f)
        root.addView(av, LinearLayout.LayoutParams(a, a).apply { marginEnd = dp(12f) })
        val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        col.addView(title, LinearLayout.LayoutParams(-1, -2))
        col.addView(sub, LinearLayout.LayoutParams(-1, -2))
        root.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
        val endBox = FrameLayout(ctx)
        endBox.addView(end, FrameLayout.LayoutParams(dp(20f), dp(20f), Gravity.CENTER))
        endBox.addView(endDot, FrameLayout.LayoutParams(dp(11f), dp(11f), Gravity.CENTER))
        root.addView(endBox, LinearLayout.LayoutParams(dp(26f), -1).apply { marginStart = dp(8f) })
        root.tag = this
    }

    /** the number column (hidden for surahs: their number is in the circle) */
    fun numberSlot(show: Boolean) { noBox.visibility = if (show) View.VISIBLE else View.GONE }

    /**
     * number, or the playing dot in its place (pink; gold for the Quran);
     * at the end the heart (favourite), or for surahs only a gold dot while it plays.
     */
    fun marks(number: String, playing: Boolean, fav: Boolean?, quran: Boolean = false, endDotOnly: Boolean = false) {
        val dotHere = playing && !endDotOnly
        no.text = number
        no.visibility = if (dotHere) View.INVISIBLE else View.VISIBLE
        dot.visibility = if (dotHere) View.VISIBLE else View.GONE
        if (dotHere) (dot.background as? GradientDrawable)?.setColor(if (quran) RC.GOLD else RC.HOT)
        if (fav != null && !endDotOnly) {
            end.visibility = View.VISIBLE
            end.setImageResource(if (fav) R.drawable.ic_heart else R.drawable.ic_heart_line)
            end.imageTintList = ColorStateList.valueOf(if (fav) RC.HOT else 0x80FFFFFF.toInt())
        } else end.visibility = View.GONE
        val endLit = endDotOnly && playing
        endDot.visibility = if (endLit) View.VISIBLE else View.GONE
        if (endLit) endDot.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(RC.GOLD) }
    }

    fun style(focused: Boolean, playing: Boolean, quran: Boolean, moving: Boolean) {
        val ctx = root.context
        root.background = GradientDrawable().apply {
            cornerRadius = Ui.dp(ctx, 14f).toFloat()
            setColor(when {
                moving -> 0x4022D3EE
                focused -> 0x33FFFFFF
                playing && quran -> 0x1FF2C94C
                playing -> 0x29FF4D94
                else -> 0x12FFFFFF
            })
            when {
                moving -> setStroke(Ui.dp(ctx, 2.5f), RC.CYAN)
                focused -> setStroke(Ui.dp(ctx, 2.5f), Color.WHITE)
            }
        }
    }

    private class AbsListLp(w: Int, h: Int) : android.widget.AbsListView.LayoutParams(w, h)
}

/** Remote-friendly ListView: no system selector, the adapter draws the focus frame on the selected row. */
fun radioList(ctx: Context, restyle: () -> Unit): ListView = ListView(ctx).apply {
    divider = ColorDrawable(Color.TRANSPARENT); dividerHeight = Ui.dp(ctx, 7f)
    selector = ColorDrawable(Color.TRANSPARENT)
    isVerticalScrollBarEnabled = false
    itemsCanFocus = false
    isFocusable = true
    cacheColorHint = Color.TRANSPARENT
    overScrollMode = View.OVER_SCROLL_NEVER
    clipToPadding = false
    onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
        override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) = restyle()
        override fun onNothingSelected(p: AdapterView<*>?) = restyle()
    }
    setOnFocusChangeListener { _, _ -> restyle() }
}

/** Round button of the radio screens (settings, reload, back). */
fun radioRoundButton(ctx: Context, icon: Int, label: String, accent: Int, onClick: () -> Unit): FrameLayout {
    fun dp(v: Float) = Ui.dp(ctx, v)
    val b = FrameLayout(ctx).apply { isFocusable = true; isClickable = true; contentDescription = label }
    fun bg(f: Boolean) = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(if (f) 0xFF1F2A4A.toInt() else 0xCC151B30.toInt())
        setStroke(dp(if (f) 2.5f else 1f), if (f) accent else 0x40FFFFFF)
    }
    b.background = bg(false)
    b.addView(ImageView(ctx).apply { setImageResource(icon); imageTintList = ColorStateList.valueOf(Color.WHITE) },
        FrameLayout.LayoutParams(dp(20f), dp(20f), Gravity.CENTER))
    b.setOnFocusChangeListener { v, has ->
        v.background = bg(has)
        v.animate().scaleX(if (has) 1.1f else 1f).scaleY(if (has) 1.1f else 1f).setDuration(110).start()
    }
    b.setOnClickListener { onClick() }
    return b
}

/** Small menu with icons (station options, confirm delete): OK picks, Back closes. */
object OptionsMenu {
    class Item(val icon: Int, val label: String, val tint: Int, val onPick: () -> Unit)

    fun show(act: Activity, title: String, items: List<Item>, accent: Int = RC.CYAN, sub: String? = null) {
        if (act.isFinishing) return
        val d = Dialog(act)
        d.requestWindowFeature(Window.FEATURE_NO_TITLE)
        fun dp(v: Float) = Ui.dp(act, v)
        val card = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply { cornerRadius = dp(24f).toFloat(); setColor(RC.CARD); setStroke(dp(1f), 0x33FFFFFF) }
            setPadding(dp(22f), dp(20f), dp(22f), dp(16f))
        }
        Ui.direction(card)
        card.addView(Ui.text(act, title, 20f, bold = true).apply {
            setPadding(dp(6f), 0, dp(6f), dp(if (sub == null) 14f else 4f)); maxLines = 2; textAlignment = View.TEXT_ALIGNMENT_VIEW_START
        })
        if (sub != null) card.addView(Ui.text(act, sub, 13f, color = 0xAAFFFFFF.toInt()).apply {
            setPadding(dp(6f), 0, dp(6f), dp(14f)); textAlignment = View.TEXT_ALIGNMENT_VIEW_START
        })
        val rows = items.map { it ->
            val row = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(16f), dp(12f), dp(16f), dp(12f))
                isFocusable = true; isClickable = true
            }
            row.addView(ImageView(act).apply { setImageResource(it.icon); imageTintList = ColorStateList.valueOf(it.tint) },
                LinearLayout.LayoutParams(dp(22f), dp(22f)).apply { marginEnd = dp(14f) })
            row.addView(Ui.text(act, it.label, 17f, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
            fun bg(f: Boolean) = GradientDrawable().apply {
                cornerRadius = dp(14f).toFloat()
                setColor(if (f) 0x2EFFFFFF else 0x00000000)
                if (f) setStroke(dp(2f), accent)
            }
            row.background = bg(false)
            row.setOnFocusChangeListener { v, has -> v.background = bg(has) }
            row.setOnClickListener { _ -> d.dismiss(); it.onPick() }
            card.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(4f) })
            row
        }
        d.setContentView(card)
        d.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(dp(440f), ViewGroup.LayoutParams.WRAP_CONTENT)
            setDimAmount(0.6f)
        }
        d.setOnShowListener { rows.firstOrNull()?.requestFocus() }
        d.show()
    }

    /** "Delete X?" with Delete / Cancel. */
    fun confirm(act: Activity, title: String, yes: String, onYes: () -> Unit) {
        show(act, title, listOf(
            Item(R.drawable.ic_trash, yes, RC.ERR, onYes),
            Item(R.drawable.ic_back, T.s("cancel"), 0xCCFFFFFF.toInt()) {},
        ))
    }

    /** Sleep timer of the radio: off / 15 … 180 minutes. */
    fun sleep(act: Activity) {
        val labels = Radio.SLEEP_MIN.map { if (it == 0) T.s("v_off") else T.f("r_min", it) }
        val left = Radio.sleepLeft()
        Chooser.show(act, T.s("r_sleep") + if (left > 0) "  (" + T.f("r_left", left) + ")" else "", labels,
            if (left == 0) 0 else -1) { i ->
            Radio.setSleep(Radio.SLEEP_MIN[i])
            Ui.toast(act, if (i == 0) T.s("r_sleep_off") else T.f("r_sleep_set", Radio.SLEEP_MIN[i]))
        }
    }
}

/**
 * The package + station window (OK held or ☰ on the home card, and the radio settings):
 * packages on one side, their stations on the other.
 *  PLAY: OK on a station plays it and the card keeps that package
 *  FAV:  OK on a station makes it the favourite radio
 *  PKG:  OK on a package (or one of its stations) makes it the card's package
 */
object RadioPicker {
    const val PLAY = 0
    const val FAV = 1
    const val PKG = 2

    fun show(act: Activity, mode: Int, onDone: (() -> Unit)? = null) {
        if (act.isFinishing) return
        Radio.init(act)
        val d = Dialog(act)
        d.requestWindowFeature(Window.FEATURE_NO_TITLE)
        fun dp(v: Float) = Ui.dp(act, v)
        val rtl = Prefs.rtl

        val card = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF181D3A.toInt(), 0xFF0D1127.toInt())).apply {
                cornerRadius = dp(24f).toFloat(); setStroke(dp(1f), 0x7322D3EE)
            }
            setPadding(dp(18f), dp(16f), dp(18f), dp(12f))
        }
        Ui.direction(card)

        // header: title + "open the radio section"
        val head = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(ImageView(act).apply { setImageResource(R.drawable.ic_radio); imageTintList = ColorStateList.valueOf(RC.CYAN) },
            LinearLayout.LayoutParams(dp(26f), dp(26f)).apply { marginEnd = dp(12f) })
        head.addView(Ui.text(act, T.s(when (mode) { FAV -> "rp_title_fav"; PKG -> "rp_title_pkg"; else -> "rp_title" }), 20f, bold = true),
            LinearLayout.LayoutParams(0, -2, 1f))
        val open = Ui.navChip(act, T.s("rp_open"), act.getDrawable(R.drawable.ic_radio)) {
            d.dismiss(); act.startActivity(Intent(act, RadioActivity::class.java))
        }
        if (mode == PLAY) head.addView(open)
        card.addView(head, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12f) })

        val body = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
        // packages
        val pcol = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        pcol.addView(Ui.text(act, T.s("rp_packages"), 11.5f, color = 0x88FFFFFF.toInt()).apply { setPadding(dp(8f), 0, dp(8f), dp(6f)) })
        val pbox = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(2f), 0, dp(2f)) }
        val pscroll = ScrollView(act).apply { isVerticalScrollBarEnabled = false; addView(pbox) }
        pcol.addView(pscroll, LinearLayout.LayoutParams(-1, 0, 1f))
        body.addView(pcol, LinearLayout.LayoutParams(dp(228f), -1))
        // stations
        val scol = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply { cornerRadius = dp(16f).toFloat(); setColor(0x0DFFFFFF) }
            setPadding(dp(8f), dp(8f), dp(8f), 0)
        }
        val shead = Ui.text(act, "", 11.5f, color = 0x88FFFFFF.toInt()).apply { setPadding(dp(8f), 0, dp(8f), dp(6f)) }
        scol.addView(shead)
        val empty = Ui.text(act, T.s("r_empty"), 14f, color = 0x99FFFFFF.toInt()).apply { gravity = Gravity.CENTER; visibility = View.GONE }
        var stations: List<Station> = emptyList()
        lateinit var list: ListView
        fun restyle() {
            for (i in 0 until list.childCount) {
                val v = list.getChildAt(i); val pos = list.firstVisiblePosition + i
                val h = v.tag as? RowHolder ?: continue
                val s = stations.getOrNull(pos) ?: continue
                h.style(list.hasFocus() && pos == list.selectedItemPosition, Radio.cur?.id == s.id, s.isQuran, false)
            }
        }
        list = radioList(act) { restyle() }
        val adapter = object : BaseAdapter() {
            override fun getCount() = stations.size
            override fun getItem(p: Int) = stations[p]
            override fun getItemId(p: Int) = p.toLong()
            override fun getView(pos: Int, cv: View?, parent: ViewGroup?): View {
                val h = cv?.tag as? RowHolder ?: RowHolder(act, true)
                val s = stations[pos]
                h.av.bindStation(s)
                h.title.text = s.name
                h.sub.text = if (s.isQuran) RadioData.quranSub(s) else listOf(s.codec, if (s.br > 0) "${s.br}k" else "").filter { it.isNotBlank() }.joinToString(" · ")
                val playing = Radio.cur?.id == s.id
                h.marks((pos + 1).toString(), playing, if (mode == FAV) (Radio.favStation == s.id) else Radio.isFav(s.id), quran = s.isQuran)
                h.style(list.hasFocus() && pos == list.selectedItemPosition, playing, s.isQuran, false)
                return h.root
            }
        }
        list.adapter = adapter
        val sframe = FrameLayout(act)
        sframe.addView(list, FrameLayout.LayoutParams(-1, -1))
        sframe.addView(empty, FrameLayout.LayoutParams(-1, -1))
        scol.addView(sframe, LinearLayout.LayoutParams(-1, 0, 1f))
        body.addView(scol, LinearLayout.LayoutParams(0, -1, 1f).apply { marginStart = dp(12f) })
        card.addView(body, LinearLayout.LayoutParams(-1, 0, 1f))
        card.addView(Ui.text(act, T.s(if (mode == PKG) "rp_hint_pkg" else "rp_hint"), 12f, color = 0xA0FFFFFF.toInt()).apply {
            gravity = Gravity.CENTER; setPadding(0, dp(9f), 0, 0)
        })

        // fill the packages
        val pkgs = Radio.packages()
        var curPkg = when {
            mode == PKG -> Radio.cardPkg
            mode == FAV -> Radio.favStation?.let { f -> pkgs.firstOrNull { p -> Radio.pkgStations(p.first).any { it.id == f } }?.first } ?: Radio.cardPkg
            else -> Radio.cur?.let { c -> if (Radio.pkgStations(Radio.cardPkg).any { it.id == c.id }) Radio.cardPkg else null }
                ?: Radio.cur?.let { c -> pkgs.firstOrNull { p -> p.first != "fav" && Radio.pkgStations(p.first).any { it.id == c.id } }?.first }
                ?: Radio.cardPkg
        }
        if (pkgs.none { it.first == curPkg }) curPkg = pkgs.firstOrNull()?.first ?: "all"
        val prow = ArrayList<LinearLayout>()
        val pcount = ArrayList<TextView>()
        var number = 0
        fun styleP() {
            prow.forEachIndexed { i, r ->
                val act0 = pkgs[i].first == curPkg
                val f = r.hasFocus()
                val q = pkgs[i].first == "quran"
                val tint = if (q) RC.GOLD else RC.CYAN
                r.background = GradientDrawable().apply {
                    cornerRadius = dp(11f).toFloat()
                    setColor(when { f -> 0x33FFFFFF; act0 -> (tint and 0x00FFFFFF) or 0x29000000; else -> 0 })
                    if (f) setStroke(dp(2f), tint)
                }
                pcount[i].setTextColor(if (act0) tint else 0x88FFFFFF.toInt())
            }
        }
        fun openPkg(id: String, selectId: String?) {
            curPkg = id
            stations = Radio.pkgStations(id)
            shead.text = T.f("rp_of", Radio.pkgName(id), stations.size)
            empty.visibility = if (stations.isEmpty()) View.VISIBLE else View.GONE
            empty.text = if (Radio.loading && Radio.stations.isEmpty() && id != "quran") T.s("r_loading") else T.s("r_empty")
            adapter.notifyDataSetChanged()
            val i = selectId?.let { s -> stations.indexOfFirst { it.id == s } } ?: -1
            list.setSelection(maxOf(0, i))
            styleP()
        }
        val toStations = if (rtl) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT
        val toPkgs = if (rtl) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT
        pkgs.forEachIndexed { i, (id, n) ->
            val r = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(10f), 0, dp(10f), 0)
                isFocusable = true; isClickable = true
            }
            when (id) {
                "fav" -> r.addView(ImageView(act).apply { setImageResource(R.drawable.ic_heart); imageTintList = ColorStateList.valueOf(RC.HOT) }, LinearLayout.LayoutParams(dp(18f), dp(18f)).apply { marginEnd = dp(9f) })
                "all" -> r.addView(ImageView(act).apply { setImageResource(R.drawable.ic_list); imageTintList = ColorStateList.valueOf(RC.CYAN) }, LinearLayout.LayoutParams(dp(18f), dp(18f)).apply { marginEnd = dp(9f) })
                "quran" -> r.addView(ImageView(act).apply { setImageResource(R.drawable.ic_quran); imageTintList = ColorStateList.valueOf(RC.GOLD) }, LinearLayout.LayoutParams(dp(18f), dp(18f)).apply { marginEnd = dp(9f) })
                else -> {
                    number++
                    r.addView(Ui.text(act, number.toString(), 11f, bold = true).apply {
                        gravity = Gravity.CENTER
                        background = GradientDrawable().apply { cornerRadius = dp(7f).toFloat(); setColor(0x14FFFFFF) }
                    }, LinearLayout.LayoutParams(dp(22f), dp(22f)).apply { marginEnd = dp(9f) })
                }
            }
            r.addView(Ui.text(act, Radio.pkgName(id), 14f, bold = true).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END },
                LinearLayout.LayoutParams(0, -2, 1f))
            val cnt = Ui.text(act, n.toString(), 12f, color = 0x88FFFFFF.toInt())
            r.addView(cnt)
            prow += r; pcount += cnt
            r.setOnFocusChangeListener { _, has -> if (has && curPkg != id) openPkg(id, null); styleP() }
            r.setOnClickListener {
                when (mode) {
                    PKG -> { Radio.cardPkg = id; d.dismiss(); Ui.toast(act, T.f("rp_pkg_set", Radio.pkgName(id))); onDone?.invoke() }
                    else -> if (stations.isNotEmpty()) list.requestFocus()
                }
            }
            r.setOnKeyListener { _, code, ev ->
                if (code == toStations && ev.action == KeyEvent.ACTION_DOWN) { if (stations.isNotEmpty()) list.requestFocus(); true } else false
            }
            pbox.addView(r, LinearLayout.LayoutParams(-1, dp(38f)).apply { bottomMargin = dp(4f) })
        }
        list.setOnKeyListener { _, code, ev ->
            if (code == toPkgs && ev.action == KeyEvent.ACTION_DOWN) {
                pkgs.indexOfFirst { it.first == curPkg }.takeIf { it >= 0 }?.let { prow[it].requestFocus() }; true
            } else false
        }
        list.setOnItemClickListener { _, _, pos, _ ->
            val s = stations.getOrNull(pos) ?: return@setOnItemClickListener
            when (mode) {
                PLAY -> {
                    Radio.cardPkg = curPkg
                    if (Radio.cur?.id == s.id && Radio.busy) Unit else Radio.play(s, stations)
                }
                FAV -> { Radio.favStation = s.id; Ui.toast(act, T.f("rp_fav_set", s.name)) }
                PKG -> { Radio.cardPkg = curPkg; Ui.toast(act, T.f("rp_pkg_set", Radio.pkgName(curPkg))) }
            }
            d.dismiss()
            onDone?.invoke()
        }

        val selectId = when (mode) { FAV -> Radio.favStation; PKG -> null; else -> Radio.cur?.id }
        openPkg(curPkg, selectId)

        // the list refreshes when the stations arrive / the playing one changes
        val l: () -> Unit = {
            val keep = stations.getOrNull(list.selectedItemPosition)?.id
            val fresh = Radio.pkgStations(curPkg)
            if (fresh.size != stations.size) openPkg(curPkg, keep) else { adapter.notifyDataSetChanged() }
        }
        Radio.listen(l)
        d.setOnDismissListener { Radio.unlisten(l) }

        d.setContentView(card)
        d.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(dp(700f), dp(446f))
            setDimAmount(0.74f)
        }
        d.setOnShowListener {
            val pi = pkgs.indexOfFirst { it.first == curPkg }
            if (mode != PKG && stations.isNotEmpty() && (selectId == null || stations.any { it.id == selectId })) list.requestFocus()
            else if (pi >= 0) prow[pi].requestFocus()
            styleP()
        }
        d.show()
    }
}
