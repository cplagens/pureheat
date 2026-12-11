/*
 * PureHeat – Copyright 2026 Christian Plagens
 * Licensed under the Apache License, Version 2.0 (see LICENSE.md).
 * SPDX-License-Identifier: Apache-2.0
 */
package de.cplagens.pureheat.data.savings

import de.cplagens.pureheat.data.history.CircuitSample
import de.cplagens.pureheat.data.history.WeatherSample

/**
 * Step 7 – heating time as **valve hours**: valve opening × time, summed over all heating
 * circuits (one fully open circuit for one hour = 1 valve hour). Weeks are compared per
 * **heating degree day** (base [BASE_TEMPERATURE]) so a colder week doesn't look like a worse one.
 * Pure Kotlin, no Android.
 */
object ValveHours {

    const val HOUR_MS = 60 * 60 * 1000L
    const val DAY_MS = 24 * HOUR_MS
    const val WEEK_MS = 7 * DAY_MS

    /** Degree-day base: below about 15 °C outside a flat needs heating. */
    const val BASE_TEMPERATURE = 15.0

    /** A sample holds until the next one, but at most this long (recording gaps don't count). */
    const val MAX_HOLD_MS = 2 * HOUR_MS

    /** Each week needs this share of its time covered by recordings to be compared. */
    const val MIN_COVERAGE = 0.8

    /** Below this many degree days per week the ratio is too noisy (mild weeks). */
    const val MIN_DEGREE_DAYS = 3.0

    data class Week(
        /** Sum over all circuits, in hours of a fully open valve. */
        val valveHours: Double,
        /** Heating degree days (K·d), or null without outside temperatures. */
        val degreeDays: Double?,
        /** Share of the week covered by circuit recordings, 0..1. */
        val coverage: Double,
    ) {
        /** Valve hours per degree day, if the week is usable for a comparison. */
        val perDegreeDay: Double?
            get() = degreeDays
                ?.takeIf { coverage >= MIN_COVERAGE && it >= MIN_DEGREE_DAYS }
                ?.let { valveHours / it }
    }

    data class Comparison(
        val current: Week,
        val previous: Week,
    ) {
        /**
         * Weather-adjusted change of the heating time against the previous week, e.g. −0.18 for
         * "18 % less". Null when either week has too little data or too mild weather.
         */
        val change: Double?
            get() {
                val now = current.perDegreeDay ?: return null
                val before = previous.perDegreeDay?.takeIf { it > 0 } ?: return null
                return now / before - 1
            }
    }

    /** The last 7 days before [now] against the 7 days before that. */
    fun compareWeeks(circuits: List<CircuitSample>, weather: List<WeatherSample>, now: Long): Comparison =
        Comparison(
            current = week(circuits, weather, now - WEEK_MS, now),
            previous = week(circuits, weather, now - 2 * WEEK_MS, now - WEEK_MS),
        )

    fun week(circuits: List<CircuitSample>, weather: List<WeatherSample>, from: Long, to: Long): Week {
        val channels = circuits.groupBy { it.deviceId to it.channelIndex }.values
        val valveHours = channels.sumOf { samples ->
            integrate(samples.mapNotNull { s -> s.valvePosition?.let { s.timestamp to it.coerceIn(0.0, 1.0) } }, from, to)
        }
        // Coverage of the whole installation: union of the recording times, measured on any channel.
        val times = circuits.map { it.timestamp to 1.0 }.distinctBy { it.first }.sortedBy { it.first }
        val coverage = integrate(times, from, to) / ((to - from).toDouble() / HOUR_MS)
        val outside = weather.mapNotNull { w -> w.outsideTemperature?.let { w.timestamp to (BASE_TEMPERATURE - it).coerceAtLeast(0.0) } }
        val degreeDays = if (outside.isEmpty()) null else integrate(outside, from, to) / 24.0
        return Week(valveHours, degreeDays, coverage.coerceIn(0.0, 1.0))
    }

    /**
     * Step integral of (time, value) points over [from, to) in hours × value. Each value holds
     * until the next point, at most [MAX_HOLD_MS]; a point before [from] carries into the window.
     */
    internal fun integrate(points: List<Pair<Long, Double>>, from: Long, to: Long): Double {
        if (to <= from) return 0.0
        val sorted = points.sortedBy { it.first }
        var sum = 0.0
        for (i in sorted.indices) {
            val (t, v) = sorted[i]
            val next = sorted.getOrNull(i + 1)?.first ?: Long.MAX_VALUE
            val end = minOf(next, t + MAX_HOLD_MS, to)
            val start = maxOf(t, from)
            if (end > start) sum += v * (end - start) / HOUR_MS.toDouble()
        }
        return sum
    }
}
