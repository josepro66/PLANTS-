package com.relojv45.app.service

import com.relojv45.app.data.Prefs
import com.relojv45.app.watch.WatchManager
import com.veepoo.protocol.model.datas.TimeData
import com.veepoo.protocol.model.datas.weather.WeatherData
import com.veepoo.protocol.model.datas.weather.WeatherEvery3Hour
import com.veepoo.protocol.model.datas.weather.WeatherEveryDay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.math.roundToInt

data class City(val name: String, val detail: String, val lat: Double, val lon: Double)

/** Pronostico de Open-Meteo (gratis, sin cuenta) enviado al reloj. */
object Weather {

    private suspend fun get(url: String): JSONObject = withContext(Dispatchers.IO) {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000
        c.readTimeout = 15_000
        c.setRequestProperty("User-Agent", "RelojV45-Android")
        try {
            if (c.responseCode != 200) error("HTTP ${c.responseCode}")
            JSONObject(c.inputStream.bufferedReader().readText())
        } finally {
            c.disconnect()
        }
    }

    suspend fun searchCity(name: String): List<City> {
        val q = URLEncoder.encode(name.trim(), "UTF-8")
        val json = get("https://geocoding-api.open-meteo.com/v1/search?name=$q&count=6&language=es&format=json")
        val arr = json.optJSONArray("results") ?: return emptyList()
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            City(
                name = o.optString("name"),
                detail = listOf(o.optString("admin1"), o.optString("country")).filter { it.isNotBlank() }.joinToString(", "),
                lat = o.optDouble("latitude"),
                lon = o.optDouble("longitude"),
            )
        }
    }

    /** Codigo WMO de Open-Meteo -> codigo de estado del reloj Veepoo. */
    fun wmoToVeepoo(code: Int): Int = when (code) {
        0 -> 2                 // despejado
        1 -> 8                 // mayormente despejado
        2 -> 110               // parcialmente nublado
        3, 45, 48 -> 14        // cubierto / niebla
        51, 53, 56, 61 -> 36   // lluvia debil / llovizna
        55, 57, 63, 66 -> 44   // lluvia moderada
        65, 67 -> 52           // lluvia fuerte
        80 -> 18               // chubascos
        81 -> 20
        82 -> 62               // aguacero
        71, 77, 85 -> 76       // nieve debil
        73 -> 82
        75, 86 -> 90           // nieve fuerte
        95 -> 22               // tormenta
        96, 99 -> 28           // granizo
        else -> 110
    }

    private fun beaufort(kmh: Double): String {
        val limits = doubleArrayOf(1.0, 6.0, 12.0, 20.0, 29.0, 39.0, 50.0, 62.0, 75.0, 89.0, 103.0, 118.0)
        val level = limits.indexOfFirst { kmh < it }.let { if (it < 0) 12 else it }
        return level.toString()
    }

    private fun f(c: Double) = (c * 9 / 5 + 32).roundToInt()

    private fun timeData(iso: String): TimeData {
        // "2026-12-05T15:00" o "2026-12-05"
        val d = iso.substring(0, 10).split("-").map { it.toInt() }
        val h = if (iso.length >= 13) iso.substring(11, 13).toInt() else 0
        return TimeData(d[0], d[1], d[2], h, 0, 0)
    }

    suspend fun fetch(lat: Double, lon: Double, city: String): WeatherData {
        val url = "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
            "&hourly=temperature_2m,weather_code,uv_index,wind_speed_10m,visibility" +
            "&daily=weather_code,temperature_2m_max,temperature_2m_min,uv_index_max,wind_speed_10m_max" +
            "&timezone=auto&forecast_days=7"
        val json = get(url)

        val h = json.getJSONObject("hourly")
        val hTime = h.getJSONArray("time")
        val hTemp = h.getJSONArray("temperature_2m")
        val hCode = h.getJSONArray("weather_code")
        val hUv = h.getJSONArray("uv_index")
        val hWind = h.getJSONArray("wind_speed_10m")
        val hVis = h.getJSONArray("visibility")
        val nowIso = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH", java.util.Locale.US).format(java.util.Date())
        val start = (0 until hTime.length()).firstOrNull { hTime.getString(it).startsWith(nowIso) } ?: 0
        val every3 = (start until hTime.length() step 3).take(16).map { i ->
            val c = hTemp.optDouble(i, 0.0)
            WeatherEvery3Hour(
                timeData(hTime.getString(i)), f(c), c.roundToInt(),
                hUv.optDouble(i, 0.0).roundToInt(), wmoToVeepoo(hCode.optInt(i, 3)),
                beaufort(hWind.optDouble(i, 0.0)), hVis.optDouble(i, 10_000.0) / 1000.0,
            )
        }

        val d = json.getJSONObject("daily")
        val dTime = d.getJSONArray("time")
        val days = (0 until dTime.length()).map { i ->
            val max = d.getJSONArray("temperature_2m_max").optDouble(i, 0.0)
            val min = d.getJSONArray("temperature_2m_min").optDouble(i, 0.0)
            val code = wmoToVeepoo(d.getJSONArray("weather_code").optInt(i, 3))
            WeatherEveryDay(
                timeData(dTime.getString(i)), f(max), f(min), max.roundToInt(), min.roundToInt(),
                d.getJSONArray("uv_index_max").optDouble(i, 0.0).roundToInt(), code, code,
                beaufort(d.getJSONArray("wind_speed_10m_max").optDouble(i, 0.0)), 10.0,
            )
        }

        val now = java.util.Calendar.getInstance()
        val nowTd = TimeData(
            now.get(java.util.Calendar.YEAR), now.get(java.util.Calendar.MONTH) + 1, now.get(java.util.Calendar.DAY_OF_MONTH),
            now.get(java.util.Calendar.HOUR_OF_DAY), now.get(java.util.Calendar.MINUTE), now.get(java.util.Calendar.SECOND),
        )
        val crc = (city.hashCode() xor json.toString().hashCode()) and 0xFFFF
        return WeatherData(crc, city.take(20), 0, nowTd, every3, days)
    }

    /** Descarga y envia el clima si toca (cada 2 h) o si [force]. */
    suspend fun update(force: Boolean = false): Boolean {
        if (!Prefs.weatherEnabled || Prefs.weatherCity.isBlank()) return false
        if (!force && System.currentTimeMillis() - Prefs.weatherLastSent < 2 * 3_600_000L) return false
        if (!WatchManager.isConnected) return false
        val data = runCatching { fetch(Prefs.weatherLat, Prefs.weatherLon, Prefs.weatherCity) }
            .onFailure { WatchManager.log("No se pudo descargar el clima: ${it.message}") }
            .getOrNull() ?: return false
        val ok = WatchManager.sendWeather(data)
        if (ok) Prefs.weatherLastSent = System.currentTimeMillis()
        return ok
    }
}
