package com.ossi.launcher

import java.util.Calendar
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.tan

/**
 * Prayer times calculated on the TV itself (no internet needed), after the well-known PrayTimes
 * method: sun position for the date, then the angle each prayer needs.
 */
object Prayer {
    /** fajr angle, isha angle (or minutes after maghrib when ishaMin > 0), minute tunes for the 6 times. */
    data class Method(val key: String, val fajr: Double, val isha: Double, val ishaMin: Int = 0, val tune: IntArray = IntArray(6))

    val METHODS = listOf(
        Method("pm_mwl", 18.0, 17.0),
        Method("pm_egypt", 19.5, 17.5),
        Method("pm_makkah", 18.5, 0.0, ishaMin = 90),
        Method("pm_isna", 15.0, 15.0),
        Method("pm_karachi", 18.0, 18.0),
        Method("pm_gulf", 19.5, 0.0, ishaMin = 90),
        Method("pm_kuwait", 18.0, 17.5),
        Method("pm_qatar", 18.0, 0.0, ishaMin = 90),
        Method("pm_singapore", 20.0, 18.0),
        // Diyanet: same angles as Turkey's official calendar, with its small corrections
        Method("pm_turkey", 18.0, 17.0, tune = intArrayOf(0, -7, 5, 4, 7, 0)),
        Method("pm_france", 12.0, 12.0),
        Method("pm_tunisia", 18.0, 18.0),
    )

    /** Index order of the six times. */
    val NAMES = listOf("p_fajr", "p_sunrise", "p_dhuhr", "p_asr", "p_maghrib", "p_isha")
    /** Times that have an adhan (sunrise has none). */
    val ADHAN = listOf(0, 2, 3, 4, 5)

    // ---- settings (kept in the launcher settings file) ----
    fun place(): Place? = Place.load(Prefs.str("pPlace", "")) ?: Weather.place()
    fun setPlace(p: Place) = Prefs.setStr("pPlace", p.save())
    val method get() = METHODS[Prefs.int("pMethod", 0).coerceIn(0, METHODS.size - 1)]
    val hanafi get() = Prefs.int("pAsr", 0) == 1
    fun offset(i: Int) = Prefs.int("pAdj$i", 0)

    /** The six times of a day as epoch milliseconds (local time of the chosen city). */
    fun times(day: Calendar, p: Place): LongArray {
        val tz = TimeZone.getTimeZone(p.tz)
        val y = day.get(Calendar.YEAR); val m = day.get(Calendar.MONTH) + 1; val d = day.get(Calendar.DAY_OF_MONTH)
        // midday of that date in the city's zone, for the zone offset (summer time)
        val cal = Calendar.getInstance(tz).apply { clear(); set(y, m - 1, d, 12, 0, 0) }
        val zone = tz.getOffset(cal.timeInMillis) / 3600_000.0
        val h = compute(y, m, d, p.lat, p.lon, zone, method, if (hanafi) 2.0 else 1.0)
        val dayStart = Calendar.getInstance(tz).apply { clear(); set(y, m - 1, d, 0, 0, 0) }.timeInMillis
        return LongArray(6) { i ->
            val minutes = Math.round(h[i] * 60.0) + method.tune[i] + offset(i)
            dayStart + minutes * 60_000L
        }
    }

    /** Next prayer from now: index (0..5, sunrise included) and its time. */
    fun next(p: Place, now: Long = System.currentTimeMillis()): Pair<Int, Long> {
        val today = Calendar.getInstance(TimeZone.getTimeZone(p.tz)).apply { timeInMillis = now }
        val t = times(today, p)
        for (i in 0..5) if (t[i] > now) return i to t[i]
        val tomorrow = (today.clone() as Calendar).apply { add(Calendar.DAY_OF_MONTH, 1) }
        return 0 to times(tomorrow, p)[0]
    }

    /** Next prayer that has an adhan (sunrise skipped). */
    fun nextAdhan(p: Place, now: Long = System.currentTimeMillis()): Pair<Int, Long> {
        val today = Calendar.getInstance(TimeZone.getTimeZone(p.tz)).apply { timeInMillis = now }
        val t = times(today, p)
        for (i in ADHAN) if (t[i] > now + 1000) return i to t[i]
        val tomorrow = (today.clone() as Calendar).apply { add(Calendar.DAY_OF_MONTH, 1) }
        return 0 to times(tomorrow, p)[0]
    }

    // ---------------- astronomy ----------------

    private fun dtr(d: Double) = d * Math.PI / 180.0
    private fun rtd(r: Double) = r * 180.0 / Math.PI
    private fun dsin(d: Double) = sin(dtr(d))
    private fun dcos(d: Double) = cos(dtr(d))
    private fun dtan(d: Double) = tan(dtr(d))
    private fun darcsin(x: Double) = rtd(asin(x))
    private fun darccos(x: Double) = rtd(acos(x))
    private fun darctan2(y: Double, x: Double) = rtd(atan2(y, x))
    private fun darccot(x: Double) = rtd(atan(1.0 / x))
    private fun fix(a: Double, b: Double): Double { val r = a - b * floor(a / b); return if (r < 0) r + b else r }
    private fun fixAngle(a: Double) = fix(a, 360.0)
    private fun fixHour(a: Double) = fix(a, 24.0)

    private fun julian(y0: Int, m0: Int, d: Int): Double {
        var y = y0; var m = m0
        if (m <= 2) { y -= 1; m += 12 }
        val a = floor(y / 100.0); val b = 2 - a + floor(a / 4.0)
        return floor(365.25 * (y + 4716)) + floor(30.6001 * (m + 1)) + d + b - 1524.5
    }

    /** [declination, equation of time] */
    private fun sun(jd: Double): DoubleArray {
        val dd = jd - 2451545.0
        val g = fixAngle(357.529 + 0.98560028 * dd)
        val q = fixAngle(280.459 + 0.98564736 * dd)
        val l = fixAngle(q + 1.915 * dsin(g) + 0.020 * dsin(2 * g))
        val e = 23.439 - 0.00000036 * dd
        val ra = darctan2(dcos(e) * dsin(l), dcos(l)) / 15.0
        val eqt = q / 15.0 - fixHour(ra)
        val decl = darcsin(dsin(e) * dsin(l))
        return doubleArrayOf(decl, eqt)
    }

    /** Hours (local clock) of fajr, sunrise, dhuhr, asr, maghrib, isha. */
    private fun compute(y: Int, m: Int, d: Int, lat: Double, lon: Double, zone: Double, me: Method, asrFactor: Double): DoubleArray {
        val jDate = julian(y, m, d) - lon / (15.0 * 24.0)
        fun midDay(t: Double) = fixHour(12 - sun(jDate + t)[1])
        fun angleTime(angle: Double, t: Double, ccw: Boolean): Double {
            val decl = sun(jDate + t)[0]
            val noon = midDay(t)
            val c = (-dsin(angle) - dsin(decl) * dsin(lat)) / (dcos(decl) * dcos(lat))
            if (c < -1 || c > 1) return Double.NaN
            val tt = darccos(c) / 15.0
            return noon + if (ccw) -tt else tt
        }
        fun asrTime(f: Double, t: Double): Double {
            val decl = sun(jDate + t)[0]
            val angle = -darccot(f + dtan(abs(lat - decl)))
            return angleTime(angle, t, false)
        }
        // first guess, then one refinement with the guesses as day fractions
        var times = doubleArrayOf(5.0, 6.0, 12.0, 13.0, 18.0, 18.0, 18.0)
        repeat(2) {
            val p = times.map { it / 24.0 }
            times = doubleArrayOf(
                angleTime(me.fajr, p[0], true),
                angleTime(0.833, p[1], true),
                midDay(p[2]),
                asrTime(asrFactor, p[3]),
                angleTime(0.833, p[4], false),   // sunset
                angleTime(0.833, p[5], false),   // maghrib = sunset
                if (me.ishaMin > 0) Double.NaN else angleTime(me.isha, p[6], false),
            )
        }
        // to the clock: zone and longitude
        for (i in times.indices) times[i] = times[i] + zone - lon / 15.0
        val sunrise = times[1]; val sunset = times[4]
        // high latitudes (Germany in summer): fajr/isha by the share of the night
        val night = fixHour(sunrise - sunset)
        val fajrMax = me.fajr / 60.0 * night
        if (times[0].isNaN() || fixHour(sunrise - times[0]) > fajrMax) times[0] = sunrise - fajrMax
        if (me.ishaMin > 0) times[6] = times[5] + me.ishaMin / 60.0
        else {
            val ishaMax = me.isha / 60.0 * night
            if (times[6].isNaN() || fixHour(times[6] - sunset) > ishaMax) times[6] = sunset + ishaMax
        }
        return doubleArrayOf(times[0], times[1], times[2], times[3], times[5], times[6])
    }

    // ---------------- duas (Quran and hadith, public texts) ----------------

    data class Dua(val text: String, val source: String, val meaning: String)
    val DUAS = listOf(
        Dua("اللَّهُمَّ إِنِّي أَسْأَلُكَ الْهُدَى وَالتُّقَى وَالْعَفَافَ وَالْغِنَى", "صحيح مسلم", "أطلب من الله الهداية والتقوى والعفّة والغنى عن الناس."),
        Dua("رَبَّنَا آتِنَا فِي الدُّنْيَا حَسَنَةً وَفِي الْآخِرَةِ حَسَنَةً وَقِنَا عَذَابَ النَّارِ", "سورة البقرة - آية 201", "يا ربّ أعطنا الخير في الدنيا والآخرة، واحفظنا من النار."),
        Dua("رَبِّ زِدْنِي عِلْمًا", "سورة طه - آية 114", "يا ربّ زدني علماً نافعاً."),
        Dua("لَا إِلَٰهَ إِلَّا أَنتَ سُبْحَانَكَ إِنِّي كُنتُ مِنَ الظَّالِمِينَ", "سورة الأنبياء - آية 87", "دعاء يونس عليه السلام: اعتراف بالذنب وطلب للفرج."),
        Dua("رَبِّ اشْرَحْ لِي صَدْرِي وَيَسِّرْ لِي أَمْرِي", "سورة طه - آية 25-26", "يا ربّ وسّع صدري وسهّل لي أموري."),
        Dua("رَبَّنَا هَبْ لَنَا مِنْ أَزْوَاجِنَا وَذُرِّيَّاتِنَا قُرَّةَ أَعْيُنٍ", "سورة الفرقان - آية 74", "يا ربّ اجعل أهلنا وأولادنا فرحةً لنا."),
        Dua("حَسْبُنَا اللَّهُ وَنِعْمَ الْوَكِيلُ", "سورة آل عمران - آية 173", "الله يكفينا، وهو خير من نتوكّل عليه."),
        Dua("اللَّهُمَّ أَعِنِّي عَلَى ذِكْرِكَ وَشُكْرِكَ وَحُسْنِ عِبَادَتِكَ", "سنن أبي داود", "يا ربّ ساعدني أن أذكرك وأشكرك وأعبدك كما يجب."),
        Dua("سُبْحَانَ اللَّهِ وَبِحَمْدِهِ، سُبْحَانَ اللَّهِ الْعَظِيمِ", "صحيح البخاري", "تسبيح وحمد لله العظيم، خفيف على اللسان ثقيل في الميزان."),
        Dua("رَبِّ اجْعَلْنِي مُقِيمَ الصَّلَاةِ وَمِن ذُرِّيَّتِي", "سورة إبراهيم - آية 40", "يا ربّ اجعلني وأولادي محافظين على الصلاة."),
        Dua("اللَّهُمَّ إِنِّي أَسْأَلُكَ الْعَفْوَ وَالْعَافِيَةَ فِي الدُّنْيَا وَالْآخِرَةِ", "سنن ابن ماجه", "أطلب من الله المسامحة والصحة والسلامة في الدنيا والآخرة."),
        Dua("رَبَّنَا لَا تُزِغْ قُلُوبَنَا بَعْدَ إِذْ هَدَيْتَنَا", "سورة آل عمران - آية 8", "ربنا لا تجعل قلوبنا تميل بعد أن هديتنا."),
    )
}
