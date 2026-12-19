package ge.natik.carhome

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Погода с Open-Meteo: бесплатно, без ключа. */
object Weather {

    data class Result(val temp: Double, val code: Int, val wind: Double, val max: Double, val min: Double)

    fun fetch(lat: Double, lon: Double): Result {
        val url = "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
            "&current=temperature_2m,weather_code,wind_speed_10m" +
            "&daily=temperature_2m_max,temperature_2m_min&timezone=auto&forecast_days=1"
        val j = JSONObject(get(url))
        val c = j.getJSONObject("current")
        val d = j.getJSONObject("daily")
        return Result(
            temp = c.getDouble("temperature_2m"),
            code = c.getInt("weather_code"),
            wind = c.getDouble("wind_speed_10m"),
            max = d.getJSONArray("temperature_2m_max").getDouble(0),
            min = d.getJSONArray("temperature_2m_min").getDouble(0),
        )
    }

    /** Название города -> (имя, широта, долгота). */
    fun geocode(name: String): Triple<String, Double, Double>? {
        val url = "https://geocoding-api.open-meteo.com/v1/search?count=1&language=ru&name=" +
            URLEncoder.encode(name, "UTF-8")
        val arr = JSONObject(get(url)).optJSONArray("results") ?: return null
        if (arr.length() == 0) return null
        val o = arr.getJSONObject(0)
        return Triple(o.getString("name"), o.getDouble("latitude"), o.getDouble("longitude"))
    }

    fun describe(code: Int): Pair<String, String> = when (code) {
        0 -> "☀️" to "Ясно"
        1 -> "🌤" to "Почти ясно"
        2 -> "⛅" to "Переменная облачность"
        3 -> "☁️" to "Пасмурно"
        45, 48 -> "🌫" to "Туман"
        in 51..57 -> "🌦" to "Морось"
        in 61..67 -> "🌧" to "Дождь"
        in 71..77 -> "🌨" to "Снег"
        in 80..82 -> "🌧" to "Ливень"
        85, 86 -> "🌨" to "Снегопад"
        in 95..99 -> "⛈" to "Гроза"
        else -> "🌡" to "—"
    }

    private fun get(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 10_000
        c.readTimeout = 10_000
        try {
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }
}
