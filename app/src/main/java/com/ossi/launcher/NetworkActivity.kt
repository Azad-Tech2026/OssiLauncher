package com.ossi.launcher

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.GradientDrawable
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.URL
import java.util.Locale
import kotlin.concurrent.thread

/**
 * Wi-Fi & Internet: connection status, network name, signal, band, link speed, IPs,
 * and an automatic speed test (ping, download, upload) as soon as the screen opens.
 */
class NetworkActivity : Activity() {

    private val main = Handler(Looper.getMainLooper())
    private lateinit var speed: TextView
    private lateinit var unit: TextView
    private lateinit var phase: TextView
    private lateinit var bar: ProgressBar
    private lateinit var info: LinearLayout
    private val values = HashMap<String, TextView>()
    @Volatile private var testing = false
    @Volatile private var alive = true

    private fun dp(v: Float) = Ui.dp(this, v)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.init(this)
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xFF0B1020.toInt(), 0xFF121833.toInt(), 0xFF0B1020.toInt()))
            setPadding(dp(40f), dp(30f), dp(40f), dp(30f))
        }
        Ui.direction(page)

        // Left/first: big speed card
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = GradientDrawable().apply { cornerRadius = dp(26f).toFloat(); setColor(0x14FFFFFF) }
            setPadding(dp(26f), dp(26f), dp(26f), dp(26f))
            clipChildren = false; clipToPadding = false
        }
        card.addView(Ui.text(this, T.s("net_title"), 24f, bold = true).apply { gravity = Gravity.CENTER })
        speed = Ui.text(this, "—", 86f, color = Ui.accent).apply { typeface = Fonts.light(); gravity = Gravity.CENTER; includeFontPadding = false }
        card.addView(speed, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(18f) })
        unit = Ui.text(this, "Mbps", 18f, color = 0xCCFFFFFF.toInt()).apply { gravity = Gravity.CENTER }
        card.addView(unit)
        bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100; progress = 0
            progressTintList = android.content.res.ColorStateList.valueOf(Ui.accent)
        }
        card.addView(bar, LinearLayout.LayoutParams(dp(280f), dp(8f)).apply { topMargin = dp(18f) })
        phase = Ui.text(this, "", 16f, color = 0xDDFFFFFF.toInt()).apply { gravity = Gravity.CENTER; setPadding(0, dp(12f), 0, 0) }
        card.addView(phase)

        val buttons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; clipChildren = false; clipToPadding = false; setPadding(dp(6f), dp(6f), dp(6f), dp(6f)) }
        buttons.addView(Ui.navChip(this, T.s("net_again"), getDrawable(R.drawable.ic_update)) { startTest() })
        buttons.addView(Ui.navChip(this, T.s("net_sys"), getDrawable(R.drawable.ic_wifi)) {
            try { startActivity(Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Throwable) { }
        })
        card.addView(buttons, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(24f) })
        page.addView(card, LinearLayout.LayoutParams(dp(420f), -1))

        // Second: details
        // compact rows: all ten (down to "upload") fit on the TV screen; a scroll view as a safety net
        info = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(30f), dp(4f), dp(10f), dp(4f)) }
        for (k in listOf("net_status", "net_name", "net_signal", "net_band", "net_link", "net_ip", "net_gw", "net_ping", "net_down", "net_up")) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(16f), dp(7f), dp(16f), dp(7f))
                // download & upload stand out a little: they are the test results
                val result = k == "net_down" || k == "net_up"
                background = GradientDrawable().apply { cornerRadius = dp(12f).toFloat(); setColor(if (result) 0x1FFFFFFF else 0x0FFFFFFF) }
            }
            row.addView(Ui.text(this, T.s(k), 15f, color = 0xCCFFFFFF.toInt()).apply { includeFontPadding = false }, LinearLayout.LayoutParams(0, -2, 1f))
            val v = Ui.text(this, "…", 15f, bold = true).apply { textDirection = View.TEXT_DIRECTION_LOCALE; includeFontPadding = false }
            row.addView(v)
            values[k] = v
            info.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(4f) })
        }
        val infoScroll = android.widget.ScrollView(this).apply { isVerticalScrollBarEnabled = false; isFillViewport = true; addView(info) }
        page.addView(infoScroll, LinearLayout.LayoutParams(0, -1, 1f))

        setContentView(page)
        Ui.hideSystemUi(page)
        buttons.post { buttons.getChildAt(0)?.requestFocus() }

        // Network name needs location permission on Android 10+.
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            try { requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION), 1) } catch (_: Throwable) { }
        }
        refreshInfo()
        startTest()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        refreshInfo()
    }

    override fun onDestroy() { alive = false; super.onDestroy() }

    private fun set(key: String, v: String, color: Int = 0xFFFFFFFF.toInt()) {
        values[key]?.apply { text = v; setTextColor(color) }
    }

    // ---------------- connection info ----------------

    @Suppress("DEPRECATION")
    private fun refreshInfo() {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = cm.getNetworkCapabilities(cm.activeNetwork)
        val connected = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
        val onWifi = caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        val onEth = caps?.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) == true
        set("net_status", T.s(if (connected) "net_connected" else "net_disconnected"),
            if (connected) 0xFF3DDC84.toInt() else 0xFFFF5370.toInt())

        val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val wi = try { wm.connectionInfo } catch (_: Throwable) { null }
        if (onEth) {
            set("net_name", T.s("net_ethernet"))
            set("net_signal", "—"); set("net_band", "—"); set("net_link", "—")
        } else if (onWifi && wi != null) {
            val ssid = wi.ssid?.trim('"')
            set("net_name", if (ssid.isNullOrBlank() || ssid == "<unknown ssid>") T.s("net_unknown") else ssid)
            val pct = WifiManager.calculateSignalLevel(wi.rssi, 101).coerceIn(0, 100)
            val q = when { pct >= 75 -> "sig_excellent"; pct >= 50 -> "sig_good"; pct >= 30 -> "sig_fair"; else -> "sig_weak" }
            set("net_signal", "$pct%  ·  ${T.s(q)}  (${wi.rssi} dBm)",
                if (pct >= 50) 0xFF3DDC84.toInt() else if (pct >= 30) 0xFFFFC857.toInt() else 0xFFFF5370.toInt())
            val f = wi.frequency
            set("net_band", when { f >= 5900 -> "6 GHz"; f >= 4900 -> "5 GHz"; f > 0 -> "2.4 GHz"; else -> "—" })
            set("net_link", if (wi.linkSpeed > 0) "${wi.linkSpeed} Mbps" else "—")
        } else {
            set("net_name", "—"); set("net_signal", "—"); set("net_band", "—"); set("net_link", "—")
        }
        set("net_ip", localIp() ?: "—")
        val gw = try { wm.dhcpInfo?.gateway ?: 0 } catch (_: Throwable) { 0 }
        set("net_gw", if (gw != 0) intToIp(gw) else "—")
    }

    private fun intToIp(i: Int) = "${i and 0xFF}.${i shr 8 and 0xFF}.${i shr 16 and 0xFF}.${i shr 24 and 0xFF}"

    private fun localIp(): String? = try {
        val ifs = NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback && !it.isVirtual }
        fun addr(i: NetworkInterface) = i.inetAddresses.toList().filterIsInstance<Inet4Address>().firstOrNull { it.isSiteLocalAddress }
        (ifs.filter { it.name.startsWith("wlan") } + ifs.filter { it.name.startsWith("eth") } + ifs)
            .firstNotNullOfOrNull { addr(it) }?.hostAddress
    } catch (_: Throwable) { null }

    // ---------------- speed test ----------------

    private fun fmt(mbps: Double) = String.format(Locale.US, if (mbps >= 100) "%.0f" else "%.1f", mbps)

    private fun ui(block: () -> Unit) = main.post { if (alive) block() }

    private fun startTest() {
        if (testing) return
        testing = true
        set("net_ping", "…"); set("net_down", "…"); set("net_up", "…")
        speed.text = "—"; bar.progress = 0
        phase.text = T.s("net_testing_ping")
        refreshInfo()
        thread(isDaemon = true) {
            try {
                // 1) Ping (best of 4 small requests)
                var best = Long.MAX_VALUE
                repeat(4) {
                    val t0 = SystemClock.elapsedRealtime()
                    val c = open("https://speed.cloudflare.com/__down?bytes=0")
                    c.inputStream.use { it.readBytes() }; c.disconnect()
                    best = minOf(best, SystemClock.elapsedRealtime() - t0)
                }
                ui { set("net_ping", "$best ms", if (best < 40) 0xFF3DDC84.toInt() else if (best < 100) 0xFFFFC857.toInt() else 0xFFFF5370.toInt()) }

                // 2) Download: up to 8 s or 60 MB, live number
                ui { phase.text = T.s("net_testing") }
                val down = measureDownload()
                ui { set("net_down", "${fmt(down)} Mbps", 0xFF3DDC84.toInt()) }

                // 3) Upload: up to 6 s, 1 MB chunks
                ui { phase.text = T.s("net_testing_up"); speed.text = "—"; bar.progress = 0 }
                val up = measureUpload()
                ui {
                    set("net_up", "${fmt(up)} Mbps", 0xFF3DDC84.toInt())
                    speed.text = fmt(down); bar.progress = 100
                    phase.text = T.s("net_done") + "  ·  ↓ ${fmt(down)}  ↑ ${fmt(up)} Mbps"
                }
            } catch (_: Throwable) {
                ui { phase.text = T.s("net_fail"); phase.setTextColor(0xFFFF5370.toInt()) }
            } finally {
                testing = false
            }
        }
    }

    private fun open(u: String): HttpURLConnection =
        (URL(u).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8000; readTimeout = 10000; useCaches = false
            setRequestProperty("Cache-Control", "no-cache")
        }

    private fun measureDownload(): Double {
        val limitMs = 8000L
        val c = open("https://speed.cloudflare.com/__down?bytes=60000000")
        val buf = ByteArray(64 * 1024)
        var bytes = 0L
        val t0 = SystemClock.elapsedRealtime()
        var lastUi = t0
        c.inputStream.use { inp ->
            while (alive) {
                val n = inp.read(buf); if (n < 0) break
                bytes += n
                val now = SystemClock.elapsedRealtime()
                if (now - lastUi > 200) {
                    lastUi = now
                    val mbps = bytes * 8.0 / ((now - t0).coerceAtLeast(1) / 1000.0) / 1_000_000
                    val pct = ((now - t0) * 100 / limitMs).toInt()
                    ui { speed.text = fmt(mbps); bar.progress = pct }
                }
                if (now - t0 > limitMs) break
            }
        }
        c.disconnect()
        val secs = (SystemClock.elapsedRealtime() - t0).coerceAtLeast(1) / 1000.0
        return bytes * 8.0 / secs / 1_000_000
    }

    private fun measureUpload(): Double {
        val limitMs = 6000L
        val chunk = ByteArray(1_000_000) { (it * 31).toByte() }
        var bytes = 0L
        val t0 = SystemClock.elapsedRealtime()
        while (alive && SystemClock.elapsedRealtime() - t0 < limitMs) {
            val c = open("https://speed.cloudflare.com/__up").apply {
                requestMethod = "POST"; doOutput = true
                setFixedLengthStreamingMode(chunk.size)
                setRequestProperty("Content-Type", "application/octet-stream")
            }
            c.outputStream.use { it.write(chunk) }
            c.inputStream.use { it.readBytes() }
            c.disconnect()
            bytes += chunk.size
            val now = SystemClock.elapsedRealtime()
            val mbps = bytes * 8.0 / ((now - t0).coerceAtLeast(1) / 1000.0) / 1_000_000
            val pct = ((now - t0) * 100 / limitMs).toInt()
            ui { speed.text = fmt(mbps); bar.progress = pct }
        }
        val secs = (SystemClock.elapsedRealtime() - t0).coerceAtLeast(1) / 1000.0
        return bytes * 8.0 / secs / 1_000_000
    }
}
