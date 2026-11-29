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
    private lateinit var url: TextView
    private lateinit var status: TextView

    private fun dp(v: Float) = Ui.dp(this, v)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.init(this)
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(0xFF0B1020.toInt())
            setPadding(dp(60f), 0, dp(60f), 0)
        }
        page.addView(Ui.text(this, T.s("photos_title"), 34f, bold = true).apply { gravity = Gravity.CENTER })
        page.addView(Ui.text(this, T.s("photos_open"), 20f, color = 0xCCFFFFFF.toInt()).apply {
            gravity = Gravity.CENTER; setPadding(0, dp(24f), 0, dp(12f))
        })
        url = Ui.text(this, "…", 44f, bold = true, color = Ui.accent).apply {
            gravity = Gravity.CENTER; layoutDirection = View.LAYOUT_DIRECTION_LTR; textDirection = View.TEXT_DIRECTION_LTR
        }
        page.addView(url)
        status = Ui.text(this, "", 17f).apply { gravity = Gravity.CENTER; setPadding(0, dp(10f), 0, 0) }
        page.addView(status)
        count = Ui.text(this, "", 20f, color = 0xCCFFFFFF.toInt()).apply { gravity = Gravity.CENTER; setPadding(0, dp(22f), 0, 0) }
        page.addView(count)
        page.addView(Ui.text(this, T.s("photos_hint"), 16f, color = 0x99FFFFFF.toInt()).apply {
            gravity = Gravity.CENTER; setPadding(0, dp(14f), 0, 0)
        })
        page.addView(Ui.text(this, T.s("srv_tip"), 14f, color = 0x77FFFFFF).apply {
            gravity = Gravity.CENTER; setPadding(0, dp(18f), 0, 0)
        })
        Ui.direction(page)
        setContentView(page)
        Ui.hideSystemUi(page)
        updateCount()
    }

    override fun onStart() {
        super.onStart()
        val ip = localIp()
        if (ip == null) { url.text = T.s("no_wifi"); return }
        val srv = PhotoServer(applicationContext) { runOnUiThread { updateCount() } }
        server = srv
        srv.start { port, err ->
            runOnUiThread {
                if (port != null) {
                    url.text = "http://$ip:$port"
                    status.text = T.s("srv_ok"); status.setTextColor(0xFF3DDC84.toInt())
                } else {
                    url.text = "http://$ip"
                    status.text = T.f("srv_err", err ?: "?"); status.setTextColor(0xFFFF5370.toInt())
                }
            }
        }
    }

    override fun onStop() {
        server?.stop(); server = null
        super.onStop()
    }

    private fun updateCount() {
        count.text = T.f("photos_count", Photos.list(this).size, Photos.intervalSec(this))
    }

    /** Wi-Fi (wlan) address first, then Ethernet, then anything private. */
    private fun localIp(): String? = try {
        val ifs = NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback && !it.isVirtual }
        fun addr(i: NetworkInterface) = i.inetAddresses.toList().filterIsInstance<Inet4Address>().firstOrNull { it.isSiteLocalAddress }
        (ifs.filter { it.name.startsWith("wlan") } + ifs.filter { it.name.startsWith("eth") } + ifs)
            .firstNotNullOfOrNull { addr(it) }?.hostAddress
    } catch (_: Throwable) { null }
}
