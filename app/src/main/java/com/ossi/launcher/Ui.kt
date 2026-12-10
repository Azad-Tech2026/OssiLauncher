package com.ossi.launcher

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

object Ui {
    const val MAGENTA = 0xFFFF2BD6.toInt()
    /** Prayer screens use gold instead of the theme colour while they are in front. */
    @Volatile var accentOverride: Int? = null
    val accent: Int get() = accentOverride ?: Prefs.accent

    fun dp(ctx: Context, v: Float): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, ctx.resources.displayMetrics).toInt()

    /** Applies language direction to an activity's root view. */
    fun direction(v: View) {
        v.layoutDirection = if (Prefs.rtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
    }

    fun text(ctx: Context, s: String, sizeSp: Float, bold: Boolean = false, color: Int = Color.WHITE,
             scaled: Boolean = true, shadow: Boolean = false): TextView =
        TextView(ctx).apply {
            text = s
            setTextSize(TypedValue.COMPLEX_UNIT_SP, if (scaled) sizeSp * Prefs.textScale else sizeSp)
            setTextColor(color)
            typeface = Fonts.get(bold)
            if (shadow) setShadowLayer(4f, 0f, 1f, 0x99000000.toInt())
        }

    private fun focusAnim(v: View, has: Boolean, scale: Float) {
        v.animate().scaleX(if (has) scale else 1f).scaleY(if (has) scale else 1f).setDuration(110).start()
    }

    private fun tint(iv: ImageView, color: Int) { iv.imageTintList = ColorStateList.valueOf(color) }

    private fun tileBg(ctx: Context, focused: Boolean) = GradientDrawable().apply {
        cornerRadius = dp(ctx, 12f).toFloat()
        setColor(if (focused) 0xF0262A36.toInt() else 0xB31A1D26.toInt())
        if (focused) setStroke(dp(ctx, 2.5f), accent)
    }

    /** Grid tile (All apps): TV banner, or icon + label. */
    fun tile(ctx: Context, label: String, banner: Drawable?, icon: Drawable?,
             widthDp: Float = 150f, heightDp: Float = 84f,
             onClick: () -> Unit, onMenu: (() -> Unit)? = null): FrameLayout {
        val frame = FrameLayout(ctx)
        frame.layoutParams = LinearLayout.LayoutParams(dp(ctx, widthDp), dp(ctx, heightDp)).apply {
            val m = dp(ctx, 7f); setMargins(m, m, m, m)
        }
        frame.background = tileBg(ctx, false)
        frame.isFocusable = true; frame.isClickable = true
        frame.clipToOutline = true
        frame.contentDescription = label
        val pad = dp(ctx, 2.5f)
        frame.setPadding(pad, pad, pad, pad)
        if (banner != null) {
            val iv = ImageView(ctx).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                setImageDrawable(banner)
                clipToOutline = true
                background = GradientDrawable().apply { cornerRadius = dp(ctx, 10f).toFloat() }
            }
            frame.addView(iv, FrameLayout.LayoutParams(-1, -1))
        } else {
            val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER }
            val iv = ImageView(ctx).apply { scaleType = ImageView.ScaleType.FIT_CENTER; setImageDrawable(icon) }
            val s = dp(ctx, heightDp * 0.42f)
            col.addView(iv, LinearLayout.LayoutParams(s, s))
            col.addView(text(ctx, label, 12f, bold = true).apply {
                gravity = Gravity.CENTER; maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                setPadding(dp(ctx, 4f), dp(ctx, 4f), dp(ctx, 4f), 0)
            }, LinearLayout.LayoutParams(-1, -2))
            frame.addView(col, FrameLayout.LayoutParams(-1, -1))
        }
        frame.setOnFocusChangeListener { v, has ->
            v.background = tileBg(ctx, has)
            v.animate().scaleX(if (has) 1.1f else 1f).scaleY(if (has) 1.1f else 1f)
                .translationZ(if (has) 12f else 0f).setDuration(110).start()
        }
        frame.setOnClickListener { onClick() }
        attachMenu(frame, onMenu)
        return frame
    }

    private fun attachMenu(v: View, onMenu: (() -> Unit)?) {
        if (onMenu == null) return
        v.setOnLongClickListener { onMenu(); true }
        v.setOnKeyListener { _, code, ev ->
            if (code == KeyEvent.KEYCODE_MENU && ev.action == KeyEvent.ACTION_UP) { onMenu(); true } else false
        }
    }

    /** Pill in the top bar: icon + text. */
    fun navChip(ctx: Context, label: String, icon: Drawable?, onClick: () -> Unit): LinearLayout {
        val chip = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(ctx, 13f), dp(ctx, 8f), dp(ctx, 13f), dp(ctx, 8f))
            isFocusable = true; isClickable = true
            layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(ctx, 8f) }
        }
        val iv = ImageView(ctx).apply { setImageDrawable(icon); tint(this, accent) }
        chip.addView(iv, LinearLayout.LayoutParams(dp(ctx, 16f), dp(ctx, 16f)).apply { marginEnd = dp(ctx, 7f) })
        chip.addView(text(ctx, label, 14f, bold = true).apply { setSingleLine(true) })
        fun bg(f: Boolean) = GradientDrawable().apply {
            cornerRadius = dp(ctx, 22f).toFloat()
            setColor(if (f) 0xFF2A3352.toInt() else 0xF01A2036.toInt())
            setStroke(dp(ctx, if (f) 2.5f else 1f), if (f) accent else 0x33FFFFFF)
        }
        chip.background = bg(false)
        chip.setOnFocusChangeListener { v, has -> v.background = bg(has); focusAnim(v, has, 1.07f) }
        chip.setOnClickListener { onClick() }
        return chip
    }

    /** Round icon button for the top bar; its name appears under it only while focused. */
    fun iconButton(ctx: Context, label: String, icon: Drawable?, onClick: () -> Unit): LinearLayout {
        val col = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            isFocusable = true; isClickable = true
            clipChildren = false
            contentDescription = label
            layoutParams = LinearLayout.LayoutParams(dp(ctx, 76f), -2)
        }
        val circle = FrameLayout(ctx)
        fun bg(f: Boolean) = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(if (f) 0xFF2A3352.toInt() else 0xFF1A2036.toInt())
            setStroke(dp(ctx, if (f) 2.5f else 1f), if (f) accent else 0x33FFFFFF)
        }
        circle.background = bg(false)
        circle.elevation = dp(ctx, 4f).toFloat()
        val iv = ImageView(ctx).apply { setImageDrawable(icon); tint(this, accent) }
        circle.addView(iv, FrameLayout.LayoutParams(dp(ctx, 22f), dp(ctx, 22f), Gravity.CENTER))
        col.addView(circle, LinearLayout.LayoutParams(dp(ctx, 46f), dp(ctx, 46f)))
        val tv = text(ctx, label, 12f, bold = true).apply {
            visibility = View.INVISIBLE; maxLines = 1; gravity = Gravity.CENTER
            setPadding(0, dp(ctx, 5f), 0, 0)
        }
        col.addView(tv, LinearLayout.LayoutParams(-2, -2))
        col.setOnFocusChangeListener { _, has ->
            circle.background = bg(has)
            circle.animate().scaleX(if (has) 1.12f else 1f).scaleY(if (has) 1.12f else 1f).setDuration(110).start()
            tv.visibility = if (has) View.VISIBLE else View.INVISIBLE
        }
        col.setOnClickListener { onClick() }
        return col
    }

    /** Big gradient pill button (hero). */
    fun heroButton(ctx: Context, label: String, onClick: () -> Unit): TextView {
        val tv = text(ctx, label, 16f, bold = true).apply {
            setPadding(dp(ctx, 22f), dp(ctx, 11f), dp(ctx, 22f), dp(ctx, 11f))
            isFocusable = true; isClickable = true
            setShadowLayer(0f, 0f, 0f, 0)
        }
        val dark = Color.argb(255, Color.red(accent) / 3, Color.green(accent) / 3, Color.blue(accent) / 3 + 40)
        fun bg(f: Boolean) = GradientDrawable(GradientDrawable.Orientation.RIGHT_LEFT, intArrayOf(darken(accent), dark)).apply {
            cornerRadius = dp(ctx, 26f).toFloat()
            if (f) setStroke(dp(ctx, 2f), Color.WHITE)
        }
        tv.background = bg(false)
        tv.setOnFocusChangeListener { v, has -> v.background = bg(has); focusAnim(v, has, 1.07f) }
        tv.setOnClickListener { onClick() }
        return tv
    }

    private fun darken(c: Int) = Color.argb(255, (Color.red(c) * 0.75f).toInt(), (Color.green(c) * 0.75f).toInt(), (Color.blue(c) * 0.8f).toInt())

    /** Dock item: rounded icon box with the app name underneath. Style/size from settings. */
    fun dockItem(ctx: Context, label: String, icon: Drawable?, tintIcon: Boolean = false,
                 onClick: () -> Unit, onMenu: (() -> Unit)? = null): LinearLayout {
        val sc = Prefs.iconScale
        val style = Prefs.iconStyle
        val item = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            isFocusable = true; isClickable = true
            clipChildren = false
            layoutParams = LinearLayout.LayoutParams(dp(ctx, 96f * sc), -2).apply {
                marginStart = dp(ctx, 9f); marginEnd = dp(ctx, 9f)
            }
            contentDescription = label
        }
        val box = FrameLayout(ctx)
        fun bg(f: Boolean) = GradientDrawable().apply {
            cornerRadius = dp(ctx, 22f * sc).toFloat()
            when (style) {
                1 -> setColor(if (f) accent else (accent and 0x00FFFFFF) or 0x55000000)
                2 -> setColor(if (f) 0x22FFFFFF else 0x00000000)
                else -> setColor(if (f) 0x33FFFFFF else 0x1FFFFFFF)
            }
            if (style != 2 || f) setStroke(dp(ctx, if (f) 2.5f else 1f), if (f) (if (style == 1) Color.WHITE else accent) else 0x22FFFFFF)
        }
        box.background = bg(false)
        val iv = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER; setImageDrawable(icon)
            if (tintIcon) tint(this, if (style == 1) Color.WHITE else accent)
        }
        val iconSize = if (style == 2) 60f else 46f
        box.addView(iv, FrameLayout.LayoutParams(dp(ctx, iconSize * sc), dp(ctx, iconSize * sc), Gravity.CENTER))
        item.addView(box, LinearLayout.LayoutParams(dp(ctx, 74f * sc), dp(ctx, 74f * sc)))
        val tv = text(ctx, label, 13f, bold = true, shadow = true).apply {
            gravity = Gravity.CENTER; maxLines = 1; alpha = 0.9f
            setPadding(0, dp(ctx, 9f), 0, 0)
            ellipsize = TextUtils.TruncateAt.END
            visibility = if (Prefs.showLabels) View.VISIBLE else View.GONE
        }
        item.addView(tv, LinearLayout.LayoutParams(-1, -2))
        item.setOnFocusChangeListener { _, has ->
            box.background = bg(has)
            box.animate().scaleX(if (has) 1.12f else 1f).scaleY(if (has) 1.12f else 1f).setDuration(110).start()
            tv.alpha = if (has) 1f else 0.9f
            if (!Prefs.showLabels) tv.visibility = if (has) View.VISIBLE else View.GONE
        }
        item.setOnClickListener { onClick() }
        attachMenu(item, onMenu)
        return item
    }

    /** Main colour of an app icon (for the coloured dock cards). */
    fun tintOf(d: Drawable?): Int {
        if (d == null) return 0xFF3A1D8F.toInt()
        return try {
            val b = android.graphics.Bitmap.createBitmap(12, 12, android.graphics.Bitmap.Config.ARGB_8888)
            val c = android.graphics.Canvas(b)
            val old = d.copyBounds(); d.setBounds(0, 0, 12, 12); d.draw(c); d.bounds = old
            var best = 0xFF3A1D8F.toInt(); var bestSat = -1f
            val hsv = FloatArray(3)
            for (x in 0 until 12) for (y in 0 until 12) {
                val px = b.getPixel(x, y)
                if (Color.alpha(px) < 200) continue
                Color.colorToHSV(px, hsv)
                val score = hsv[1] * hsv[2]
                if (score > bestSat) { bestSat = score; best = px }
            }
            Color.colorToHSV(best, hsv); hsv[2] = hsv[2].coerceIn(0.35f, 0.75f)
            Color.HSVToColor(hsv)
        } catch (_: Throwable) { 0xFF3A1D8F.toInt() }
    }

    /**
     * Other dock looks (Settings → Home → Dock look):
     * 1 glass bar (icons only, the chosen one rises with its name),
     * 2 big coloured cards with the name, 3 circles, 4 = cards row + small circles row.
     */
    fun dockAlt(ctx: Context, look: Int, label: String, icon: Drawable?, tintIcon: Boolean, sub: String?,
                small: Boolean = false, onClick: () -> Unit, onMenu: (() -> Unit)? = null): LinearLayout {
        val item = LinearLayout(ctx).apply {
            gravity = Gravity.CENTER_HORIZONTAL or Gravity.BOTTOM
            isFocusable = true; isClickable = true
            clipChildren = false; clipToPadding = false
            contentDescription = label
        }
        val iv = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER; setImageDrawable(icon)
            if (tintIcon) tint(this, accent)
        }
        when (look) {
            2 -> {   // coloured card: icon + name (+ small line)
                val col = tintOf(icon)
                if (tintIcon) tint(iv, Color.WHITE)   // the "add" card: white + on its card
                item.orientation = LinearLayout.HORIZONTAL
                item.gravity = Gravity.CENTER_VERTICAL
                item.setPadding(dp(ctx, 14f), 0, dp(ctx, 14f), 0)
                val dark = Color.HSVToColor(FloatArray(3).also { Color.colorToHSV(col, it); it[2] *= 0.45f })
                fun bg(f: Boolean) = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(dark, col)).apply {
                    cornerRadius = dp(ctx, 18f).toFloat(); setStroke(dp(ctx, if (f) 3f else 1f), if (f) Color.WHITE else 0x30FFFFFF)
                }
                item.background = bg(false)
                val box = FrameLayout(ctx).apply { background = GradientDrawable().apply { cornerRadius = dp(ctx, 12f).toFloat(); setColor(0x26FFFFFF) } }
                box.addView(iv, FrameLayout.LayoutParams(dp(ctx, 34f), dp(ctx, 34f), Gravity.CENTER))
                item.addView(box, LinearLayout.LayoutParams(dp(ctx, 48f), dp(ctx, 48f)).apply { marginEnd = dp(ctx, 10f) })
                val txt = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
                // long names (e.g. "تنظيف الجهاز") wrap onto a second line instead of being cut
                txt.addView(text(ctx, label, 14f, bold = true, shadow = true).apply {
                    maxLines = 2; ellipsize = TextUtils.TruncateAt.END; setLineSpacing(0f, 0.9f)
                })
                if (!sub.isNullOrBlank()) txt.addView(text(ctx, sub, 10f, color = 0xCCFFFFFF.toInt()).apply { maxLines = 1 })
                item.addView(txt, LinearLayout.LayoutParams(0, -2, 1f))
                item.layoutParams = LinearLayout.LayoutParams(dp(ctx, 172f), dp(ctx, 82f)).apply { marginStart = dp(ctx, 7f); marginEnd = dp(ctx, 7f) }
                item.setOnFocusChangeListener { v, has ->
                    v.background = bg(has)
                    v.animate().scaleX(if (has) 1.1f else 1f).scaleY(if (has) 1.1f else 1f).translationZ(if (has) 10f else 0f).setDuration(110).start()
                }
            }
            3 -> {   // circle; the chosen one turns white and shows its name
                item.orientation = LinearLayout.VERTICAL
                val size = if (small) 50f else 66f
                val circle = FrameLayout(ctx)
                fun bg(f: Boolean) = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(if (f) Color.WHITE else 0xCC0B1430.toInt()); setStroke(dp(ctx, if (f) 3f else 1.5f), if (f) accent else 0x44FFFFFF)
                }
                circle.background = bg(false)
                circle.addView(iv, FrameLayout.LayoutParams(dp(ctx, size * 0.58f), dp(ctx, size * 0.58f), Gravity.CENTER))
                item.addView(circle, LinearLayout.LayoutParams(dp(ctx, size), dp(ctx, size)))
                val tv = text(ctx, label, 12f, bold = true, shadow = true).apply {
                    gravity = Gravity.CENTER; maxLines = 1; visibility = View.INVISIBLE
                    includeFontPadding = false; ellipsize = TextUtils.TruncateAt.END
                }
                // the name may be wider than the circle, but must not push the neighbours away.
                // Fixed height: Arabic names ("إضافة") are taller than Latin ones ("YouTube") and
                // pushed their circle up — now every circle sits on the same line.
                val extra = (dp(ctx, 140f) - dp(ctx, size)) / 2
                if (!small) item.addView(tv, LinearLayout.LayoutParams(dp(ctx, 140f), dp(ctx, 26f)).apply {
                    topMargin = dp(ctx, 8f); marginStart = -extra; marginEnd = -extra
                })
                item.layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(ctx, if (small) 6f else 9f); marginEnd = dp(ctx, if (small) 6f else 9f) }
                item.setOnFocusChangeListener { _, has ->
                    circle.background = bg(has)
                    circle.animate().scaleX(if (has) 1.2f else 1f).scaleY(if (has) 1.2f else 1f).setDuration(110).start()
                    tv.visibility = if (has) View.VISIBLE else View.INVISIBLE
                }
            }
            else -> { // 1: glass bar item; everything stays inside the bar, the name shows under the chosen icon
                item.orientation = LinearLayout.VERTICAL
                item.gravity = Gravity.CENTER_HORIZONTAL or Gravity.TOP
                val box = FrameLayout(ctx)
                fun bg(f: Boolean) = GradientDrawable().apply {
                    cornerRadius = dp(ctx, 18f).toFloat()
                    setColor(if (f) 0x33FFFFFF else 0x00000000); if (f) setStroke(dp(ctx, 2.5f), accent)
                }
                box.background = bg(false)
                box.addView(iv, FrameLayout.LayoutParams(dp(ctx, 46f), dp(ctx, 46f), Gravity.CENTER))
                item.addView(box, LinearLayout.LayoutParams(dp(ctx, 64f), dp(ctx, 64f)).apply { gravity = Gravity.CENTER_HORIZONTAL })
                val tv = text(ctx, label, 12f, bold = true, shadow = true).apply {
                    gravity = Gravity.CENTER; maxLines = 1; visibility = View.INVISIBLE
                    ellipsize = TextUtils.TruncateAt.END; includeFontPadding = false
                }
                // the name may be a bit wider than the icon, without pushing the neighbours away
                // (fixed height, so Arabic and Latin names keep all icons on one line)
                val extraG = (dp(ctx, 110f) - dp(ctx, 80f)) / 2
                item.addView(tv, LinearLayout.LayoutParams(dp(ctx, 110f), dp(ctx, 24f)).apply { topMargin = dp(ctx, 6f); marginStart = -extraG; marginEnd = -extraG })
                item.layoutParams = LinearLayout.LayoutParams(dp(ctx, 80f), -2)
                item.setOnFocusChangeListener { _, has ->
                    box.background = bg(has)
                    box.animate().scaleX(if (has) 1.1f else 1f).scaleY(if (has) 1.1f else 1f).setDuration(120).start()
                    tv.visibility = if (has) View.VISIBLE else View.INVISIBLE
                }
            }
        }
        item.setOnClickListener { onClick() }
        attachMenu(item, onMenu)
        return item
    }

    /** Applies the clock look chosen in Settings → Clock. */
    fun styleClock(ctx: Context, tv: TextView, color: Int = Prefs.clockColor) {
        tv.paint.shader = null
        tv.setShadowLayer(0f, 0f, 0f, 0)
        tv.setTextColor(color)
        when (Prefs.clockStyle) {
            1 -> tv.typeface = Fonts.get(true)
            2 -> { tv.typeface = Fonts.light(); tv.setShadowLayer(dp(ctx, 10f).toFloat(), 0f, 0f, color) }
            3 -> {
                tv.typeface = Fonts.get(true)
                val apply = {
                    val w = tv.width.coerceAtLeast(1).toFloat()
                    tv.paint.shader = android.graphics.LinearGradient(0f, 0f, w, 0f,
                        intArrayOf(0xFF00E5FF.toInt(), 0xFF7C4DFF.toInt(), 0xFFFF2BD6.toInt()), null,
                        android.graphics.Shader.TileMode.CLAMP)
                    tv.invalidate()
                }
                tv.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> apply() }
                tv.post { apply() }
            }
            4 -> tv.typeface = android.graphics.Typeface.create(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.BOLD)
            6 -> { tv.typeface = Fonts.get(true); tv.setShadowLayer(dp(ctx, 6f).toFloat(), 0f, dp(ctx, 1f).toFloat(), 0x99000000.toInt()) }
            else -> tv.typeface = Fonts.light()
        }
    }

    /** The date follows the clock's look, in its own colour (Settings → Clock & date). */
    fun styleDate(ctx: Context, tv: TextView) = styleClock(ctx, tv, Prefs.dateColor)

    /** Glass card behind the clock (clock style 5). */
    fun clockCard(ctx: Context, v: View) {
        if (Prefs.clockStyle != 5) return
        v.background = GradientDrawable().apply {
            cornerRadius = dp(ctx, 18f).toFloat(); setColor(0x30FFFFFF); setStroke(dp(ctx, 1f), 0x44FFFFFF)
        }
        v.setPadding(dp(ctx, 18f), dp(ctx, 8f), dp(ctx, 18f), dp(ctx, 8f))
    }

    fun hideSystemUi(v: View) {
        @Suppress("DEPRECATION")
        v.systemUiVisibility = (View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_STABLE)
    }

    fun toast(a: Context, s: String) = android.widget.Toast.makeText(a, s, android.widget.Toast.LENGTH_SHORT).show()

    private var logoCache: Pair<Long, Drawable.ConstantState>? = null

    /** The launcher logo: the one uploaded from the phone (Settings → Theme → Launcher logo), else the original. */
    fun logo(ctx: Context): Drawable {
        val f = LogoStore.file(ctx)
        if (f.isFile) {
            val stamp = f.lastModified()
            logoCache?.let { (at, cs) -> if (at == stamp) return cs.newDrawable(ctx.resources) }
            val bmp = try { android.graphics.BitmapFactory.decodeFile(f.absolutePath) } catch (_: Throwable) { null }
            if (bmp != null) {
                val d = android.graphics.drawable.BitmapDrawable(ctx.resources, bmp)
                d.constantState?.let { logoCache = stamp to it }
                return d
            }
        }
        return ctx.getDrawable(R.drawable.logo)!!
    }
}

/** App-styled pick list (dark card, big rows, remote friendly). OK picks and closes, Back cancels. */
object Chooser {
    fun show(
        act: android.app.Activity, title: String, labels: List<String>, current: Int = -1,
        colorOf: ((Int) -> Int)? = null, icons: List<String>? = null, note: String? = null, onPick: (Int) -> Unit,
    ) {
        val d = android.app.Dialog(act)
        d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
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
        val list = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(4f), dp(4f), dp(4f), dp(4f)) }
        val rows = labels.mapIndexed { i, label ->
            val row = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(16f), dp(12f), dp(16f), dp(12f))
                isFocusable = true; isClickable = true
            }
            val dot = TextView(act).apply {
                text = if (i == current) "●" else "○"
                textSize = 18f
                setTextColor(if (i == current) Ui.accent else 0x88FFFFFF.toInt())
            }
            row.addView(dot, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(14f) })
            // team logos etc. (loaded in the background, cached)
            val url = icons?.getOrNull(i)
            if (!url.isNullOrBlank()) {
                val iv = ImageView(act).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
                row.addView(iv, LinearLayout.LayoutParams(dp(30f), dp(30f)).apply { marginEnd = dp(12f) })
                Net.bitmap(act, url, "logo_" + url.hashCode()) { b -> if (b != null) iv.setImageBitmap(b) }
            }
            row.addView(Ui.text(act, label, 17f, bold = i == current, color = colorOf?.invoke(i) ?: Color.WHITE),
                LinearLayout.LayoutParams(0, -2, 1f))
            fun bg(f: Boolean) = GradientDrawable().apply {
                cornerRadius = dp(14f).toFloat()
                setColor(if (f) 0x2EFFFFFF else 0x00000000)
                if (f) setStroke(dp(2f), Ui.accent)
            }
            row.background = bg(false)
            row.setOnFocusChangeListener { v, has -> v.background = bg(has) }
            row.setOnClickListener { d.dismiss(); onPick(i) }
            list.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(4f) })
            row
        }
        val scroll = android.widget.ScrollView(act).apply { isVerticalScrollBarEnabled = false; addView(list) }
        card.addView(scroll, LinearLayout.LayoutParams(-1, -2))
        // a short note under the choices (e.g. the Fire TV sleep)
        if (!note.isNullOrBlank()) card.addView(Ui.text(act, note, 13f, color = 0xFFFFD23F.toInt()).apply {
            setPadding(dp(8f), dp(10f), dp(8f), 0); textAlignment = View.TEXT_ALIGNMENT_VIEW_START
        })
        d.setContentView(card)
        d.window?.apply {
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            setLayout(dp(440f), android.view.ViewGroup.LayoutParams.WRAP_CONTENT)
            setDimAmount(0.6f)
        }
        d.setOnShowListener { (rows.getOrNull(current) ?: rows.firstOrNull())?.requestFocus() }
        d.show()
    }
}
