package com.trevisolli.agendawidget.data

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.coroutines.resume
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.math.abs

/** Tempo agora e nas próximas horas (Open-Meteo: grátis, sem chave). */
object WeatherSource {

    enum class Mood { CLEAR, HOT, CLOUDY, FOG, RAIN, STORM }

    data class Hour(
        val time: LocalDateTime,
        val rainProb: Int,
        val code: Int,
        val temp: Double,
        val apparentTemp: Double = Double.NaN,
        val uvIndex: Double = Double.NaN,
    )

    data class Weather(
        val code: Int,
        val temp: Double,
        val isDay: Boolean,
        val hours: List<Hour>,
        val fetchedAt: Long,
        val apparentTemp: Double = Double.NaN,
        val humidity: Int = -1,
        val windKmh: Double = Double.NaN,
        val uvMax: Double = Double.NaN,
        val sunrise: String? = null,
        val sunset: String? = null,
    ) {
        val mood: Mood
            get() = when (code) {
                in 95..99 -> Mood.STORM
                in 51..67, in 80..82 -> Mood.RAIN
                45, 48 -> Mood.FOG
                in 2..3 -> Mood.CLOUDY
                else -> if (temp.isFinite() && temp >= 30.0) Mood.HOT else Mood.CLEAR
            }

        val conditionLabel: String
            get() = when (mood) {
                Mood.STORM -> "Tempestade"
                Mood.RAIN -> "Chuva"
                Mood.FOG -> "Neblina"
                Mood.CLOUDY -> "Nublado"
                Mood.HOT -> "Calor"
                Mood.CLEAR -> "Céu limpo"
            }

        val label: String
            get() = if (temp.isFinite()) "$conditionLabel · ${temp.toInt()}°C" else conditionLabel
    }

    private fun cache(context: Context) = File(context.filesDir, "weather.json")

    /** Procura a cidade e guarda a coordenada. Retorna o nome encontrado, ou null. */
    fun setCity(context: Context, name: String): String? {
        val s = Settings(context)
        s.useLocation = false
        if (name.isBlank()) {
            s.city = ""
            cache(context).delete()
            return null
        }
        val url = "https://geocoding-api.open-meteo.com/v1/search?count=1&language=pt&name=" + URLEncoder.encode(name, "UTF-8")
        val r = Http.getPublic(url).optJSONArray("results")?.optJSONObject(0) ?: return null
        val found = listOf(r.optString("name"), r.optString("admin1")).filter { it.isNotBlank() }.joinToString(", ")
        s.city = found
        s.cityLat = r.getDouble("latitude")
        s.cityLon = r.getDouble("longitude")
        cache(context).delete()
        return found
    }

    fun hasLocationPermission(context: Context) =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** Última posição aproximada conhecida (rede/Wi-Fi), sem ligar o GPS. */
    @SuppressLint("MissingPermission")
    private fun lastLocation(context: Context): Location? {
        if (!hasLocationPermission(context)) return null
        val lm = context.getSystemService(LocationManager::class.java) ?: return null
        return listOf(LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER, LocationManager.GPS_PROVIDER)
            .mapNotNull { p -> runCatching { lm.getLastKnownLocation(p) }.getOrNull() }
            .maxByOrNull { it.time }
    }

    /** Pede uma posição nova (Android 11+) ou usa a última conhecida. */
    @SuppressLint("MissingPermission")
    suspend fun currentLocation(context: Context): Location? {
        if (!hasLocationPermission(context)) return null
        val lm = context.getSystemService(LocationManager::class.java) ?: return null
        if (Build.VERSION.SDK_INT >= 30) {
            val providers = buildList {
                if (Build.VERSION.SDK_INT >= 31) add(LocationManager.FUSED_PROVIDER)
                add(LocationManager.NETWORK_PROVIDER)
            }
            val provider = providers.firstOrNull { p ->
                runCatching { lm.allProviders.contains(p) && lm.isProviderEnabled(p) }.getOrDefault(false)
            }
            if (provider != null) {
                val fresh = withTimeoutOrNull(10_000) {
                    suspendCancellableCoroutine<Location?> { cont ->
                        val signal = CancellationSignal()
                        cont.invokeOnCancellation { signal.cancel() }
                        val ok = runCatching {
                            lm.getCurrentLocation(provider, signal, context.applicationContext.mainExecutor) {
                                if (cont.isActive) cont.resume(it)
                            }
                        }.isSuccess
                        if (!ok && cont.isActive) cont.resume(null)
                    }
                }
                if (fresh != null) return fresh
            }
        }
        return lastLocation(context)
    }

    /** Usa a localização do aparelho. Retorna o nome do lugar, ou null se não conseguiu. */
    @Suppress("DEPRECATION")
    suspend fun useDeviceLocation(context: Context): String? {
        val loc = currentLocation(context) ?: return null
        val s = Settings(context)
        s.cityLat = loc.latitude
        s.cityLon = loc.longitude
        s.useLocation = true
        val name = withContext(Dispatchers.IO) {
            runCatching {
                Geocoder(context, Locale("pt", "BR")).getFromLocation(loc.latitude, loc.longitude, 1)?.firstOrNull()
                    ?.let { a -> listOfNotNull(a.locality ?: a.subAdminArea, a.adminArea).joinToString(", ") }
            }.getOrNull()
        }
        s.city = name?.ifBlank { null } ?: "Minha localização"
        cache(context).delete()
        return s.city
    }

    /** Atualiza no máximo a cada 30 min. */
    fun refresh(context: Context): Weather? {
        val s = Settings(context)
        if (s.city.isBlank()) return null
        // No modo localização, acompanha onde o aparelho está (posição aproximada já conhecida).
        if (s.useLocation) {
            lastLocation(context)?.let {
                s.cityLat = it.latitude
                s.cityLon = it.longitude
            }
        }
        load(context)?.let { if (System.currentTimeMillis() - it.fetchedAt < 30 * 60_000L) return it }
        val url = "https://api.open-meteo.com/v1/forecast?latitude=${s.cityLat}&longitude=${s.cityLon}" +
            "&current=temperature_2m,apparent_temperature,relative_humidity_2m,wind_speed_10m,weather_code,is_day" +
            "&hourly=precipitation_probability,weather_code,temperature_2m,apparent_temperature,uv_index" +
            "&daily=sunrise,sunset,uv_index_max&forecast_days=2&timezone=auto"
        val json = Http.getPublic(url)
        json.put("fetchedAt", System.currentTimeMillis())
        AtomicJson.writeText(cache(context), json.toString())
        return parse(json)
    }

    fun load(context: Context): Weather? {
        if (Settings(context).city.isBlank()) return null
        val raw = AtomicJson.readText(cache(context)) ?: return null
        return runCatching { parse(JSONObject(raw)) }.getOrNull()
    }

    internal fun parse(json: JSONObject): Weather {
        val cur = json.getJSONObject("current")
        val h = json.getJSONObject("hourly")
        val times = h.getJSONArray("time")
        val probs = h.optJSONArray("precipitation_probability") ?: JSONArray()
        val codes = h.optJSONArray("weather_code") ?: JSONArray()
        val temps = h.optJSONArray("temperature_2m") ?: JSONArray()
        val apparents = h.optJSONArray("apparent_temperature")
        val uvs = h.optJSONArray("uv_index")
        val hours = List(times.length()) { i ->
            Hour(
                time = LocalDateTime.parse(times.getString(i)),
                rainProb = probs.optInt(i),
                code = codes.optInt(i),
                temp = temps.optDouble(i, Double.NaN),
                apparentTemp = apparents?.optDouble(i, Double.NaN) ?: Double.NaN,
                uvIndex = uvs?.optDouble(i, Double.NaN) ?: Double.NaN,
            )
        }
        val daily = json.optJSONObject("daily")
        val sunrise = daily?.optJSONArray("sunrise")?.optString(0)?.substringAfter('T', "")?.take(5)?.ifBlank { null }
        val sunset = daily?.optJSONArray("sunset")?.optString(0)?.substringAfter('T', "")?.take(5)?.ifBlank { null }
        val uvMax = daily?.optJSONArray("uv_index_max")?.optDouble(0, Double.NaN) ?: Double.NaN
        val humidity = if (cur.has("relative_humidity_2m") && !cur.isNull("relative_humidity_2m")) {
            cur.optInt("relative_humidity_2m", -1)
        } else -1
        return Weather(
            code = cur.optInt("weather_code"),
            temp = cur.optDouble("temperature_2m", Double.NaN),
            isDay = cur.optInt("is_day", 1) == 1,
            hours = hours,
            fetchedAt = json.optLong("fetchedAt"),
            apparentTemp = cur.optDouble("apparent_temperature", Double.NaN),
            humidity = humidity,
            windKmh = cur.optDouble("wind_speed_10m", Double.NaN),
            uvMax = uvMax,
            sunrise = sunrise,
            sunset = sunset,
        )
    }

    /** Uma linha rica com o tempo atual e das próximas horas, para a IA. */
    fun forecastLine(w: Weather, now: LocalDateTime = LocalDateTime.now()): String {
        val today = now.toLocalDate()
        val next = w.hours.filter { it.time.isAfter(now.minusHours(1)) && it.time.isBefore(now.plusHours(14)) }
        val rainy = next.filter { it.rainProb >= 50 }.joinToString(", ") { "${it.time.hour}h ${it.rainProb}%" }
        val extras = mutableListOf<String>()
        if (w.apparentTemp.isFinite() && w.temp.isFinite() && abs(w.apparentTemp - w.temp) >= 2.0) {
            extras += "sensação ${w.apparentTemp.toInt()}°C"
        }
        if (w.humidity in 0..100 && (w.humidity <= 30 || w.humidity >= 80)) {
            extras += "umidade ${w.humidity}%"
        }
        if (w.windKmh.isFinite() && w.windKmh >= 30.0) {
            extras += "vento ${w.windKmh.toInt()} km/h"
        }
        val todayTemps = w.hours.filter { it.time.toLocalDate() == today && it.temp.isFinite() }
        val rangeText = if (todayTemps.isNotEmpty()) {
            val lo = todayTemps.minOf { it.temp }.toInt()
            val hi = todayTemps.maxOf { it.temp }.toInt()
            " Hoje: ${lo}°C a ${hi}°C" + (w.sunset?.let { " · pôr do sol $it" } ?: "") + "."
        } else ""
        val extraText = if (extras.isNotEmpty()) " (${extras.joinToString(", ")})" else ""
        return "Tempo agora: ${w.label}$extraText.$rangeText " +
            (if (rainy.isNotEmpty()) "Chance de chuva: $rainy." else "Sem chuva prevista nas próximas horas.")
    }

    fun dailyForecastLine(w: Weather): String {
        if (System.currentTimeMillis() - w.fetchedAt !in 0..6 * 3_600_000L) return ""
        val today = LocalDate.now()
        return listOf(today, today.plusDays(1)).mapNotNull { date ->
            val hours = w.hours.filter { it.time.toLocalDate() == date && it.temp.isFinite() }
            if (hours.isEmpty()) null
            else "Previsão disponível para $date: de ${hours.minOf { it.temp }.toInt()} °C a ${hours.maxOf { it.temp }.toInt()} °C."
        }.joinToString(" ")
    }

    /** Insights práticos do tempo para o dia a dia (chuva em compromisso, janela seca, virada de temperatura, calor/UV, frio). */
    fun insights(
        w: Weather,
        items: List<AgendaItem>,
        now: LocalDateTime = LocalDateTime.now(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<String> {
        val today = now.toLocalDate()
        val out = mutableListOf<String>()
        fun probAt(t: LocalDateTime) =
            w.hours.firstOrNull { it.time.toLocalDate() == t.toLocalDate() && it.time.hour == t.hour }?.rainProb ?: 0

        // 1. Chuva afetando compromisso hoje, ou janela seca antes da chuva chegar.
        val wetEvent = items.filter { !it.dateOnly && it.source == Source.CALENDAR }
            .map { it to LocalDateTime.ofInstant(Instant.ofEpochMilli(it.startMillis), zone) }
            .firstOrNull { (_, t) -> t.isAfter(now) && t.toLocalDate() == today && probAt(t) >= 60 }
        if (wetEvent != null) {
            val (item, t) = wetEvent
            out += "☔ Chuva prevista às ${t.hour}h (${item.title}): leve guarda-chuva."
        } else {
            val upcoming = w.hours.filter { it.time.isAfter(now) && !it.time.isAfter(now.plusHours(10)) }
            val rainSoon = upcoming.firstOrNull { it.rainProb >= 65 }
            if (rainSoon != null) {
                val hoursUntil = java.time.Duration.between(now, rainSoon.time).toHours()
                val dryNow = w.mood !in setOf(Mood.RAIN, Mood.STORM) && probAt(now) < 40 &&
                    upcoming.takeWhile { it.time.isBefore(rainSoon.time) }.all { it.rainProb < 45 }
                if (hoursUntil >= 2 && dryNow) {
                    out += "🌤 Janela seca até ${rainSoon.time.hour}h (chuva ${rainSoon.rainProb}% depois)."
                } else {
                    out += "☔ Chance de chuva às ${rainSoon.time.hour}h (${rainSoon.rainProb}%): leve guarda-chuva."
                }
            }
        }

        // 2. Queda brusca de temperatura ao longo do dia / noite ("esfria mais tarde").
        val remainingToday = w.hours.filter {
            it.time.toLocalDate() == today && !it.time.isBefore(now.minusHours(1)) && it.temp.isFinite()
        }
        val peakHour = remainingToday.maxByOrNull { it.temp }
        val laterLow = peakHour?.let { peak ->
            remainingToday.filter { it.time.isAfter(peak.time) }.minOfOrNull { it.temp }
        }
        if (peakHour != null && laterLow != null && peakHour.temp - laterLow >= 6.0 && laterLow <= 20.0) {
            out += "🧥 Esfria mais tarde (cai de ${peakHour.temp.toInt()}°C para ${laterLow.toInt()}°C): leve casaco."
        }

        // 3. Calor / sensação térmica / UV alto / ar seco.
        val maxTemp = remainingToday.maxOfOrNull { it.temp } ?: w.temp.takeIf(Double::isFinite)
        val maxApparent = listOfNotNull(
            remainingToday.mapNotNull { it.apparentTemp.takeIf(Double::isFinite) }.maxOrNull(),
            w.apparentTemp.takeIf(Double::isFinite),
        ).maxOrNull()
        val effectiveHeat = listOfNotNull(maxApparent, maxTemp).maxOrNull()
        val peakUv = listOfNotNull(
            w.uvMax.takeIf(Double::isFinite),
            remainingToday.mapNotNull { it.uvIndex.takeIf(Double::isFinite) }.maxOrNull(),
        ).maxOrNull()
        if (effectiveHeat != null && effectiveHeat >= 32.0) {
            out += when {
                peakUv != null && peakUv >= 8.0 && now.hour in 8..15 ->
                    "🥵 Calor forte (sensação até ${effectiveHeat.toInt()}°C) e UV alto: água e protetor."
                maxApparent != null && maxTemp != null && maxApparent - maxTemp >= 3.0 ->
                    "🥵 Calor abafado (sensação até ${maxApparent.toInt()}°C): hidrate-se."
                else ->
                    "🥵 Dia quente (${(maxTemp ?: effectiveHeat).toInt()}°C): beba água."
            }
        } else if (peakUv != null && peakUv >= 8.0 && now.hour in 8..15 && w.mood in setOf(Mood.CLEAR, Mood.HOT)) {
            out += "☀️ Índice UV alto (${peakUv.toInt()}) hoje: protetor solar se sair ao sol."
        } else if (w.humidity in 1..25) {
            out += "💧 Ar bem seco (${w.humidity}%): hidrate-se bem hoje."
        }

        // 4. Vento forte ou frio intenso.
        if (w.windKmh.isFinite() && w.windKmh >= 35.0) {
            out += "💨 Vento forte agora (${w.windKmh.toInt()} km/h)."
        } else if (w.temp.isFinite() && w.temp <= 14.0 && out.none { it.startsWith("🧥") }) {
            out += "🧣 Tempo frio (${w.temp.toInt()}°C): agasalhe-se ao sair."
        }

        return out.take(3)
    }

    /** Conselho prático principal: guarda-chuva para um compromisso, janela seca, virada de tempo ou calor. */
    fun advice(w: Weather, items: List<AgendaItem>): String? = insights(w, items).firstOrNull()
}
