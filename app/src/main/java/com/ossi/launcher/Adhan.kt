package com.ossi.launcher

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout

/**
 * Automatic adhan: an alarm for the next prayer; when it rings the adhan plays over any app
 * (other sound pauses meanwhile), with a small card on screen. OK or Back stops it.
 */
object Adhan {
    val auto get() = Prefs.int("adhanOn", 0) == 0
    /** 0 = over all apps, 1 = only while the launcher is on screen */
    val everywhere get() = Prefs.int("adhanWhere", 0) == 0
    val volume get() = intArrayOf(40, 60, 80, 100)[Prefs.int("adhanVol", 2).coerceIn(0, 3)]
    /** fajr: 0 adhan, 1 short beep only, 2 nothing */
    val fajrMode get() = Prefs.int("adhanFajr", 0)

    @Volatile var launcherVisible = false

    /** Sets the alarm for the next prayer (called on boot, on launcher start and after each adhan). */
    fun schedule(ctx: Context) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        am.cancel(PendingIntent.getBroadcast(ctx, 7, Intent(ctx, AdhanReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
        Prefs.init(ctx)
        if (!auto) return
        val p = Prayer.place() ?: return
        val (idx, at) = Prayer.nextAdhan(p)
        // the prayer and its time travel WITH the alarm, so a late alarm can't announce another prayer
        val pi = PendingIntent.getBroadcast(ctx, 7,
            Intent(ctx, AdhanReceiver::class.java).putExtra("idx", idx).putExtra("at", at),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        try {
            if (Build.VERSION.SDK_INT >= 23) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            else am.setExact(AlarmManager.RTC_WAKEUP, at, pi)
        } catch (_: Throwable) {
            am.set(AlarmManager.RTC_WAKEUP, at, pi)
        }
    }

    fun stop(ctx: Context) { ctx.stopService(Intent(ctx, AdhanService::class.java)) }
}

class AdhanReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        Prefs.init(ctx)
        val idx = intent.getIntExtra("idx", -1)
        val at = intent.getLongExtra("at", 0L)
        val late = System.currentTimeMillis() - at
        val pm = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager
        // Only right at prayer time: an alarm the Fire TV delivers late (it was asleep) is skipped,
        // so the adhan never sounds at a wrong time. TV switched off: no sound either.
        val play = idx in 0..5 && at > 0 && late in -60_000L..3 * 60_000L &&
                pm.isInteractive && Adhan.auto && (Adhan.everywhere || Adhan.launcherVisible) &&
                !(idx == 0 && Adhan.fajrMode == 2)
        android.util.Log.i("OssiAdhan", "alarm idx=$idx late=${late / 1000}s play=$play")
        if (play) {
            val i = Intent(ctx, AdhanService::class.java).putExtra("idx", idx)
            try {
                if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
            } catch (_: Throwable) { }
        }
        Adhan.schedule(ctx)
    }
}

class AdhanService : Service() {
    private var player: MediaPlayer? = null
    private var overlay: View? = null
    private var focus: AudioFocusRequest? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Prefs.init(this)
        startForeground(41, notification())
        val idx = intent?.getIntExtra("idx", -1) ?: -1
        val preview = intent?.getBooleanExtra("preview", false) ?: false
        play(idx, preview)
        return START_NOT_STICKY
    }

    private fun notification(): Notification {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        return if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(NotificationChannel("adhan", "Adhan", NotificationManager.IMPORTANCE_LOW))
            Notification.Builder(this, "adhan").setSmallIcon(R.mipmap.ic_launcher).setContentTitle(T.s("adhan")).build()
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this).setSmallIcon(R.mipmap.ic_launcher).setContentTitle(T.s("adhan")).build()
        }
    }

    private fun play(idx: Int, preview: Boolean) {
        release()
        Radio.pauseForAdhan()   // the radio stops for the adhan and stays stopped until ⏯
        val am = getSystemService(AUDIO_SERVICE) as AudioManager
        val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
        // Ask other apps (Ossi TV, YouTube…) to pause while the adhan plays.
        if (Build.VERSION.SDK_INT >= 26) {
            focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(attrs).build()
            am.requestAudioFocus(focus!!)
        } else {
            @Suppress("DEPRECATION")
            am.requestAudioFocus(null, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        }
        val shortOnly = idx == 0 && Adhan.fajrMode == 1 && !preview
        try {
            val mp = MediaPlayer.create(this, R.raw.adhan, attrs, am.generateAudioSessionId()) ?: run { stopSelf(); return }
            val v = Adhan.volume / 100f
            mp.setVolume(v, v)
            mp.setOnCompletionListener { stopSelf() }
            mp.start()
            player = mp
            if (shortOnly) android.os.Handler(mainLooper).postDelayed({ stopSelf() }, 15_000)
        } catch (_: Throwable) { stopSelf(); return }
        if (!preview) showOverlay(idx)
    }

    /** Small card at the top: "Adhan – Dhuhr · OK to stop". Takes the remote's keys while shown. */
    private fun showOverlay(idx: Int) {
        if (Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(this)) return
        val wm = getSystemService(WINDOW_SERVICE) as WindowManager
        fun dp(v: Float) = Ui.dp(this, v)
        val card = object : LinearLayout(this) {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                if (event.action == KeyEvent.ACTION_UP && event.keyCode in STOP_KEYS) { stopSelf(); return true }
                return event.keyCode in STOP_KEYS || super.dispatchKeyEvent(event)
            }
        }
        card.orientation = LinearLayout.HORIZONTAL
        card.gravity = Gravity.CENTER_VERTICAL
        card.setPadding(dp(18f), dp(12f), dp(22f), dp(12f))
        card.background = GradientDrawable().apply {
            cornerRadius = dp(22f).toFloat(); setColor(0xF00C1A3A.toInt()); setStroke(dp(2f), 0xFFD6B26A.toInt())
        }
        card.isFocusable = true; card.isFocusableInTouchMode = true
        Ui.direction(card)
        card.addView(ImageView(this).apply { setImageResource(R.drawable.ic_prayer) }, LinearLayout.LayoutParams(dp(48f), dp(48f)).apply { marginEnd = dp(14f) })
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val name = if (idx in 0..5) T.s(Prayer.NAMES[idx]) else ""
        col.addView(Ui.text(this, T.f("adhan_now", name), 20f, bold = true, color = 0xFFFFE7A8.toInt()))
        col.addView(Ui.text(this, T.s("adhan_stop"), 13f, color = 0xCCFFFFFF.toInt()))
        card.addView(col)
        @Suppress("DEPRECATION")
        val type = if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                   else WindowManager.LayoutParams.TYPE_PHONE
        val lp = WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            type, WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL, PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL; y = dp(30f)
        }
        try { wm.addView(card, lp); overlay = card; card.requestFocus() } catch (_: Throwable) { }
    }

    private fun release() {
        player?.let { try { it.stop() } catch (_: Throwable) {}; it.release() }
        player = null
        overlay?.let { try { (getSystemService(WINDOW_SERVICE) as WindowManager).removeView(it) } catch (_: Throwable) {} }
        overlay = null
        val am = getSystemService(AUDIO_SERVICE) as AudioManager
        if (Build.VERSION.SDK_INT >= 26) focus?.let { am.abandonAudioFocusRequest(it) }
        else abandonOld(am)
        focus = null
    }

    @Suppress("DEPRECATION")
    private fun abandonOld(am: AudioManager) { am.abandonAudioFocus(null) }

    override fun onDestroy() {
        release()
        super.onDestroy()
    }

    companion object {
        val STOP_KEYS = setOf(KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER)
        fun preview(ctx: Context) {
            val i = Intent(ctx, AdhanService::class.java).putExtra("preview", true)
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
        }
    }
}
