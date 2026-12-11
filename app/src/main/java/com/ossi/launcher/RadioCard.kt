package com.ossi.launcher

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * The radio card on the home screen (under the matches card), on Kawa's banner picture:
 *  ⏯ in the middle has the focus; ◀ ▶ change the station inside the package (the side button lights up
 *  for a moment, the focus stays on ⏯); OK held or ☰ opens the package / station window.
 * With the Quran the card turns green and gold (no music picture).
 */
class RadioCard(private val act: Activity) {
    private fun dp(v: Float) = Ui.dp(act, v)
    private val main = Handler(Looper.getMainLooper())

    val view = FrameLayout(act)
    private val banner: Bitmap? = try { BitmapFactory.decodeResource(act.resources, R.drawable.radio_card_bg) } catch (_: Throwable) { null }
    private val star = StarMark(act).apply { alpha = 0.16f }
    private val prev = FrameLayout(act)
    private val play = FrameLayout(act)
    private val next = FrameLayout(act)
    private val prevIcon = ImageView(act)
    private val playIcon = ImageView(act)
    private val nextIcon = ImageView(act)
    private val name: TextView
    private val status: TextView
    private val eq = EqView(act, 5)
    private val pkgLine: TextView
    private val times: TextView
    private val bar = ProgressLine(act)
    private val timesBox = LinearLayout(act)
    private val spacer = View(act)
    private var quran = false
    private var focused = false
    private var flashing: View? = null

    private val listener: () -> Unit = { update() }
    private val tick = object : Runnable {
        override fun run() { progress(); main.postDelayed(this, 1000) }
    }

    init {
        Radio.init(act)
        view.layoutDirection = View.LAYOUT_DIRECTION_LTR   // buttons left, text right: the headphones of the picture stay free
        view.isFocusable = true; view.isClickable = true; view.isLongClickable = true
        view.background = Bg()
        view.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(v: View, o: Outline) { o.setRoundRect(0, 0, v.width, v.height, dp(16f).toFloat()) }
        }
        view.clipToOutline = true
        view.addView(star, FrameLayout.LayoutParams(dp(92f), dp(92f), Gravity.RIGHT or Gravity.CENTER_VERTICAL).apply { rightMargin = -dp(14f) })

        val row = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            setPadding(dp(8f), 0, dp(9f), 0)
        }
        fun small(b: FrameLayout, icon: ImageView, res: Int) {
            icon.setImageResource(res)
            b.addView(icon, FrameLayout.LayoutParams(dp(15f), dp(15f), Gravity.CENTER))
        }
        small(prev, prevIcon, R.drawable.ic_prev)
        small(next, nextIcon, R.drawable.ic_next)
        play.addView(playIcon, FrameLayout.LayoutParams(dp(20f), dp(20f), Gravity.CENTER))
        row.addView(prev, LinearLayout.LayoutParams(dp(26f), dp(26f)))
        row.addView(play, LinearLayout.LayoutParams(dp(36f), dp(36f)).apply { leftMargin = dp(5f); rightMargin = dp(5f) })
        row.addView(next, LinearLayout.LayoutParams(dp(26f), dp(26f)))

        val col = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_VERTICAL
            Ui.direction(this)
        }
        name = Ui.text(act, "", 14.5f, bold = true, shadow = true).apply {
            maxLines = 1; ellipsize = TextUtils.TruncateAt.END; textAlignment = View.TEXT_ALIGNMENT_VIEW_START
        }
        col.addView(name, LinearLayout.LayoutParams(-1, -2))
        val sRow = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; Ui.direction(this) }
        status = Ui.text(act, "", 11f, bold = true, shadow = true).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        sRow.addView(status, LinearLayout.LayoutParams(-2, -2).apply { weight = 0f })
        sRow.addView(eq, LinearLayout.LayoutParams(dp(20f), dp(10f)).apply { marginStart = dp(6f) })
        col.addView(sRow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(2f) })
        pkgLine = Ui.text(act, "", 10f, color = 0x8CFFFFFF.toInt(), shadow = true).apply {
            maxLines = 1; ellipsize = TextUtils.TruncateAt.END; textAlignment = View.TEXT_ALIGNMENT_VIEW_START
        }
        col.addView(pkgLine, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(2f) })
        timesBox.orientation = LinearLayout.VERTICAL
        times = Ui.text(act, "", 10f, color = 0xB3FFFFFF.toInt()).apply {
            textAlignment = View.TEXT_ALIGNMENT_VIEW_START; textDirection = View.TEXT_DIRECTION_LTR
        }
        timesBox.addView(times, LinearLayout.LayoutParams(-1, -2))
        timesBox.addView(bar, LinearLayout.LayoutParams(-1, dp(3f)).apply { topMargin = dp(3f) })
        col.addView(timesBox, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(2f) })
        row.addView(col, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(8f); rightMargin = dp(8f) })
        row.addView(spacer, LinearLayout.LayoutParams(dp(44f), 1))
        view.addView(row, FrameLayout.LayoutParams(-1, -1))

        view.setOnFocusChangeListener { v, has ->
            focused = has
            v.background?.invalidateSelf()
            v.animate().scaleX(if (has) 1.04f else 1f).scaleY(if (has) 1.04f else 1f).setDuration(110).start()
            styleButtons()
        }
        view.setOnClickListener { if (Radio.cur == null) RadioPicker.show(act, RadioPicker.PLAY) else Radio.toggle() }
        view.setOnLongClickListener { RadioPicker.show(act, RadioPicker.PLAY); true }
        view.setOnKeyListener { _, code, ev ->
            when (code) {
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    // ◀ ▶ (on the screen, in every language): the station before / after; the focus stays on ⏯
                    if (ev.action == KeyEvent.ACTION_DOWN && ev.repeatCount == 0) step(if (code == KeyEvent.KEYCODE_DPAD_RIGHT) 1 else -1)
                    true
                }
                KeyEvent.KEYCODE_MENU -> { if (ev.action == KeyEvent.ACTION_UP) RadioPicker.show(act, RadioPicker.PLAY); true }
                else -> false
            }
        }
        applyMode()
        update()
    }

    /** ⏯ ⏪ ⏩ of the remote while the card has the focus */
    fun mediaKey(code: Int): Boolean {
        when (code) {
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> Radio.toggle()
            KeyEvent.KEYCODE_MEDIA_PLAY -> if (!Radio.busy) Radio.toggle()
            KeyEvent.KEYCODE_MEDIA_PAUSE -> if (Radio.busy) Radio.toggle()
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, KeyEvent.KEYCODE_MEDIA_NEXT -> step(1)
            KeyEvent.KEYCODE_MEDIA_REWIND, KeyEvent.KEYCODE_MEDIA_PREVIOUS -> step(-1)
            else -> return false
        }
        return true
    }

    private fun step(d: Int) {
        flash(if (d > 0) next else prev)
        if (Radio.cur == null && Radio.pkgStations(Radio.cardPkg).isEmpty()) { RadioPicker.show(act, RadioPicker.PLAY); return }
        Radio.step(d, pkgOf(Radio.cur))
    }

    fun onResume() {
        Radio.listen(listener)
        update()
        main.removeCallbacks(tick); main.post(tick)
    }

    fun onPause() {
        Radio.unlisten(listener)
        main.removeCallbacks(tick)
    }

    private fun applyMode() {
        spacer.layoutParams = (spacer.layoutParams as LinearLayout.LayoutParams).apply { width = dp(if (quran) 6f else 44f) }
        star.visibility = if (quran) View.VISIBLE else View.GONE
        eq.gold = quran
        styleButtons()
        view.background?.invalidateSelf()
    }

    private fun styleButtons() {
        fun side(b: FrameLayout, icon: ImageView) {
            val lit = flashing === b
            b.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (lit) 0xFFFFFFFF.toInt() else 0x1CFFFFFF)
                setStroke(dp(if (lit) 3f else 1f), if (lit) (if (quran) RC.GOLD else RC.CYAN) else 0x38FFFFFF)
            }
            icon.imageTintList = ColorStateList.valueOf(if (lit) 0xFF0B1020.toInt() else 0xFFFFFFFF.toInt())
            val k = if (lit) 1.12f else 1f
            b.scaleX = k; b.scaleY = k
        }
        side(prev, prevIcon); side(next, nextIcon)
        val ring = focused && flashing == null
        play.background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
            if (quran) intArrayOf(RC.GOLD, RC.GOLD2) else intArrayOf(RC.CYAN, RC.PURPLE, RC.PINK)).apply {
            shape = GradientDrawable.OVAL
            if (ring) setStroke(dp(3f), 0xFFFFFFFF.toInt())
        }
        play.elevation = if (ring) dp(6f).toFloat() else 0f
        val k = if (ring) 1.12f else 1f
        play.animate().scaleX(k).scaleY(k).setDuration(110).start()
        playIcon.imageTintList = ColorStateList.valueOf(if (quran) 0xFF14223A.toInt() else 0xFFFFFFFF.toInt())
    }

    /** the side button lights up for a moment, then the focus look is back on ⏯ */
    private fun flash(b: View) {
        flashing = b
        styleButtons()
        main.removeCallbacks(unflash)
        main.postDelayed(unflash, 300)
    }

    private val unflash = Runnable { flashing = null; styleButtons() }

    fun update() {
        val s = Radio.cur
        val q = s?.isQuran == true
        if (q != quran) { quran = q; applyMode() }
        name.text = s?.name ?: T.s("r_card_title")
        val st = Radio.state
        val surah = s?.isSurah == true
        when {
            s == null -> { status.text = if (Radio.loading) T.s("r_loading") else T.s("r_pick"); status.setTextColor(RC.GREY) }
            st == Radio.PLAYING && surah -> { status.text = s!!.reciter!!.name; status.setTextColor(RC.CREAM) }
            st == Radio.PLAYING -> { status.text = "● " + T.s("r_live"); status.setTextColor(if (q) RC.GOLD else RC.CYAN) }
            else -> {
                status.text = Radio.statusText()
                status.setTextColor(when {
                    st == Radio.LOADING -> RC.WAIT
                    st == Radio.ERROR -> RC.ERR
                    Radio.adhanPaused -> RC.GOLD
                    else -> RC.GREY
                })
            }
        }
        eq.visibility = if (st == Radio.PLAYING && !surah) View.VISIBLE else View.GONE
        eq.playing = st == Radio.PLAYING
        pkgLine.visibility = if (surah) View.GONE else View.VISIBLE
        if (!surah) pkgLine.text = T.f("r_pkg", Radio.pkgName(pkgOf(s)))
        timesBox.visibility = if (surah) View.VISIBLE else View.GONE
        playIcon.setImageResource(if (Radio.busy) R.drawable.ic_pause else R.drawable.ic_play)
        progress()
    }

    private fun pkgOf(s: Station?): String {
        val p = Radio.cardPkg
        if (s == null || Radio.pkgStations(p).any { it.id == s.id }) return p
        return if (s.isQuran) "quran" else if (s.pack != "kurd") s.pack else "cc-" + s.cc
    }

    private fun progress() {
        val s = Radio.cur ?: return
        if (!s.isSurah) return
        val pos = Radio.position(); val dur = Radio.duration()
        bar.value = if (dur > 0) pos.toFloat() / dur else 0f
        times.text = if (dur <= 0) RC.time(pos) else if (Prefs.rtl) RC.time(dur) + " / " + RC.time(pos) else RC.time(pos) + " / " + RC.time(dur)
    }

    /** The banner (or green and gold with the Quran), a dark veil where the text is, and the frame. */
    private inner class Bg : Drawable() {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        override fun draw(c: Canvas) {
            val r = RectF(bounds)
            val rad = dp(16f).toFloat()
            c.save()
            c.clipPath(Path().apply { addRoundRect(r, rad, rad, Path.Direction.CW) })
            if (!quran) {
                val b = banner
                if (b != null) {
                    val sc = maxOf(r.width() / b.width, r.height() / b.height)
                    val w = b.width * sc; val h = b.height * sc
                    p.alpha = 240
                    c.drawBitmap(b, null, RectF(r.centerX() - w / 2, r.centerY() - h / 2, r.centerX() + w / 2, r.centerY() + h / 2), p)
                    p.alpha = 255
                } else { p.color = 0xF0121433.toInt(); c.drawRect(r, p) }
                // darker behind the text, lighter over the headphones (right) and the clef (left)
                p.shader = LinearGradient(r.left, 0f, r.right, 0f, intArrayOf(0x2E060618, 0x99060618.toInt(), 0x8C060618.toInt(), 0x1F060618),
                    floatArrayOf(0f, 0.40f, 0.74f, 1f), Shader.TileMode.CLAMP)
                c.drawRect(r, p); p.shader = null
            } else {
                p.shader = LinearGradient(r.left, r.top, r.right, r.bottom, intArrayOf(0xF20D2C22.toInt(), 0xF21D4A3A.toInt(), 0xF20C241C.toInt()),
                    floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
                c.drawRect(r, p); p.shader = null
            }
            c.restore()
            p.style = Paint.Style.STROKE
            val sw = dp(if (focused) 2.5f else 1f).toFloat()
            p.strokeWidth = sw
            p.color = when {
                focused -> if (quran) RC.GOLD else Ui.accent
                quran -> 0x80F2C94C.toInt()
                else -> 0x40FFFFFF
            }
            c.drawRoundRect(RectF(r.left + sw / 2, r.top + sw / 2, r.right - sw / 2, r.bottom - sw / 2), rad, rad, p)
            p.style = Paint.Style.FILL
        }
        override fun setAlpha(alpha: Int) {}
        override fun setColorFilter(cf: ColorFilter?) {}
        @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT
    }
}
