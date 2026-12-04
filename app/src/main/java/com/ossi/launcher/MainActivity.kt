package com.ossi.launcher

import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.app.Activity
import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.concurrent.Executors

class MainActivity : Activity() {

    private lateinit var root: FrameLayout
    private lateinit var bgA: ImageView     // bottom photo layer
    private lateinit var bgB: ImageView     // top photo layer (fades in/out)
    private var clock: TextView? = null
    private var date: TextView? = null
    private var bigClock: TextView? = null
    private var bigDate: TextView? = null
    private var greeting: TextView? = null
    private lateinit var counter: LinearLayout
    private lateinit var counterText: TextView
    private lateinit var counterBar: View
    private lateinit var dock: LinearLayout
    private lateinit var updateChip: LinearLayout
    private lateinit var updateText: TextView
    private lateinit var updateIcon: ImageView
    private val updatePoll = object : Runnable {
        override fun run() {
            if (!downloading) Updater.check(this@MainActivity) { rel -> showUpdate(rel) }
            main.postDelayed(this, 5 * 60_000L)
        }
    }

    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private var photos: List<File> = emptyList()
    private var photoIndex = -1
    private var builtVersion = -1
    private var settingsVersion = -1
    private var lastFocus = 0
    private var pendingUpdate: Updater.Release? = null
    private var downloading = false

    private lateinit var timeFmt: SimpleDateFormat
    private lateinit var dateFmt: SimpleDateFormat

    private val tick = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) = updateClock()
    }
    private val secondTick = object : Runnable {
        override fun run() { updateClock(); main.postDelayed(this, 1000L - System.currentTimeMillis() % 1000L) }
    }
    private val pkgChanged = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            AppRepo.invalidate(); AppRepo.version++
            if (hasWindowFocus()) buildDock()
        }
    }
    private val nextPhoto = object : Runnable {
        override fun run() {
            showNextPhoto()
            val iv = Photos.intervalSec(this@MainActivity)
            if (iv > 0) main.postDelayed(this, iv * 1000L)   // 0 = fixed photo
        }
    }

    private fun dp(v: Float) = Ui.dp(this, v)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.init(this)
        settingsVersion = Prefs.version
        val loc = T.locale()
        val sec = if (Prefs.clockSeconds) ":ss" else ""
        timeFmt = SimpleDateFormat(if (Prefs.clock24) "HH:mm$sec" else "h:mm$sec a", loc)
        val patterns = when (Prefs.lang) {
            "de" -> listOf("EEEE, d. MMMM", "dd.MM.yyyy", "EEEE, dd.MM.", "d. MMMM yyyy")
            "en" -> listOf("EEEE, d MMMM", "dd/MM/yyyy", "EEEE, dd/MM", "d MMMM yyyy")
            else -> listOf("EEEE، d MMMM", "dd/MM/yyyy", "EEEE، dd/MM", "d MMMM yyyy")
        }
        dateFmt = SimpleDateFormat(patterns[Prefs.dateFormat.coerceIn(0, 3)], loc)

        root = FrameLayout(this).apply { clipChildren = false }
        Ui.direction(root)
        root.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, Prefs.background)
        bgA = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        bgB = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; alpha = 0f }
        root.addView(bgA, FrameLayout.LayoutParams(-1, -1))
        root.addView(bgB, FrameLayout.LayoutParams(-1, -1))
        addShading()

        root.addView(buildTopBar(), FrameLayout.LayoutParams(-1, -2, Gravity.TOP))
        root.addView(buildHero(), FrameLayout.LayoutParams(dp(520f), -2, Gravity.TOP or Gravity.START).apply {
            topMargin = dp(if (Prefs.bigClock) 86f else 106f); marginStart = dp(46f)
        })

        root.addView(buildCounter(), FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.END).apply {
            marginEnd = dp(40f); bottomMargin = dp(150f * Prefs.iconScale)
        })

        val scroller = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            isFillViewport = true
            clipChildren = false; clipToPadding = false
        }
        dock = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_HORIZONTAL or Gravity.BOTTOM
            clipChildren = false; clipToPadding = false
            setPadding(dp(30f), dp(30f), dp(30f), dp(8f))
        }
        scroller.addView(dock, FrameLayout.LayoutParams(-1, -2))
        root.addView(scroller, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { bottomMargin = dp(8f) })

        setContentView(root)
        Ui.hideSystemUi(root)

        registerReceiver(pkgChanged, IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addDataScheme("package")
        })
    }

    /** Optional soft shading behind text/dock; off by default (setting "Dimming"). */
    private fun addShading() {
        val a = Prefs.int("dim", 0)
        if (a == 0) return
        val k = if (a == 1) 0x70 else 0xB0
        val c = (k shl 24) or 0x070B18
        val side = if (Prefs.rtl) GradientDrawable.Orientation.RIGHT_LEFT else GradientDrawable.Orientation.LEFT_RIGHT
        root.addView(View(this).apply {
            background = GradientDrawable(side, intArrayOf(c, 0x00000000, 0x00000000))
        }, FrameLayout.LayoutParams(-1, -1))
        root.addView(View(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, intArrayOf(c, 0x00000000))
        }, FrameLayout.LayoutParams(-1, dp(220f), Gravity.BOTTOM))
    }

    private fun buildTopBar(): LinearLayout {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            clipChildren = false; clipToPadding = false
            setPadding(dp(30f), dp(8f), dp(30f), dp(8f))
        }
        val logo = ImageView(this).apply {
            setImageResource(R.drawable.logo)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        // Round logo with a transparent background (no square around it).
        bar.addView(logo, LinearLayout.LayoutParams(dp(64f), dp(64f)).apply { marginEnd = dp(20f) })
        // Order: Settings, update status, Photos, My apps, Wi-Fi
        bar.addView(Ui.navChip(this, T.s("settings"), getDrawable(R.drawable.ic_settings)) {
            startActivity(Intent(this, SettingsActivity::class.java))
        })
        // Next to Settings: "Up to date ✓" or, when a new release exists, "New update ⬇" (highlighted).
        updateChip = Ui.navChip(this, T.s("up_to_date") + "  " + Updater.installedName(this), getDrawable(R.drawable.ic_check)) { onUpdateClicked() }
        updateIcon = updateChip.getChildAt(0) as ImageView
        updateText = updateChip.getChildAt(1) as TextView
        updateChip.setOnFocusChangeListener { v, has ->
            v.animate().scaleX(if (has) 1.07f else 1f).scaleY(if (has) 1.07f else 1f).setDuration(110).start()
            styleUpdateChip(has)
        }
        bar.addView(updateChip)
        styleUpdateChip(false)

        bar.addView(Ui.navChip(this, T.s("photos"), getDrawable(R.drawable.ic_photo)) {
            startActivity(Intent(this, PhotosActivity::class.java))
        })
        bar.addView(Ui.navChip(this, T.s("my_apps"), getDrawable(R.drawable.ic_apps)) {
            startActivity(Intent(this, AllAppsActivity::class.java))
        })
        bar.addView(Ui.navChip(this, T.s("wifi"), getDrawable(R.drawable.ic_wifi)) {
            startActivity(Intent(this, NetworkActivity::class.java))
        })
        bar.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))

        if (!Prefs.bigClock) {
            val clockCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = if (Prefs.dateCentered) Gravity.CENTER_HORIZONTAL else Gravity.END
            }
            clock = Ui.text(this, "", 30f * Prefs.clockScale).apply { includeFontPadding = false }.also { Ui.styleClock(this, it) }
            clockCol.addView(clock)
            if (Prefs.showDate) {
                date = Ui.text(this, "", 13f * Prefs.clockScale * Prefs.dateScale).also { Ui.styleDate(this, it) }
                clockCol.addView(date, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(2f) })
            }
            Ui.clockCard(this, clockCol)
            bar.addView(clockCol)
        }
        return bar
    }

    private fun buildHero(): LinearLayout {
        val hero = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        if (Prefs.bigClock) {
            bigClock = Ui.text(this, "", 92f * Prefs.clockScale).apply { includeFontPadding = false }.also { Ui.styleClock(this, it) }
            val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            box.addView(bigClock)
            Ui.clockCard(this, box)
            // Clock + date block; the date is either aligned to the side or centred under the clock.
            val block = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = if (Prefs.dateCentered) Gravity.CENTER_HORIZONTAL else Gravity.START
            }
            block.addView(box, LinearLayout.LayoutParams(-2, -2))
            if (Prefs.showDate) {
                bigDate = Ui.text(this, "", 22f * Prefs.clockScale * Prefs.dateScale).also { Ui.styleDate(this, it) }
                block.addView(bigDate, LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = dp(10f) })
            }
            hero.addView(block, LinearLayout.LayoutParams(-2, -2))
        }
        if (Prefs.showGreeting) {
            greeting = Ui.text(this, "", if (Prefs.bigClock) 26f else 44f, bold = true)
            hero.addView(greeting, LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = dp(8f) })
            if (!Prefs.bigClock) hero.addView(Ui.text(this, T.s("tagline"), 16f, color = 0xF0FFFFFF.toInt()))
        }
        return hero
    }

    override fun onResume() {
        super.onResume()
        if (Prefs.version != settingsVersion) { recreate(); return }
        Ui.hideSystemUi(root)
        registerReceiver(tick, IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        })
        updateClock()
        if (Prefs.clockSeconds) main.post(secondTick)
        AppRepo.refreshIfChanged(this)
        if (builtVersion != AppRepo.version) buildDock()
        restoreFocus()
        startSlideshow()
        main.post(updatePoll)
        // Photo upload page stays reachable from the phone while the home screen is shown.
        PhotoHost.acquire(this, photoListener)
    }

    private val photoListener = object : PhotoHost.Listener {
        override fun onPhotosChanged() { startSlideshow() }
    }

    override fun onPause() {
        super.onPause()
        try { unregisterReceiver(tick) } catch (_: Throwable) {}
        main.removeCallbacks(nextPhoto)
        main.removeCallbacks(secondTick)
        main.removeCallbacks(updatePoll)
        PhotoHost.release(photoListener)
        rememberFocus()
    }

    override fun onDestroy() {
        try { unregisterReceiver(pkgChanged) } catch (_: Throwable) {}
        io.shutdownNow()
        super.onDestroy()
    }

    // Home screen: Back does nothing.
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {}

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        if (intent?.hasCategory(Intent.CATEGORY_HOME) == true) { lastFocus = 0; restoreFocus() }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD) { main.removeCallbacks(nextPhoto); nextPhoto.run(); return true }
        return super.onKeyDown(keyCode, event)
    }

    private fun openSettings(action: String) {
        HomeWatchService.pause()
        try { startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        catch (_: Throwable) { AppRepo.openSystemSettings(this) }
    }

    private fun updateClock() {
        val now = Date()
        val t = timeFmt.format(now)
        val d = dateFmt.format(now)
        clock?.text = t; date?.text = d
        bigClock?.text = t; bigDate?.text = d
        greeting?.let {
            val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
            val g = T.s(when (h) { in 5..11 -> "morning"; in 12..17 -> "afternoon"; else -> "evening" })
            val name = Prefs.userName
            it.text = if (name.isBlank()) g else "$g، $name".let { s -> if (Prefs.rtl) s else s.replace("،", ",") }
        }
    }

    // ---------------- main app + dock ----------------

    private fun buildDock() {
        dock.removeAllViews()
        for (pkg in AppRepo.pinned(this)) {
            val app = AppRepo.find(this, pkg) ?: continue
            val item = Ui.dockItem(this, app.label, app.icon ?: app.banner,
                onClick = { if (moving == null) AppRepo.launch(this, pkg) })
            item.tag = pkg
            item.setOnLongClickListener { startMove(pkg); true }
            item.setOnKeyListener { _, code, ev ->
                if (code == KeyEvent.KEYCODE_MENU && ev.action == KeyEvent.ACTION_UP && moving == null) { appOptions(pkg); true } else false
            }
            dock.addView(item)
        }
        dock.addView(Ui.dockItem(this, T.s("add_app"), getDrawable(R.drawable.ic_add), tintIcon = true,
            onClick = { startActivity(Intent(this, AllAppsActivity::class.java).putExtra(AllAppsActivity.EXTRA_PICK, true)) }))
        builtVersion = AppRepo.version
    }

    // ---- move mode: long-press OK on an app, then ◀ ▶ to move it, OK to drop ----
    private var moving: String? = null

    private fun startMove(pkg: String) {
        moving = pkg
        markMoving()
        Ui.toast(this, T.s("move_hint"))
    }

    private fun markMoving() {
        for (i in 0 until dock.childCount) {
            val v = dock.getChildAt(i)
            val m = v.tag == moving
            v.alpha = if (moving == null || m) 1f else 0.55f
            v.animate().translationY(if (m) -dp(14f).toFloat() else 0f).setDuration(120).start()
        }
    }

    private fun moveBy(d: Int) {
        val pkg = moving ?: return
        val list = AppRepo.pinned(this)
        val i = list.indexOf(pkg)
        val j = i + d
        if (i < 0 || j < 0 || j >= list.size) return
        list.removeAt(i); list.add(j, pkg)
        AppRepo.savePinned(this, list)
        buildDock()
        for (k in 0 until dock.childCount) if (dock.getChildAt(k).tag == pkg) { lastFocus = k; dock.getChildAt(k).requestFocus() }
        markMoving()
    }

    private fun endMove() {
        moving = null
        markMoving()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (moving == null) return super.dispatchKeyEvent(event)
        // While moving, the dock eats the arrow/OK/Back keys (incl. the release of the long-press).
        when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (event.action == KeyEvent.ACTION_DOWN) {
                    val right = event.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT
                    // In RTL the list runs right-to-left, so "right" means an earlier position.
                    moveBy(if (right xor Prefs.rtl) 1 else -1)
                }
                return true
            }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_BACK -> {
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) endMove()
                return true
            }
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> return true
        }
        return super.dispatchKeyEvent(event)
    }

    /** ☰ on an app in the dock: remove from dock / uninstall / cancel. */
    private fun appOptions(pkg: String) {
        val label = AppRepo.find(this, pkg)?.label ?: pkg
        Chooser.show(this, label, listOf(T.s("remove_dock"), T.s("uninstall"), T.s("cancel"))) { which ->
            when (which) {
                0 -> {
                    val list = AppRepo.pinned(this); list.remove(pkg)
                    AppRepo.savePinned(this, list); lastFocus = 0
                    buildDock(); restoreFocus()
                }
                1 -> try {
                    startActivity(Intent(Intent.ACTION_DELETE, android.net.Uri.parse("package:$pkg"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (_: Throwable) { Ui.toast(this, T.s("app_cant_open")) }
            }
        }
    }

    private var focusOnUpdate = false

    private fun rememberFocus() {
        focusOnUpdate = focusOnUpdate || updateChip.hasFocus()
        val f = currentFocus ?: return
        val i = dock.indexOfChild(f)
        if (i >= 0) lastFocus = i
    }

    private fun restoreFocus() {
        if (focusOnUpdate) { focusOnUpdate = false; updateChip.post { updateChip.requestFocus() }; return }
        dock.post {
            dock.getChildAt(lastFocus.coerceIn(0, maxOf(0, dock.childCount - 1)))?.requestFocus()
        }
    }

    // ---------------- self-update ----------------

    private fun showUpdate(rel: Updater.Release?) {
        pendingUpdate = rel
        if (downloading) return
        updateText.text = when {
            rel == null -> T.s("up_to_date") + "  " + Updater.installedName(this)
            readyToInstall(rel) -> T.s("update_install")
            else -> T.s("update_new") + "  " + rel.name.substringAfterLast(' ')
        }
        updateIcon.setImageResource(if (rel != null) R.drawable.ic_update else R.drawable.ic_check)
        styleUpdateChip(updateChip.hasFocus())
    }

    /** Up to date: same dark pill as the other buttons. Update available: filled with the accent colour. */
    private fun styleUpdateChip(focused: Boolean) {
        val hot = pendingUpdate != null || downloading
        updateChip.background = GradientDrawable().apply {
            cornerRadius = dp(22f).toFloat()
            setColor(if (hot) Ui.accent else if (focused) 0xFF2A3352.toInt() else 0xF01A2036.toInt())
            setStroke(dp(if (focused) 2.5f else 1f), if (focused) (if (hot) 0xFFFFFFFF.toInt() else Ui.accent) else 0x33FFFFFF)
        }
        val fg = if (hot) 0xFF0B1020.toInt() else 0xFFFFFFFF.toInt()
        updateText.setTextColor(fg)
        updateIcon.imageTintList = android.content.res.ColorStateList.valueOf(if (hot) fg else Ui.accent)
    }

    /** Already downloaded the APK for this release? Then the button just installs. */
    private fun readyToInstall(rel: Updater.Release) =
        Updater.apkFile(this).exists() && getSharedPreferences("ossi", MODE_PRIVATE).getLong("dlCode", 0) == rel.code

    /**
     * One button, three steps: "New update 1.1.x" → (OK) downloads with % on the button →
     * "Press to install" → (OK) opens the installer. Focus stays on the button the whole time.
     */
    private fun onUpdateClicked() {
        val rel = pendingUpdate
        if (rel == null) {
            Updater.check(this, force = true) { r -> showUpdate(r); if (r == null) Ui.toast(this, T.s("update_none")) }
            return
        }
        if (downloading) return
        if (readyToInstall(rel)) { focusOnUpdate = true; Updater.install(this); return }
        downloading = true
        updateText.text = T.s("update_dl0")
        styleUpdateChip(updateChip.hasFocus())
        Updater.downloadAndInstall(this, rel) { pct ->
            when {
                pct == -2 -> { downloading = false; updateText.text = T.s("update_new") + "  " + rel.name.substringAfterLast(' ') }
                pct >= 100 -> {
                    downloading = false
                    getSharedPreferences("ossi", MODE_PRIVATE).edit().putLong("dlCode", rel.code).apply()
                    updateText.text = T.s("update_install")
                    updateIcon.setImageResource(R.drawable.ic_update)
                }
                pct >= 0 -> updateText.text = T.f("update_dl", pct)
            }
            styleUpdateChip(updateChip.hasFocus())
        }
    }

    // ---------------- slideshow ----------------

    private fun startSlideshow() {
        main.removeCallbacks(nextPhoto)
        val newList = Photos.list(this)
        val changed = newList.map { it.name } != photos.map { it.name }
        photos = newList
        updateCounter()
        if (photos.isEmpty()) {
            bgA.setImageDrawable(null); bgB.setImageDrawable(null); bgB.alpha = 0f
            return
        }
        val iv = Photos.intervalSec(this)
        if (changed || (bgA.drawable == null && bgB.drawable == null)) {
            nextPhoto.run()
        } else if (iv > 0) {
            main.postDelayed(nextPhoto, iv * 1000L)
            runCounterBar(iv * 1000L)
        }
    }

    /** See-through strip: "3 / 15" and a thin line that fills until the next photo. */
    private fun buildCounter(): LinearLayout {
        counter = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(16f), dp(6f), dp(16f), dp(8f))
            background = GradientDrawable().apply {
                cornerRadius = dp(16f).toFloat(); setColor(0x40000000); setStroke(dp(1f), 0x33FFFFFF)
            }
            visibility = View.GONE
        }
        counterText = Ui.text(this, "", 14f, bold = true, color = 0xE6FFFFFF.toInt()).apply {
            textDirection = View.TEXT_DIRECTION_LTR   // "3 / 15", also in Arabic
        }
        counter.addView(counterText)
        val track = FrameLayout(this).apply {
            background = GradientDrawable().apply { cornerRadius = dp(2f).toFloat(); setColor(0x33FFFFFF) }
        }
        counterBar = View(this).apply {
            background = GradientDrawable().apply { cornerRadius = dp(2f).toFloat(); setColor(Ui.accent) }
            pivotX = 0f; scaleX = 0f
        }
        track.addView(counterBar, FrameLayout.LayoutParams(-1, -1))
        counter.addView(track, LinearLayout.LayoutParams(dp(64f), dp(3f)).apply { topMargin = dp(5f) })
        Ui.direction(counter)
        return counter
    }

    private fun updateCounter() {
        val show = Prefs.photoCounter && photos.size > 1
        counter.visibility = if (show) View.VISIBLE else View.GONE
        if (!show || photoIndex < 0) return
        counterText.text = "${photoIndex % photos.size + 1} / ${photos.size}"
    }

    private fun runCounterBar(ms: Long) {
        counterBar.animate().cancel()
        counterBar.pivotX = if (Prefs.rtl) counterBar.width.toFloat() else 0f
        counterBar.scaleX = 0f
        if (ms > 0) counterBar.animate().scaleX(1f).setDuration(ms).setInterpolator(LinearInterpolator()).start()
        else counterBar.scaleX = 1f
    }

    private fun showNextPhoto() {
        if (photos.isEmpty()) return
        val n = photos.size
        val idx = if (Prefs.photoRandom && n > 2) {
            var r: Int
            do { r = (0 until n).random() } while (r == photoIndex)
            r
        } else (photoIndex + 1).mod(n)
        val file = photos[idx]
        val w = resources.displayMetrics.widthPixels
        val h = resources.displayMetrics.heightPixels
        io.execute {
            val bmp: Bitmap = Photos.decode(file, w, h)?.let { Photos.forScreen(it, w, h) } ?: return@execute
            main.post {
                photoIndex = idx; updateCounter()
                runCounterBar(Photos.intervalSec(this) * 1000L)
                crossfade(bmp)
            }
        }
    }

    /**
     * Two layers: A (bottom) and B (top). If B is showing, put the new photo on A and hide B;
     * otherwise put it on B and bring B in. No z-order changes, no flicker.
     * Effect "slide" moves B in/out from the side, all others fade.
     */
    private fun crossfade(bmp: Bitmap) {
        if (isFinishing) return
        bgB.animate().cancel()
        val iv = Photos.intervalSec(this)
        val fade = if (iv in 1..2) 500L else 1100L
        val motion = pickMotion()
        val showOnB = bgB.alpha < 0.5f
        val target = if (showOnB) bgB else bgA
        target.setImageBitmap(bmp)
        startMotion(target, motion)
        val w = root.width.toFloat().coerceAtLeast(1f)
        val dir = if (Prefs.rtl) -1f else 1f
        if (motion == 4) {
            if (showOnB) {
                bgB.alpha = 1f; bgB.translationX = w * dir
                bgB.animate().translationX(0f).setDuration(fade).start()
            } else {
                bgB.translationX = 0f
                bgB.animate().translationX(-w * dir).setDuration(fade).withEndAction { bgB.alpha = 0f; bgB.translationX = 0f }.start()
            }
            return
        }
        bgB.translationX = 0f
        if (showOnB) {
            bgB.alpha = 0f
            bgB.animate().alpha(1f).setDuration(fade).start()
        } else {
            bgB.animate().alpha(0f).setDuration(fade).start()
        }
    }

    private fun pickMotion(): Int = Prefs.photoMotion.let { if (it == 5) (1..4).random() else it }

    /** Slow movement while a photo is shown: zoom in, zoom out or pan. Slide (4) only moves on change. */
    private fun startMotion(v: ImageView, motion: Int) {
        (v.tag as? ObjectAnimator)?.cancel()
        v.scaleX = 1f; v.scaleY = 1f; v.translationX = 0f
        if (motion !in 1..3) return
        val iv = Photos.intervalSec(this)
        val dur = (if (iv == 0) 20_000L else iv * 1000L + 1500L).coerceAtLeast(3000L)
        val w = root.width.toFloat()
        val a = when (motion) {
            2 -> ObjectAnimator.ofPropertyValuesHolder(v,
                PropertyValuesHolder.ofFloat(View.SCALE_X, 1.12f, 1f),
                PropertyValuesHolder.ofFloat(View.SCALE_Y, 1.12f, 1f))
            3 -> {
                val d = w * 0.045f * (if ((0..1).random() == 0) 1f else -1f)
                ObjectAnimator.ofPropertyValuesHolder(v,
                    PropertyValuesHolder.ofFloat(View.SCALE_X, 1.12f, 1.12f),
                    PropertyValuesHolder.ofFloat(View.SCALE_Y, 1.12f, 1.12f),
                    PropertyValuesHolder.ofFloat(View.TRANSLATION_X, -d, d))
            }
            else -> ObjectAnimator.ofPropertyValuesHolder(v,
                PropertyValuesHolder.ofFloat(View.SCALE_X, 1f, 1.1f),
                PropertyValuesHolder.ofFloat(View.SCALE_Y, 1f, 1.1f))
        }
        a.setDuration(dur)
        a.interpolator = LinearInterpolator()
        v.tag = a
        a.start()
    }
}
