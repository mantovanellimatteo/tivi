package com.iptvapp.tv.data.weather

import com.iptvapp.tv.data.settings.WeatherPlace
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import com.iptvapp.tv.i18n.tr
import com.iptvapp.tv.i18n.Lang

data class DayForecast(val date: String, val code: Int, val min: Int, val max: Int)
data class Forecast(val temp: Int, val code: Int, val isDay: Boolean, val days: List<DayForecast>, val fetchedAt: Long)

/**
 * Meteo da Open-Meteo (gratuito, senza chiave). Si inviano solo le coordinate della località
 * scelta nelle impostazioni.
 */
class WeatherClient(private val http: OkHttpClient) {
    private val json = Json { ignoreUnknownKeys = true }
    private var cache: Pair<WeatherPlace, Forecast>? = null

    /** Località che corrispondono al nome (nella lingua dell'app), le più rilevanti prima. */
    suspend fun search(name: String): List<WeatherPlace> = withContext(Dispatchers.IO) {
        val url = "https://geocoding-api.open-meteo.com/v1/search".toHttpUrl().newBuilder()
            .addQueryParameter("name", name.trim()).addQueryParameter("count", "5")
            .addQueryParameter("language", Lang.code).addQueryParameter("format", "json").build()
        val o = get(url.toString())
        (o["results"] as? JsonArray).orEmpty().mapNotNull { r ->
            val m = r.jsonObject
            val lat = m["latitude"]?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
            val lon = m["longitude"]?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
            val parts = listOf("name", "admin1", "country").mapNotNull { m[it]?.jsonPrimitive?.content?.takeIf(String::isNotBlank) }.distinct()
            WeatherPlace(parts.joinToString(", "), lat, lon)
        }
    }

    /** Previsioni (tenute 30 minuti in memoria). */
    suspend fun forecast(place: WeatherPlace): Forecast = cache?.takeIf { it.first == place && System.currentTimeMillis() - it.second.fetchedAt < 30 * 60_000 }?.second
        ?: withContext(Dispatchers.IO) {
            val url = "https://api.open-meteo.com/v1/forecast".toHttpUrl().newBuilder()
                .addQueryParameter("latitude", place.lat.toString()).addQueryParameter("longitude", place.lon.toString())
                .addQueryParameter("current", "temperature_2m,weather_code,is_day")
                .addQueryParameter("daily", "weather_code,temperature_2m_max,temperature_2m_min")
                .addQueryParameter("timezone", "auto").addQueryParameter("forecast_days", "4").build()
            val o = get(url.toString())
            val cur = o["current"]!!.jsonObject
            val d = o["daily"]!!.jsonObject
            fun arr(k: String) = d[k]!!.jsonArray.map { it.jsonPrimitive }
            val dates = arr("time").map { it.content }
            val codes = arr("weather_code").map { it.intOrNull ?: 0 }
            val max = arr("temperature_2m_max").map { it.doubleOrNull ?: 0.0 }
            val min = arr("temperature_2m_min").map { it.doubleOrNull ?: 0.0 }
            Forecast(
                temp = Math.round(cur["temperature_2m"]!!.jsonPrimitive.doubleOrNull ?: 0.0).toInt(),
                code = cur["weather_code"]?.jsonPrimitive?.intOrNull ?: 0,
                isDay = cur["is_day"]?.jsonPrimitive?.intOrNull != 0,
                days = dates.indices.map { DayForecast(dates[it], codes[it], Math.round(min[it]).toInt(), Math.round(max[it]).toInt()) },
                fetchedAt = System.currentTimeMillis(),
            ).also { cache = place to it }
        }

    private fun get(url: String): JsonObject =
        http.newCall(Request.Builder().url(url).build()).execute().use { r ->
            check(r.isSuccessful) { "HTTP ${r.code}" }
            json.parseToJsonElement(r.body!!.string()).jsonObject
        }

    companion object {
        /** Descrizione in italiano del codice WMO. */
        fun describe(code: Int): String = when (code) {
            0 -> tr("Sereno")
            1 -> tr("Poco nuvoloso")
            2 -> tr("Parzialmente nuvoloso")
            3 -> tr("Coperto")
            45, 48 -> tr("Nebbia")
            51, 53, 55, 56, 57 -> tr("Pioviggine")
            61, 63, 66 -> tr("Pioggia")
            65, 67 -> tr("Pioggia forte")
            71, 73, 75, 77 -> tr("Neve")
            80, 81, 82 -> tr("Rovesci")
            85, 86 -> tr("Rovesci di neve")
            95, 96, 99 -> tr("Temporale")
            else -> ""
        }
    }
}
