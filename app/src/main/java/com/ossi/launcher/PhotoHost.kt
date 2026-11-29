package com.ossi.launcher

import android.content.Context
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.Looper

/**
 * Keeps the photo upload server alive while any launcher screen is visible (and 10 minutes after),
 * and holds a Wi-Fi lock so the Fire TV's Wi-Fi doesn't fall into power-save and become
 * "unreachable" for the phone on the second visit.
 */
object PhotoHost {
    interface Listener {
        fun onStatus(port: Int?, error: String?) {}
        fun onVisit(from: String) {}
        fun onPhotosChanged() {}
    }

    private val main = Handler(Looper.getMainLooper())
    private var server: PhotoServer? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private val listeners = LinkedHashSet<Listener>()
    private var users = 0

    var port: Int? = null; private set
    var error: String? = null; private set

    private val stopper = Runnable { stopNow() }

    // Keeps phones able to find the TV on the Wi-Fi: the TV regularly "knocks" on the phones
    // that visited (and, every 20 s, on the whole home network). Each knock makes the phone
    // re-learn where the TV is, which fixes "address unreachable" on the second visit.
    private var appCtx: Context? = null
    private val visitors = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val knockPool = java.util.concurrent.Executors.newFixedThreadPool(24)
    private var lastSweep = 0L
    private val knocker = object : Runnable {
        override fun run() {
            if (server == null) return
            for (ip in visitors) knock(ip)
            val now = System.currentTimeMillis()
            if (now - lastSweep > 20_000L) { lastSweep = now; sweep() }
            main.postDelayed(this, 3_000L)
        }
    }

    private fun knock(ip: String) = knockPool.execute {
        try { java.net.InetAddress.getByName(ip).isReachable(300) } catch (_: Throwable) { }
    }

    private fun sweep() {
        val me = localIp() ?: return
        val base = me.substringBeforeLast('.')
        for (i in 1..254) { val ip = "$base.$i"; if (ip != me) knock(ip) }
    }

    fun localIp(): String? = try {
        val ifs = java.net.NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback && !it.isVirtual }
        fun addr(i: java.net.NetworkInterface) = i.inetAddresses.toList().filterIsInstance<java.net.Inet4Address>().firstOrNull { it.isSiteLocalAddress }
        (ifs.filter { it.name.startsWith("wlan") } + ifs.filter { it.name.startsWith("eth") } + ifs)
            .firstNotNullOfOrNull { addr(it) }?.hostAddress
    } catch (_: Throwable) { null }

    fun acquire(ctx: Context, l: Listener? = null) {
        main.removeCallbacks(stopper)
        users++
        if (l != null) { listeners += l; if (port != null || error != null) l.onStatus(port, error) }
        if (server == null) start(ctx.applicationContext)
        appCtx = ctx.applicationContext
        main.removeCallbacks(knocker)
        main.post(knocker)
    }

    fun release(l: Listener? = null) {
        if (l != null) listeners -= l
        users = (users - 1).coerceAtLeast(0)
        if (users == 0) { main.removeCallbacks(stopper); main.postDelayed(stopper, 10 * 60_000L) }
    }

    private fun start(app: Context) {
        try {
            val wm = app.getSystemService(Context.WIFI_SERVICE) as WifiManager
            @Suppress("DEPRECATION")
            val mode = if (Build.VERSION.SDK_INT >= 29) WifiManager.WIFI_MODE_FULL_LOW_LATENCY else WifiManager.WIFI_MODE_FULL_HIGH_PERF
            wifiLock = wm.createWifiLock(mode, "ossi:photos").apply { setReferenceCounted(false); acquire() }
        } catch (_: Throwable) { }
        port = null; error = null
        val s = PhotoServer(app,
            onChange = { main.post { listeners.toList().forEach { it.onPhotosChanged() } } },
            onVisit = { from -> visitors += from; main.post { listeners.toList().forEach { it.onVisit(from) } } })
        server = s
        s.start { p, err ->
            main.post {
                port = p; error = err
                if (p == null) server = null
                listeners.toList().forEach { it.onStatus(p, err) }
            }
        }
    }

    private fun stopNow() {
        main.removeCallbacks(knocker)
        server?.stop(); server = null
        port = null; error = null
        try { wifiLock?.release() } catch (_: Throwable) { }
        wifiLock = null
    }
}
