package com.ossi.launcher

import android.app.Activity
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
import java.net.Inet4Address
import java.net.NetworkInterface
import java.text.SimpleDateFormat
import java.util.Date

/**
 * Shows a QR code + address to open on the phone. The upload server runs only while this
 * screen is open, and the screen shows whether the phone actually reached it.
 */
class PhotosActivity : Activity() {
    private lateinit var count: TextView
    private lateinit var url: TextView
    private lateinit var status: TextView
    private lateinit var visit: TextView
    private lateinit var qr: ImageView

    private fun dp(v: Float) = Ui.dp(this, v)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.init(this)
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setBackgroundColor(0xFF0B1020.toInt())
            setPadding(dp(36f), dp(24f), dp(36f), dp(24f))
        }

        // Two QR codes: at home (same Wi-Fi, full management) and from anywhere (internet)
        fun qrColumn(label: String): Pair<LinearLayout, ImageView> {
            val card = FrameLayout(this).apply {
                background = GradientDrawable().apply { cornerRadius = dp(20f).toFloat(); setColor(Color.WHITE) }
                setPadding(dp(10f), dp(10f), dp(10f), dp(10f))
                elevation = dp(8f).toFloat()
            }
            val iv = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
            card.addView(iv, FrameLayout.LayoutParams(dp(180f), dp(180f)))
            val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
            col.addView(card)
            col.addView(Ui.text(this, label, 15f, bold = true, color = Ui.accent).apply {
                gravity = Gravity.CENTER; setPadding(0, dp(10f), 0, 0)
            }, LinearLayout.LayoutParams(dp(200f), -2))
            return col to iv
        }
        val (homeCol, homeQr) = qrColumn(T.s("qr_home"))
        val (cloudCol, cloudQr) = qrColumn(T.s("qr_cloud"))
        qr = homeQr
        cloudQr.setImageBitmap(qrBitmap(PhotoCloud.link(this), dp(180f)))
        val qrs = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        qrs.addView(homeCol)
        qrs.addView(cloudCol, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(24f) })
        page.addView(qrs)

        // Texts
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(Ui.text(this, T.s("photos_title"), 28f, bold = true))
        col.addView(Ui.text(this, T.s("photos_open"), 17f, color = 0xCCFFFFFF.toInt()).apply { setPadding(0, dp(18f), 0, dp(6f)) })
        url = Ui.text(this, "…", 24f, bold = true, color = Ui.accent).apply {
            layoutDirection = View.LAYOUT_DIRECTION_LTR; textDirection = View.TEXT_DIRECTION_LTR
        }
        col.addView(url)
        status = Ui.text(this, "", 16f).apply { setPadding(0, dp(10f), 0, 0) }
        col.addView(status)
        visit = Ui.text(this, T.s("srv_wait"), 16f, color = 0xFFFFC857.toInt()).apply { setPadding(0, dp(6f), 0, 0) }
        col.addView(visit)
        count = Ui.text(this, "", 17f, color = 0xCCFFFFFF.toInt()).apply { setPadding(0, dp(16f), 0, 0) }
        col.addView(count)
        col.addView(Ui.text(this, T.s("photos_hint"), 14f, color = 0x99FFFFFF.toInt()).apply { setPadding(0, dp(10f), 0, 0) })
        col.addView(Ui.text(this, T.s("srv_tip"), 13f, color = 0x77FFFFFF).apply { setPadding(0, dp(12f), 0, 0) })
        page.addView(col, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(30f) })

        Ui.direction(page)
        setContentView(page)
        Ui.hideSystemUi(page)
        updateCount()
    }

    private var ip: String? = null
    private val timeFmt by lazy { SimpleDateFormat("HH:mm:ss", T.locale()) }

    private val listener = object : PhotoHost.Listener {
        override fun onStatus(port: Int?, error: String?) {
            val address = if (port != null) "http://$ip:$port" else "http://$ip"
            url.text = address
            if (port != null) {
                status.text = T.s("srv_ok"); status.setTextColor(0xFF3DDC84.toInt())
                qr.setImageBitmap(qrBitmap(address, dp(180f)))
            } else {
                status.text = T.f("srv_err", error ?: "?"); status.setTextColor(0xFFFF5370.toInt())
            }
        }
        override fun onVisit(from: String) {
            visit.text = T.f("srv_visit", from, timeFmt.format(Date()))
            visit.setTextColor(0xFF3DDC84.toInt())
        }
        override fun onPhotosChanged() = updateCount()
    }

    override fun onStart() {
        super.onStart()
        ip = localIp()
        if (ip == null) { url.text = T.s("no_wifi"); return }
        PhotoHost.acquire(this, listener)
    }

    override fun onStop() {
        if (ip != null) PhotoHost.release(listener)
        super.onStop()
    }

    private fun updateCount() {
        count.text = T.f("photos_count", Photos.list(this).size, Photos.intervalSec(this))
    }

    private fun qrBitmap(text: String, size: Int): Bitmap? = try {
        val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, mapOf(EncodeHintType.MARGIN to 1))
        val px = IntArray(m.width * m.height)
        for (y in 0 until m.height) for (x in 0 until m.width) px[y * m.width + x] = if (m.get(x, y)) Color.BLACK else Color.WHITE
        Bitmap.createBitmap(px, m.width, m.height, Bitmap.Config.RGB_565)
    } catch (_: Throwable) { null }

    /** Wi-Fi (wlan) address first, then Ethernet, then anything private. */
    private fun localIp(): String? = try {
        val ifs = NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback && !it.isVirtual }
        fun addr(i: NetworkInterface) = i.inetAddresses.toList().filterIsInstance<Inet4Address>().firstOrNull { it.isSiteLocalAddress }
        (ifs.filter { it.name.startsWith("wlan") } + ifs.filter { it.name.startsWith("eth") } + ifs)
            .firstNotNullOfOrNull { addr(it) }?.hostAddress
    } catch (_: Throwable) { null }
}
