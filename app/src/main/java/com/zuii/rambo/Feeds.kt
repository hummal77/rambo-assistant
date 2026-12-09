package com.zuii.rambo

import android.content.Context
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

data class Weather(
    val temp: Int, val desc: String, val max: Int, val min: Int, val rain: Int,
    val tmrDesc: String, val tmrMax: Int, val tmrMin: Int, val tmrRain: Int
)

data class Prayer(val name: String, val hhmm: String, val atMillis: Long)

/**
 * Free live info, no keys needed:
 *  - Weather: Open-Meteo      - Namaz times: Aladhan (Karachi method, Hanafi Asr)
 *  - Dollar rate: open.er-api  - News: Dawn + BBC Urdu RSS
 * Everything is cached so Rambo answers instantly.
 */
object Feeds {
    private val busy = AtomicBoolean(false)
    val PRAYERS = listOf("Fajr", "Dhuhr", "Asr", "Maghrib", "Isha")

    // ------------------------------------------------------------ http
    private fun get(url: String, timeout: Int = 9000): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = timeout
            conn.readTimeout = timeout
            conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Android) Rambo")
            val code = conn.responseCode
            if (code !in 200..299) throw HttpError(code, "")
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun stale(c: Context, key: String, maxAgeMs: Long): Boolean {
        val at = Prefs.get(c, "${key}_at", "0").toLongOrNull() ?: 0L
        return System.currentTimeMillis() - at > maxAgeMs
    }

    private fun stamp(c: Context, key: String) = Prefs.put(c, "${key}_at", System.currentTimeMillis().toString())

    /** Refreshes everything that is out of date, in the background. Safe to call often. */
    fun refreshAsync(c: Context, then: (() -> Unit)? = null) {
        val app = c.applicationContext
        Thread {
            refreshAll(app)
            then?.invoke()
        }.start()
    }

    fun refreshAll(c: Context) {
        if (!busy.compareAndSet(false, true)) return
        try {
            val ll = coords(c) ?: return
            if (stale(c, "weather", 30 * 60 * 1000L)) try { fetchWeather(c, ll) } catch (_: Exception) {}
            if (Prefs.get(c, "prayer_date") != today()) try { fetchPrayers(c, ll) } catch (_: Exception) {}
            if (stale(c, "usd", 6 * 60 * 60 * 1000L)) try { fetchUsd(c) } catch (_: Exception) {}
        } finally {
            busy.set(false)
        }
    }

    private fun today() = SimpleDateFormat("dd-MM-yyyy", Locale.US).format(Date())

    // ------------------------------------------------------------ location
    /** GPS (from Where) or, if not available, the city typed in settings. */
    fun coords(c: Context): Pair<Double, Double>? {
        try { Where.ensureCoords(c); Where.describe(c) } catch (_: Exception) {}
        val lat = Prefs.get(c, "lat").toDoubleOrNull()
        val lng = Prefs.get(c, "lng").toDoubleOrNull()
        if (lat != null && lng != null) return lat to lng
        val city = Prefs.city(c)
        if (city.isBlank()) return null
        if (Prefs.get(c, "city_geo_name") == city) {
            val a = Prefs.get(c, "city_lat").toDoubleOrNull()
            val b = Prefs.get(c, "city_lng").toDoubleOrNull()
            if (a != null && b != null) return a to b
        }
        return try {
            val j = JSONObject(get("https://geocoding-api.open-meteo.com/v1/search?count=1&name=" + URLEncoder.encode(city, "UTF-8")))
            val r = j.optJSONArray("results")?.optJSONObject(0) ?: return null
            val a = r.getDouble("latitude")
            val b = r.getDouble("longitude")
            Prefs.put(c, "city_geo_name", city)
            Prefs.put(c, "city_lat", a.toString())
            Prefs.put(c, "city_lng", b.toString())
            a to b
        } catch (e: Exception) {
            null
        }
    }

    // ------------------------------------------------------------ weather
    private fun fetchWeather(c: Context, ll: Pair<Double, Double>) {
        val url = "https://api.open-meteo.com/v1/forecast?latitude=${ll.first}&longitude=${ll.second}" +
            "&current=temperature_2m,weather_code&daily=weather_code,temperature_2m_max,temperature_2m_min," +
            "precipitation_probability_max&timezone=auto&forecast_days=2"
        val j = JSONObject(get(url))
        val cur = j.getJSONObject("current")
        val d = j.getJSONObject("daily")
        val out = JSONObject()
            .put("temp", cur.getDouble("temperature_2m").toInt())
            .put("code", cur.getInt("weather_code"))
            .put("max", d.getJSONArray("temperature_2m_max").getDouble(0).toInt())
            .put("min", d.getJSONArray("temperature_2m_min").getDouble(0).toInt())
            .put("rain", d.getJSONArray("precipitation_probability_max").optInt(0, 0))
            .put("t_code", d.getJSONArray("weather_code").optInt(1, 0))
            .put("t_max", d.getJSONArray("temperature_2m_max").optDouble(1, 0.0).toInt())
            .put("t_min", d.getJSONArray("temperature_2m_min").optDouble(1, 0.0).toInt())
            .put("t_rain", d.getJSONArray("precipitation_probability_max").optInt(1, 0))
        Prefs.put(c, "weather", out.toString())
        stamp(c, "weather")
    }

    fun weather(c: Context): Weather? = try {
        val j = JSONObject(Prefs.get(c, "weather", ""))
        Weather(
            j.getInt("temp"), desc(j.getInt("code")), j.getInt("max"), j.getInt("min"), j.optInt("rain"),
            desc(j.optInt("t_code")), j.optInt("t_max"), j.optInt("t_min"), j.optInt("t_rain")
        )
    } catch (e: Exception) {
        null
    }

    fun desc(code: Int): String = when (code) {
        0 -> "Clear"
        1, 2 -> "Partly cloudy"
        3 -> "Cloudy"
        45, 48 -> "Fog"
        in 51..57 -> "Drizzle"
        in 61..67 -> "Rain"
        in 71..77 -> "Snow"
        in 80..82 -> "Showers"
        in 95..99 -> "Thunderstorm"
        else -> "Mixed"
    }

    // ------------------------------------------------------------ namaz
    private fun fetchPrayers(c: Context, ll: Pair<Double, Double>) {
        val url = "https://api.aladhan.com/v1/timings/${today()}?latitude=${ll.first}&longitude=${ll.second}&method=1&school=1"
        val t = JSONObject(get(url)).getJSONObject("data").getJSONObject("timings")
        val out = JSONObject()
        PRAYERS.forEach { out.put(it, t.optString(it).take(5)) }
        out.put("Sunrise", t.optString("Sunrise").take(5))
        Prefs.put(c, "prayers", out.toString())
        Prefs.put(c, "prayer_date", today())
    }

    /** Today's 5 prayers (from cache). */
    fun prayers(c: Context): List<Prayer> {
        val j = try { JSONObject(Prefs.get(c, "prayers", "")) } catch (e: Exception) { return emptyList() }
        return PRAYERS.mapNotNull { name ->
            val hm = j.optString(name)
            val parts = hm.split(":")
            if (parts.size != 2) return@mapNotNull null
            val cal = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, parts[0].toIntOrNull() ?: return@mapNotNull null)
                set(Calendar.MINUTE, parts[1].toIntOrNull() ?: return@mapNotNull null)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            Prayer(name, hm, cal.timeInMillis)
        }
    }

    fun nextPrayer(c: Context): Prayer? {
        val now = System.currentTimeMillis()
        val list = prayers(c)
        list.firstOrNull { it.atMillis > now }?.let { return it }
        // after Isha: tomorrow's Fajr (about the same time)
        return list.firstOrNull()?.let { it.copy(atMillis = it.atMillis + 24 * 60 * 60 * 1000L) }
    }

    fun fmt12(hhmm: String): String {
        val p = hhmm.split(":")
        val h = p.getOrNull(0)?.toIntOrNull() ?: return hhmm
        val m = p.getOrNull(1) ?: "00"
        val h12 = if (h % 12 == 0) 12 else h % 12
        return "$h12:$m ${if (h < 12) "AM" else "PM"}"
    }

    // ------------------------------------------------------------ dollar
    private fun fetchUsd(c: Context) {
        val j = JSONObject(get("https://open.er-api.com/v6/latest/USD"))
        val pkr = j.getJSONObject("rates").getDouble("PKR")
        Prefs.put(c, "usd_pkr", "%.2f".format(Locale.US, pkr))
        stamp(c, "usd")
    }

    fun usd(c: Context): String = Prefs.get(c, "usd_pkr", "")

    // ------------------------------------------------------------ news
    private fun rssTitles(url: String, max: Int): List<String> = try {
        val xml = get(url, 7000)
        Regex("<item>.*?<title>(?:<!\\[CDATA\\[)?(.*?)(?:]]>)?</title>", RegexOption.DOT_MATCHES_ALL)
            .findAll(xml).map { it.groupValues[1].trim() }
            .filter { it.isNotBlank() }
            .map { it.replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'").replace("&apos;", "'") }
            .take(max).toList()
    } catch (e: Exception) {
        emptyList()
    }

    /** Headlines, refreshed at most once an hour. Called only when you ask for news. */
    fun news(c: Context): List<String> {
        if (stale(c, "news", 60 * 60 * 1000L)) {
            val list = rssTitles("https://www.dawn.com/feeds/home", 7) + rssTitles("https://feeds.bbci.co.uk/urdu/rss.xml", 5)
            if (list.isNotEmpty()) {
                Prefs.put(c, "news", list.joinToString("\n"))
                stamp(c, "news")
            }
        }
        return Prefs.get(c, "news", "").split("\n").filter { it.isNotBlank() }
    }

    // ------------------------------------------------------------ for the AI
    private val newsWords = Regex("\\b(news|khabar|khabrein|khabren|headline|headlines|akhbar|taza)\\b")

    /** Live facts added to the AI's instructions so it can answer weather / namaz / dollar / news questions. */
    fun contextFor(c: Context, userText: String): String {
        val sb = StringBuilder()
        weather(c)?.let { w ->
            sb.append("Weather now: ${w.temp}°C, ${w.desc}. Today max ${w.max}°C min ${w.min}°C, rain chance ${w.rain}%. ")
            sb.append("Tomorrow: ${w.tmrDesc}, max ${w.tmrMax}°C min ${w.tmrMin}°C, rain chance ${w.tmrRain}%.\n")
        }
        val pr = prayers(c)
        if (pr.isNotEmpty()) {
            sb.append("Today's namaz times (Hanafi): " + pr.joinToString(", ") { "${it.name} ${fmt12(it.hhmm)}" } + ".\n")
            nextPrayer(c)?.let { sb.append("Next namaz: ${it.name} at ${fmt12(it.hhmm)}.\n") }
        }
        val u = usd(c)
        if (u.isNotBlank()) sb.append("Dollar rate: 1 USD = Rs $u (open market estimate).\n")
        if (newsWords.containsMatchIn(userText.lowercase())) {
            val n = news(c)
            if (n.isNotEmpty()) sb.append("Latest headlines (Dawn / BBC Urdu):\n" + n.joinToString("\n") { "- $it" } + "\n")
        }
        return sb.toString()
    }
}
