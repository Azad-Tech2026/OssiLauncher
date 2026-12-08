package com.ossi.launcher

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import java.io.File

/** The launcher logo uploaded from the phone (PNG in the app's own files). */
object LogoStore {
    fun file(ctx: Context) = File(ctx.filesDir, "logo_custom.png")
    fun hasCustom(ctx: Context) = file(ctx).isFile
    fun reset(ctx: Context) { file(ctx).delete() }
}

/**
 * Change the launcher logo from the phone, like "My photos": a QR code + address, the phone page
 * (/logo on the same little Wi-Fi server) shapes the picture and sends it to the TV.
 */
class LogoActivity : Activity() {
    private lateinit var url: TextView
    private lateinit var status: TextView
    private lateinit var qr: ImageView
    private lateinit var preview: ImageView
    private lateinit var reset: View
    private var ip: String? = null
    private var shownStamp = -1L

    private fun dp(v: Float) = Ui.dp(this, v)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.init(this)
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xFF0B1020.toInt(), 0xFF121833.toInt(), 0xFF0B1020.toInt()))
            setPadding(dp(40f), dp(24f), dp(40f), dp(24f))
        }

        // QR code (white card)
        val card = FrameLayout(this).apply {
            background = GradientDrawable().apply { cornerRadius = dp(20f).toFloat(); setColor(Color.WHITE) }
            setPadding(dp(10f), dp(10f), dp(10f), dp(10f))
            elevation = dp(8f).toFloat()
        }
        qr = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        card.addView(qr, FrameLayout.LayoutParams(dp(220f), dp(220f)))
        val qrCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        qrCol.addView(card)
        qrCol.addView(Ui.text(this, T.s("scan"), 15f, bold = true, color = Ui.accent).apply {
            gravity = Gravity.CENTER; setPadding(0, dp(10f), 0, 0)
        }, LinearLayout.LayoutParams(dp(240f), -2))
        page.addView(qrCol)

        // Texts, current logo, reset
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false }
        col.addView(Ui.text(this, T.s("logo_title"), 28f, bold = true))
        col.addView(Ui.text(this, T.s("logo_open"), 16f, color = 0xCCFFFFFF.toInt()).apply { setPadding(0, dp(14f), 0, dp(6f)) })
        url = Ui.text(this, "…", 23f, bold = true, color = Ui.accent).apply {
            layoutDirection = View.LAYOUT_DIRECTION_LTR; textDirection = View.TEXT_DIRECTION_LTR
        }
        col.addView(url, LinearLayout.LayoutParams(-2, -2))   // sits under the text (right side in Arabic)
        status = Ui.text(this, "", 15f).apply { setPadding(0, dp(8f), 0, 0) }
        col.addView(status)

        // current logo, shown like in the top bar (dark round plate)
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(18f), 0, dp(4f)); clipChildren = false; clipToPadding = false
        }
        val plate = FrameLayout(this).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0x33FFFFFF); setStroke(dp(1f), 0x33FFFFFF) }
        }
        preview = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        plate.addView(preview, FrameLayout.LayoutParams(dp(96f), dp(96f), Gravity.CENTER))
        row.addView(plate, LinearLayout.LayoutParams(dp(116f), dp(116f)))
        val side = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false }
        side.addView(Ui.text(this, T.s("logo_now"), 15f, color = 0xCCFFFFFF.toInt()).apply { setPadding(0, 0, 0, dp(10f)) })
        reset = Ui.navChip(this, T.s("logo_reset"), getDrawable(R.drawable.ic_refresh)) {
            LogoStore.reset(this); refresh(); Ui.toast(this, T.s("logo_done"))
        }
        side.addView(reset)
        row.addView(side, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(20f) })
        col.addView(row)
        col.addView(Ui.text(this, T.s("logo_hint"), 13f, color = 0x88FFFFFF.toInt()).apply { setPadding(0, dp(12f), 0, 0) })
        page.addView(col, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(34f) })

        Ui.direction(page)
        setContentView(page)
        Ui.hideSystemUi(page)
        refresh()
    }

    private fun refresh() {
        preview.setImageDrawable(Ui.logo(this))
        reset.visibility = if (LogoStore.hasCustom(this)) View.VISIBLE else View.GONE
        val stamp = if (LogoStore.hasCustom(this)) LogoStore.file(this).lastModified() else 0L
        if (shownStamp >= 0 && stamp != shownStamp && stamp != 0L) Ui.toast(this, T.s("logo_done"))
        shownStamp = stamp
        if (reset.visibility == View.VISIBLE) reset.requestFocus()
    }

    private val listener = object : PhotoHost.Listener {
        override fun onStatus(port: Int?, error: String?) {
            val address = if (port != null) "http://$ip:$port/logo" else "http://$ip"
            url.text = address
            if (port != null) {
                status.text = T.s("logo_ok"); status.setTextColor(0xFF3DDC84.toInt())
                qr.setImageBitmap(qrBitmap(address, dp(220f)))
            } else {
                status.text = T.f("srv_err", error ?: "?"); status.setTextColor(0xFFFF5370.toInt())
            }
        }
        override fun onPhotosChanged() = refresh()   // also called when a logo arrives
    }

    override fun onStart() {
        super.onStart()
        ip = PhotoHost.localIp()
        if (ip == null) { url.text = T.s("no_wifi"); return }
        PhotoHost.acquire(this, listener)
    }

    override fun onStop() {
        if (ip != null) PhotoHost.release(listener)
        super.onStop()
    }

    private fun qrBitmap(text: String, size: Int): Bitmap? = try {
        val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, mapOf(EncodeHintType.MARGIN to 1))
        val px = IntArray(m.width * m.height)
        for (y in 0 until m.height) for (x in 0 until m.width) px[y * m.width + x] = if (m.get(x, y)) Color.BLACK else Color.WHITE
        Bitmap.createBitmap(px, m.width, m.height, Bitmap.Config.RGB_565)
    } catch (_: Throwable) { null }
}
