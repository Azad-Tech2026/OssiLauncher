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

    // Internet photos (PhotoCloud): poll every 10 s while a launcher screen is visible.
    private var appCtx: Context? = null
    @Volatile private var polling = false
    private val cloudPoll = object : Runnable {
        override fun run() {
            val ctx = appCtx ?: return
            if (!polling) {
                polling = true
                Thread {
                    val n = try { PhotoCloud.pollOnce(ctx) } catch (_: Throwable) { 0 }
                    polling = false
                    if (n > 0) main.post { listeners.toList().forEach { it.onPhotosChanged() } }
                }.apply { isDaemon = true; start() }
            }
            if (users > 0) main.postDelayed(this, 10_000L)
        }
    }

    fun acquire(ctx: Context, l: Listener? = null) {
        main.removeCallbacks(stopper)
        users++
        if (l != null) { listeners += l; if (port != null || error != null) l.onStatus(port, error) }
        if (server == null) start(ctx.applicationContext)
        appCtx = ctx.applicationContext
        main.removeCallbacks(cloudPoll)
        main.post(cloudPoll)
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
            onVisit = { from -> main.post { listeners.toList().forEach { it.onVisit(from) } } })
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
        server?.stop(); server = null
        port = null; error = null
        try { wifiLock?.release() } catch (_: Throwable) { }
        wifiLock = null
    }
}
