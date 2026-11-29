package com.ossi.launcher

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import java.net.Inet4Address
import java.net.NetworkInterface

/** Shows the address to open on the phone; the upload server runs only while this screen is open. */
class PhotosActivity : Activity() {
    private var server: PhotoServer? = null
    private lateinit var count: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val ctx = this
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setBackgroundColor(0xFF0B1020.toInt())
        }
        val ip = localIp()
        page.addView(Ui.text(this, "صور الشاشة الرئيسية", 34f, bold = true).apply { gravity = Gravity.CENTER })
        page.addView(Ui.text(this, "افتح هالعنوان بمتصفح الموبايل (لازم يكون على نفس الواي فاي):", 20f,
            color = 0xCCFFFFFF.toInt()).apply {
            gravity = Gravity.CENTER; setPadding(0, Ui.dp(ctx, 24f), 0, Ui.dp(ctx, 12f))
        })
        val url = if (ip != null) "http://$ip:${PhotoServer.PORT}" else "ما في اتصال واي فاي"
        page.addView(Ui.text(this, url, 44f, bold = true, color = Ui.CYAN).apply {
            gravity = Gravity.CENTER; layoutDirection = View.LAYOUT_DIRECTION_LTR; textDirection = View.TEXT_DIRECTION_LTR
        })
        count = Ui.text(this, "", 20f, color = 0xCCFFFFFF.toInt()).apply {
            gravity = Gravity.CENTER; setPadding(0, Ui.dp(ctx, 28f), 0, 0)
        }
        page.addView(count)
        page.addView(Ui.text(this, "من الموبايل بتقدر تضيف صور، تحذفها، وتختار كل قديش تتبدّل.\nاضغط رجوع لما تخلص.", 17f,
            color = 0x99FFFFFF.toInt()).apply { gravity = Gravity.CENTER; setPadding(0, Ui.dp(ctx, 16f), 0, 0) })
        setContentView(page)
        Ui.hideSystemUi(page)
        updateCount()
    }

    override fun onStart() {
        super.onStart()
        server = PhotoServer(applicationContext) { runOnUiThread { updateCount() } }.also { it.start() }
    }

    override fun onStop() {
        server?.stop(); server = null
        super.onStop()
    }

    private fun updateCount() {
        count.text = "عدد الصور: ${Photos.list(this).size} · التبديل كل ${Photos.intervalSec(this)} ثانية"
    }

    private fun localIp(): String? = try {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList() }
            .filterIsInstance<Inet4Address>()
            .firstOrNull { it.isSiteLocalAddress }?.hostAddress
    } catch (_: Throwable) { null }
}
