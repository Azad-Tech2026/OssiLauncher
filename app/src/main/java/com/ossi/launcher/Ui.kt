package com.ossi.launcher

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

object Ui {
    const val CYAN = 0xFF00E5FF.toInt()
    const val MAGENTA = 0xFFFF2BD6.toInt()

    fun dp(ctx: Context, v: Float): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, ctx.resources.displayMetrics).toInt()

    fun text(ctx: Context, s: String, sizeSp: Float, bold: Boolean = false, color: Int = Color.WHITE): TextView =
        TextView(ctx).apply {
            text = s
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
            setTextColor(color)
            if (bold) typeface = Typeface.DEFAULT_BOLD
            setShadowLayer(8f, 0f, 2f, 0xAA000000.toInt())
        }

    private fun tileBg(ctx: Context, focused: Boolean) = GradientDrawable().apply {
        cornerRadius = dp(ctx, 14f).toFloat()
        setColor(if (focused) 0xF0262A36.toInt() else 0xB31A1D26.toInt())
        if (focused) setStroke(dp(ctx, 3f), CYAN)
    }

    /**
     * A focusable tile. If [banner] is given it fills the tile (TV banner 16:9),
     * otherwise [icon] is shown centred with the [label] under it.
     */
    fun tile(
        ctx: Context,
        label: String,
        banner: Drawable?,
        icon: Drawable?,
        widthDp: Float = 132f,
        heightDp: Float = 74f,
        onClick: () -> Unit,
        onMenu: (() -> Unit)? = null,
    ): FrameLayout {
        val w = dp(ctx, widthDp)
        val h = dp(ctx, heightDp)
        val frame = FrameLayout(ctx)
        frame.layoutParams = LinearLayout.LayoutParams(w, h).apply {
            val m = dp(ctx, 7f); setMargins(m, m, m, m)
        }
        frame.background = tileBg(ctx, false)
        frame.isFocusable = true
        frame.isClickable = true
        frame.clipToOutline = true
        frame.contentDescription = label
        val pad = dp(ctx, 3f)
        frame.setPadding(pad, pad, pad, pad)

        if (banner != null) {
            val iv = ImageView(ctx).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                setImageDrawable(banner)
                clipToOutline = true
                background = GradientDrawable().apply { cornerRadius = dp(ctx, 11f).toFloat() }
            }
            frame.addView(iv, FrameLayout.LayoutParams(-1, -1))
        } else {
            val col = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
            }
            val iv = ImageView(ctx).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                setImageDrawable(icon)
            }
            val s = dp(ctx, heightDp * 0.42f)
            col.addView(iv, LinearLayout.LayoutParams(s, s))
            val tv = text(ctx, label, 12f, bold = true).apply {
                gravity = Gravity.CENTER
                maxLines = 1
                setPadding(dp(ctx, 4f), dp(ctx, 4f), dp(ctx, 4f), 0)
            }
            col.addView(tv, LinearLayout.LayoutParams(-1, -2))
            frame.addView(col, FrameLayout.LayoutParams(-1, -1))
        }

        frame.setOnFocusChangeListener { v, has ->
            v.background = tileBg(ctx, has)
            v.animate().scaleX(if (has) 1.1f else 1f).scaleY(if (has) 1.1f else 1f)
                .translationZ(if (has) 12f else 0f).setDuration(110).start()
        }
        frame.setOnClickListener { onClick() }
        if (onMenu != null) {
            frame.setOnLongClickListener { onMenu(); true }
            frame.setOnKeyListener { _, code, ev ->
                if (code == KeyEvent.KEYCODE_MENU && ev.action == KeyEvent.ACTION_UP) { onMenu(); true } else false
            }
        }
        return frame
    }

    private fun focusAnim(v: View, has: Boolean, scale: Float) {
        v.animate().scaleX(if (has) scale else 1f).scaleY(if (has) scale else 1f).setDuration(110).start()
    }

    /** Pill in the top bar: icon + text. */
    fun navChip(ctx: Context, label: String, icon: Drawable?, onClick: () -> Unit): LinearLayout {
        val chip = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(ctx, 12f), dp(ctx, 7f), dp(ctx, 12f), dp(ctx, 7f))
            isFocusable = true; isClickable = true
            layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(ctx, 6f) }
        }
        val iv = ImageView(ctx).apply { setImageDrawable(icon) }
        chip.addView(iv, LinearLayout.LayoutParams(dp(ctx, 15f), dp(ctx, 15f)).apply { marginEnd = dp(ctx, 7f) })
        val tv = text(ctx, label, 14f)
        chip.addView(tv)
        fun bg(f: Boolean) = GradientDrawable().apply {
            cornerRadius = dp(ctx, 18f).toFloat()
            setColor(if (f) 0x33FFFFFF else 0x00000000)
            if (f) setStroke(dp(ctx, 1.5f), CYAN)
        }
        chip.background = bg(false)
        chip.setOnFocusChangeListener { v, has -> v.background = bg(has); focusAnim(v, has, 1.06f) }
        chip.setOnClickListener { onClick() }
        return chip
    }

    /** Big gradient pill button (hero). */
    fun heroButton(ctx: Context, label: String, onClick: () -> Unit): TextView {
        val tv = text(ctx, label, 16f, bold = true).apply {
            setPadding(dp(ctx, 22f), dp(ctx, 11f), dp(ctx, 22f), dp(ctx, 11f))
            isFocusable = true; isClickable = true
            setShadowLayer(0f, 0f, 0f, 0)
        }
        fun bg(f: Boolean) = GradientDrawable(GradientDrawable.Orientation.RIGHT_LEFT,
            intArrayOf(0xFF00B8D4.toInt(), 0xFF7C3AED.toInt())).apply {
            cornerRadius = dp(ctx, 26f).toFloat()
            if (f) setStroke(dp(ctx, 2f), Color.WHITE)
        }
        tv.background = bg(false)
        tv.setOnFocusChangeListener { v, has -> v.background = bg(has); focusAnim(v, has, 1.07f) }
        tv.setOnClickListener { onClick() }
        return tv
    }

    /** Dock item: rounded glass icon box with the app name underneath. */
    fun dockItem(ctx: Context, label: String, icon: Drawable?, iconBg: Int? = null,
                 onClick: () -> Unit, onMenu: (() -> Unit)? = null): LinearLayout {
        val item = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            isFocusable = true; isClickable = true
            clipChildren = false
            layoutParams = LinearLayout.LayoutParams(dp(ctx, 96f), -2).apply {
                marginStart = dp(ctx, 9f); marginEnd = dp(ctx, 9f)
            }
            contentDescription = label
        }
        val box = FrameLayout(ctx)
        fun bg(f: Boolean) = GradientDrawable().apply {
            cornerRadius = dp(ctx, 22f).toFloat()
            setColor(iconBg ?: if (f) 0x33FFFFFF else 0x1FFFFFFF)
            setStroke(dp(ctx, if (f) 2.5f else 1f), if (f) CYAN else 0x22FFFFFF)
        }
        box.background = bg(false)
        val iv = ImageView(ctx).apply { scaleType = ImageView.ScaleType.FIT_CENTER; setImageDrawable(icon) }
        box.addView(iv, FrameLayout.LayoutParams(dp(ctx, 46f), dp(ctx, 46f), Gravity.CENTER))
        item.addView(box, LinearLayout.LayoutParams(dp(ctx, 74f), dp(ctx, 74f)))
        val tv = text(ctx, label, 13f, bold = true).apply {
            gravity = Gravity.CENTER; maxLines = 1; alpha = 0.9f
            setPadding(0, dp(ctx, 9f), 0, 0)
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        item.addView(tv, LinearLayout.LayoutParams(-1, -2))
        item.setOnFocusChangeListener { _, has ->
            box.background = bg(has)
            box.animate().scaleX(if (has) 1.15f else 1f).scaleY(if (has) 1.15f else 1f)
                .translationY(if (has) -dp(ctx, 4f).toFloat() else 0f).setDuration(110).start()
            tv.alpha = if (has) 1f else 0.9f
        }
        item.setOnClickListener { onClick() }
        if (onMenu != null) {
            item.setOnLongClickListener { onMenu(); true }
            item.setOnKeyListener { _, code, ev ->
                if (code == KeyEvent.KEYCODE_MENU && ev.action == KeyEvent.ACTION_UP) { onMenu(); true } else false
            }
        }
        return item
    }

    fun hideSystemUi(v: View) {
        @Suppress("DEPRECATION")
        v.systemUiVisibility = (View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_STABLE)
    }
}
