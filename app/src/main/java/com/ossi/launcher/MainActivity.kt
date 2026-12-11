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
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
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
    private var topChips: LinearLayout? = null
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

    // ---- screensaver: after a while without buttons only the photos + clock/date/weather stay ----
    private var lastInput = 0L
    private var saverOn = false
    private var swallowUp = -1
    private var heroView: View? = null
    private var taglineView: View? = null
    private var dockHost: View? = null
    private var logoView: ImageView? = null
    private val shades = ArrayList<View>()
    private val saverCheck = object : Runnable {
        override fun run() {
            val now = SystemClock.elapsedRealtime()
            // a dialog/menu is open, an app is being moved or an update downloads: that's "in use"
            if (!hasWindowFocus() || moving != null || downloading) lastInput = now
            val sec = Prefs.saverSec
            if (sec > 0 && !saverOn && now - lastInput >= sec * 1000L) enterSaver()
            main.postDelayed(this, 1000)
        }
    }

    private lateinit var timeFmt: SimpleDateFormat
    private var dateText: (Date) -> String = { "" }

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
            if (iv > 0 && !photosPaused) main.postDelayed(this, iv * 1000L)   // 0 = fixed photo
        }
    }

    private fun dp(v: Float) = Ui.dp(this, v)
    private val ROW = "dock-row"
    /** ⏪ ⏩ (and previous / next): flip the photos, also while the screensaver shows. */
    private val FLIP_KEYS = setOf(KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, KeyEvent.KEYCODE_MEDIA_NEXT,
        KeyEvent.KEYCODE_MEDIA_REWIND, KeyEvent.KEYCODE_MEDIA_PREVIOUS)
    private val MEDIA_KEYS = setOf(KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_REWIND,
        KeyEvent.KEYCODE_MEDIA_PREVIOUS, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.init(this)
        settingsVersion = Prefs.version
        Radio.init(this)
        FireSleep.reapply(this)   // the chosen Fire TV sleep, in case Fire OS changed it back
        makeFormats()

        root = FrameLayout(this).apply { clipChildren = false }
        Ui.direction(root)
        root.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, Prefs.background)
        bgA = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        bgB = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; alpha = 0f }
        root.addView(bgA, FrameLayout.LayoutParams(-1, -1))
        root.addView(bgB, FrameLayout.LayoutParams(-1, -1))
        addShading()

        root.addView(buildTopBar(), FrameLayout.LayoutParams(-1, -2, Gravity.TOP))
        root.addView(buildHero().also { heroView = it }, FrameLayout.LayoutParams(dp(520f), -2, Gravity.TOP or Gravity.START).apply {
            topMargin = dp(if (Prefs.bigClock) 86f else 106f); marginStart = dp(46f)
        })

        root.addView(buildCards(), FrameLayout.LayoutParams(dp(272f), -2, Gravity.TOP or Gravity.END).apply {
            topMargin = dp(92f); marginEnd = dp(30f)
        })

        // photo counter: under the cards; with the radio card there it moves to the other side (no overlap)
        val counterSide = if (Prefs.int("rCardOn", 0) == 0) Gravity.START else Gravity.END
        root.addView(buildCounter(), FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or counterSide).apply {
            if (counterSide == Gravity.END) marginEnd = dp(40f) else marginStart = dp(40f)
            bottomMargin = dp(150f * Prefs.iconScale)
        })

        // The dock never scrolls: it stays put and, if there are many apps, shrinks a bit to fit the screen.
        val scroller = FrameLayout(this).apply { clipChildren = false; clipToPadding = false }
        dock = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_HORIZONTAL or Gravity.BOTTOM
            clipChildren = false; clipToPadding = false
            setPadding(dp(30f), dp(30f), dp(30f), dp(8f))
        }
        scroller.addView(dock, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_HORIZONTAL or Gravity.BOTTOM))
        root.addView(scroller, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { bottomMargin = dp(8f) })
        dockHost = scroller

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
        }.also { shades += it }, FrameLayout.LayoutParams(-1, -1))
        root.addView(View(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, intArrayOf(c, 0x00000000))
        }.also { shades += it }, FrameLayout.LayoutParams(-1, dp(220f), Gravity.BOTTOM))
    }

    private fun buildTopBar(): LinearLayout {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            clipChildren = false; clipToPadding = false
            // the clock side sits close to the screen edge, away from the buttons
            setPaddingRelative(dp(26f), dp(8f), dp(14f), dp(8f))
        }
        // Logo + buttons: fixed (no scrolling); they get the space the clock and weather leave.
        val chips = LinearLayout(this).apply {
            topChips = this
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            // never drawn over the clock/weather: whatever doesn't fit is cut at its own edge
            clipChildren = true; clipToPadding = false
            setPadding(dp(4f), dp(6f), dp(4f), dp(6f))
        }
        val logo = ImageView(this).apply {
            setImageDrawable(Ui.logo(this@MainActivity))   // own logo from the phone, or the original
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        logoView = logo
        // Round logo with a transparent background (no square around it).
        chips.addView(logo, LinearLayout.LayoutParams(dp(60f), dp(60f)).apply { marginEnd = dp(14f) })
        // Order: Settings, update status, Photos, My apps, Wi-Fi
        chips.addView(Ui.navChip(this, T.s("settings"), getDrawable(R.drawable.ic_settings)) {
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
        chips.addView(updateChip)
        styleUpdateChip(false)

        chips.addView(Ui.navChip(this, T.s("photos"), getDrawable(R.drawable.ic_photo)) {
            startActivity(Intent(this, PhotosActivity::class.java))
        })
        chips.addView(Ui.navChip(this, T.s("my_apps"), getDrawable(R.drawable.ic_apps)) {
            startActivity(Intent(this, AllAppsActivity::class.java))
        })
        chips.addView(Ui.navChip(this, T.s("wifi"), getDrawable(R.drawable.ic_wifi)) {
            startActivity(Intent(this, NetworkActivity::class.java))
        })
        bar.addView(chips, LinearLayout.LayoutParams(0, -2, 1f))

        // Clock (+ date) and the weather beside it, always left-to-right: [time/date] | [weather]
        val area = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR
        }
        if (!Prefs.bigClock) {
            val clockCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = if (Prefs.dateCentered) Gravity.CENTER_HORIZONTAL else Gravity.START
            }
            clock = Ui.text(this, "", 30f * Prefs.clockScale).apply {
                includeFontPadding = false; setSingleLine(true)
            }.also { Ui.styleClock(this, it) }
            clockCol.addView(clock)
            if (Prefs.showDate) {
                date = Ui.text(this, "", 13f * Prefs.clockScale * Prefs.dateScale).apply { setSingleLine(true) }.also { Ui.styleDate(this, it) }
                clockCol.addView(date, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(2f) })
            }
            Ui.clockCard(this, clockCol)
            area.addView(clockCol)
        }
        if (Weather.shown) {
            if (!Prefs.bigClock) area.addView(View(this).apply { setBackgroundColor(0x66FFFFFF) },
                LinearLayout.LayoutParams(dp(1f), dp(42f)).apply { marginStart = dp(12f); marginEnd = dp(12f) })
            val wcol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
            weatherTemp = Ui.text(this, "", 22f * Prefs.clockScale, bold = true, shadow = true).apply { setSingleLine(true) }
            weatherCity = Ui.text(this, "", 11f, color = 0xDDFFFFFF.toInt(), shadow = true).apply {
                setSingleLine(true); maxWidth = dp(90f); ellipsize = android.text.TextUtils.TruncateAt.END
            }
            wcol.addView(weatherTemp); wcol.addView(weatherCity)
            wcol.visibility = View.GONE
            weatherBox = wcol
            area.addView(wcol)
        }
        bar.addView(area, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(10f) })
        return bar
    }

    // ---------------- home cards: next prayer, favourite teams ----------------
    private lateinit var cardsBox: LinearLayout
    private var prayerCard: LinearLayout? = null
    private var pName: TextView? = null
    private var pTime: TextView? = null
    private var pLeft: TextView? = null
    private var pAt = 0L
    private var matchCard: LinearLayout? = null
    private var radioCard: RadioCard? = null
    private var games: List<Matches.Game> = emptyList()
    private var gameIndex = 0
    private var lastGames = 0L

    private fun cardBg(focused: Boolean) = GradientDrawable(GradientDrawable.Orientation.TL_BR,
        intArrayOf(0xE614234A.toInt(), 0xF00B1430.toInt())).apply {
        cornerRadius = dp(16f).toFloat()
        setStroke(dp(if (focused) 2.5f else 1f), if (focused) Ui.accent else 0x2EFFFFFF)
    }

    /**
     * Card background from a picture: fills the card (centre crop), rounded corners,
     * a dark veil on top so the white text stays readable, and the frame (accent colour while chosen).
     */
    private class ArtDrawable(private val bmp: Bitmap?, private val radius: Float, private val stroke: Float, private val edge: Int) :
        android.graphics.drawable.Drawable() {
        private val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.FILTER_BITMAP_FLAG)
        override fun draw(c: android.graphics.Canvas) {
            val r = android.graphics.RectF(bounds)
            val clip = android.graphics.Path().apply { addRoundRect(r, radius, radius, android.graphics.Path.Direction.CW) }
            c.save(); c.clipPath(clip)
            if (bmp != null) {
                val sc = maxOf(r.width() / bmp.width, r.height() / bmp.height)
                val w = bmp.width * sc; val h = bmp.height * sc
                // see-through: the home photo behind the card still shows a little
                p.alpha = 150
                c.drawBitmap(bmp, null, android.graphics.RectF(r.centerX() - w / 2, r.centerY() - h / 2, r.centerX() + w / 2, r.centerY() + h / 2), p)
                p.alpha = 255
            } else { p.color = 0x990B1430.toInt(); c.drawRect(r, p) }
            p.shader = android.graphics.LinearGradient(0f, r.top, 0f, r.bottom, 0x33000000, 0x66000000, android.graphics.Shader.TileMode.CLAMP)
            c.drawRect(r, p); p.shader = null
            c.restore()
            p.style = android.graphics.Paint.Style.STROKE; p.strokeWidth = stroke; p.color = edge
            val half = stroke / 2
            c.drawRoundRect(android.graphics.RectF(r.left + half, r.top + half, r.right - half, r.bottom - half), radius, radius, p)
            p.style = android.graphics.Paint.Style.FILL
        }
        override fun setAlpha(alpha: Int) {}
        override fun setColorFilter(cf: android.graphics.ColorFilter?) {}
        @Deprecated("Deprecated in Java") override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
    }

    private fun focusable(card: LinearLayout, art: Int = 0, onClick: () -> Unit) {
        card.isFocusable = true; card.isClickable = true
        val bmp = if (art != 0) android.graphics.BitmapFactory.decodeResource(resources, art) else null
        fun bg(f: Boolean): android.graphics.drawable.Drawable =
            if (art == 0) cardBg(f)
            else ArtDrawable(bmp, dp(16f).toFloat(), dp(if (f) 2.5f else 1f).toFloat(), if (f) Ui.accent else 0x40FFFFFF)
        card.background = bg(false)
        card.clipToOutline = false
        card.setOnFocusChangeListener { v, has ->
            v.background = bg(has)
            v.animate().scaleX(if (has) 1.04f else 1f).scaleY(if (has) 1.04f else 1f).setDuration(110).start()
        }
        card.setOnClickListener { onClick() }
    }

    /** Small column whose lines are all centred. */
    private fun centred(vararg views: View): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
        for (v in views) addView(v, LinearLayout.LayoutParams(-2, -2).apply { gravity = Gravity.CENTER_HORIZONTAL })
    }

    private fun buildCards(): LinearLayout {
        cardsBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; clipChildren = false }
        if (Prefs.int("pCardOn", 0) == 0) {
            // two centred halves: [next prayer · name · time]  |  [time left]
            val c = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(10f), dp(8f), dp(10f), dp(8f))
            }
            focusable(c, R.drawable.card_prayer) { startActivity(Intent(this, PrayerActivity::class.java)) }
            pName = Ui.text(this, "", 20f, bold = true, shadow = true)
            pTime = Ui.text(this, "", 14f, bold = true, shadow = true).apply { textDirection = View.TEXT_DIRECTION_LTR }
            c.addView(centred(Ui.text(this, T.s("p_next"), 10.5f, color = 0xE6FFFFFF.toInt(), shadow = true), pName!!, pTime!!),
                LinearLayout.LayoutParams(0, -2, 1f))
            pLeft = Ui.text(this, "", 22f, bold = true, color = Gold.LIGHT, shadow = true).apply { textDirection = View.TEXT_DIRECTION_LTR }
            c.addView(centred(Ui.text(this, T.s("p_left"), 10.5f, color = 0xE6FFFFFF.toInt(), shadow = true), pLeft!!),
                LinearLayout.LayoutParams(0, -2, 1f))
            c.visibility = View.GONE
            prayerCard = c
            cardsBox.addView(c, LinearLayout.LayoutParams(-1, dp(88f)).apply { bottomMargin = dp(10f) })
        }
        if (Prefs.int("mCardOn", 0) == 0) {
            val c = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14f), dp(8f), dp(14f), dp(8f))
            }
            focusable(c, R.drawable.card_matches) { Matches.openInOssiTv(this) }
            c.visibility = View.GONE
            matchCard = c
            cardsBox.addView(c, LinearLayout.LayoutParams(-1, dp(100f)))
        }
        if (Prefs.int("rCardOn", 0) == 0) {
            // radio under the matches: ⏯ in the middle, ◀ ▶ change the station, OK held / ☰ = packages
            val rc = RadioCard(this)
            radioCard = rc
            cardsBox.addView(rc.view, LinearLayout.LayoutParams(-1, dp(76f)).apply { topMargin = dp(10f) })
        }
        return cardsBox
    }

    private val cardTick = object : Runnable {
        override fun run() {
            val left = pLeft
            if (left != null && pAt > 0) {
                if (System.currentTimeMillis() >= pAt) refreshPrayerCard() else left.text = Gold.countdown(pAt)
            }
            // while the home screen stays open: fresh weather every 10 min,
            // matches every 10 s while one is live (score + minute), else every 5 min
            loadWeather()
            val live = games.any { it.state == "in" || (it.state == "pre" && it.start <= System.currentTimeMillis()) }
            if (matchCard != null && System.currentTimeMillis() - lastGames > (if (live) 10_000L else 5 * 60_000L)) loadGames(force = true)
            main.postDelayed(this, 1000L - System.currentTimeMillis() % 1000L)
        }
    }

    private fun refreshCards() {
        refreshPrayerCard()
        loadGames(force = true)   // coming back to the home screen: always fresh scores
        main.removeCallbacks(cardTick)
        main.post(cardTick)
    }

    private fun refreshPrayerCard() {
        val c = prayerCard ?: return
        val p = Prayer.place()
        if (p == null) { c.visibility = View.GONE; return }
        val (i, at) = Prayer.next(p)
        pAt = at
        pName?.text = T.s(Prayer.NAMES[i])
        pTime?.text = Gold.clock(at, java.util.TimeZone.getTimeZone(p.tz))
        pLeft?.text = Gold.countdown(at)
        c.visibility = View.VISIBLE
    }

    private fun loadGames(force: Boolean = false) {
        val c = matchCard ?: return
        if (Prefs.int("mDefaults", 0) == 0 && Matches.teams().isEmpty()) {
            lastGames = System.currentTimeMillis()
            Matches.ensureDefaults { if (!isFinishing && Matches.teams().isNotEmpty()) { lastGames = 0; loadGames() } }
            return
        }
        if (Matches.teams().isEmpty()) { c.visibility = View.GONE; return }
        if (!force && System.currentTimeMillis() - lastGames < 60_000L && games.isNotEmpty()) { showGame(); return }
        lastGames = System.currentTimeMillis()
        Matches.games(this, force) { list ->
            if (isFinishing) return@games
            games = list
            if (list.isEmpty()) { c.visibility = View.GONE; return@games }
            gameIndex = gameIndex.coerceIn(0, list.size - 1)
            val wasGone = c.visibility != View.VISIBLE
            showGame()
            if (wasGone) dock.post { linkFocus() }
        }
    }

    /** when the next team's match is due: refreshing the scores must not restart the rotation */
    private var rotateAt = 0L
    private val nextGame = Runnable { rotateAt = 0L; gameIndex++; showGame() }

    /** One match at a time; with several teams they take turns every 8 seconds. */
    private fun showGame() {
        val c = matchCard ?: return
        main.removeCallbacks(nextGame)
        if (games.isEmpty()) return
        val g = games[gameIndex.mod(games.size)]
        c.removeAllViews()
        c.addView(Ui.text(this, "⚽ " + T.s("m_title"), 10f, color = 0xE6FFFFFF.toInt(), shadow = true))
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR
        }
        row.addView(teamView(g.home), LinearLayout.LayoutParams(0, -2, 1f))
        val big = when (g.state) {
            "pre" -> SimpleDateFormat(if (Prefs.clock24) "HH:mm" else "h:mm a", java.util.Locale.US).format(Date(g.start))
            else -> "${g.home.score} - ${g.away.score}"
        }
        // middle, all centred: day ("Today") above the time / score, competition under it
        // live: "● مباشر" on top, the score, and the current minute (e.g. 67') under it
        val live = g.state == "in"
        // live: the minute sits right beside "● مباشر" (e.g. "● مباشر  67'"), the league under the score
        val minute = g.clock.ifBlank { g.detail }.takeIf { it.isNotBlank() && it != "0'" }
        val sub = when (g.state) { "post" -> T.s("m_final"); else -> g.competition }
        val top = if (live) "● " + T.s("m_live") + (minute?.let { "  \u2066$it\u2069" } ?: "") else Matches.dayLabel(g.start)
        val mid = centred(
            Ui.text(this, top, if (live) 11f else 10f, bold = true, color = if (live) 0xFFFF5370.toInt() else 0xE6FFFFFF.toInt(), shadow = true).apply { maxLines = 1 },
            Ui.text(this, big, 18f, bold = true, shadow = true).apply { textDirection = View.TEXT_DIRECTION_LTR },
            Ui.text(this, sub, 9f, color = 0xCCFFFFFF.toInt(), shadow = true).apply { maxLines = 1 })
        row.addView(mid, LinearLayout.LayoutParams(dp(96f), -2))
        row.addView(teamView(g.away), LinearLayout.LayoutParams(0, -2, 1f))
        c.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(1f) })
        if (games.size > 1) {
            val dots = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
            for (k in games.indices) dots.addView(View(this).apply {
                background = GradientDrawable().apply { cornerRadius = dp(3f).toFloat(); setColor(if (k == gameIndex.mod(games.size)) 0xFFFFFFFF.toInt() else 0x66FFFFFF) }
            }, LinearLayout.LayoutParams(dp(if (k == gameIndex.mod(games.size)) 12f else 5f), dp(5f)).apply { marginStart = dp(2f); marginEnd = dp(2f) })
            c.addView(dots, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(3f) })
            val now = System.currentTimeMillis()
            if (rotateAt <= now || rotateAt - now > Matches.rotateSec * 1000L) rotateAt = now + Matches.rotateSec * 1000L
            main.postDelayed(nextGame, rotateAt - now)
        }
        c.visibility = View.VISIBLE
    }

    private fun teamView(s: Matches.Side): LinearLayout {
        val v = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        val badge = TextView(this).apply {
            text = s.abbr.take(3); textSize = 9f; setTextColor(0xFFFFFFFF.toInt()); gravity = Gravity.CENTER
            typeface = Fonts.get(true)
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0x33FFFFFF) }
        }
        val frame = FrameLayout(this)
        frame.addView(badge, FrameLayout.LayoutParams(-1, -1))
        val logo = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        frame.addView(logo, FrameLayout.LayoutParams(-1, -1))
        if (s.logo.isNotBlank()) Net.bitmap(this, s.logo, "logo_" + s.logo.hashCode()) { b ->
            if (b != null) { logo.setImageBitmap(b); badge.visibility = View.GONE }
        }
        v.addView(frame, LinearLayout.LayoutParams(dp(30f), dp(30f)))
        v.addView(Ui.text(this, s.name, 10f, bold = true, shadow = true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; gravity = Gravity.CENTER },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(2f) })
        return v
    }

    // ---------------- weather ----------------
    private var weatherBox: View? = null
    private var weatherTemp: TextView? = null
    private var weatherCity: TextView? = null
    private var lastWeather = 0L

    private fun loadWeather(force: Boolean = false) {
        val box = weatherBox ?: return
        if (!force && System.currentTimeMillis() - lastWeather < 10 * 60_000L) return
        lastWeather = System.currentTimeMillis()
        Weather.current(this) { now, place ->
            if (isFinishing || now == null) return@current
            weatherTemp?.text = Weather.icon(now.code, now.day) + " " + now.temp + "°"
            weatherCity?.text = place?.name ?: ""
            box.visibility = View.VISIBLE
        }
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
            if (!Prefs.bigClock) hero.addView(Ui.text(this, T.s("tagline"), 16f, color = 0xF0FFFFFF.toInt()).also { taglineView = it })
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
        makeFormats()
        updateClock()
        main.removeCallbacks(secondTick)
        if (Prefs.clockSeconds) main.post(secondTick)
        loadWeather()
        Adhan.launcherVisible = true
        Adhan.schedule(this)
        OssiTvInstall.afterInstall(this)   // Ossi TV just installed from the dock → pin it, drop the file
        HomeRepair.ensureEnabled(this)     // Home service switched off (update, reset)? on again by itself
        refreshCards()
        radioCard?.onResume()
        dock.post { linkFocus() }   // cards may have been switched on/off in the settings
        AppRepo.refreshIfChanged(this)
        if (builtVersion != AppRepo.version) buildDock()
        restoreFocus()
        startSlideshow()
        main.post(updatePoll)
        // Photo upload page stays reachable from the phone while the home screen is shown.
        PhotoHost.acquire(this, photoListener)
        logoView?.setImageDrawable(Ui.logo(this))   // the logo may have been changed from the phone
        lastInput = SystemClock.elapsedRealtime()
        main.removeCallbacks(saverCheck)
        main.postDelayed(saverCheck, 1000)
        // once after an update: what's new in this version
        root.post { WhatsNew.maybeShow(this) }
    }

    private val photoListener = object : PhotoHost.Listener {
        override fun onPhotosChanged() { startSlideshow(); logoView?.setImageDrawable(Ui.logo(this@MainActivity)) }
    }

    override fun onPause() {
        super.onPause()
        try { unregisterReceiver(tick) } catch (_: Throwable) {}
        main.removeCallbacks(nextPhoto)
        main.removeCallbacks(secondTick)
        main.removeCallbacks(updatePoll)
        main.removeCallbacks(cardTick)
        main.removeCallbacks(nextGame)
        main.removeCallbacks(saverCheck)
        exitSaver(animate = false)
        radioCard?.onPause()
        Adhan.launcherVisible = false
        PhotoHost.release(photoListener)
        rememberFocus()
    }

    override fun onDestroy() {
        WhatsNew.close()
        try { unregisterReceiver(pkgChanged) } catch (_: Throwable) {}
        io.shutdownNow()
        super.onDestroy()
    }

    // Home screen: Back does nothing.
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {}

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        exitSaver(animate = true)   // Home pressed while the screensaver shows: icons back
        lastInput = SystemClock.elapsedRealtime()
        if (intent?.hasCategory(Intent.CATEGORY_HOME) == true) { lastFocus = 0; restoreFocus() }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD) { main.removeCallbacks(nextPhoto); nextPhoto.run(); return true }
        return super.onKeyDown(keyCode, event)
    }

    private fun openSettings(action: String) {
        HomeWatchService.allowAmazon()
        try { startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        catch (_: Throwable) { AppRepo.openSystemSettings(this) }
    }

    /** Time and date formats from the settings (re-read on every resume, so changes always apply). */
    private fun makeFormats() {
        val dl = Prefs.dateLang                       // 0 like the launcher, 1 English short, 2 German
        val foreign = dl == 1
        val dLang = when (dl) { 1 -> "en"; 2 -> "de"; else -> Prefs.lang }
        val loc = when {
            foreign -> java.util.Locale.ENGLISH
            dLang == "de" -> java.util.Locale.GERMANY
            dLang == "en" -> java.util.Locale.UK
            else -> T.locale()
        }
        val sec = if (Prefs.clockSeconds) ":ss" else ""
        timeFmt = SimpleDateFormat(if (Prefs.clock24) "HH:mm$sec" else "h:mm$sec a", loc)
        val fmt = Prefs.dateFormat.coerceIn(0, 4)
        if (fmt < 4) {
            val patterns = when {
                foreign -> listOf("EEE, MMM d", "dd/MM/yyyy", "EEE, dd/MM", "d MMM yyyy")
                dLang == "de" -> listOf("EEEE, d. MMMM", "dd.MM.yyyy", "EEEE, dd.MM.", "d. MMMM yyyy")
                dLang == "en" -> listOf("EEEE, d MMMM", "dd/MM/yyyy", "EEEE, dd/MM", "d MMMM yyyy")
                else -> listOf("EEEE، d MMMM", "dd/MM/yyyy", "EEEE، dd/MM", "d MMMM yyyy")
            }
            val f = SimpleDateFormat(patterns[fmt], loc)
            dateText = { f.format(it) }
        } else {
            // weekday, day, the first 3 letters of the month, year — e.g. "Samstag, 6. Dez 2026"
            val wd = SimpleDateFormat(if (foreign) "EEE" else "EEEE", loc)
            val mon = SimpleDateFormat("LLLL", loc)
            val day = SimpleDateFormat("d", loc)
            val yr = SimpleDateFormat("yyyy", loc)
            dateText = { d ->
                val m = mon.format(d).take(3)
                when {
                    dLang == "de" && !foreign -> "${wd.format(d)}, ${day.format(d)}. $m ${yr.format(d)}"
                    dLang == "ar" && !foreign -> "${wd.format(d)}، ${day.format(d)} $m ${yr.format(d)}"
                    else -> "${wd.format(d)}, ${day.format(d)} $m ${yr.format(d)}"
                }
            }
        }
    }

    private fun updateClock() {
        val now = Date()
        val t = timeFmt.format(now)
        val d = dateText(now)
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

    /** Dock items in order, whatever the look (the "two rows" look nests them in rows). */
    private fun dockItems(): List<View> {
        val out = ArrayList<View>()
        for (i in 0 until dock.childCount) {
            val v = dock.getChildAt(i)
            if (v.tag == ROW) { val r = v as LinearLayout; for (k in 0 until r.childCount) out += r.getChildAt(k) } else out += v
        }
        return out
    }

    private fun buildDock() {
        dock.removeAllViews()
        val look = Prefs.int("dockStyle", 3).coerceIn(0, 4)
        dock.orientation = if (look == 4) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        dock.gravity = Gravity.CENTER_HORIZONTAL or Gravity.BOTTOM
        dock.background = null
        dock.setPadding(dp(30f), dp(30f), dp(30f), dp(8f))
        dock.scaleX = 1f; dock.scaleY = 1f
        if (look == 1) {
            // one frosted glass bar; icons and the chosen name stay inside it
            dock.background = GradientDrawable().apply { cornerRadius = dp(30f).toFloat(); setColor(0x2EFFFFFF); setStroke(dp(1f), 0x40FFFFFF) }
            dock.setPadding(dp(18f), dp(12f), dp(18f), dp(8f))
        }
        val pinned = AppRepo.pinned(this).mapNotNull { pkg -> AppRepo.find(this, pkg)?.let { pkg to it } }
        var row1: LinearLayout? = null; var row2: LinearLayout? = null
        if (look == 4) {
            row1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; clipChildren = false; tag = ROW }
            row2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; clipChildren = false; tag = ROW }
            dock.addView(row1, LinearLayout.LayoutParams(-2, -2).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = dp(10f) })
            dock.addView(row2, LinearLayout.LayoutParams(-2, -2).apply { gravity = Gravity.CENTER_HORIZONTAL })
        }
        pinned.forEachIndexed { n, (pkg, app) ->
            val click = { if (moving == null) AppRepo.launch(this, pkg) }
            val sub: String? = null   // the dock shows only the app name (no prayer time line)
            val item = when (look) {
                0 -> Ui.dockItem(this, app.label, app.icon ?: app.banner, onClick = click)
                4 -> if (n < 3) Ui.dockAlt(this, 2, app.label, app.icon ?: app.banner, false, sub, onClick = click)
                     else Ui.dockAlt(this, 3, app.label, app.icon ?: app.banner, false, null, small = true, onClick = click)
                else -> Ui.dockAlt(this, look, app.label, app.icon ?: app.banner, false, sub, onClick = click)
            }
            item.tag = pkg
            item.setOnLongClickListener { startMove(pkg); true }
            item.setOnKeyListener { _, code, ev ->
                if (code == KeyEvent.KEYCODE_MENU && ev.action == KeyEvent.ACTION_UP && moving == null) { appOptions(pkg); true } else false
            }
            when {
                look == 4 && n < 3 -> row1!!.addView(item)
                look == 4 -> row2!!.addView(item)
                else -> dock.addView(item)
            }
        }
        // new Fire TV without Ossi TV: an "Install Ossi TV" card right in the dock
        if (!OssiTvInstall.installed(this)) {
            val otvClick = { OssiTvInstall.start(this) }
            val otvIcon = getDrawable(R.drawable.ossitv_icon)
            val otv = when (look) {
                0 -> Ui.dockItem(this, T.s("otv_install"), otvIcon, onClick = otvClick)
                4 -> Ui.dockAlt(this, 3, T.s("otv_install"), otvIcon, false, null, small = true, onClick = otvClick)
                else -> Ui.dockAlt(this, look, T.s("otv_install"), otvIcon, false, null, onClick = otvClick)
            }
            if (look == 4) row2!!.addView(otv) else dock.addView(otv)
        }
        val addClick = { startActivity(Intent(this, AllAppsActivity::class.java).putExtra(AllAppsActivity.EXTRA_PICK, true)) }
        val add = when (look) {
            0 -> Ui.dockItem(this, T.s("add_app"), getDrawable(R.drawable.ic_add), tintIcon = true, onClick = addClick)
            2 -> Ui.dockAlt(this, 2, T.s("add_app"), getDrawable(R.drawable.ic_add), true, null, onClick = addClick)   // same card as the apps
            4 -> Ui.dockAlt(this, 3, T.s("add_app"), getDrawable(R.drawable.ic_add), true, null, small = true, onClick = addClick)
            else -> Ui.dockAlt(this, look, T.s("add_app"), getDrawable(R.drawable.ic_add), true, null, onClick = addClick)
        }
        if (look == 4) row2!!.addView(add) else dock.addView(add)
        builtVersion = AppRepo.version
        fitDock()
        dock.post { linkFocus() }
    }

    /**
     * Remote navigation (Kawa's layout):
     *  - top bar buttons ⬇ → the dock item right below them,
     *    except Wi-Fi (the left end of the bar) ⬇ → the prayer card;
     *  - dock items ⬆ → the top bar button above them,
     *    except "+" (the left end of the dock) ⬆ → the matches card;
     *  - between the two cards ⬆⬇, prayer card ⬆ → Wi-Fi, matches card ⬇ → "+".
     */
    private fun linkFocus() {
        val chips = topChips ?: return
        val top = (0 until chips.childCount).map { chips.getChildAt(it) }.filter { it.isFocusable && it.visibility == View.VISIBLE }
        val bottom = dockItems().filter { it.visibility == View.VISIBLE }
        if (top.isEmpty() || bottom.isEmpty()) return
        val loc = IntArray(2)
        fun cx(v: View): Int { v.getLocationOnScreen(loc); return loc[0] + (v.width * v.scaleX).toInt() / 2 }
        fun idOf(v: View): Int { if (v.id == View.NO_ID) v.id = View.generateViewId(); return v.id }
        val tx = top.map { cx(it) }; val bx = bottom.map { cx(it) }
        val wifi = top[tx.indices.minByOrNull { tx[it] }!!]       // left end of the top bar
        val add = bottom[bx.indices.minByOrNull { bx[it] }!!]     // left end of the dock ("+")
        top.forEachIndexed { i, v -> v.nextFocusDownId = idOf(bottom[bx.indices.minByOrNull { Math.abs(bx[it] - tx[i]) }!!]) }
        bottom.forEachIndexed { i, v -> v.nextFocusUpId = idOf(top[tx.indices.minByOrNull { Math.abs(tx[it] - bx[i]) }!!]) }
        // the right ends belong together: ▼ from the right end of the top bar lands on the right end of the dock
        val topRight = top[tx.indices.maxByOrNull { tx[it] }!!]
        val dockRight = bottom[bx.indices.maxByOrNull { bx[it] }!!]
        topRight.nextFocusDownId = idOf(dockRight)
        dockRight.nextFocusUpId = idOf(topRight)
        val cards = listOfNotNull(prayerCard, matchCard, radioCard?.view).filter { it.visibility == View.VISIBLE }
        if (cards.isNotEmpty()) {
            val first = cards.first(); val last = cards.last()
            wifi.nextFocusDownId = idOf(first)
            add.nextFocusUpId = idOf(last)          // ⬆ from the dock: the radio card's ⏯
            first.nextFocusUpId = idOf(wifi)
            last.nextFocusDownId = idOf(add)
            for (k in 0 until cards.size - 1) { cards[k].nextFocusDownId = idOf(cards[k + 1]); cards[k + 1].nextFocusUpId = idOf(cards[k]) }
        }
        // ◀ ▶ stay inside the dock: its two ends no longer jump up to the top bar (up only with ⬆)
        val rows = if (dock.orientation == LinearLayout.VERTICAL)
            (0 until dock.childCount).map { dock.getChildAt(it) }.filter { it.tag == ROW }
                .map { r -> (0 until (r as LinearLayout).childCount).map { r.getChildAt(it) } }
        else listOf(dockItems())
        for (r in rows) {
            val vis = r.filter { it.visibility == View.VISIBLE && it.isFocusable }.sortedBy { cx(it) }
            if (vis.isEmpty()) continue
            vis.first().nextFocusLeftId = idOf(vis.first())
            vis.last().nextFocusRightId = idOf(vis.last())
        }
    }

    /** All dock items always visible: if they are wider than the screen, the whole dock is scaled down evenly. */
    private fun fitDock() {
        val screenW = resources.displayMetrics.widthPixels
        dock.measure(View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val w = dock.measuredWidth
        val avail = screenW - dp(24f)
        // exact width so nothing gets squeezed; centred; then scaled around its bottom centre
        dock.layoutParams = FrameLayout.LayoutParams(w, -2, Gravity.CENTER_HORIZONTAL or Gravity.BOTTOM).apply {
            if (Prefs.int("dockStyle", 3) == 1) bottomMargin = dp(16f)   // glass bar floats a little above the edge
        }
        // size from the settings (classic look sizes its icons itself; the two-row look stays clear of the
        // cards above it); never wider than the screen
        val want = when (Prefs.int("dockStyle", 3)) { 0 -> 1f; 4 -> minOf(Prefs.iconScale, 1.2f); else -> Prefs.iconScale }
        val k = minOf(want, avail.toFloat() / w)
        dock.pivotX = w / 2f
        dock.pivotY = dock.measuredHeight.toFloat()   // grows/shrinks from its bottom edge right away
        dock.post { dock.pivotY = dock.height.toFloat() }
        dock.scaleX = k; dock.scaleY = k
    }

    // ---- move mode: long-press OK on an app, then ◀ ▶ to move it, OK to drop ----
    private var moving: String? = null

    private fun startMove(pkg: String) {
        moving = pkg
        markMoving()
        Ui.toast(this, T.s("move_hint"))
    }

    private fun markMoving() {
        for (v in dockItems()) {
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
        dockItems().forEachIndexed { k, v -> if (v.tag == pkg) { lastFocus = k; v.requestFocus() } }
        markMoving()
    }

    /** Everything except the photos and the clock/date/weather. */
    private fun saverViews(): List<View> {
        val v = ArrayList<View>()
        topChips?.let { v += it }
        if (::cardsBox.isInitialized) v += cardsBox
        dockHost?.let { v += it }
        if (::counter.isInitialized) v += counter
        v += shades
        // the big clock lives in the hero: then only the greeting goes away
        if (Prefs.bigClock) { greeting?.let { v += it }; taglineView?.let { v += it } } else heroView?.let { v += it }
        return v
    }

    private fun enterSaver() {
        if (saverOn) return
        saverOn = true
        if (Radio.saverMode == 1 && Radio.busy) Radio.pause()   // radio setting: stop with the screensaver
        Log.i("OssiHome", "screensaver on")
        for (v in saverViews()) v.animate().alpha(0f).setDuration(700).start()
    }

    private fun exitSaver(animate: Boolean) {
        if (!saverOn) return
        saverOn = false
        lastInput = SystemClock.elapsedRealtime()
        for (v in saverViews()) { v.animate().cancel(); if (animate) v.animate().alpha(1f).setDuration(220).start() else v.alpha = 1f }
    }

    private fun endMove() {
        moving = null
        markMoving()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // Volume keys always do their job (and, like every key, end the screensaver).
        val volume = event.keyCode == KeyEvent.KEYCODE_VOLUME_UP || event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN ||
            event.keyCode == KeyEvent.KEYCODE_VOLUME_MUTE
        if (saverOn) {
            // ⏪ ⏩ flip the photos and the screensaver stays
            if (event.keyCode in FLIP_KEYS && photos.size > 1) {
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) photoKey(event.keyCode)
                return true
            }
            // any other button only brings the icons back (the button itself does nothing else)
            if (event.action == KeyEvent.ACTION_DOWN) { if (!volume) swallowUp = event.keyCode; exitSaver(animate = true) }
            if (!volume) return true
        }
        if (swallowUp != -1 && event.keyCode == swallowUp) {
            if (event.action == KeyEvent.ACTION_UP) swallowUp = -1
            return true
        }
        lastInput = SystemClock.elapsedRealtime()
        if (moving == null) {
            // ⏯ ⏪ ⏩ while the radio card has the focus: the radio (otherwise: the photos)
            val rc = radioCard
            if (rc != null && rc.view.hasFocus() && event.keyCode in MEDIA_KEYS) {
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) rc.mediaKey(event.keyCode)
                return true
            }
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 && photoKey(event.keyCode)) return true
            if (event.keyCode in MEDIA_KEYS) return true   // the key's release
            return super.dispatchKeyEvent(event)
        }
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
        val i = dockItems().indexOf(f)
        if (i >= 0) lastFocus = i
    }

    private fun restoreFocus() {
        if (focusOnUpdate) { focusOnUpdate = false; updateChip.post { updateChip.requestFocus() }; return }
        dock.post {
            val items = dockItems()
            items.getOrNull(lastFocus.coerceIn(0, maxOf(0, items.size - 1)))?.requestFocus()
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
        } else if (iv > 0 && !photosPaused) {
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
        counterText.text = (if (photosPaused) "⏸  " else "") + "${photoIndex % photos.size + 1} / ${photos.size}"
    }

    private fun runCounterBar(ms: Long) {
        counterBar.animate().cancel()
        counterBar.pivotX = if (Prefs.rtl) counterBar.width.toFloat() else 0f
        counterBar.scaleX = 0f
        if (ms > 0) counterBar.animate().scaleX(1f).setDuration(ms).setInterpolator(LinearInterpolator()).start()
        else counterBar.scaleX = 1f
    }

    /** Remote's media keys on the home screen: ⏪ previous photo, ⏩ next photo, ⏯ stop / go on. */
    private var photosPaused = false

    private fun photoKey(code: Int): Boolean {
        if (photos.size < 1) return false
        when (code) {
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, KeyEvent.KEYCODE_MEDIA_NEXT -> stepPhoto(+1)
            KeyEvent.KEYCODE_MEDIA_REWIND, KeyEvent.KEYCODE_MEDIA_PREVIOUS -> stepPhoto(-1)
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                photosPaused = when (code) { KeyEvent.KEYCODE_MEDIA_PLAY -> false; KeyEvent.KEYCODE_MEDIA_PAUSE -> true; else -> !photosPaused }
                main.removeCallbacks(nextPhoto)
                val iv = Photos.intervalSec(this)
                if (photosPaused) counterBar.animate().cancel()
                else if (iv > 0) { main.postDelayed(nextPhoto, iv * 1000L); runCounterBar(iv * 1000L) }
                updateCounter()
            }
            else -> return false
        }
        return true
    }

    private fun stepPhoto(d: Int) {
        if (photos.size < 2) return
        main.removeCallbacks(nextPhoto)
        showPhoto((photoIndex + d).mod(photos.size))
        val iv = Photos.intervalSec(this)
        if (iv > 0 && !photosPaused) main.postDelayed(nextPhoto, iv * 1000L)
    }

    private fun showNextPhoto() {
        if (photos.isEmpty()) return
        val n = photos.size
        val idx = if (Prefs.photoRandom && n > 2) {
            var r: Int
            do { r = (0 until n).random() } while (r == photoIndex)
            r
        } else (photoIndex + 1).mod(n)
        showPhoto(idx)
    }

    private fun showPhoto(idx: Int) {
        if (photos.isEmpty()) return
        val file = photos[idx.coerceIn(0, photos.size - 1)]
        val w = resources.displayMetrics.widthPixels
        val h = resources.displayMetrics.heightPixels
        io.execute {
            val bmp: Bitmap = Photos.decode(file, w, h)?.let { Photos.forScreen(it, w, h) } ?: return@execute
            main.post {
                photoIndex = idx; updateCounter()
                if (photosPaused) { counterBar.animate().cancel(); counterBar.scaleX = 0f }
                else runCounterBar(Photos.intervalSec(this) * 1000L)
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
