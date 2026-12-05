package com.ossi.launcher

import android.content.Context
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Up to three favourite football teams and their next / today's match.
 * Data: ESPN's public football API (the same source Ossi TV uses), no account needed.
 */
object Matches {
    data class League(val id: String, val nameKey: String, val flag: String)
    data class Team(val league: String, val id: String, val name: String, val abbr: String, val logo: String) {
        fun save() = listOf(league, id, name, abbr, logo).joinToString("|") { it.replace("|", " ") }
        companion object {
            fun load(s: String?): Team? = s?.split("|")?.takeIf { it.size >= 5 && it[1].isNotBlank() }?.let { Team(it[0], it[1], it[2], it[3], it[4]) }
        }
    }
    data class Side(val name: String, val abbr: String, val logo: String, val score: String)
    data class Game(
        val team: Team, val home: Side, val away: Side, val start: Long,
        /** pre = not started, in = live, post = finished */
        val state: String, val detail: String, val competition: String,
        /** current minute while live, e.g. "67'" or "45'+2'" */
        val clock: String = "",
    )

    val LEAGUES = listOf(
        League("uefa.champions", "lg_ucl", "🇪🇺"),
        League("eng.1", "lg_eng", "🏴"),
        League("esp.1", "lg_esp", "🇪🇸"),
        League("ger.1", "lg_ger", "🇩🇪"),
        League("ita.1", "lg_ita", "🇮🇹"),
        League("fra.1", "lg_fra", "🇫🇷"),
        League("tur.1", "lg_tur", "🇹🇷"),
        League("ksa.1", "lg_ksa", "🇸🇦"),
        League("ned.1", "lg_ned", "🇳🇱"),
        League("por.1", "lg_por", "🇵🇹"),
    )

    private const val BASE = "https://site.api.espn.com/apis/site/v2/sports/soccer/"
    private fun langQ() = if (Prefs.lang == "ar") "&lang=ar&region=sa" else if (Prefs.lang == "de") "&lang=de&region=de" else "&lang=en"

    // ---- favourites ----
    fun team(i: Int): Team? = Team.load(Prefs.str("mTeam$i", ""))
    fun setTeam(i: Int, t: Team?) = Prefs.setStr("mTeam$i", t?.save() ?: "")
    fun teams(): List<Team> = (0..2).mapNotNull { team(it) }

    /** Seconds each team stays on the home card before the next one. */
    val rotateSec get() = intArrayOf(5, 8, 10)[Prefs.int("mRotate", 1).coerceIn(0, 2)]

    /**
     * First start: Kawa's favourite teams (Barcelona, Real Madrid, Amedspor) are chosen automatically.
     * They are found by name in ESPN's team lists, so no fixed numbers are needed.
     */
    fun ensureDefaults(done: () -> Unit) {
        if (Prefs.int("mDefaults", 0) == 1 || teams().isNotEmpty()) { done(); return }
        teamsOf("esp.1", english = true) { es ->
            teamsOf("tur.1", english = true) { tr ->
                val picks = listOfNotNull(
                    es?.firstOrNull { it.name.contains("Barcelona", true) },
                    es?.firstOrNull { it.name.contains("Real Madrid", true) },
                    tr?.firstOrNull { it.name.contains("Amed", true) },
                )
                if (es != null) {   // only once the lists could be loaded
                    picks.forEachIndexed { i, t -> Prefs.setStr("mTeam$i", t.save()) }
                    Prefs.setInt("mDefaults", 1)
                }
                done()
            }
        }
    }

    /** All teams of a league, A–Z. */
    fun teamsOf(league: String, english: Boolean = false, done: (List<Team>?) -> Unit) {
        Net.json(BASE + league + "/teams?limit=200" + (if (english) "&lang=en" else langQ())) { o ->
            val arr = o?.optJSONArray("sports")?.optJSONObject(0)?.optJSONArray("leagues")?.optJSONObject(0)?.optJSONArray("teams")
            if (arr == null) { done(null); return@json }
            val out = ArrayList<Team>()
            for (i in 0 until arr.length()) {
                val t = arr.optJSONObject(i)?.optJSONObject("team") ?: continue
                val logo = t.optJSONArray("logos")?.optJSONObject(0)?.optString("href") ?: ""
                out += Team(league, t.optString("id"), t.optString("displayName"), t.optString("abbreviation"), logo)
            }
            done(out.sortedBy { it.name })
        }
    }

    /**
     * For each favourite team: today's match (live / finished / later today) or else the next one.
     * Cached for 10 minutes (1 minute while a match is live).
     */
    fun games(ctx: Context, force: Boolean = false, done: (List<Game>) -> Unit) {
        val list = teams()
        if (list.isEmpty()) { done(emptyList()); return }
        val out = arrayOfNulls<Game>(list.size)
        var left = list.size
        list.forEachIndexed { i, t ->
            gameOf(ctx, t, force) { g ->
                out[i] = g
                if (--left == 0) done(out.filterNotNull())
            }
        }
    }

    private fun gameOf(ctx: Context, t: Team, force: Boolean, done: (Game?) -> Unit) {
        val c = Net.cache(ctx)
        val key = "m:" + t.league + ":" + t.id
        val cached = c.getString(key, null)
        val at = c.getLong("$key@", 0)
        val saved = cached?.let { parseSaved(t, it) }
        val now = System.currentTimeMillis()
        // live (or should have kicked off): straight from ESPN's live scoreboard, every time
        if (saved != null && (saved.state == "in" || (saved.state == "pre" && saved.start <= now)) && now - saved.start < 4 * 3600_000L) {
            live(saved) { g ->
                if (g != null) { c.edit().putString(key, toSaved(g)).putLong("$key@", now).apply(); done(g) }
                else fetch(ctx, t, key, cached, done)
            }
            return
        }
        if (!force && cached != null && now - at < 10 * 60_000L) { done(saved); return }
        fetch(ctx, t, key, cached, done)
    }

    /** The team's match on ESPN's live scoreboard (current score and minute), matched by kick-off and teams. */
    private fun live(g: Game, done: (Game?) -> Unit) {
        val day = SimpleDateFormat("yyyyMMdd", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(g.start))
        Net.json(BASE + g.team.league + "/scoreboard?dates=" + day + langQ()) { o ->
            val m = events(g.team, o).firstOrNull {
                Math.abs(it.start - g.start) < 3 * 3600_000L &&
                    (it.home.abbr == g.home.abbr || it.home.name == g.home.name || it.away.abbr == g.away.abbr || it.away.name == g.away.name)
            }
            done(m)
        }
    }

    private fun fetch(ctx: Context, t: Team, key: String, cached: String?, done: (Game?) -> Unit) {
        val c = Net.cache(ctx)
        // Next matches ("fixture") and the latest results: today's match can be in either list.
        Net.json(BASE + t.league + "/teams/" + t.id + "/schedule?fixture=true" + langQ()) { next ->
            Net.json(BASE + t.league + "/teams/" + t.id + "/schedule?" + langQ().drop(1)) { past ->
                val all = events(t, next) + events(t, past)
                val g0 = pick(all)
                val fin = { g: Game? ->
                    if (g != null) {
                        c.edit().putString(key, toSaved(g)).putLong("$key@", System.currentTimeMillis()).apply()
                        done(g)
                    } else done(cached?.let { parseSaved(t, it) })
                }
                // the schedule's score lags behind during a match: take the live one
                if (g0 != null && (g0.state == "in" || (g0.state == "pre" && g0.start <= System.currentTimeMillis())))
                    live(g0) { l -> fin(l ?: g0) }
                else fin(g0)
            }
        }
    }

    /** Today's match first (live before others), else the next one that hasn't started. */
    private fun pick(all: List<Game>): Game? {
        val now = System.currentTimeMillis()
        val today = all.filter { sameDay(it.start, now) }
        today.firstOrNull { it.state == "in" }?.let { return it }
        today.minByOrNull { it.start }?.let { return it }
        return all.filter { it.state == "pre" && it.start > now - 3 * 3600_000L }.minByOrNull { it.start }
    }

    private val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
    private val iso2 = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
    private fun parseDate(s: String): Long = try { iso.parse(s)!!.time } catch (_: Throwable) {
        try { iso2.parse(s)!!.time } catch (_: Throwable) { 0L }
    }

    private fun events(t: Team, o: JSONObject?): List<Game> {
        val arr = o?.optJSONArray("events") ?: return emptyList()
        val out = ArrayList<Game>()
        for (i in 0 until arr.length()) {
            val e = arr.optJSONObject(i) ?: continue
            val comp = e.optJSONArray("competitions")?.optJSONObject(0) ?: continue
            val cs = comp.optJSONArray("competitors") ?: continue
            var home: Side? = null; var away: Side? = null
            for (k in 0 until cs.length()) {
                val x = cs.optJSONObject(k) ?: continue
                val tm = x.optJSONObject("team") ?: continue
                val logo = tm.optString("logo").ifBlank { tm.optJSONArray("logos")?.optJSONObject(0)?.optString("href") ?: "" }
                val sc = x.opt("score")
                val score = when (sc) { is JSONObject -> sc.optString("displayValue", ""); null -> ""; else -> sc.toString() }
                val s = Side(tm.optString("shortDisplayName").ifBlank { tm.optString("displayName") }, tm.optString("abbreviation"), logo, score)
                if (x.optString("homeAway") == "home") home = s else away = s
            }
            if (home == null || away == null) continue
            val status = comp.optJSONObject("status") ?: e.optJSONObject("status")
            val st = status?.optJSONObject("type")
            val compName = e.optJSONObject("league")?.optString("abbreviation")
                ?: comp.optJSONObject("type")?.optString("abbreviation") ?: ""
            out += Game(t, home, away, parseDate(e.optString("date")), st?.optString("state") ?: "pre",
                st?.optString("shortDetail") ?: "", compName, status?.optString("displayClock") ?: "")
        }
        return out
    }

    private fun sameDay(a: Long, b: Long): Boolean {
        val x = Calendar.getInstance().apply { timeInMillis = a }
        val y = Calendar.getInstance().apply { timeInMillis = b }
        return x.get(Calendar.YEAR) == y.get(Calendar.YEAR) && x.get(Calendar.DAY_OF_YEAR) == y.get(Calendar.DAY_OF_YEAR)
    }

    /** "Today" / "Tomorrow" / weekday + date. */
    fun dayLabel(start: Long): String {
        val now = System.currentTimeMillis()
        if (sameDay(start, now)) return T.s("today")
        if (sameDay(start, now + 86_400_000L)) return T.s("tomorrow")
        return SimpleDateFormat("EEE d MMM", T.locale()).format(Date(start))
    }

    private fun toSaved(g: Game): String = JSONObject().apply {
        put("live", g.state == "in")
        put("h", JSONObject().put("n", g.home.name).put("a", g.home.abbr).put("l", g.home.logo).put("s", g.home.score))
        put("a", JSONObject().put("n", g.away.name).put("a", g.away.abbr).put("l", g.away.logo).put("s", g.away.score))
        put("t", g.start); put("st", g.state); put("d", g.detail); put("c", g.competition); put("k", g.clock)
    }.toString()

    private fun parseSaved(t: Team, s: String): Game? = try {
        val o = JSONObject(s)
        fun side(j: JSONObject) = Side(j.optString("n"), j.optString("a"), j.optString("l"), j.optString("s"))
        Game(t, side(o.getJSONObject("h")), side(o.getJSONObject("a")), o.optLong("t"), o.optString("st"), o.optString("d"), o.optString("c"), o.optString("k"))
    } catch (_: Throwable) { null }

    /** Opens Ossi TV on its matches page (older Ossi TV versions just open normally). */
    fun openInOssiTv(ctx: Context) {
        val pm = ctx.packageManager
        val i = pm.getLaunchIntentForPackage(OSSI_TV) ?: pm.getLeanbackLaunchIntentForPackage(OSSI_TV)
        if (i == null) { Ui.toast(ctx, T.s("ossitv_missing")); return }
        i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        i.putExtra("open", "matches")
        try { ctx.startActivity(i) } catch (_: Throwable) { Ui.toast(ctx, T.s("app_cant_open")) }
    }

    const val OSSI_TV = "com.ossi.iptv"
}
