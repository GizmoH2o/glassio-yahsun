package com.glasslauncher.tv.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.net.URLEncoder
import kotlin.math.roundToInt

/** What the top bar shows: current conditions for the chosen city (Open-Meteo, no key needed). */
data class WeatherNow(
    val city: String, val tempC: Double, val code: Int, val day: Boolean,
    val hiC: Double = Double.NaN, val loC: Double = Double.NaN, val feelsC: Double = Double.NaN,
    val humidity: Int = -1, val windKmh: Double = Double.NaN,
) {
    /** sun | moon | partly | cloud | fog | drizzle | rain | snow | storm */
    val icon: String get() = when (code) {
        0, 1 -> if (day) "sun" else "moon"
        2 -> "partly"
        3 -> "cloud"
        45, 48 -> "fog"
        51, 53, 55, 56, 57 -> "drizzle"
        61, 63, 65, 66, 67, 80, 81, 82 -> "rain"
        71, 73, 75, 77, 85, 86 -> "snow"
        95, 96, 99 -> "storm"
        else -> "cloud"
    }
    val condition: String get() = when (code) {
        0 -> "Clear"
        1 -> "Mostly Clear"
        2 -> "Partly Cloudy"
        3 -> "Broken Clouds"
        45, 48 -> "Fog"
        51, 53, 55 -> "Drizzle"
        56, 57 -> "Freezing Drizzle"
        61 -> "Light Rain"
        63 -> "Rain"
        65 -> "Heavy Rain"
        66, 67 -> "Freezing Rain"
        71, 73, 75, 77 -> "Snow"
        80, 81, 82 -> "Showers"
        85, 86 -> "Snow Showers"
        95 -> "Thunderstorm"
        96, 99 -> "Hail Storm"
        else -> ""
    }
    fun temp(fahrenheit: Boolean) = (if (fahrenheit) tempC * 9 / 5 + 32 else tempC).roundToInt().toString() + "°"
}

/** One day of the forecast (Home's widgets row): its date (yyyy-mm-dd), weather code, high and low. */
data class WeatherDay(val date: String, val code: Int, val hiC: Double, val loC: Double, /** Chance of rain, %; -1 unknown. */ val rain: Int = -1) {
    val icon: String get() = WeatherNow("", 0.0, code, true).icon
    val condition: String get() = WeatherNow("", 0.0, code, true).condition
}

class Weather(private val settings: Settings, private val http: Http, private val scope: CoroutineScope) {
    val now = MutableStateFlow<WeatherNow?>(null)
    /** Today and the next four days. */
    val days = MutableStateFlow<List<WeatherDay>>(emptyList())
    private var place: Triple<String, Double, Double>? = null
    /** Where the weather's city is (latitude, longitude), once found: Light and dark by the sun uses it. */
    @Volatile var coords: Pair<Double, Double>? = null

    @Volatile private var kick = 0L
    private fun wanted() = settings.weatherMode != "off" || (settings.menuMode != "off" && settings.menuWeather) || (settings.widgetsRow && (settings.widgetWeather || settings.widgetPrayer))

    fun start() {
        scope.launch(Dispatchers.IO) {
            var fails = 0
            while (true) {
                val from = System.currentTimeMillis()
                val ok = !wanted() || runCatching { refresh() }.onFailure { Glog.w("Weather", it) }.getOrDefault(false)
                fails = if (ok) 0 else fails + 1
                // Asked again soon after a failure, and at once when the network is back: a TV that started before its
                // network was up showed no weather for a quarter of an hour.
                val wait = retryMs(fails)
                while (System.currentTimeMillis() - from < wait && kick <= from) delay(1000)
            }
        }
    }

    /** The network is back: read now. */
    fun wake() { kick = System.currentTimeMillis() }

    companion object {
        /** "Montego Bay. Jamaica" → Montego Bay, Jamaica. ("St. Louis" stays whole: a full stop after a short form is no divider.) */
        internal fun townAndPlace(city: String): List<String> = city.split(Regex(",|(?<!\\bSt|\\bSte|\\bMt|\\bFt)\\.\\s")).map { it.trim(' ', '.') }.filter { it.isNotEmpty() }

        /** The first of the search's towns that lies in every one of [rest] (its country, its code, or its region). */
        internal fun inPlace(towns: org.json.JSONArray?, rest: List<String>): org.json.JSONObject? =
            (0 until (towns?.length() ?: 0)).mapNotNull { towns!!.optJSONObject(it) }.firstOrNull { t ->
                rest.all { w -> listOf("country", "country_code", "admin1", "admin2").any { k -> t.optString(k).equals(w, true) } }
            }

        /** How long until the weather is read again after [fails] failures in a row: 15 s, doubling, a quarter of an hour at most. */
        internal fun retryMs(fails: Int): Long = if (fails <= 0) 15 * 60_000L else (15_000L shl (fails - 1).coerceAtMost(6)).coerceAtMost(15 * 60_000L)
    }

    /** The place the city name resolved to, shown in Settings ("Dhī Qār, Iraq"). */
    val found = MutableStateFlow("")

    private val month = 30L * 24 * 3600_000

    /**
     * Finds the city. Open-Meteo first; then OpenStreetMap (understands Arabic names); then, for names typed
     * as one word ("dhiqar"), the same word split in two ("dhi qar").
     */
    private fun locate(city: String): Pair<Double, Double>? {
        fun meteo(q: String) = runCatching {
            http.json("https://geocoding-api.open-meteo.com/v1/search?count=1&name=" + URLEncoder.encode(q, "UTF-8"), month)
                .optJSONArray("results")?.optJSONObject(0)?.let { r ->
                    found.value = listOfNotNull(r.optString("name"), r.optString("country").takeIf { it.isNotBlank() }).joinToString(", ")
                    r.getDouble("latitude") to r.getDouble("longitude")
                }
        }.getOrNull()
        fun osm(q: String) = runCatching {
            http.jsonArray("https://nominatim.openstreetmap.org/search?format=json&limit=1&q=" + URLEncoder.encode(q, "UTF-8"), month)
                .optJSONObject(0)?.let { r ->
                    found.value = r.optString("display_name").split(",").let { (it.firstOrNull().orEmpty() + ", " + it.lastOrNull().orEmpty().trim()) }
                    r.getString("lat").toDouble() to r.getString("lon").toDouble()
                }
        }.getOrNull()
        // "Montego Bay, Jamaica" (or with a full stop): that search knows the town's name alone, so it's picked by the rest.
        fun meteoIn(town: String, rest: List<String>) = runCatching {
            val a = http.json("https://geocoding-api.open-meteo.com/v1/search?count=20&name=" + URLEncoder.encode(town, "UTF-8"), month).optJSONArray("results")
            inPlace(a, rest)?.let { r ->
                found.value = listOfNotNull(r.optString("name"), r.optString("country").takeIf { it.isNotBlank() }).joinToString(", ")
                r.getDouble("latitude") to r.getDouble("longitude")
            }
        }.getOrNull()
        meteo(city)?.let { return it }
        val parts = townAndPlace(city)
        if (parts.size > 1) meteoIn(parts[0], parts.drop(1))?.let { return it }
        osm(city)?.let { return it }
        val w = city.trim()
        if (' ' !in w && w.length in 5..12) for (i in 2..w.length - 2) meteo(w.substring(0, i) + " " + w.substring(i))?.let { return it }
        return null
    }

    /** Called when the city changes in Settings. */
    fun reload() { place = null; scope.launch(Dispatchers.IO) { runCatching { refresh() } } }

    /** False: it couldn't be read. (A city nobody knows is an answer.) */
    private fun refresh(): Boolean {
        val city = settings.weatherCity.ifBlank { "Baghdad" }
        val p = place?.takeIf { it.first == city } ?: run {
            val ll = locate(city) ?: run { found.value = "City not found"; return false }
            Triple(city, ll.first, ll.second).also { place = it }
        }
        coords = p.second to p.third
        val j = http.json(
            "https://api.open-meteo.com/v1/forecast?latitude=${p.second}&longitude=${p.third}&current=temperature_2m,weather_code,is_day,apparent_temperature,relative_humidity_2m,wind_speed_10m&daily=weather_code,precipitation_probability_max,temperature_2m_max,temperature_2m_min&forecast_days=5&timezone=auto",
            10 * 60_000L,
        )
        val c = j.optJSONObject("current") ?: return false
        val d = j.optJSONObject("daily")
        days.value = d?.optJSONArray("time")?.let { t ->
            (0 until t.length()).map { i ->
                WeatherDay(t.optString(i), d.optJSONArray("weather_code")?.optInt(i) ?: 3,
                    d.optJSONArray("temperature_2m_max")?.optDouble(i) ?: Double.NaN, d.optJSONArray("temperature_2m_min")?.optDouble(i) ?: Double.NaN,
                    d.optJSONArray("precipitation_probability_max")?.optInt(i, -1) ?: -1)
            }
        }.orEmpty()
        now.value = WeatherNow(
            found.value.substringBefore(",").ifBlank { city }, c.optDouble("temperature_2m"), c.optInt("weather_code"), c.optInt("is_day", 1) == 1,
            d?.optJSONArray("temperature_2m_max")?.optDouble(0) ?: Double.NaN, d?.optJSONArray("temperature_2m_min")?.optDouble(0) ?: Double.NaN,
            c.optDouble("apparent_temperature"), c.optInt("relative_humidity_2m", -1), c.optDouble("wind_speed_10m"),
        )
        return true
    }
}
