/*
 * PureHeat – Copyright 2026 Christian Plagens
 * Licensed under the Apache License, Version 2.0 (see LICENSE.md).
 * SPDX-License-Identifier: Apache-2.0
 */
package de.cplagens.pureheat.data

import de.cplagens.pureheat.data.history.ForecastSample
import de.cplagens.pureheat.data.history.SolarSample
import de.cplagens.pureheat.hmip.GeoPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * One hour from Open-Meteo. [timestamp] in ms is the API's hour; the temperature is the value at
 * that instant, the radiation (W/m²) the mean of the hour **ending** at it.
 */
data class ForecastHour(val timestamp: Long, val temperature: Double?, val radiation: Double?)

/**
 * Hourly outside temperature and global radiation from Open-Meteo (free, no account, no API key),
 * forecast plus [past days][hourly] (the radiation of past hours teaches the grey box the sun).
 * Only the rounded coordinates ([GeoPoint], ~1 km) are sent – agreed with the user.
 */
class ForecastClient(
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build(),
) {
    /** The next [days] days and the last [pastDays] days, hourly. */
    suspend fun hourly(location: GeoPoint, days: Int = 3, pastDays: Int = 0): List<ForecastHour> = withContext(Dispatchers.IO) {
        val url = String.format(
            Locale.US,
            "https://api.open-meteo.com/v1/forecast?latitude=%.2f&longitude=%.2f" +
                "&hourly=temperature_2m,shortwave_radiation&forecast_days=%d&past_days=%d" +
                "&timeformat=unixtime&timezone=UTC",
            location.latitude,
            location.longitude,
            days,
            pastDays.coerceIn(0, MAX_PAST_DAYS),
        )
        http.newCall(Request.Builder().url(url).get().build()).execute().use { resp ->
            if (!resp.isSuccessful) throw java.io.IOException("Open-Meteo HTTP ${resp.code}")
            parse(resp.body?.string().orEmpty())
        }
    }

    companion object {
        /** Open-Meteo serves at most this many past days from the forecast endpoint. */
        const val MAX_PAST_DAYS = 92

        private const val HOUR_MS = 3_600_000L

        /** Lenient: hours without a time are skipped, missing or null values stay null. */
        fun parse(body: String): List<ForecastHour> {
            val root = Json.parseToJsonElement(body).jsonObject
            val hourly = root["hourly"] as? JsonObject ?: return emptyList()
            fun doubles(key: String) = (hourly[key] as? JsonArray).orEmpty().map { (it as? JsonPrimitive)?.doubleOrNull }
            val temps = doubles("temperature_2m")
            val radiation = doubles("shortwave_radiation")
            return (hourly["time"] as? JsonArray).orEmpty().mapIndexedNotNull { i, t ->
                val time = (t as? JsonPrimitive)?.longOrNull ?: return@mapIndexedNotNull null
                ForecastHour(time * 1000, temps.getOrNull(i), radiation.getOrNull(i))
            }
        }

        fun forecastSamples(hours: List<ForecastHour>, fetchedAt: Long): List<ForecastSample> =
            hours.mapNotNull { h -> h.temperature?.let { ForecastSample(h.timestamp, it, fetchedAt) } }

        /** Radiation per hour, keyed by the start of the hour it is the mean of; negatives clamp to 0. */
        fun solarSamples(hours: List<ForecastHour>, fetchedAt: Long): List<SolarSample> =
            hours.mapNotNull { h -> h.radiation?.let { SolarSample(h.timestamp - HOUR_MS, it.coerceAtLeast(0.0), fetchedAt) } }

        /**
         * Past days to request so every hour since the last fetch [lastFetch] gets its final value
         * (forecast hours of that fetch are overwritten); everything on the first fetch.
         */
        fun pastDaysFor(lastFetch: Long?, now: Long): Int {
            if (lastFetch == null) return MAX_PAST_DAYS
            val gapDays = ((now - lastFetch) / (24 * HOUR_MS)).toInt() + 1
            return gapDays.coerceIn(1, MAX_PAST_DAYS)
        }
    }
}
