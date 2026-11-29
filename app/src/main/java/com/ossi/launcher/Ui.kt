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
        widthDp: Float = 240f,
        heightDp: Float = 135f,
        onClick: () -> Unit,
        onMenu: (() -> Unit)? = null,
    ): FrameLayout {
        val w = dp(ctx, widthDp)
        val h = dp(ctx, heightDp)
        val frame = FrameLayout(ctx)
        frame.layoutParams = LinearLayout.LayoutParams(w, h).apply {
            val m = dp(ctx, 10f); setMargins(m, m, m, m)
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
            val tv = text(ctx, label, 15f, bold = true).apply {
                gravity = Gravity.CENTER
                maxLines = 1
                setPadding(dp(ctx, 8f), dp(ctx, 8f), dp(ctx, 8f), 0)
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

    fun hideSystemUi(v: View) {
        @Suppress("DEPRECATION")
        v.systemUiVisibility = (View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_STABLE)
    }
}
