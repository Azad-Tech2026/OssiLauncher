package com.ossi.launcher

import android.content.Context
import java.util.Locale
import java.util.TimeZone

/** A city: shown name, country, position and time zone (from Open-Meteo's city search). */
data class Place(val name: String, val country: String, val lat: Double, val lon: Double, val tz: String) {
    fun save(): String = listOf(name, country, lat.toString(), lon.toString(), tz).joinToString("|") { it.replace("|", " ") }
    val label get() = if (country.isBlank()) name else "$name · $country"

    companion object {
        fun load(s: String?): Place? {
            val p = s?.split("|") ?: return null
            if (p.size < 5) return null
            val lat = p[2].toDoubleOrNull() ?: return null
            val lon = p[3].toDoubleOrNull() ?: return null
            return Place(p[0], p[1], lat, lon, p[4].ifBlank { TimeZone.getDefault().id })
        }
    }
}

/**
 * City search + approximate location + current weather.
 * Free services without an account: Open-Meteo (weather, city search) and ipwho.is (rough location).
 */
object Weather {
    data class Now(val temp: Int, val code: Int, val day: Boolean, val time: Long)

    /** Search cities by name, in the launcher's language. */
    fun search(query: String, done: (List<Place>?) -> Unit) {
        val lang = Prefs.lang
        Net.json("https://geocoding-api.open-meteo.com/v1/search?count=10&format=json&language=$lang&name=" + Net.enc(query.trim())) { o ->
            if (o == null) { done(null); return@json }
            val arr = o.optJSONArray("results")
            val out = ArrayList<Place>()
            if (arr != null) for (i in 0 until arr.length()) {
                val r = arr.getJSONObject(i)
                val region = r.optString("admin1", "")
                val country = r.optString("country", "")
                out += Place(r.optString("name"), listOf(region, country).filter { it.isNotBlank() }.joinToString(", "),
                    r.optDouble("latitude"), r.optDouble("longitude"), r.optString("timezone", TimeZone.getDefault().id))
            }
            done(out)
        }
    }

    /** Rough position from the internet address (city level). */
    fun approximate(done: (Place?) -> Unit) {
        Net.json("https://ipwho.is/?fields=success,city,country,latitude,longitude,timezone") { o ->
            if (o == null || !o.optBoolean("success", true) || !o.has("latitude")) { done(null); return@json }
            val tz = o.optJSONObject("timezone")?.optString("id") ?: TimeZone.getDefault().id
            done(Place(o.optString("city"), o.optString("country"), o.optDouble("latitude"), o.optDouble("longitude"), tz))
        }
    }

    // ---- saved weather city ----
    fun place(): Place? = Place.load(Prefs.str("wPlace", ""))
    fun setPlace(p: Place) = Prefs.setStr("wPlace", p.save())
    val fahrenheit get() = Prefs.int("wUnit", 0) == 1
    val shown get() = Prefs.int("weatherOn", 0) == 0

    /** Current weather (cached 10 minutes). If no city is set yet, the rough location is used and saved. */
    fun current(ctx: Context, done: (Now?, Place?) -> Unit) {
        val p = place()
        if (p == null) {
            approximate { a -> if (a != null) { setPlace(a); current(ctx, done) } else done(null, null) }
            return
        }
        val c = Net.cache(ctx)
        val key = "w:" + p.save() + (if (fahrenheit) "F" else "C")
        val saved = c.getString("wNow", "")!!.split("§")
        if (saved.size == 5 && saved[0] == key) {
            val t = saved[4].toLongOrNull() ?: 0
            if (System.currentTimeMillis() - t < 10 * 60_000L) {
                done(Now(saved[1].toInt(), saved[2].toInt(), saved[3] == "1", t), p); return
            }
        }
        val unit = if (fahrenheit) "&temperature_unit=fahrenheit" else ""
        Net.json(String.format(Locale.US,
            // DWD's ICON model (German weather service) – the most exact one for Germany and Europe
            "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f&current=temperature_2m,weather_code,cloud_cover,is_day&models=icon_seamless&timezone=auto%s",
            p.lat, p.lon, unit)) { o ->
            val cur = o?.optJSONObject("current")
            if (cur == null) {
                // offline: keep showing the last value
                if (saved.size == 5 && saved[0] == key) done(Now(saved[1].toInt(), saved[2].toInt(), saved[3] == "1", saved[4].toLong()), p)
                else done(null, p)
                return@json
            }
            var code = cur.optInt("weather_code")
            // "clear" from the model but the sky is mostly covered → show clouds
            val clouds = cur.optInt("cloud_cover", -1)
            if (code <= 2 && clouds >= 70) code = 3 else if (code == 0 && clouds >= 30) code = 2
            val now = Now(Math.round(cur.optDouble("temperature_2m")).toInt(), code, cur.optInt("is_day", 1) == 1, System.currentTimeMillis())
            c.edit().putString("wNow", listOf(key, now.temp, now.code, if (now.day) 1 else 0, now.time).joinToString("§")).apply()
            done(now, p)
        }
    }

    /** WMO weather code → symbol. */
    fun icon(code: Int, day: Boolean): String = when (code) {
        0 -> if (day) "☀" else "☾"
        1, 2 -> if (day) "⛅" else "☁"
        3 -> "☁"
        45, 48 -> "≋"
        in 51..67, in 80..82 -> "☂"
        in 71..77, 85, 86 -> "❄"
        in 95..99 -> "⚡"
        else -> "☁"
    }
}
