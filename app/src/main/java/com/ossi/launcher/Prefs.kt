package com.ossi.launcher

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Typeface

/** All launcher settings in one place. Every change bumps [version] so screens know to rebuild. */
object Prefs {
    private lateinit var sp: SharedPreferences

    fun init(ctx: Context) {
        if (!::sp.isInitialized) sp = ctx.applicationContext.getSharedPreferences("ossi", Context.MODE_PRIVATE)
        Fonts.init(ctx)
    }

    val version: Int get() = sp.getInt("_ver", 0)

    fun int(key: String, def: Int) = sp.getInt(key, def)
    fun str(key: String, def: String) = sp.getString(key, def) ?: def
    fun setInt(key: String, v: Int) = sp.edit().putInt(key, v).putInt("_ver", version + 1).apply()
    fun setStr(key: String, v: String) = sp.edit().putString(key, v).putInt("_ver", version + 1).apply()

    // ---- general ----
    val LANGS = listOf("ar", "de", "en")
    var lang: String
        get() = str("lang", "ar")
        set(v) = setStr("lang", v)
    val rtl get() = lang == "ar"

    val FONTS = listOf("system", "light", "medium", "condensed", "serif", "mono", "tajawal", "almarai", "amiri")
    val font get() = FONTS.getOrElse(int("font", 7)) { "system" }   // default: Almarai
    val textScale get() = floatArrayOf(0.9f, 1f, 1.15f)[int("textSize", 1).coerceIn(0, 2)]

    // ---- clock ----
    val clock24 get() = int("clock24", 0) == 0
    val clockSeconds get() = int("clockSec", 1) == 1   // default: with seconds
    val clockScale get() = floatArrayOf(0.8f, 1f, 1.35f)[int("clockSize", 1).coerceIn(0, 2)]
    val showDate get() = int("showDate", 0) == 0
    val bigClock get() = int("clockPos", 0) == 1
    /** 0 light, 1 bold, 2 neon glow, 3 gradient, 4 digital, 5 glass card */
    val clockStyle get() = int("clockStyle", 0)
    /** 0 = same as clock, 1 theme, 2 white, 3 gold, 4 silver */
    val dateColor: Int get() = when (int("dateColor", 0)) {
        1 -> accent; 2 -> 0xFFFFFFFF.toInt(); 3 -> 0xFFFFC857.toInt(); 4 -> 0xFFD7DEE8.toInt(); else -> clockColor
    }
    /** Date size relative to the clock: small (as before), medium, large. */
    val dateScale get() = floatArrayOf(1f, 1.35f, 1.75f)[int("dateSize", 0).coerceIn(0, 2)]
    /** true = date centred under the clock, false = aligned to the clock's side. */
    val dateCentered get() = int("dateAlign", 0) == 1
    /** 0 weekday + month name, 1 numbers, 2 weekday + numbers, 3 day month-name year,
     *  4 weekday, day, first 3 letters of the month, year ("Samstag, 6. Dez 2026") = default */
    val dateFormat get() = int("dateFmt", 4)
    /** Date language: 0 like the launcher, 1 English short, 2 German (default) */
    val dateLang get() = int("dateLang", 2)
    val clockColor: Int get() = when (int("clockColor", 0)) {
        1 -> 0xFFFFFFFF.toInt(); 2 -> 0xFFFFC857.toInt(); 3 -> 0xFFD7DEE8.toInt(); else -> accent
    }

    // ---- theme ----
    val ACCENTS = intArrayOf(
        0xFF00E5FF.toInt(), // neon cyan
        0xFFFFC857.toInt(), // gold
        0xFF3DDC84.toInt(), // green
        0xFFB388FF.toInt(), // purple
        0xFFFF5370.toInt(), // red
        0xFFFFFFFF.toInt(), // white
    )
    val accent get() = ACCENTS[int("accent", 3).coerceIn(0, ACCENTS.size - 1)]   // default: purple

    val BACKGROUNDS = arrayOf(
        intArrayOf(0xFF141A3A.toInt(), 0xFF3B2A5A.toInt(), 0xFF0A0D1F.toInt()), // night
        intArrayOf(0xFF2B1B3D.toInt(), 0xFFB0566A.toInt(), 0xFF1A1020.toInt()), // sunset
        intArrayOf(0xFF032B3A.toInt(), 0xFF0A5C6B.toInt(), 0xFF02121A.toInt()), // ocean
        intArrayOf(0xFF0E2A1A.toInt(), 0xFF2E5E3A.toInt(), 0xFF07140C.toInt()), // forest
        intArrayOf(0xFF000000.toInt(), 0xFF0A0A0A.toInt(), 0xFF000000.toInt()), // black
    )
    val background get() = BACKGROUNDS[int("bg", 0).coerceIn(0, BACKGROUNDS.size - 1)]

    val iconStyle get() = int("iconStyle", 0) // 0 glass, 1 coloured, 2 plain
    /** Size of the dock (icons and the whole bar): small, medium, large, extra large. */
    val iconScale get() = floatArrayOf(0.85f, 1f, 1.2f, 1.4f)[int("iconSize", 1).coerceIn(0, 3)]
    val showLabels get() = int("labels", 0) == 0

    // ---- home ----
    /** Screensaver after this many seconds without a button (0 = off). */
    val SAVER = intArrayOf(0, 5, 10, 20, 30, 40, 50, 60)
    val saverSec get() = SAVER[int("saver", 4).coerceIn(0, SAVER.size - 1)]   // default: 30 s
    val showGreeting get() = int("greeting", 0) == 0
    val showHeroButton get() = int("heroBtn", 0) == 0
    var userName: String
        get() = str("name", "")
        set(v) = setStr("name", v.trim().take(24))

    // ---- photos ----
    val photoRandom get() = int("photoOrder", 0) == 1
    /** 0 fade only, 1 slow zoom in, 2 zoom out, 3 pan sideways, 4 slide, 5 mixed (random each photo). */
    val photoMotion get() = int("photoMotion", 1).coerceIn(0, 5)
    /** Small see-through strip with "3 / 15" and the time to the next photo. */
    val photoCounter get() = int("photoCounter", 0) == 0
}

/** Fonts: Android system families, plus Arabic fonts bundled at build time (assets/fonts). */
object Fonts {
    private val cache = HashMap<String, Typeface?>()
    private var assets: android.content.res.AssetManager? = null

    fun init(ctx: Context) { if (assets == null) assets = ctx.applicationContext.assets }

    private fun asset(name: String): Typeface? = cache.getOrPut(name) {
        try { Typeface.createFromAsset(assets, "fonts/$name") } catch (_: Throwable) { null }
    }

    fun available(id: String): Boolean = when (id) {
        "tajawal" -> asset("Tajawal-Regular.ttf") != null
        "almarai" -> asset("Almarai-Regular.ttf") != null
        "amiri" -> asset("Amiri-Regular.ttf") != null
        else -> true
    }

    fun get(bold: Boolean): Typeface {
        val style = if (bold) Typeface.BOLD else Typeface.NORMAL
        return when (Prefs.font) {
            "light" -> Typeface.create(if (bold) "sans-serif" else "sans-serif-light", style)
            "medium" -> Typeface.create("sans-serif-medium", style)
            "condensed" -> Typeface.create("sans-serif-condensed", style)
            "serif" -> Typeface.create(Typeface.SERIF, style)
            "mono" -> Typeface.create(Typeface.MONOSPACE, style)
            "tajawal" -> asset(if (bold) "Tajawal-Bold.ttf" else "Tajawal-Regular.ttf")
            "almarai" -> asset(if (bold) "Almarai-Bold.ttf" else "Almarai-Regular.ttf")
            "amiri" -> asset(if (bold) "Amiri-Bold.ttf" else "Amiri-Regular.ttf")
            else -> null
        } ?: Typeface.create(Typeface.DEFAULT, style)
    }

    fun light(): Typeface = when (Prefs.font) {
        "system", "light" -> Typeface.create("sans-serif-light", Typeface.NORMAL)
        "tajawal" -> asset("Tajawal-Light.ttf") ?: get(false)
        else -> get(false)
    }
}
