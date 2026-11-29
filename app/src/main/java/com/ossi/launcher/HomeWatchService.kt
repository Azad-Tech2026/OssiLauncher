package com.ossi.launcher

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.SystemClock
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
        if (pkg in AMAZON_HOME) launchHome()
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
    }
}
