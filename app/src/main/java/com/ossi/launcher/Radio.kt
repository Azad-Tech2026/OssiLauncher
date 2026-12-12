package com.ossi.launcher

import android.app.Activity
import android.app.Application
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import android.view.WindowManager
import java.lang.ref.WeakReference
import java.util.concurrent.Executors

/**
 * The radio of the launcher: one player for the home card, the radio section and the Quran.
 *  - plays on the home screen, in the launcher's own screens and with the screensaver;
 *  - stops as soon as another app opens (and stays stopped when you come back);
 *  - stops for the adhan and stays stopped until ⏯;
 *  - while it plays the TV does not go to sleep;
 *  - a station that does not answer: other links → once more → (setting) the next station of the package.
 */
object Radio {
    const val IDLE = 0
    const val PAUSED = 1
    const val LOADING = 2
    const val PLAYING = 3
    const val ERROR = 4

    /** categories of the radio section; the card's packages are fav / all / quran / cc-XX */
    const val C_RECENT = 0
    const val C_FAV = 1
    const val C_ALL = 2
    const val C_QURAN = 3
    const val C_RECITERS = 4
    const val C_CC = 5
    /** German / Arabic radios */
    const val C_PACK = 6

    class Cat(val id: String, val type: Int, val name: String, val count: Int, val cc: String = "")

    private const val TAG = "OssiRadio"
    private const val UA = "OssiLauncher/1.0 (Fire TV)"

    private lateinit var app: Context
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private val trash = Executors.newSingleThreadExecutor()   // MediaPlayer.release() can block on a dead stream

    /** Kurdish stations (from the cache / Radio Browser), without the deleted ones */
    var stations: List<Station> = emptyList(); private set
    private var fetched: List<Station> = emptyList()
    /** every reciter of mp3quran.net (null until loaded once) */
    var reciters: List<Reciter>? = null; private set
    var loading = false; private set
    var loadFailed = false; private set
    var recitersLoading = false; private set
    private var ready = false

    var cur: Station? = null; private set
    var state = IDLE; private set
    /** extra status line: "no answer · try 2", "stopped for the adhan", "no internet" … */
    var note: String? = null; private set
    var adhanPaused = false; private set
    private var queue: List<Station> = emptyList()
    private var mp: MediaPlayer? = null
    private var prepared = false
    private var alt = 0
    private var retry = 0
    private var failedRow = 0
    private var reconnects = 0
    private var playingSince = 0L
    private var tok = 0
    private var resumePos = 0
    private var transientLoss = false
    private var focusReq: AudioFocusRequest? = null
    private var hasFocus = false

    private val listeners = LinkedHashSet<() -> Unit>()
    fun listen(l: () -> Unit) { listeners += l }
    fun unlisten(l: () -> Unit) { listeners -= l }
    private fun changed() { keepAwake(); for (l in listeners.toList()) try { l() } catch (e: Throwable) { Log.w(TAG, "listener", e) } }

    val busy get() = state == PLAYING || state == LOADING

    // ---------------- settings (radio settings screen) ----------------

    /** when the launcher starts the card shows: 0 the last station, 1 the first one of its package, 2 the favourite radio */
    var startMode: Int get() = RadioStore.int("start", 0); set(v) = RadioStore.setInt("start", v)
    /** a station that does not answer: 0 try again, then the next one; 1 only try again; 2 nothing */
    var failMode: Int get() = RadioStore.int("fail", 0); set(v) = RadioStore.setInt("fail", v)
    /** with the screensaver: 0 keeps playing, 1 stops */
    var saverMode: Int get() = RadioStore.int("saver", 0); set(v) = RadioStore.setInt("saver", v)
    /** the favourite radio; it also goes into the favourites */
    var favStation: String?
        get() = RadioStore.str("favStation")
        set(v) {
            RadioStore.setStr("favStation", v)
            if (v != null) { val l = RadioStore.ids("fav"); if (v !in l) { l.add(0, v); RadioStore.setIds("fav", l) } }
            changed()
        }
    var cardPkg: String
        // the Kurdish radios are one package (no countries any more)
        get() = RadioStore.str("cardPkg")?.let { if (it.startsWith("cc-")) "all" else it } ?: "all"
        set(v) = RadioStore.setStr("cardPkg", v)

    // ---------------- start ----------------

    fun init(ctx: Context) {
        if (::app.isInitialized) return
        app = ctx.applicationContext
        RadioStore.init(app)
        (app as? Application)?.registerActivityLifecycleCallbacks(life)
        io.execute {
            val cached = RadioData.loadStations(app)
            val rc = RadioData.loadReciters(app)
            main.post {
                fetched = cached
                if (rc != null) reciters = rc
                applyRemoved()
                ready = true
                pickStart()
                changed()
                val age = System.currentTimeMillis() - RadioStore.long("cacheTs2", 0L)
                if (stations.isEmpty() || age > 6 * 3600_000L) refresh(false)
            }
        }
    }

    /** The card gets ready on a station (it does not play by itself). */
    private fun pickStart() {
        if (cur != null) return
        val pkg = pkgStations(cardPkg)
        val id = when (startMode) {
            1 -> pkg.firstOrNull()?.id
            2 -> favStation ?: RadioStore.str("last")
            else -> RadioStore.str("last")
        }
        val s = id?.let(::byId) ?: pkg.firstOrNull() ?: return
        cur = s
        queue = if (s.isSurah) emptyList() else pkg
        state = PAUSED
    }

    private val waitStations = ArrayList<(Boolean) -> Unit>()
    private val waitReciters = ArrayList<(Boolean) -> Unit>()

    /** Fresh station list from the internet. */
    fun refresh(force: Boolean, done: ((Boolean) -> Unit)? = null) {
        if (done != null) waitStations += done
        if (loading) return
        loading = true
        changed()
        io.execute {
            val list = try { RadioData.fetchKurdish() } catch (e: Throwable) { Log.w(TAG, "fetch", e); null }
            if (!list.isNullOrEmpty()) RadioData.saveStations(app, list)
            main.post {
                loading = false
                if (!list.isNullOrEmpty()) {
                    fetched = list
                    RadioStore.setLong("cacheTs2", System.currentTimeMillis())
                    applyRemoved()
                    loadFailed = false
                    pickStart()
                } else loadFailed = stations.isEmpty()
                Log.i(TAG, "stations: ${list?.size ?: -1} (force=$force)")
                changed()
                val ok = !list.isNullOrEmpty()
                val w = ArrayList(waitStations); waitStations.clear()
                for (d in w) try { d(ok) } catch (_: Throwable) { }
            }
        }
    }

    /** All reciters of mp3quran.net: from the file, fresh from the internet once a week. */
    fun loadReciters(force: Boolean, done: (Boolean) -> Unit) {
        val have = reciters
        if (have != null && !force && RadioData.recitersAge(app) < 7 * 24 * 3600_000L) { done(true); return }
        waitReciters += done
        if (recitersLoading) return
        recitersLoading = true
        io.execute {
            val l = try { RadioData.fetchReciters(app) } catch (_: Throwable) { null }
            main.post {
                recitersLoading = false
                if (l != null) reciters = l
                val ok = reciters != null
                val w = ArrayList(waitReciters); waitReciters.clear()
                for (d in w) try { d(ok) } catch (_: Throwable) { }
                changed()
            }
        }
    }

    private fun applyRemoved() {
        val gone = RadioStore.ids("removed").toHashSet()
        stations = fetched.filter { it.id !in gone }
    }

    // ---------------- lists ----------------

    fun quran(): List<Station> { val gone = RadioStore.ids("removed").toHashSet(); return RadioData.quranRadios().filter { it.id !in gone } }

    fun reciter(key: String): Reciter? = RadioData.MAIN.firstOrNull { it.key == key } ?: reciters?.firstOrNull { it.key == key }

    fun byId(id: String): Station? {
        if (id.startsWith("s|")) {
            val p = id.split('|')
            val rc = reciter(p.getOrNull(1) ?: return null) ?: return null
            val n = p.getOrNull(2)?.toIntOrNull() ?: return null
            return if (rc.has(n)) rc.surah(n) else null
        }
        return stations.firstOrNull { it.id == id } ?: quran().firstOrNull { it.id == id }
    }

    fun ids(k: String) = RadioStore.ids(k)
    fun isFav(id: String) = id in RadioStore.ids("fav")

    fun toggleFav(id: String): Boolean {
        val l = RadioStore.ids("fav")
        val on = !l.remove(id)
        if (on) l.add(id)
        RadioStore.setIds("fav", l)
        changed()
        return on
    }

    /** Applies the order the user chose for this category (moved items first in their order, the rest as they come). */
    fun <T> ordered(catId: String, l: List<T>, idOf: (T) -> String): List<T> {
        val ord = RadioStore.ids("order.$catId")
        if (ord.isEmpty()) return l
        val pos = HashMap<String, Int>(); ord.forEachIndexed { i, id -> pos[id] = i }
        return l.withIndex().sortedWith(compareBy({ pos[idOf(it.value)] ?: Int.MAX_VALUE }, { it.index })).map { it.value }
    }

    fun saveOrder(catId: String, ids: List<String>) {
        if (catId == "fav") RadioStore.setIds("fav", ids) else RadioStore.setIds("order.$catId", ids)
        changed()
    }

    /** Country packages, the biggest first. */
    /** Kurdish stations by country; countries with only one or two stations go together under "other". */
    fun countries(): List<Pair<String, Int>> {
        val by = LinkedHashMap<String, Int>()
        for (s in kurdish()) { val c = ccOf(s); by[c] = (by[c] ?: 0) + 1 }
        return by.entries.sortedWith(compareBy({ it.key == "ZZ" }, { -it.value })).map { it.key to it.value }
    }

    fun ccLabel(cc: String) = RadioData.ccName(cc, stations.firstOrNull { it.cc == cc }?.country)

    fun mainReciters(): List<Reciter> = ordered("reciters", RadioData.MAIN) { it.id }

    fun kurdish() = stations.filter { it.pack == "kurd" }

    /** the country package of a Kurdish station (small countries → ZZ "other") */
    fun ccOf(s: Station): String {
        val n = kurdish().count { it.cc == s.cc }
        return if (n >= 3) s.cc else "ZZ"
    }
    fun packOf(p: String) = stations.filter { it.pack == p }

    /** recent, favourites, Kurdistan (its countries under it), German, Arabic, Quran radios, reciters */
    fun cats(): List<Cat> {
        val out = arrayListOf(
            Cat("recent", C_RECENT, T.s("r_recent"), RadioStore.ids("recent").count { recentItem(it) }),
            Cat("fav", C_FAV, T.s("r_fav"), RadioStore.ids("fav").size),
            Cat("all", C_ALL, T.s("r_kurd"), kurdish().size),
        )
        out += Cat("de", C_PACK, T.s("r_de"), packOf("de").size)
        out += Cat("ar", C_PACK, T.s("r_ar"), packOf("ar").size)
        out += Cat("quran", C_QURAN, T.s("q_radios"), quran().size)
        out += Cat("reciters", C_RECITERS, T.s("q_reciters"), RadioData.MAIN.size)
        return out
    }

    private fun recentItem(id: String) = if (id.startsWith("r|")) reciter(id.substring(2)) != null else byId(id) != null

    /** The live stations of a package (home card, picker): fav / recent / all / quran / cc-XX. */
    fun pkgStations(id: String): List<Station> = when {
        id == "fav" -> RadioStore.ids("fav").mapNotNull { if (it.startsWith("r|") || it.startsWith("s|")) null else byId(it) }
        id == "recent" -> RadioStore.ids("recent").mapNotNull { if (it.startsWith("r|") || it.startsWith("s|")) null else byId(it) }
        id == "all" -> ordered("all", kurdish()) { it.id }
        id == "de" || id == "ar" -> ordered(id, packOf(id)) { it.id }
        id == "quran" -> ordered("quran", quran()) { it.id }
        id.startsWith("cc-") -> { val cc = id.substring(3); val k = kurdish(); val big = k.groupingBy { it.cc }.eachCount()
            ordered(id, k.filter { (if ((big[it.cc] ?: 0) >= 3) it.cc else "ZZ") == cc }) { it.id } }
        else -> emptyList()
    }

    fun pkgName(id: String): String = when {
        id == "fav" -> T.s("r_fav")
        id == "recent" -> T.s("r_recent")
        id == "all" -> T.s("r_kurd")
        id == "de" -> T.s("r_de")
        id == "ar" -> T.s("r_ar")
        id == "quran" -> T.s("q_radios")
        id == "reciters" -> T.s("q_reciters")
        id.startsWith("cc-") -> ccLabel(id.substring(3))
        else -> id
    }

    /** packages for the picker / settings: favourites, all, Quran radios, then the countries */
    fun packages(withReciters: Boolean = false): List<Pair<String, Int>> =
        listOf("fav" to pkgStations("fav").size, "all" to kurdish().size) +
            listOf("de" to packOf("de").size, "ar" to packOf("ar").size, "quran" to quran().size) +
            (if (withReciters) listOf("reciters" to RadioData.MAIN.size) else emptyList())

    fun remove(id: String) {
        val g = RadioStore.ids("removed"); if (id !in g) g += id
        RadioStore.setIds("removed", g)
        RadioStore.setIds("fav", RadioStore.ids("fav").filter { it != id })
        RadioStore.setIds("recent", RadioStore.ids("recent").filter { it != id })
        if (favStation == id) favStation = null
        applyRemoved()
        if (cur?.id == id) { stopPlayer(); cur = null; state = IDLE; note = null; pickNext() }
        changed()
    }

    private fun pickNext() { pickStart() }

    fun removedCount() = RadioStore.ids("removed").size

    fun restoreRemoved() {
        RadioStore.setIds("removed", emptyList())
        applyRemoved()
        changed()
    }

    fun clearRecent() { RadioStore.setIds("recent", emptyList()); changed() }

    // ---------------- playing ----------------

    /** Plays [s]; ◀ ▶ / ⏪ ⏩ then move inside [q] (a package or the list on screen). */
    fun play(s: Station, q: List<Station>? = null) {
        if (q != null) queue = q.filter { !it.isSurah }
        resumePos = 0
        failedRow = 0
        start(s)
    }

    /** ⏯ */
    fun toggle() {
        val s = cur ?: return
        if (busy) { pause(); return }
        adhanPaused = false
        val p = mp
        if (s.isSurah && p != null && prepared) {
            requestFocus()
            try { p.start(); state = PLAYING; note = null; changed(); return } catch (_: Throwable) { }
        }
        failedRow = 0
        start(s)
    }

    /**
     * ◀ ▶ on the card, ⏪ ⏩: the next / previous station of [pkg] (the card's package) or of the list
     * it was started from; a surah goes to the next / previous surah of its reciter.
     * Quick presses one after the other only connect to the last station.
     */
    fun step(d: Int, pkg: String? = null) {
        val s = cur
        if (s != null && s.isSurah) {
            val n = s.reciter!!.next(s.surah, d) ?: return
            resumePos = 0; failedRow = 0
            start(s.reciter.surah(n), 350)
            return
        }
        var q = if (pkg != null) pkgStations(pkg) else queue
        if (q.isEmpty() || (pkg == null && s != null && q.none { it.id == s.id })) q = pkgStations(cardPkg)
        if (q.isEmpty()) return
        queue = q
        val i = if (s == null) -1 else q.indexOfFirst { it.id == s.id }
        val n = if (i < 0) (if (d > 0) 0 else q.size - 1) else Math.floorMod(i + d, q.size)
        failedRow = 0
        resumePos = 0
        start(q[n], 350)
    }

    /** Shows [s] on the card without playing it (start of the launcher, settings). */
    fun prepare(s: Station, q: List<Station>) {
        if (busy) return
        stopPlayer()
        cur = s; queue = q; state = PAUSED; note = null
        changed()
    }

    private fun start(s: Station, delay: Long = 0) {
        cur = s
        alt = 0; retry = 0; reconnects = 0
        adhanPaused = false; transientLoss = false
        note = null
        startSrc(delay)
    }

    private fun remember(s: Station) {
        RadioStore.setStr("last", s.id)
        val rid = if (s.isSurah) s.reciter!!.id else s.id
        val r = RadioStore.ids("recent"); r.remove(rid); r.add(0, rid)
        RadioStore.setIds("recent", r.take(20))
        if (s.isSurah) RadioStore.setInt("rs." + s.reciter!!.key, s.surah)
    }

    /** last surah heard of this reciter (to show it first) */
    fun lastSurah(rc: Reciter) = RadioStore.int("rs." + rc.key, 0)

    private fun online(): Boolean = try {
        val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        @Suppress("DEPRECATION")
        cm.activeNetworkInfo?.isConnected ?: true
    } catch (_: Throwable) { true }

    private fun startSrc(delay: Long) {
        val s = cur ?: return
        val my = ++tok
        stopPlayer()
        state = LOADING
        changed()
        if (delay > 0) main.postDelayed({ if (my == tok) open(s, my) }, delay) else open(s, my)
    }

    private fun open(s: Station, my: Int) {
        if (!online()) { failed(s, noNet = true); return }
        // links of hosts that put ads in front of the stream (zeno.fm, laut.fm …) are tried last
        val url = adLast(s.urls).let { it.getOrNull(alt) ?: it.first() }
        curUrl = url
        val p = MediaPlayer()
        mp = p; prepared = false
        try {
            p.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(if (s.isQuran) AudioAttributes.CONTENT_TYPE_SPEECH else AudioAttributes.CONTENT_TYPE_MUSIC).build())
            p.setWakeMode(app, PowerManager.PARTIAL_WAKE_LOCK)
            p.setOnPreparedListener { if (mp === it && my == tok) onPrepared(it, s) }
            p.setOnErrorListener { m, what, extra ->
                if (mp === m && my == tok) { Log.w(TAG, "error $what/$extra on ${s.name} [$alt]"); nextSrc() }
                true
            }
            p.setOnInfoListener { m, what, _ ->
                if (mp === m && my == tok) when (what) {
                    MediaPlayer.MEDIA_INFO_BUFFERING_START -> if (state == PLAYING) { state = LOADING; changed(); watchStall(my) }
                    MediaPlayer.MEDIA_INFO_BUFFERING_END -> if (state == LOADING && prepared) { state = PLAYING; changed() }
                }
                false
            }
            p.setOnCompletionListener { if (mp === it && my == tok) completed(s) }
            p.setDataSource(app, Uri.parse(url), mapOf("User-Agent" to UA))
            p.prepareAsync()
        } catch (e: Throwable) {
            Log.w(TAG, "open ${s.name}", e)
            main.post { if (my == tok) nextSrc() }
            return
        }
        // a link that does not answer within 15 s: the next one
        main.postDelayed({ if (my == tok && !prepared && state == LOADING) { Log.i(TAG, "timeout ${s.name} [$alt]"); nextSrc() } }, 15_000)
    }

    private fun onPrepared(p: MediaPlayer, s: Station) {
        prepared = true
        if (s.isSurah && resumePos > 0) { try { p.seekTo(resumePos) } catch (_: Throwable) { }; resumePos = 0 }
        requestFocus()
        try { p.start() } catch (_: Throwable) { nextSrc(); return }
        state = PLAYING; note = null; retry = 0; failedRow = 0
        playingSince = SystemClock.elapsedRealtime()
        remember(s)   // only what really played goes to "recent" / "last"
        if (!s.isQuran && curUrl != null && s.urls.firstOrNull() != curUrl) promote(s, curUrl!!)
        // it plays, but from a host with ads: quietly look for an ad-free link for next time
        val u = curUrl
        if (!s.isQuran && u != null && hasAds(u) && searched.add(s.id)) io.execute {
            val more = try { RadioData.findAlternatives(s).filter { !hasAds(it) } } catch (_: Throwable) { emptyList() }
            if (more.isNotEmpty()) main.post {
                s.urls.addAll(0, more.filter { it !in s.urls })
                val all = fetched
                io.execute { RadioData.saveStations(app, all) }
            }
        }
        changed()
    }

    /** buffering for too long: connect again */
    private fun watchStall(my: Int) {
        main.postDelayed({
            if (my == tok && state == LOADING && prepared) {
                if (++reconnects <= 3) startSrc(500) else nextSrc()
            }
        }, 20_000)
    }

    private fun completed(s: Station) {
        if (s.isSurah) {
            // the surah is over: the next one by itself
            val n = s.reciter!!.next(s.surah, 1)
            if (n != null) { resumePos = 0; start(s.reciter.surah(n)) }
            else { stopPlayer(); abandonFocus(); state = PAUSED; note = T.s("q_khatma"); changed() }
            return
        }
        // a live stream that "ends" is connected again
        if (SystemClock.elapsedRealtime() - playingSince > 60_000) reconnects = 0
        if (++reconnects <= 3) startSrc(1000) else nextSrc()
    }

    private fun nextSrc() {
        val s = cur ?: return
        stopPlayer()
        if (alt + 1 < s.urls.size) { alt++; note = T.s("r_other_link"); startSrc(0); return }
        failed(s, noNet = false)
    }

    /** stations that already got a search for other links this session */
    private val searched = HashSet<String>()

    /** every link of [s] failed */
    private fun failed(s: Station, noNet: Boolean) {
        stopPlayer()
        // first: look for other links of this station on the internet (Radio Browser / radio.garden)
        if (!noNet && !s.isQuran && searched.add(s.id)) {
            val my = ++tok
            state = LOADING; note = T.s("r_finding"); changed()
            io.execute {
                val more = try { RadioData.findAlternatives(s) } catch (_: Throwable) { emptyList() }
                main.post {
                    if (my != tok || cur?.id != s.id) return@post
                    if (more.isNotEmpty()) {
                        val from = s.urls.size
                        s.urls.addAll(more)
                        stations.firstOrNull { it.id == s.id }?.let { if (it !== s) it.urls.addAll(more.filter { u -> u !in it.urls }) }
                        alt = from
                        startSrc(0)
                    } else failed(s, false)
                }
            }
            return
        }
        alt = 0
        val policy = failMode
        if (!noNet && policy != 2 && retry == 0) {
            retry = 1
            note = T.s("r_retry")
            startSrc(1500)
            return
        }
        retry = 0
        failedRow++
        if (noNet || failedRow >= 3) { failedRow = 0; end(ERROR, T.s("r_nonet")); return }
        if (policy == 0 && !s.isSurah && queue.size > 1) {
            val i = queue.indexOfFirst { it.id == s.id }
            val nx = queue[Math.floorMod(i + 1, queue.size)]
            Ui.toast(app, T.f("r_skipped", s.name))
            start(nx)
            return
        }
        failedRow = 0
        end(ERROR, T.s("r_failed"))
    }

    private fun end(st: Int, msg: String?) {
        tok++
        stopPlayer()
        abandonFocus()
        state = st; note = msg
        changed()
    }

    fun pause(msg: String? = null, keepFocus: Boolean = false) {
        if (cur == null) return
        tok++
        val p = mp
        if (cur?.isSurah == true && p != null && prepared) { try { p.pause() } catch (_: Throwable) { stopPlayer() } } else stopPlayer()
        if (!keepFocus) abandonFocus()
        state = PAUSED; note = msg
        changed()
    }

    /** The adhan starts: the radio stops and stays stopped until ⏯. */
    fun pauseForAdhan() {
        if (!::app.isInitialized || !busy) return
        pause(T.s("r_adhan_paused"))
        adhanPaused = true
        changed()
    }

    /** The launcher is no longer on screen (another app, TV off): stop, keep the station. */
    private fun stopAway() {
        if (mp == null && !busy) return
        val p = mp
        if (cur?.isSurah == true && p != null && prepared) resumePos = try { p.currentPosition } catch (_: Throwable) { 0 }
        tok++
        stopPlayer()
        abandonFocus()
        if (state != ERROR) { state = if (cur != null) PAUSED else IDLE; note = null }
        Log.i(TAG, "stopped: launcher left")
        changed()
    }

    private var curUrl: String? = null

    private val AD_HOSTS = listOf("zeno.fm", "laut.fm", "streamtheworld.com", "tritondigital", "adswizz", "spacial.com",
        "radionomy", "streema", "radio.net", "radio.de", "liveradio.ie", "listen2myradio", "onlineradiobox")

    /** does this link come from a host that plays its own ads first? */
    fun hasAds(u: String) = AD_HOSTS.any { u.contains(it, ignoreCase = true) }

    /** ad-free links first, the order otherwise kept */
    private fun adLast(l: List<String>) = l.sortedBy { hasAds(it) }

    /** a link that works (found by trying) goes to the front, and is saved for next time */
    private fun promote(s: Station, u: String) {
        for (st in listOf(s) + stations.filter { it.id == s.id && it !== s }) { st.urls.remove(u); st.urls.add(0, u) }
        alt = 0
        val f = fetched.firstOrNull { it.id == s.id }
        if (f != null && f !== s) { f.urls.remove(u); f.urls.add(0, u) }
        val all = fetched
        io.execute { RadioData.saveStations(app, all) }
    }

    private fun stopPlayer() {
        val p = mp ?: return
        mp = null; prepared = false
        try { p.setOnPreparedListener(null); p.setOnErrorListener(null); p.setOnCompletionListener(null); p.setOnInfoListener(null) } catch (_: Throwable) { }
        trash.execute { try { p.release() } catch (_: Throwable) { } }
    }

    /** surah progress (ms); 0 when unknown */
    fun position(): Int = try { if (prepared) mp?.currentPosition ?: 0 else resumePos } catch (_: Throwable) { 0 }
    fun duration(): Int = try { if (prepared) mp?.duration?.coerceAtLeast(0) ?: 0 else 0 } catch (_: Throwable) { 0 }

    // ---------------- audio focus ----------------

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> { transientLoss = false; hasFocus = false; if (busy) pause() }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> if (busy) { pause(keepFocus = true); transientLoss = true }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> try { mp?.setVolume(0.25f, 0.25f) } catch (_: Throwable) { }
            AudioManager.AUDIOFOCUS_GAIN -> {
                try { mp?.setVolume(1f, 1f) } catch (_: Throwable) { }
                if (transientLoss) { transientLoss = false; if (!adhanPaused && state == PAUSED) toggle() }
            }
        }
    }

    private fun requestFocus() {
        if (hasFocus) return
        val am = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        hasFocus = try {
            if (Build.VERSION.SDK_INT >= 26) {
                val r = focusReq ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                    .setOnAudioFocusChangeListener(focusListener, main).build().also { focusReq = it }
                am.requestAudioFocus(r) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            } else requestOld(am)
        } catch (_: Throwable) { false }
    }

    @Suppress("DEPRECATION")
    private fun requestOld(am: AudioManager) =
        am.requestAudioFocus(focusListener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED

    private fun abandonFocus() {
        if (!hasFocus) return
        hasFocus = false
        val am = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        try { if (Build.VERSION.SDK_INT >= 26) focusReq?.let { am.abandonAudioFocusRequest(it) } else abandonOld(am) } catch (_: Throwable) { }
    }

    @Suppress("DEPRECATION")
    private fun abandonOld(am: AudioManager) { am.abandonAudioFocus(focusListener) }

    // ---------------- sleep timer ----------------

    var sleepEnd = 0L; private set
    private val sleepRun = Runnable {
        sleepEnd = 0
        if (busy) { pause(); Ui.toast(app, T.s("r_sleep_done")) }
        changed()
    }

    val SLEEP_MIN = intArrayOf(0, 15, 30, 60, 90, 180)

    fun setSleep(min: Int) {
        main.removeCallbacks(sleepRun)
        sleepEnd = 0
        if (min > 0) { sleepEnd = System.currentTimeMillis() + min * 60_000L; main.postDelayed(sleepRun, min * 60_000L) }
        changed()
    }

    /** minutes left, 0 = timer off */
    fun sleepLeft(): Int = if (sleepEnd == 0L) 0 else maxOf(1, ((sleepEnd - System.currentTimeMillis() + 59_999) / 60_000).toInt())

    // ---------------- launcher on screen / keep the TV awake ----------------

    private var resumed: WeakReference<Activity>? = null
    /** launcher screens on screen now (weak: a screen that is gone can't keep the radio alive) */
    private val started: MutableSet<Activity> = java.util.Collections.newSetFromMap(java.util.WeakHashMap())

    private val away = Runnable { if (started.isEmpty()) stopAway() }

    private val life = object : Application.ActivityLifecycleCallbacks {
        override fun onActivityStarted(a: Activity) { started += a; main.removeCallbacks(away) }
        override fun onActivityStopped(a: Activity) {
            started -= a
            if (started.isEmpty() && !a.isChangingConfigurations) { main.removeCallbacks(away); main.postDelayed(away, 400) }
        }
        override fun onActivityResumed(a: Activity) { started += a; main.removeCallbacks(away); resumed = WeakReference(a); keepAwake() }
        override fun onActivityPaused(a: Activity) {
            if (resumed?.get() === a) {
                try { a.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) } catch (_: Throwable) { }
                resumed = null
            }
        }
        override fun onActivityCreated(a: Activity, b: Bundle?) {}
        override fun onActivitySaveInstanceState(a: Activity, b: Bundle) {}
        override fun onActivityDestroyed(a: Activity) {}
    }

    /** While the radio plays, the screen of the launcher stays on (the Fire TV does not go to sleep). */
    private fun keepAwake() {
        val a = resumed?.get() ?: return
        try {
            if (busy) a.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            else a.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } catch (_: Throwable) { }
    }

    /** status line of the card / the section */
    fun statusText(): String {
        val s = cur ?: return T.s("r_pick")
        note?.let { if (state != PLAYING) return it }
        return when (state) {
            PLAYING -> if (s.isSurah) s.reciter!!.name else T.s("r_live")
            LOADING -> T.s("r_connecting")
            ERROR -> T.s("r_failed")
            else -> if (stations.isEmpty() && loading && !s.isQuran) T.s("r_loading") else T.s("r_stopped")
        }
    }

    val isReady get() = ready
}
