package com.ossi.launcher

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent

/**
 * Watches for Amazon's home screen coming to the front (Home button, boot, app exit)
 * and immediately brings Ossi Launcher up instead. Enabled once via ADB.
 */
class HomeWatchService : AccessibilityService() {
    private var lastLaunch = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        // Service starts during boot: show our home right away.
        launchHome()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg !in AMAZON_HOME) return
        // Fire TV settings, the Appstore and other pages live inside Amazon's launcher app too.
        // Only its real home screen (…HomeActivity…) is replaced; every other page stays open.
        val cls = event.className?.toString() ?: return
        if (!cls.contains("Home", ignoreCase = true)) return
        if (SystemClock.elapsedRealtime() < pausedUntil) return
        launchHome()
    }

    /**
     * Catch the remote's Home button before the system sees it. If the system handles Home,
     * Android blocks other apps from opening for ~5 seconds ("app switch protection"), which is
     * why Amazon's screen showed first. Short press = Ossi Launcher, long press = Fire TV settings.
     */
    private var homeDown = 0L
    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode != KeyEvent.KEYCODE_HOME) return false
        when (event.action) {
            KeyEvent.ACTION_DOWN -> if (event.repeatCount == 0) homeDown = SystemClock.elapsedRealtime()
            KeyEvent.ACTION_UP -> {
                val held = SystemClock.elapsedRealtime() - homeDown
                if (held > 700) openSettings() else { lastLaunch = 0; launchHome() }
            }
        }
        return true
    }

    private fun openSettings() {
        pause()
        try {
            startActivity(Intent(android.provider.Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Throwable) { }
    }

    override fun onInterrupt() {}

    private fun launchHome() {
        val now = SystemClock.elapsedRealtime()
        if (now - lastLaunch < 400) return
        lastLaunch = now
        try {
            startActivity(Intent(this, MainActivity::class.java).addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NO_ANIMATION))
        } catch (_: Throwable) { }
    }

    companion object {
        val AMAZON_HOME = setOf("com.amazon.tv.launcher")
        @Volatile private var pausedUntil = 0L
        /** Called before opening Fire TV settings/Appstore on purpose: don't bounce back for a few seconds. */
        fun pause(ms: Long = 8000) { pausedUntil = SystemClock.elapsedRealtime() + ms }
    }
}
