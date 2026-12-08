package com.ossi.launcher

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.SystemClock
import android.view.KeyEvent
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Keeps Ossi Launcher as the home screen on Fire TV. Enabled once via ADB.
 *
 * On Fire TV the home screen, the Appstore and the settings menu are all ONE screen of Amazon's
 * launcher (com.amazon.tv.launcher/.ui.HomeActivity_vNext), so the screen name can't tell them apart.
 * Rules:
 *  - Amazon's screen comes up on its own (boot, leaving an app) → replaced by Ossi Launcher.
 *  - Ossi opened an Amazon page on purpose (Appstore, Fire TV settings) → "Amazon session":
 *    the user can move around Amazon's pages freely, nothing is replaced.
 *  - The session ends when Home is pressed (system broadcast "homekey"), when another app or
 *    Ossi comes to the front, or after a long time.
 *  - Home anywhere (also inside Amazon's screen) → Ossi Launcher.
 */
class HomeWatchService : AccessibilityService() {
    private var lastLaunch = 0L

    /** Android sends this on every press of Home, also when Amazon's screen is already in front. */
    private val homeKey = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            val reason = i.getStringExtra("reason") ?: return
            Log.i(TAG, "system dialogs closed: $reason")
            if (reason == "homekey") { endSession(); lastLaunch = 0; launchHome() }
        }
    }

    /** Amazon mode: back to Ossi after 10 seconds without any button press (also when Home was pressed there). */
    private val idleCheck = object : Runnable {
        override fun run() {
            val now = SystemClock.elapsedRealtime()
            if (amazonModeOn && inSession()) {
                val idle = now - maxOf(lastKeyAt, sessionStart)
                if (idle > IDLE_BACK && lastPkg == AMAZON_HOME) {
                    Log.i(TAG, "amazon mode: ${idle / 1000}s without buttons -> Ossi")
                    endSession(); lastLaunch = 0; launchHome()
                }
            }
            if (amazonModeOn && inSession()) main.postDelayed(this, 1000) else amazonModeOn = false
        }
    }
    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        @Suppress("DEPRECATION")
        try { registerReceiver(homeKey, IntentFilter(Intent.ACTION_CLOSE_SYSTEM_DIALOGS)) } catch (_: Throwable) {}
        val ownRebind = HomeRepair.justRebound(this)
        Log.i(TAG, "service connected (own re-bind: $ownRebind)")
        endSession()
        // Service starts (boot, or restarted in the background): Ossi on screen if Amazon's home is in
        // front — but never pull the user out of an app they are watching.
        if (stockHomeInFront()) launchHome()
        // The "no 5 seconds after Home" exemption only comes with a fresh bind; a restart after the
        // process was killed loses it. Off and on once (needs WRITE_SECURE_SETTINGS, see HomeRepair).
        if (!ownRebind) HomeRepair.rebind(this, "service (re)started")
    }

    /** Is the TV's own home screen (Amazon, Google TV, PatchWall…) in front? (usage access; unknown → only right after boot) */
    private fun stockHomeInFront(): Boolean {
        val fg = try {
            val usm = getSystemService(Context.USAGE_STATS_SERVICE) as android.app.usage.UsageStatsManager
            val now = System.currentTimeMillis()
            val ev = usm.queryEvents(now - 3 * 3600_000L, now)
            val e = android.app.usage.UsageEvents.Event()
            var last: String? = null
            // 1 = MOVE_TO_FOREGROUND / ACTIVITY_RESUMED
            while (ev.hasNextEvent()) { ev.getNextEvent(e); if (e.eventType == 1) last = e.packageName }
            last
        } catch (_: Throwable) { null }
        Log.i(TAG, "in front: $fg")
        return if (fg == null) SystemClock.elapsedRealtime() < 5 * 60_000L else isStockHome(fg)
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        main.removeCallbacksAndMessages(null)
        try { unregisterReceiver(homeKey) } catch (_: Throwable) {}
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString() ?: return
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            // inside Amazon's screen while the Appstore is open: watch which page is shown
            if (pkg == AMAZON_HOME && inSession()) checkAmazonPage()
            return
        }
        val cls = event.className?.toString() ?: ""
        val before = lastPkg
        if (pkg != "android" && !pkg.startsWith("com.android")) lastPkg = pkg
        Log.i(TAG, "window $pkg / $cls (before: $before) session=${inSession()} phase=$phase")
        when {
            pkg == AMAZON_HOME -> {
                if (inSession()) {
                    // Amazon's screen coming back from Fire TV settings or another app = Home was pressed there
                    if (before != null && before != AMAZON_HOME && before != packageName && before != "com.amazon.venezia" &&
                        cls.contains("Home", ignoreCase = true)) { endSession(); lastLaunch = 0; launchHome(); return }
                    checkAmazonPage(); return
                }
                if (cls.contains("Home", ignoreCase = true)) launchHome()
            }
            // Google TV / Android TV / Xiaomi PatchWall home screen → Ossi (their settings panels stay usable)
            pkg in OTHER_HOMES -> if (!inSession() && (cls.contains("Home", true) || cls.contains("Main", true) || cls.contains("Launcher", true))) launchHome()
            // Ossi in front again ends the session (not in the first seconds: that is Ossi itself starting it)
            pkg == packageName -> { launchAskedAt = 0; if (SystemClock.elapsedRealtime() - sessionStart > 3000) endSession() }
            // Another real app in front (YouTube, Ossi TV…): the Amazon session is over.
            isRealApp(pkg) -> endSession()
        }
    }

    /**
     * Amazon's home screen and its Appstore are the same screen with tabs; only the chosen tab shows
     * its name ("Startseite", "Home", "Appstore"…). Home on the remote inside Amazon's screen only
     * switches back to the home tab — so: once the user has left the home tab (went to the Appstore),
     * seeing the home tab again means "Home was pressed" → Ossi Launcher.
     */
    private var lastCheck = 0L
    private var lastPkg: String? = null
    private fun checkAmazonPage() {
        val now = SystemClock.elapsedRealtime()
        if (now - lastCheck < 400) return
        lastCheck = now
        val root = try { rootInActiveWindow } catch (_: Throwable) { null } ?: return
        try {
            if (root.packageName?.toString() != AMAZON_HOME) return
            val onHome = HOME_TAB.any { word -> visibleText(root, word) }
            Log.i(TAG, "amazon page: homeTab=$onHome phase=$phase")
            if (phase == 0) {
                if (!onHome) phase = 1                                   // reached the Appstore / another tab
                else if (now - sessionStart > FIRST_WAIT) { endSession(); launchHome() }   // never left the home tab
            } else if (onHome) {
                endSession(); lastLaunch = 0; launchHome()                // back on Amazon's home tab = Home pressed
            }
        } finally { try { root.recycle() } catch (_: Throwable) {} }
    }

    /** Is a visible node showing exactly this text (not a description)? */
    private fun visibleText(root: AccessibilityNodeInfo, word: String): Boolean {
        val found = try { root.findAccessibilityNodeInfosByText(word) } catch (_: Throwable) { null } ?: return false
        var hit = false
        for (n in found) {
            val t = n.text?.toString()?.trim()
            if (!hit && t != null && t.equals(word, ignoreCase = true) && n.isVisibleToUser) hit = true
            try { n.recycle() } catch (_: Throwable) {}
        }
        return hit
    }

    /** Apps like YouTube, Ossi TV, Silk — not Amazon's own system screens/overlays. */
    private fun isRealApp(pkg: String): Boolean =
        !pkg.startsWith("com.amazon.tv.") && pkg != "com.amazon.venezia" && !pkg.startsWith("com.amazon.device") &&
                pkg != "android" && !pkg.startsWith("com.android")

    /**
     * Home on the remote, caught before the system (if Fire OS lets it through).
     * Short press = Ossi Launcher, long press = Fire TV settings.
     */
    private var homeDown = 0L
    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) { Log.i(TAG, "key ${event.keyCode}"); lastKeyAt = SystemClock.elapsedRealtime() }
        // Xiaomi remotes send "all apps" for their Home button (not on Fire TV, where it is a real apps key)
        val isHome = event.keyCode == KeyEvent.KEYCODE_HOME || (!isFireTv && event.keyCode == KeyEvent.KEYCODE_ALL_APPS)
        if (!isHome) return false
        when (event.action) {
            KeyEvent.ACTION_DOWN -> if (event.repeatCount == 0) homeDown = SystemClock.elapsedRealtime()
            KeyEvent.ACTION_UP -> {
                val held = SystemClock.elapsedRealtime() - homeDown
                if (held > 700) openSettings() else { endSession(); lastLaunch = 0; launchHome() }
            }
        }
        return true
    }

    private fun openSettings() = AppRepo.openSystemSettings(this)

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
        // If Ossi isn't on screen soon, Android is holding the start back (the 5-second block):
        // the exemption was lost → repair it, so the next Home is instant again.
        launchAskedAt = now
        main.removeCallbacks(blockedCheck)
        main.postDelayed(blockedCheck, 1500)
    }

    private var launchAskedAt = 0L
    private val blockedCheck = Runnable {
        if (launchAskedAt != 0L && isStockHome(lastPkg)) {
            Log.i(TAG, "Ossi start held back by the system -> repair")
            HomeRepair.rebind(this, "start held back")
        }
        launchAskedAt = 0
    }

    companion object {
        const val AMAZON_HOME = "com.amazon.tv.launcher"
        /** Home screens of other TVs: Google TV, Android TV, Xiaomi PatchWall. */
        val OTHER_HOMES = setOf(
            "com.google.android.apps.tv.launcherx", "com.google.android.tvlauncher", "com.google.android.leanbacklauncher",
            "com.mitv.tvhome", "com.mitv.tvhome.atv", "com.mitv.tvhome.michannel", "com.xiaomi.mitv.tvhome",
        )
        fun isStockHome(pkg: String?) = pkg != null && (pkg == AMAZON_HOME || pkg in OTHER_HOMES)
        private val isFireTv = android.os.Build.MANUFACTURER.equals("Amazon", ignoreCase = true)
        const val TAG = "OssiHome"
        /** Name of Amazon's home tab in the Fire TV languages. */
        val HOME_TAB = listOf("Startseite", "Home", "الرئيسية", "Ana Sayfa", "Accueil", "Inicio", "Главная")
        /** Time to go from Amazon's home tab to the Appstore before we take the user back. */
        private const val FIRST_WAIT = 60_000L
        @Volatile private var phase = 0
        /**
         * Home inside Amazon's own screen can't be seen by any app on this Fire TV (tested), so Amazon's
         * screen is never left open: after opening Fire TV settings etc. there is only a short grace
         * time for the switch-over, then Amazon's home screen is always replaced by Ossi again.
         */
        private const val SESSION_MAX = 6_000L
        @Volatile private var sessionStart = 0L

        @Volatile private var sessionLen = SESSION_MAX
        private fun inSession() = sessionStart > 0 && SystemClock.elapsedRealtime() - sessionStart < sessionLen
        private fun endSession() { sessionStart = 0; phase = 0; amazonModeOn = false }

        /** Called before opening Amazon pages on purpose (Appstore, Fire TV settings): don't replace them. */
        fun allowAmazon() { sessionLen = SESSION_MAX; sessionStart = SystemClock.elapsedRealtime(); phase = 0 }

        /**
         * "Amazon mode": Amazon's own screen stays open (Appstore, app updates, downloads).
         * Ends when Ossi Launcher is opened again (e.g. from Amazon's app row) or after [ms].
         */
        fun amazonMode(ms: Long) {
            sessionLen = ms; sessionStart = SystemClock.elapsedRealtime(); phase = 1
            lastKeyAt = sessionStart; amazonModeOn = true
            instance?.let { it.main.removeCallbacks(it.idleCheck); it.main.postDelayed(it.idleCheck, 1000) }
        }
        @Volatile private var amazonModeOn = false
        @Volatile private var lastKeyAt = 0L
        @Volatile private var instance: HomeWatchService? = null
        /** No button pressed for this long inside Amazon's screen → back to Ossi. */
        private const val IDLE_BACK = 10_000L
    }
}
