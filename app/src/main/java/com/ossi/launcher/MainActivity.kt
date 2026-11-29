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
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : Activity() {

    private lateinit var root: FrameLayout
    private lateinit var bgBack: ImageView
    private lateinit var bgFront: ImageView
    private lateinit var clock: TextView
    private lateinit var date: TextView
    private lateinit var row: LinearLayout
    private lateinit var scroller: HorizontalScrollView

    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private var photos: List<File> = emptyList()
    private var photoIndex = 0
    private var builtVersion = -1
    private var lastFocus = 0

    private val locale: Locale = Locale.forLanguageTag("ar-SY-u-nu-latn")
    private val timeFmt = SimpleDateFormat("HH:mm", locale)
    private val dateFmt = SimpleDateFormat("EEEE، d MMMM", locale)

    private val tick = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) = updateClock()
    }
    private val pkgChanged = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            AppRepo.invalidate(); builtVersion = -1
            if (hasWindowFocus()) buildRow()
        }
    }
    private val nextPhoto = object : Runnable {
        override fun run() {
            showNextPhoto()
            main.postDelayed(this, Photos.intervalSec(this@MainActivity) * 1000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        root = FrameLayout(this).apply { layoutDirection = View.LAYOUT_DIRECTION_RTL }

        // Default background when no photos exist yet: dark neon gradient.
        root.background = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(0xFF0B1020.toInt(), 0xFF101830.toInt(), 0xFF2A0B2E.toInt())
        )
        bgBack = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        bgFront = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; alpha = 0f }
        root.addView(bgBack, FrameLayout.LayoutParams(-1, -1))
        root.addView(bgFront, FrameLayout.LayoutParams(-1, -1))

        // Shading so clock and tiles stay readable on any photo.
        root.addView(View(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0x99000000.toInt(), 0x00000000, 0x00000000, 0xCC000000.toInt()))
        }, FrameLayout.LayoutParams(-1, -1))

        val top = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val p = Ui.dp(this@MainActivity, 48f)
            setPadding(p, Ui.dp(this@MainActivity, 32f), p, 0)
        }
        clock = Ui.text(this, "", 64f, bold = true)
        date = Ui.text(this, "", 22f, color = 0xDDFFFFFF.toInt())
        top.addView(clock); top.addView(date)
        root.addView(top, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START))

        scroller = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            clipChildren = false
            clipToPadding = false
            isSmoothScrollingEnabled = true
        }
        row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            clipChildren = false
            clipToPadding = false
            val p = Ui.dp(this@MainActivity, 40f)
            setPadding(p, Ui.dp(this@MainActivity, 20f), p, Ui.dp(this@MainActivity, 20f))
        }
        scroller.addView(row)
        root.addView(scroller, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply {
            bottomMargin = Ui.dp(this@MainActivity, 36f)
        })

        setContentView(root)
        Ui.hideSystemUi(root)

        registerReceiver(pkgChanged, IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addDataScheme("package")
        })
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
        if (builtVersion != AppRepo.version) buildRow()
        restoreFocus()
        startSlideshow()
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

    // Home screen: Back does nothing, Home brings us to the first tile.
    override fun onBackPressed() {}

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        if (intent?.hasCategory(Intent.CATEGORY_HOME) == true) {
            lastFocus = 0
            restoreFocus()
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        // Long "Menu" on empty area or quick photo skip with fast-forward key.
        if (keyCode == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD) { main.removeCallbacks(nextPhoto); nextPhoto.run(); return true }
        return super.onKeyDown(keyCode, event)
    }

    private fun updateClock() {
        val now = Date()
        clock.text = timeFmt.format(now)
        date.text = dateFmt.format(now)
    }

    // ---------------- tiles ----------------

    private fun buildRow() {
        row.removeAllViews()
        val pinned = AppRepo.pinned(this)
        for (pkg in pinned) {
            val app = AppRepo.find(this, pkg) ?: continue
            row.addView(Ui.tile(this, app.label, app.banner, app.icon,
                onClick = { AppRepo.launch(this, pkg) },
                onMenu = { pinnedMenu(pkg) }))
        }
        row.addView(Ui.tile(this, "كل التطبيقات", null, getDrawable(R.drawable.ic_apps),
            onClick = { startActivity(Intent(this, AllAppsActivity::class.java)) }))
        row.addView(Ui.tile(this, "الصور", null, getDrawable(R.drawable.ic_photo),
            onClick = { startActivity(Intent(this, PhotosActivity::class.java)) }))
        row.addView(Ui.tile(this, "الإعدادات", null, getDrawable(R.drawable.ic_settings),
            onClick = { AppRepo.openSystemSettings(this) }))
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
                buildRow(); restoreFocus()
            }.show()
    }

    private fun rememberFocus() {
        val f = currentFocus ?: return
        val i = row.indexOfChild(f)
        if (i >= 0) lastFocus = i
    }

    private fun restoreFocus() {
        row.post {
            val v = row.getChildAt(lastFocus.coerceIn(0, maxOf(0, row.childCount - 1)))
            v?.requestFocus()
        }
    }

    // ---------------- slideshow ----------------

    private fun startSlideshow() {
        main.removeCallbacks(nextPhoto)
        val newList = Photos.list(this)
        val changed = newList.map { it.name } != photos.map { it.name }
        photos = newList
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

    private fun showNextPhoto() {
        if (photos.isEmpty()) return
        val file = photos[photoIndex % photos.size]
        photoIndex = (photoIndex + 1) % photos.size
        val w = resources.displayMetrics.widthPixels
        val h = resources.displayMetrics.heightPixels
        io.execute {
            val bmp: Bitmap = Photos.decode(file, w, h) ?: return@execute
            main.post { crossfade(bmp) }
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
