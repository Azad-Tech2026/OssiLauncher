package com.ossi.launcher

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.Normalizer
import java.util.Collections
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * One playable thing: a live station (Kurdish radio or Quran radio) or one surah of a reciter.
 * [urls] are tried one after the other until one plays.
 */
class Station(
    val id: String,
    val name: String,
    urls: List<String>,
    val cc: String,
    val country: String,
    val codec: String,
    val br: Int,
    val logo: String?,
    val color: Int,
    /** Quran radios: "radio · murattal" (built when shown, so the language is always right) */
    val subKey: String = "",
    val reciter: Reciter? = null,
    val surah: Int = 0,
    /** kurd = Kurdish radios, de = German, ar = Arabic */
    val pack: String = "kurd",
) {
    /** stream links, tried in turn; a working replacement found later is put in front */
    val urls: MutableList<String> = urls.toMutableList()
    val isSurah get() = surah > 0
    val isQuran get() = cc == RadioData.QURAN_CC || surah > 0

    fun toJson(): JSONObject = JSONObject().put("id", id).put("name", name).put("urls", JSONArray(urls))
        .put("cc", cc).put("country", country).put("codec", codec).put("br", br).put("logo", logo ?: "").put("color", color).put("pack", pack)

    companion object {
        fun fromJson(o: JSONObject): Station? {
            val id = o.optString("id"); val name = o.optString("name")
            val a = o.optJSONArray("urls") ?: return null
            val urls = (0 until a.length()).map { a.optString(it) }.filter { it.isNotBlank() }
            if (id.isBlank() || name.isBlank() || urls.isEmpty()) return null
            return Station(id, name, urls, o.optString("cc", "ZZ"), o.optString("country"), o.optString("codec"),
                o.optInt("br"), o.optString("logo").takeIf { it.isNotBlank() }, o.optInt("color"), pack = o.optString("pack", "kurd").ifBlank { "kurd" })
        }
    }
}

/** A reciter with one recitation (moshaf) on mp3quran.net: the surahs are server + 001.mp3 … 114.mp3. */
class Reciter(
    val key: String,
    val name: String,
    /** T key of the recitation style (main reciters) or the moshaf name from mp3quran */
    private val styleKey: String?,
    private val styleText: String,
    val server: String,
    val surahs: IntArray,
    val main: Boolean = false,
) {
    val id get() = "r|$key"
    val style: String get() = styleKey?.let(T::s) ?: styleText
    val letter: String get() = name.trim().take(1)

    fun has(n: Int) = surahs.contains(n)
    fun url(n: Int) = server + String.format(Locale.US, "%03d.mp3", n)

    fun surah(n: Int) = Station("s|$key|$n", RadioData.surahName(n), listOf(url(n)), RadioData.QURAN_CC, "", "MP3", 0, null, 0,
        reciter = this, surah = n)

    /** the surah after (d > 0) or before (d < 0) [n] that this recitation has */
    fun next(n: Int, d: Int): Int? = if (d > 0) surahs.firstOrNull { it > n } else surahs.lastOrNull { it < n }
}

/** Radio settings and lists (favourites, order, recent …) – kept apart from the launcher settings. */
object RadioStore {
    private lateinit var sp: SharedPreferences

    fun init(ctx: Context) {
        if (!::sp.isInitialized) sp = ctx.applicationContext.getSharedPreferences("ossi_radio", Context.MODE_PRIVATE)
    }

    fun ids(k: String): MutableList<String> = try {
        val a = JSONArray(sp.getString(k, "[]")); MutableList(a.length()) { a.optString(it) }
    } catch (_: Throwable) { mutableListOf() }

    fun setIds(k: String, l: List<String>) { sp.edit().putString(k, JSONArray(l).toString()).apply() }
    fun str(k: String): String? = sp.getString(k, null)
    fun setStr(k: String, v: String?) { sp.edit().putString(k, v).apply() }
    fun int(k: String, d: Int) = sp.getInt(k, d)
    fun setInt(k: String, v: Int) { sp.edit().putInt(k, v).apply() }
    fun long(k: String, d: Long) = sp.getLong(k, d)
    fun setLong(k: String, v: Long) { sp.edit().putLong(k, v).apply() }
}

/**
 * Where the stations come from (taken over from the radio of Ossi TV):
 * Kurdish radios from Radio Browser + pinned stations (several stream links each), the Quran radios
 * and the reciters of mp3quran.net. All free, no account.
 */
object RadioData {
    const val QURAN_CC = "QR"

    // ---------------- Kurdish radios ----------------

    private val QUERIES = listOf("language=kurdish", "language=sorani", "language=kurmanji",
        "tag=kurdish", "tag=kurdi", "tag=kurmanji", "tag=sorani", "name=kurd")
    private val RB = listOf("https://de1.api.radio-browser.info", "https://de2.api.radio-browser.info", "https://fi1.api.radio-browser.info",
        "https://nl1.api.radio-browser.info", "https://at1.api.radio-browser.info", "https://all.api.radio-browser.info")
    private const val MAX = 150

    private fun gs(d: String) = "https://www.google.com/s2/favicons?domain=$d&sz=128"
    private fun rg(id: String) = "https://radio.garden/api/ara/content/listen/$id/channel.mp3"

    private class Pin(
        val key: String, val name: String, val match: Regex, val not: Regex?, val search: String, val cc: String?,
        val extra: List<String>, val logo: String?, val color: Int, val rg: Boolean = false,
    )

    private fun rx(s: String) = Regex(s, RegexOption.IGNORE_CASE)
    private val NOT_TV = rx("\\btv\\b|television")

    private val PINNED = listOf(
        Pin("rudaw", "Rudaw Radio", rx("rudaw"), NOT_TV, "rudaw", "IQ", listOf(rg("BSZLTEWg")), gs("rudaw.net"), 0xFF20A9DF.toInt(), true),
        Pin("waar", "Waar FM", rx("waar"), NOT_TV, "waar", "IQ", emptyList(),
            "https://static2.mytuner.mobi/media/tvos_radios/962/waaradio.bdb14ece.png", 0xFFE4A52E.toInt(), true),
        Pin("trt-kurdi", "TRT Radyo Kurdî", rx("trt.*(radyo|radio).*kurd|kurd.*trt"), null, "TRT Radyo Kurdi", "TR",
            listOf("https://radio-trtradyo6.medya.trt.com.tr/master.m3u8"), null, 0xFFD92735.toInt()),
        Pin("duhok", "Radio Duhok", rx("duhok|dohuk|dihok"), NOT_TV, "duhok", "IQ", listOf(rg("blqTOwxX")),
            "https://images.zeno.fm/CeyDDAuv3tT9wNBRLfbaFwtx_J4gT6ydg8ZpJ28ez5U/rs:fill:152:152/q:75/g:ce:0:0/aHR0cHM6Ly9wcm94eS56ZW5vLmZtL2NvbnRlbnQvc3RhdGlvbnMvN2RjMDQyOTUtZmFjOC00OWQ0LWI2OTUtZGMyZTU2MWFmYTllL2ltYWdlLz91PTE3NjEzODY4OTEwMDA",
            0xFF2477BD.toInt(), true),
        Pin("welat", "Welat FM", rx("welat"), null, "welat", null, emptyList(),
            "https://images.zeno.fm/pT1pER1x1akdTDd2aVVdfXesbd32MCqmBZKiRUbOB_M/rs:fill:152:152/q:75/g:ce:0:0/aHR0cHM6Ly9wcm94eS56ZW5vLmZtL2NvbnRlbnQvc3RhdGlvbnMvYWd4emZucGxibTh0YzNSaGRITnlNZ3NTQ2tGMWRHaERiR2xsYm5RWWdJQ1FxWXF4aFFvTUN4SU9VM1JoZEdsdmJsQnliMlpwYkdVWWdJQ1E4YnJmeHdvTW9nRUVlbVZ1YncvaW1hZ2UvP3U9MTc0MDM2MjIwNjAwMA",
            0xFF1F8A5B.toInt()),
        Pin("dawat", "Dawat FM", rx("dawat"), null, "dawat", null, emptyList(), null, 0xFFB5651D.toInt()),
        Pin("tav", "Tav Music Radio", rx("tav\\s*music"), null, "tav music", null, emptyList(), null, 0xFFC2185B.toInt()),
        Pin("kurdsat", "Dengi Kurdsat", rx("deng[ie]?\\s*kurd\\s*sat"), null, "kurdsat", null, emptyList(), null, 0xFF00897B.toInt()),
        Pin("zakaria", "Zakaria Abdulla", rx("zakaria\\s*abd"), null, "zakaria", null, emptyList(), null, 0xFF6D4C41.toInt()),
        Pin("ahmetkaya", "Ahmet Kaya", rx("ahmet\\s*kaya"), null, "ahmet kaya", null, emptyList(), null, 0xFF455A64.toInt()),
        Pin("bilind", "Bilind Ibrahim", rx("bilind\\s*ibrahim"), null, "bilind", null, emptyList(), null, 0xFF7B1FA2.toInt()),
        Pin("aysesan", "Ayse San", rx("ay[sş]e\\s*[sş]an"), null, "ayse san", null, emptyList(), null, 0xFFD84315.toInt()),
        Pin("ciwan", "Ciwan Haco", rx("ciwan\\s*haco"), null, "ciwan haco", null, emptyList(), null, 0xFF283593.toInt()),
        Pin("gundi", "Gundi FM", rx("gundi\\s*fm"), null, "gundi", null, emptyList(), null, 0xFF2E7D32.toInt()),
        Pin("rebaz", "Rebaz FM", rx("rebaz"), null, "rebaz", null, emptyList(), null, 0xFFAD1457.toInt()),
    )

    private val ARTA = Station("ossi-arta-fm", "ARTA FM", listOf("http://edge.mixlr.com/channel/qtgru"), "SY", "Syria", "MP3", 0, null, 0xFF8A2BE2.toInt())

    /** stations that were removed on purpose in Ossi FM */
    private val BLOCKED = listOf("(radio|radyo)\\s*firat", "firat\\s*fm", "zergan", "(gavas|gevas|gawas)\\s*ses", "\\bfpp\\b",
        "frequence\\s*paris", "\\bafro\\b", "(radio|radyo)\\s*mori", "sarikamis", "bayazit", "\\bradio\\s*13\\b").map { Regex(it) }

    fun norm(x: String?): String {
        var s = (x ?: "").lowercase(Locale.ROOT).replace('ı', 'i')
        s = try { Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("[\\u0300-\\u036f]"), "") } catch (_: Throwable) { s }
        return s.replace(Regex("[^a-z0-9\\u0600-\\u06FF]+"), " ").trim()
    }

    private fun blocked(name: String): Boolean { val n = norm(name); return BLOCKED.any { it.containsMatchIn(n) } }
    private fun pinMatch(p: Pin, name: String?): Boolean {
        val n = name ?: ""
        return p.match.containsMatchIn(n) && !(p.not?.containsMatchIn(n) ?: false)
    }
    private fun isHls(u: String) = Regex("\\.m3u8(\\?|$)", RegexOption.IGNORE_CASE).containsMatchIn(u)
    private fun url(o: JSONObject?): String = o?.optString("url_resolved")?.takeIf { it.isNotBlank() } ?: o?.optString("url") ?: ""

    /** Fetches the Kurdish stations (blocking; call it in the background). null = no answer at all. */
    fun fetchKurdish(): List<Station>? {
        val base = RB.firstOrNull { Net.getText("$it/json/stats", 6000) != null } ?: return null
        val jobs = QUERIES.map { "$base/json/stations/search?$it&hidebroken=true&order=clickcount&reverse=true&limit=200" } +
            PINNED.map { "$base/json/stations/search?name=${Net.enc(it.search)}&hidebroken=false&order=clickcount&reverse=true&limit=40" }
        val rgPins = PINNED.filter { it.rg }
        val pool = Executors.newFixedThreadPool(4)
        val all = Collections.synchronizedList(ArrayList<JSONObject>())
        val rgs = ConcurrentHashMap<String, List<String>>()
        val latch = CountDownLatch(jobs.size + rgPins.size)
        val answered = java.util.concurrent.atomic.AtomicInteger()
        for (u in jobs) pool.execute {
            try {
                val txt = Net.getText(u, 12000)
                if (txt != null) {
                    answered.incrementAndGet()
                    val a = JSONArray(txt)
                    for (i in 0 until a.length()) a.optJSONObject(i)?.let { all.add(it) }
                }
            } catch (_: Throwable) { } finally { latch.countDown() }
        }
        for (p in rgPins) pool.execute {
            try { rgs[p.key] = rgIds(p) } catch (_: Throwable) { } finally { latch.countDown() }
        }
        // German and Arabic radios (by name, several links each)
        val extra = ConcurrentHashMap<String, List<JSONObject>>()
        val latch2 = CountDownLatch(OTHER.size)
        for (o in OTHER) pool.execute {
            try {
                val txt = Net.getText("$base/json/stations/search?name=${Net.enc(o.search)}&hidebroken=true&order=clickcount&reverse=true&limit=30", 12000)
                if (txt != null) {
                    val a = JSONArray(txt)
                    extra[o.key] = (0 until a.length()).mapNotNull { a.optJSONObject(it) }
                }
            } catch (_: Throwable) { } finally { latch2.countDown() }
        }
        latch.await(45, TimeUnit.SECONDS)
        latch2.await(30, TimeUnit.SECONDS)
        pool.shutdownNow()
        if (answered.get() == 0) return null
        return build(ArrayList(all), rgs) + buildOther(extra)
    }

    /** German and Arabic radios Kawa asked for (well-known ones). */
    private class Other(val key: String, val name: String, val match: Regex, val search: String, val pack: String, val cc: String, val color: Int)

    private val OTHER = listOf(
        Other("1live", "1LIVE", rx("1\\s*live"), "1live", "de", "DE", 0xFFE5007D.toInt()),
        Other("wdr2", "WDR 2", rx("wdr\\s*2"), "wdr 2", "de", "DE", 0xFF0060A9.toInt()),
        Other("swr3", "SWR3", rx("swr\\s*3"), "swr3", "de", "DE", 0xFFF39200.toInt()),
        Other("bayern3", "Bayern 3", rx("bayern\\s*3"), "bayern 3", "de", "DE", 0xFF0091D0.toInt()),
        Other("ndr2", "NDR 2", rx("ndr\\s*2"), "ndr 2", "de", "DE", 0xFF0C4DA2.toInt()),
        Other("antenne", "Antenne Bayern", rx("antenne\\s*bayern"), "antenne bayern", "de", "DE", 0xFFE30613.toInt()),
        Other("bigfm", "bigFM", rx("big\\s*fm"), "bigfm", "de", "DE", 0xFF8BC34A.toInt()),
        Other("hamburg", "Radio Hamburg", rx("radio\\s*hamburg"), "radio hamburg", "de", "DE", 0xFFD81B60.toInt()),
        Other("dlf", "Deutschlandfunk", rx("deutschlandfunk"), "deutschlandfunk", "de", "DE", 0xFF37474F.toInt()),
        Other("hr3", "hr3", rx("\\bhr\\s*3"), "hr3", "de", "DE", 0xFF00A0E1.toInt()),
        Other("bob", "Radio Bob!", rx("radio\\s*bob"), "radio bob", "de", "DE", 0xFF5D4037.toInt()),
        Other("rtl1046", "104.6 RTL", rx("104[.,]?6\\s*rtl"), "104.6 rtl", "de", "DE", 0xFFC62828.toInt()),
        Other("rotana", "Rotana FM", rx("rotana"), "rotana", "ar", "SA", 0xFFC62828.toInt()),
        Other("mbc", "MBC FM", rx("mbc\\s*fm"), "mbc fm", "ar", "SA", 0xFF1565C0.toInt()),
        Other("panorama", "Panorama FM", rx("panorama\\s*fm"), "panorama fm", "ar", "SA", 0xFF00897B.toInt()),
        Other("mixleb", "Mix FM Lebanon", rx("mix\\s*fm"), "mix fm lebanon", "ar", "LB", 0xFF6A1B9A.toInt()),
        Other("sawtelghad", "Sawt El Ghad", rx("sawt\\s*el\\s*ghad|صوت الغد"), "sawt el ghad", "ar", "LB", 0xFF00838F.toInt()),
        Other("virgin", "Virgin Radio Lebanon", rx("virgin.*leban"), "virgin radio lebanon", "ar", "LB", 0xFFD32F2F.toInt()),
        Other("sawa", "Radio Sawa", rx("radio\\s*sawa|راديو سوا"), "radio sawa", "ar", "LB", 0xFF1565C0.toInt()),
        Other("orient", "Radio Orient", rx("radio\\s*orient"), "radio orient", "ar", "LB", 0xFF4E342E.toInt()),
        Other("nogoum", "Nogoum FM", rx("nogoum|نجوم"), "nogoum", "ar", "EG", 0xFFEF6C00.toInt()),
        Other("nile", "Nile FM", rx("nile\\s*fm"), "nile fm", "ar", "EG", 0xFF0277BD.toInt()),
        Other("masr", "Radio Masr", rx("radio\\s*masr|راديو مصر"), "radio masr", "ar", "EG", 0xFFAD1457.toInt()),
        Other("sham", "Sham FM", rx("sham\\s*fm|شام"), "sham fm", "ar", "SY", 0xFF2E7D32.toInt()),
        Other("madina", "Al Madina FM", rx("madina\\s*fm|المدينة"), "madina fm", "ar", "SY", 0xFF6D4C41.toInt()),
    )

    private fun buildOther(hits: Map<String, List<JSONObject>>): List<Station> {
        val out = ArrayList<Station>()
        for (o in OTHER) {
            val c = (hits[o.key] ?: continue).filter { o.match.containsMatchIn(it.optString("name")) && url(it).isNotEmpty() }
                .sortedWith(compareByDescending<JSONObject> { if (it.optInt("lastcheckok") == 1) 1 else 0 }.thenByDescending { it.optInt("clickcount") })
            val urls = LinkedHashSet<String>()
            c.forEach { val u = url(it); if (!isHls(u)) urls += u }
            c.forEach { val u = url(it); if (isHls(u)) urls += u }
            if (urls.isEmpty()) continue
            val hit = c.first()
            out += Station("ossi-${o.pack}-${o.key}", o.name, urls.toList().take(5), o.cc, hit.optString("country"),
                (hit.optString("codec").ifBlank { "MP3" }).uppercase(Locale.ROOT), hit.optInt("bitrate"),
                hit.optString("favicon").takeIf { it.startsWith("http", true) }, o.color, pack = o.pack)
        }
        return out
    }

    /**
     * A station that doesn't play: look for other links of the same name
     * (Radio Browser + radio.garden). Blocking; call it in the background.
     */
    fun findAlternatives(s: Station): List<String> {
        val n = norm(s.name)
        if (n.length < 3) return emptyList()
        val q = n.split(' ').filter { it.isNotBlank() }.take(2).joinToString(" ")
        val out = LinkedHashSet<String>()
        for (base in RB.take(3)) {
            val txt = Net.getText("$base/json/stations/search?name=${Net.enc(q)}&hidebroken=true&order=clickcount&reverse=true&limit=20", 8000) ?: continue
            try {
                val a = JSONArray(txt)
                for (i in 0 until a.length()) {
                    val o = a.optJSONObject(i) ?: continue
                    val hn = norm(o.optString("name"))
                    if (!(hn.contains(n) || n.contains(hn))) continue
                    val u = url(o); if (u.isNotEmpty()) out += u
                }
            } catch (_: Throwable) { }
            break
        }
        try {
            val j = Net.getText("https://radio.garden/api/search?q=" + Net.enc(q), 8000)?.let { JSONObject(it) }
            val hits = j?.optJSONObject("hits")?.optJSONArray("hits")
            if (hits != null) for (i in 0 until hits.length()) {
                val src = hits.optJSONObject(i)?.optJSONObject("_source") ?: continue
                val hn = norm(src.optString("title"))
                if (!(hn.contains(n) || n.contains(hn))) continue
                val m = Regex("/listen/[^/]+/([A-Za-z0-9_-]+)").find(src.optString("url")) ?: continue
                out += rg(m.groupValues[1])
            }
        } catch (_: Throwable) { }
        out.removeAll(s.urls.toSet())
        return out.take(4)
    }

    private fun rgIds(p: Pin): List<String> {
        val j = Net.getText("https://radio.garden/api/search?q=" + Net.enc(p.search), 10000)?.let { JSONObject(it) } ?: return emptyList()
        val hits = j.optJSONObject("hits")?.optJSONArray("hits") ?: return emptyList()
        val out = ArrayList<String>()
        for (i in 0 until hits.length()) {
            if (out.size >= 2) break
            val s = hits.optJSONObject(i)?.optJSONObject("_source") ?: continue
            val m = Regex("/listen/[^/]+/([A-Za-z0-9_-]+)").find(s.optString("url")) ?: continue
            if (pinMatch(p, s.optString("title"))) out += rg(m.groupValues[1])
        }
        return out
    }

    /** raw Radio Browser results → station list (pinned first, then by popularity) */
    private fun build(all: List<JSONObject>, rgs: Map<String, List<String>>): List<Station> {
        val out = ArrayList<Station>()
        val seen = HashSet<String>()
        for (p in PINNED) {
            val c = all.filter { pinMatch(p, it.optString("name")) && url(it).isNotEmpty() }
                .sortedWith(compareByDescending<JSONObject> { if (it.optInt("lastcheckok") == 1) 1 else 0 }.thenByDescending { it.optInt("clickcount") })
            val urls = LinkedHashSet<String>()
            c.forEach { val u = url(it); if (!isHls(u)) urls += u }
            p.extra.forEach { if (!isHls(it)) urls += it }
            rgs[p.key]?.forEach { urls += it }
            c.forEach { val u = url(it); if (isHls(u)) urls += u }
            p.extra.forEach { if (isHls(it)) urls += it }
            if (urls.isEmpty() || blocked(p.name)) continue
            c.forEach { seen += it.optString("stationuuid") }
            val hit = c.firstOrNull()
            out += Station("ossi-pinned-${p.key}", p.name, urls.toList().take(7),
                p.cc ?: hit?.optString("countrycode")?.takeIf { it.isNotBlank() } ?: "ZZ",
                hit?.optString("country") ?: "", (hit?.optString("codec")?.takeIf { it.isNotBlank() } ?: "MP3").uppercase(Locale.ROOT),
                hit?.optInt("bitrate") ?: 0, p.logo ?: hit?.optString("favicon")?.takeIf { it.startsWith("http", true) }, p.color)
        }
        val badExt = Regex("\\.(m3u8|pls|m3u)(\\?|$)", RegexOption.IGNORE_CASE)
        val okCodec = Regex("MP3|AAC|OGG|MPEG")
        var n = 0
        for (s in all.sortedByDescending { it.optInt("clickcount") }) {
            if (n >= MAX) break
            val u = url(s); val name = s.optString("name").trim()
            if (u.isEmpty() || name.isEmpty() || s.optInt("hls") == 1 || badExt.containsMatchIn(u)) continue
            val codec = s.optString("codec").uppercase(Locale.ROOT)
            if (codec.isNotEmpty() && !okCodec.containsMatchIn(codec)) continue
            val key = u.replace(Regex("^https?://"), "")
            val uuid = s.optString("stationuuid")
            if (key in seen || uuid in seen || blocked(name) || PINNED.any { pinMatch(it, name) }) continue
            seen += key; seen += uuid; n++
            out += Station(uuid, name, listOf(u), s.optString("countrycode").ifBlank { "ZZ" }, s.optString("country"), codec,
                s.optInt("bitrate"), s.optString("favicon").takeIf { it.startsWith("http", true) }, 0)
        }
        if (out.none { it.id == ARTA.id }) out += ARTA
        return out
    }

    private val CC = mapOf(
        "IQ" to arrayOf("كردستان العراق", "Irak | Kurdistan", "Iraq | Kurdistan"), "TR" to arrayOf("تركيا", "Türkei", "Türkiye"),
        "SY" to arrayOf("سوريا", "Syrien", "Syria"), "IR" to arrayOf("إيران", "Iran", "Iran"), "DE" to arrayOf("ألمانيا", "Deutschland", "Germany"),
        "SE" to arrayOf("السويد", "Schweden", "Sweden"), "NL" to arrayOf("هولندا", "Niederlande", "Netherlands"),
        "FR" to arrayOf("فرنسا", "Frankreich", "France"), "GB" to arrayOf("بريطانيا", "Großbritannien", "United Kingdom"),
        "US" to arrayOf("أمريكا", "USA", "USA"), "AT" to arrayOf("النمسا", "Österreich", "Austria"), "BE" to arrayOf("بلجيكا", "Belgien", "Belgium"),
        "CH" to arrayOf("سويسرا", "Schweiz", "Switzerland"), "NO" to arrayOf("النرويج", "Norwegen", "Norway"),
        "DK" to arrayOf("الدنمارك", "Dänemark", "Denmark"), "FI" to arrayOf("فنلندا", "Finnland", "Finland"),
        "SA" to arrayOf("السعودية", "Saudi-Arabien", "Saudi Arabia"), "LB" to arrayOf("لبنان", "Libanon", "Lebanon"),
        "EG" to arrayOf("مصر", "Ägypten", "Egypt"),
        "ZZ" to arrayOf("أخرى", "Andere", "Other"),
    )

    fun ccName(cc: String, fallback: String? = null): String {
        val v = CC[cc] ?: return fallback?.takeIf { it.isNotBlank() } ?: cc.ifBlank { CC.getValue("ZZ")[0] }
        return v[when (Prefs.lang) { "de" -> 1; "en" -> 2; else -> 0 }]
    }

    private val COLORS = intArrayOf(0xFF20A9DF.toInt(), 0xFFE4A52E.toInt(), 0xFFD92735.toInt(), 0xFF2477BD.toInt(), 0xFF1F8A5B.toInt(),
        0xFFB5651D.toInt(), 0xFFC2185B.toInt(), 0xFF00897B.toInt(), 0xFF7B1FA2.toInt(), 0xFFD84315.toInt(), 0xFF283593.toInt(), 0xFF5E35B1.toInt())

    fun colorOf(s: Station): Int = if (s.color != 0) s.color else COLORS[Math.floorMod(s.name.hashCode(), COLORS.size)]

    fun initials(name: String): String {
        val s = name.replace(Regex("[^\\p{L}\\p{N}]"), "")
        return (s.ifEmpty { "FM" }).take(2).uppercase(Locale.ROOT)
    }

    // ---------------- cache on disk ----------------

    private fun file(ctx: Context, name: String) = File(File(ctx.filesDir, "radio").apply { mkdirs() }, name)

    fun saveStations(ctx: Context, l: List<Station>) {
        try { file(ctx, "stations.json").writeText(JSONArray().apply { l.forEach { put(it.toJson()) } }.toString()) } catch (_: Throwable) { }
    }

    fun loadStations(ctx: Context): List<Station> = try {
        val a = JSONArray(file(ctx, "stations.json").readText())
        (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(Station::fromJson) }
    } catch (_: Throwable) { emptyList() }

    // ---------------- Quran ----------------

    private fun qg(x: String) = listOf("https://backup.qurango.net/radio/$x", "https://qurango.net/radio/$x")

    private fun qr(id: String, name: String, subKey: String, urls: List<String>) =
        Station(id, name, urls, QURAN_CC, "", "MP3", 0, null, 0, subKey = subKey)

    /** The Quran radios (24 h live). Names of people stay Arabic in every language. */
    fun quranRadios(): List<Station> =
        listOf(
            qr("q-sa", T.s("q_sa_name"), "q_live", listOf("https://stream.radiojar.com/0tpy1h0kxtzuv")),
            qr("q-basit", "عبد الباسط عبد الصمد", "q_st_murattal", qg("abdulbasit_abdulsamad")),
            qr("q-basit-moj", "عبد الباسط عبد الصمد", "q_st_mujawwad", qg("abdulbasit_abdulsamad_mojawwad")),
            qr("q-basit-warsh", "عبد الباسط عبد الصمد", "q_st_warsh", qg("abdulbasit_abdulsamad_warsh")),
            qr("q-saad", "سعد الغامدي", "q_st_murattal", qg("saad_alghamdi")),
            qr("q-yasser", "ياسر الدوسري", "q_st_murattal", qg("yasser_aldosari")),
            qr("q-salma", T.s("q_salma_name"), "q_various", qg("salma")),
            qr("q-mix", T.s("q_mix_name"), "q_various", qg("mix")),
        )

    /** Second line of a Quran radio: "Radio · Murattal" */
    fun quranSub(s: Station): String = when (s.subKey) {
        "" -> ""
        "q_live" -> T.s("q_live")
        else -> T.s("q_radio") + " · " + T.s(s.subKey)
    }

    private val ALL_SURAHS = IntArray(114) { it + 1 }

    /** The reciters Kawa asked for first. */
    val MAIN: List<Reciter> by lazy {
        val islam = ALL_SURAHS.filter { it !in intArrayOf(37, 39, 40, 45, 65) }.toIntArray()
        listOf(
            Reciter("cdn.mp3quran.net/audio/abdulbasit-abdulsamad/r3", "عبد الباسط عبد الصمد", "q_st_murattal", "",
                "https://cdn.mp3quran.net/audio/abdulbasit-abdulsamad/r3/", ALL_SURAHS, true),
            Reciter("cdn.mp3quran.net/audio/abdulbasit-abdulsamad/r1", "عبد الباسط عبد الصمد", "q_st_mujawwad", "",
                "https://cdn.mp3quran.net/audio/abdulbasit-abdulsamad/r1/", ALL_SURAHS, true),
            Reciter("cdn.mp3quran.net/audio/abdulbasit-abdulsamad/r2", "عبد الباسط عبد الصمد", "q_st_warsh", "",
                "https://cdn.mp3quran.net/audio/abdulbasit-abdulsamad/r2/", ALL_SURAHS, true),
            Reciter("cdn.mp3quran.net/audio/islam-sobhi/r1", "إسلام صبحي", "q_st_murattal", "",
                "https://cdn.mp3quran.net/audio/islam-sobhi/r1/", islam, true),
            Reciter("cdn.mp3quran.net/audio/saad-ghamdi/r1", "سعد الغامدي", "q_st_murattal", "",
                "https://cdn.mp3quran.net/audio/saad-ghamdi/r1/", ALL_SURAHS, true),
            Reciter("cdn.mp3quran.net/audio/yasser-dosari/r1", "ياسر الدوسري", "q_st_murattal", "",
                "https://cdn.mp3quran.net/audio/yasser-dosari/r1/", ALL_SURAHS, true),
        )
    }

    fun keyOf(server: String) = server.trimEnd('/').substringAfter("://")

    /** All reciters of mp3quran.net (one row per recitation), blocking: call it in the background. */
    fun fetchReciters(ctx: Context): List<Reciter>? {
        val txt = Net.getText("https://www.mp3quran.net/api/v3/reciters?language=ar", 20000) ?: return null
        val list = parseReciters(txt) ?: return null
        try { file(ctx, "reciters.json").writeText(txt) } catch (_: Throwable) { }
        return list
    }

    fun loadReciters(ctx: Context): List<Reciter>? = try {
        val f = file(ctx, "reciters.json"); if (f.isFile) parseReciters(f.readText()) else null
    } catch (_: Throwable) { null }

    fun recitersAge(ctx: Context): Long { val f = file(ctx, "reciters.json"); return if (f.isFile) System.currentTimeMillis() - f.lastModified() else Long.MAX_VALUE }

    private fun parseReciters(txt: String): List<Reciter>? = try {
        val a = JSONObject(txt).optJSONArray("reciters")
        val out = ArrayList<Reciter>()
        if (a != null) for (i in 0 until a.length()) {
            val r = a.optJSONObject(i) ?: continue
            val name = r.optString("name").trim(); if (name.isEmpty()) continue
            val ms = r.optJSONArray("moshaf") ?: continue
            for (k in 0 until ms.length()) {
                val m = ms.optJSONObject(k) ?: continue
                val server = m.optString("server").trim(); if (!server.startsWith("http")) continue
                val list = m.optString("surah_list").split(',').mapNotNull { it.trim().toIntOrNull() }.filter { it in 1..114 }.sorted()
                if (list.isEmpty()) continue
                out += Reciter(keyOf(server), name, null, m.optString("name").trim(), if (server.endsWith("/")) server else "$server/", list.toIntArray())
            }
        }
        out.sortedBy { it.name }.takeIf { it.isNotEmpty() }
    } catch (_: Throwable) { null }

    // ---------------- surahs ----------------

    private val SURAHS = arrayOf(
        "الفاتحة", "البقرة", "آل عمران", "النساء", "المائدة", "الأنعام", "الأعراف", "الأنفال", "التوبة", "يونس",
        "هود", "يوسف", "الرعد", "إبراهيم", "الحجر", "النحل", "الإسراء", "الكهف", "مريم", "طه",
        "الأنبياء", "الحج", "المؤمنون", "النور", "الفرقان", "الشعراء", "النمل", "القصص", "العنكبوت", "الروم",
        "لقمان", "السجدة", "الأحزاب", "سبأ", "فاطر", "يس", "الصافات", "ص", "الزمر", "غافر",
        "فصلت", "الشورى", "الزخرف", "الدخان", "الجاثية", "الأحقاف", "محمد", "الفتح", "الحجرات", "ق",
        "الذاريات", "الطور", "النجم", "القمر", "الرحمن", "الواقعة", "الحديد", "المجادلة", "الحشر", "الممتحنة",
        "الصف", "الجمعة", "المنافقون", "التغابن", "الطلاق", "التحريم", "الملك", "القلم", "الحاقة", "المعارج",
        "نوح", "الجن", "المزمل", "المدثر", "القيامة", "الإنسان", "المرسلات", "النبأ", "النازعات", "عبس",
        "التكوير", "الانفطار", "المطففين", "الانشقاق", "البروج", "الطارق", "الأعلى", "الغاشية", "الفجر", "البلد",
        "الشمس", "الليل", "الضحى", "الشرح", "التين", "العلق", "القدر", "البينة", "الزلزلة", "العاديات",
        "القارعة", "التكاثر", "العصر", "الهمزة", "الفيل", "قريش", "الماعون", "الكوثر", "الكافرون", "النصر",
        "المسد", "الإخلاص", "الفلق", "الناس",
    )
    private val AYAT = intArrayOf(7, 286, 200, 176, 120, 165, 206, 75, 129, 109, 123, 111, 43, 52, 99, 128, 111, 110, 98, 135,
        112, 78, 118, 64, 77, 227, 93, 88, 69, 60, 34, 30, 73, 54, 45, 83, 182, 88, 75, 85, 54, 53, 89, 59, 37, 35, 38, 29, 18, 45,
        60, 49, 62, 55, 78, 96, 29, 22, 24, 13, 14, 11, 11, 18, 12, 12, 30, 52, 52, 44, 28, 28, 20, 56, 40, 31, 50, 40, 46, 42,
        29, 19, 36, 25, 22, 17, 19, 26, 30, 20, 15, 21, 11, 8, 8, 19, 5, 8, 8, 11, 11, 8, 3, 9, 5, 4, 7, 3, 6, 3, 5, 4, 5, 6)
    private val MADANI = setOf(2, 3, 4, 5, 8, 9, 13, 22, 24, 33, 47, 48, 49, 55, 57, 58, 59, 60, 61, 62, 63, 64, 65, 66, 76, 98, 99, 110)

    fun surahName(n: Int) = "سورة " + (SURAHS.getOrNull(n - 1) ?: n.toString())
    fun surahBare(n: Int) = SURAHS.getOrNull(n - 1) ?: n.toString()

    /** "Makki · 110 verses" */
    fun surahInfo(n: Int): String = T.s(if (n in MADANI) "q_madani" else "q_makki") + " · " + T.f("q_ayat", AYAT.getOrElse(n - 1) { 0 })

    fun surahMatches(n: Int, q: String): Boolean {
        val nq = norm(q)
        if (nq.isEmpty()) return true
        if (nq == n.toString()) return true
        val name = norm(surahBare(n))
        return name.contains(nq) || norm("سورة " + surahBare(n)).contains(nq) || stripAl(name).contains(stripAl(nq))
    }

    private fun stripAl(s: String) = s.replace("ال", "").replace("أ", "ا").replace("إ", "ا").replace("آ", "ا")
}
