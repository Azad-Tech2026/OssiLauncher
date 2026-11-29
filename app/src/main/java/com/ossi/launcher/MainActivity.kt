package com.ossi.launcher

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
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : Activity() {

    private lateinit var root: FrameLayout
    private lateinit var bgBack: ImageView
    private lateinit var bgFront: ImageView
    private lateinit var clock: TextView
    private lateinit var date: TextView
    private lateinit var greeting: TextView
    private lateinit var heroBtn: TextView
    private lateinit var dots: LinearLayout
    private lateinit var dock: LinearLayout
    private lateinit var updateChip: LinearLayout
    private lateinit var updateText: TextView

    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private var photos: List<File> = emptyList()
    private var photoIndex = 0
    private var shownIndex = 0
    private var builtVersion = -1
    private var lastFocus = 0
    private var pendingUpdate: Updater.Release? = null
    private var downloading = false

    private val locale: Locale = Locale.forLanguageTag("ar-SY-u-nu-latn")
    private val timeFmt = SimpleDateFormat("HH:mm", locale)
    private val dateFmt = SimpleDateFormat("EEEE، d MMMM", locale)

    private val tick = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) = updateClock()
    }
    private val pkgChanged = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            AppRepo.invalidate(); builtVersion = -1
            if (hasWindowFocus()) buildDock()
        }
    }
    private val nextPhoto = object : Runnable {
        override fun run() {
            showNextPhoto()
            main.postDelayed(this, Photos.intervalSec(this@MainActivity) * 1000L)
        }
    }

    private fun dp(v: Float) = Ui.dp(this, v)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        root = FrameLayout(this).apply { layoutDirection = View.LAYOUT_DIRECTION_RTL }

        // Default background (no photos yet): night gradient.
        root.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(0xFF141A3A.toInt(), 0xFF3B2A5A.toInt(), 0xFF0A0D1F.toInt()))
        bgBack = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        bgFront = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; alpha = 0f }
        root.addView(bgBack, FrameLayout.LayoutParams(-1, -1))
        root.addView(bgFront, FrameLayout.LayoutParams(-1, -1))

        // Shading: dark on the text side (right), bottom (dock) and top (bar).
        root.addView(View(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.RIGHT_LEFT,
                intArrayOf(0xE6070B18.toInt(), 0x99070B18.toInt(), 0x00000000, 0x00000000))
        }, FrameLayout.LayoutParams(-1, -1))
        root.addView(View(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP,
                intArrayOf(0xF0070B18.toInt(), 0x80070B18.toInt(), 0x00000000, 0x00000000, 0x00000000))
        }, FrameLayout.LayoutParams(-1, -1))
        root.addView(View(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0xAA070B18.toInt(), 0x00000000))
        }, FrameLayout.LayoutParams(-1, dp(110f), Gravity.TOP))

        root.addView(buildTopBar(), FrameLayout.LayoutParams(-1, dp(58f), Gravity.TOP))
        root.addView(buildHero(), FrameLayout.LayoutParams(dp(460f), -2, Gravity.TOP or Gravity.START).apply {
            topMargin = dp(120f); marginStart = dp(46f)
        })

        dots = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        root.addView(dots, FrameLayout.LayoutParams(-2, dp(10f), Gravity.BOTTOM or Gravity.END).apply {
            marginEnd = dp(40f); bottomMargin = dp(150f)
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
            setPadding(dp(30f), dp(14f), dp(30f), dp(6f))
        }
        scroller.addView(dock, FrameLayout.LayoutParams(-1, -2))
        root.addView(scroller, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { bottomMargin = dp(20f) })

        setContentView(root)
        Ui.hideSystemUi(root)

        registerReceiver(pkgChanged, IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addDataScheme("package")
        })
    }

    private fun buildTopBar(): LinearLayout {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(34f), 0, dp(34f), 0)
        }
        val logo = Ui.text(this, "Ossi", 24f, bold = true, color = Ui.CYAN).apply {
            setShadowLayer(14f, 0f, 0f, Ui.MAGENTA)
            textDirection = View.TEXT_DIRECTION_LTR
        }
        bar.addView(logo, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(34f) })
        bar.addView(Ui.navChip(this, "تطبيقاتي", getDrawable(R.drawable.ic_apps)) {
            startActivity(Intent(this, AllAppsActivity::class.java))
        })
        bar.addView(Ui.navChip(this, "صوري", getDrawable(R.drawable.ic_photo)) {
            startActivity(Intent(this, PhotosActivity::class.java))
        })
        bar.addView(Ui.navChip(this, "واي فاي", getDrawable(R.drawable.ic_wifi)) {
            openSettings(Settings.ACTION_WIFI_SETTINGS)
        })
        bar.addView(Ui.navChip(this, "الإعدادات", getDrawable(R.drawable.ic_settings)) {
            openSettings(Settings.ACTION_SETTINGS)
        })
        updateChip = Ui.navChip(this, "تحديث جديد", getDrawable(R.drawable.ic_update)) { onUpdateClicked() }.apply {
            background = GradientDrawable().apply { cornerRadius = dp(18f).toFloat(); setColor(Ui.CYAN) }
            visibility = View.GONE
            setOnFocusChangeListener { v, has ->
                v.animate().scaleX(if (has) 1.08f else 1f).scaleY(if (has) 1.08f else 1f).setDuration(110).start()
                (v.background as? GradientDrawable)?.setStroke(if (has) dp(2f) else 0, 0xFFFFFFFF.toInt())
            }
        }
        updateText = updateChip.getChildAt(1) as TextView
        updateText.setTextColor(0xFF0B1020.toInt()); updateText.setShadowLayer(0f, 0f, 0f, 0)
        updateText.paint.isFakeBoldText = true
        bar.addView(updateChip)

        bar.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))

        val clockCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.END }
        clock = Ui.text(this, "", 28f).apply { typeface = android.graphics.Typeface.create("sans-serif-light", 0) }
        date = Ui.text(this, "", 11.5f, color = 0xC0FFFFFF.toInt())
        clockCol.addView(clock); clockCol.addView(date)
        bar.addView(clockCol)
        return bar
    }

    private fun buildHero(): LinearLayout {
        val hero = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        hero.addView(Ui.text(this, "OSSI LAUNCHER", 12f, color = 0xB3FFFFFF.toInt()).apply { letterSpacing = 0.18f })
        greeting = Ui.text(this, "", 44f, bold = true)
        hero.addView(greeting, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(6f); bottomMargin = dp(8f) })
        hero.addView(Ui.text(this, "صورك وتطبيقاتك المفضّلة بمكان واحد.", 16f, color = 0xC8FFFFFF.toInt()))
        heroBtn = Ui.heroButton(this, "▶  افتح Ossi TV") { openMainApp() }
        hero.addView(heroBtn, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(22f) })
        return hero
    }

    override fun onResume() {
        super.onResume()
        Ui.hideSystemUi(root)
        registerReceiver(tick, IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        })
        updateClock()
        if (builtVersion != AppRepo.version) buildDock()
        restoreFocus()
        startSlideshow()
        if (!downloading) Updater.check(this) { rel -> showUpdate(rel) }
    }

    override fun onPause() {
        super.onPause()
        try { unregisterReceiver(tick) } catch (_: Throwable) {}
        main.removeCallbacks(nextPhoto)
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
        try { startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        catch (_: Throwable) { AppRepo.openSystemSettings(this) }
    }

    private fun updateClock() {
        val now = Date()
        clock.text = timeFmt.format(now)
        date.text = dateFmt.format(now)
        val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        greeting.text = if (h in 5..11) "صباح الخير" else "مساء الخير"
    }

    // ---------------- main app + dock ----------------

    private fun mainAppPkg(): String? {
        val apps = AppRepo.all(this)
        return apps.firstOrNull { it.label.contains("ossi", true) || it.pkg.contains("ossi", true) }?.pkg
            ?: AppRepo.pinned(this).firstOrNull()
    }

    private fun openMainApp() {
        val pkg = mainAppPkg()
        if (pkg == null) Toast.makeText(this, "Ossi TV مو منزّل", Toast.LENGTH_SHORT).show()
        else AppRepo.launch(this, pkg)
    }

    private fun buildDock() {
        dock.removeAllViews()
        for (pkg in AppRepo.pinned(this)) {
            val app = AppRepo.find(this, pkg) ?: continue
            dock.addView(Ui.dockItem(this, app.label, app.icon ?: app.banner,
                onClick = { AppRepo.launch(this, pkg) },
                onMenu = { pinnedMenu(pkg) }))
        }
        dock.addView(Ui.dockItem(this, "إضافة تطبيق", getDrawable(R.drawable.ic_add),
            onClick = { startActivity(Intent(this, AllAppsActivity::class.java)) }))
        val mainApp = mainAppPkg()?.let { AppRepo.find(this, it) }
        heroBtn.text = "▶  افتح " + (mainApp?.label ?: "Ossi TV")
        builtVersion = AppRepo.version
    }

    private fun pinnedMenu(pkg: String) {
        val list = AppRepo.pinned(this)
        val idx = list.indexOf(pkg)
        if (idx < 0) return
        val items = arrayOf("تقديم", "تأخير", "إزالة من الرئيسية")
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(AppRepo.find(this, pkg)?.label ?: pkg)
            .setItems(items) { _, which ->
                when (which) {
                    0 -> if (idx > 0) { list.removeAt(idx); list.add(idx - 1, pkg); lastFocus = idx - 1 }
                    1 -> if (idx < list.size - 1) { list.removeAt(idx); list.add(idx + 1, pkg); lastFocus = idx + 1 }
                    2 -> { list.removeAt(idx); lastFocus = 0 }
                }
                AppRepo.savePinned(this, list)
                buildDock(); restoreFocus()
            }.show()
    }

    private fun rememberFocus() {
        val f = currentFocus ?: return
        val i = dock.indexOfChild(f)
        if (i >= 0) lastFocus = i
    }

    private fun restoreFocus() {
        dock.post {
            dock.getChildAt(lastFocus.coerceIn(0, maxOf(0, dock.childCount - 1)))?.requestFocus()
        }
    }

    // ---------------- self-update ----------------

    private fun showUpdate(rel: Updater.Release?) {
        pendingUpdate = rel
        if (downloading) return
        updateChip.visibility = if (rel != null) View.VISIBLE else View.GONE
        updateText.text = "تحديث جديد"
    }

    private fun onUpdateClicked() {
        val rel = pendingUpdate ?: return
        if (downloading) return
        val prefs = getSharedPreferences("ossi", MODE_PRIVATE)
        if (Updater.apkFile(this).exists() && prefs.getLong("dlCode", 0) == rel.code) {
            Updater.install(this); return
        }
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("تحديث Ossi Launcher")
            .setMessage("في نسخة جديدة: ${rel.name}\nالنسخة الحالية: ${Updater.installedName(this)}\n\nبدك تنزّلها وتثبّتها هلق؟")
            .setPositiveButton("تحديث") { _, _ ->
                downloading = true
                updateText.text = "عم ينزل…"
                Updater.downloadAndInstall(this, rel) { pct ->
                    when {
                        pct == -2 -> { downloading = false; updateText.text = "تحديث جديد" }
                        pct >= 100 -> {
                            downloading = false; updateText.text = "ثبّت التحديث"
                            prefs.edit().putLong("dlCode", rel.code).apply()
                        }
                        pct >= 0 -> updateText.text = "عم ينزل $pct%"
                    }
                }
            }
            .setNegativeButton("بعدين", null)
            .show()
    }

    // ---------------- slideshow ----------------

    private fun startSlideshow() {
        main.removeCallbacks(nextPhoto)
        val newList = Photos.list(this)
        val changed = newList.map { it.name } != photos.map { it.name }
        photos = newList
        buildDots()
        if (photos.isEmpty()) {
            bgBack.setImageDrawable(null); bgFront.setImageDrawable(null)
            return
        }
        if (changed || bgBack.drawable == null) {
            photoIndex = photoIndex.coerceIn(0, photos.size - 1)
            nextPhoto.run()
        } else {
            main.postDelayed(nextPhoto, Photos.intervalSec(this) * 1000L)
        }
    }

    private fun buildDots() {
        dots.removeAllViews()
        if (photos.size < 2) return
        repeat(minOf(photos.size, 12)) {
            dots.addView(View(this), LinearLayout.LayoutParams(dp(6f), dp(6f)).apply { marginStart = dp(6f) })
        }
        markDot()
    }

    private fun markDot() {
        val n = dots.childCount
        if (n == 0) return
        val on = shownIndex % n
        for (i in 0 until n) {
            val v = dots.getChildAt(i)
            val active = i == on
            v.layoutParams = (v.layoutParams as LinearLayout.LayoutParams).apply { width = dp(if (active) 16f else 6f) }
            v.background = GradientDrawable().apply {
                cornerRadius = dp(3f).toFloat()
                setColor(if (active) 0xFFFFFFFF.toInt() else 0x55FFFFFF)
            }
        }
    }

    private fun showNextPhoto() {
        if (photos.isEmpty()) return
        val idx = photoIndex % photos.size
        val file = photos[idx]
        photoIndex = (photoIndex + 1) % photos.size
        val w = resources.displayMetrics.widthPixels
        val h = resources.displayMetrics.heightPixels
        io.execute {
            val bmp: Bitmap = Photos.decode(file, w, h) ?: return@execute
            main.post { shownIndex = idx; markDot(); crossfade(bmp) }
        }
    }

    private fun crossfade(bmp: Bitmap) {
        if (isFinishing) return
        bgFront.animate().cancel()
        bgFront.setImageBitmap(bmp)
        bgFront.alpha = 0f
        bgFront.animate().alpha(1f).setDuration(1200).withEndAction {
            bgBack.setImageBitmap(bmp)
            bgFront.alpha = 0f
            bgFront.setImageDrawable(null)
        }.start()
    }
}
