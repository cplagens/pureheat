/*
 * PureHeat – Copyright 2026 Christian Plagens
 * Licensed under the Apache License, Version 2.0 (see LICENSE.md).
 * SPDX-License-Identifier: Apache-2.0
 */
package de.cplagens.pureheat.data.savings

import de.cplagens.pureheat.data.history.CircuitSample
import de.cplagens.pureheat.data.history.WeatherSample
import de.cplagens.pureheat.data.savings.ValveHours.HOUR_MS
import de.cplagens.pureheat.data.savings.ValveHours.WEEK_MS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ValveHoursTest {

    private val quarter = 15 * 60_000L

    /** Samples every 15 min over [from, to) for [channels] channels at [valve], fake device ids. */
    private fun circuits(from: Long, to: Long, valve: (Long) -> Double, channels: Int = 2) =
        (from until to step quarter).flatMap { t ->
            (1..channels).map { c -> CircuitSample("DEV-$c", c, t, valve(t)) }
        }

    private fun weather(from: Long, to: Long, outside: Double) =
        (from until to step quarter).map { WeatherSample(it, outside) }

    @Test
    fun integrateHoldsValuesAndCapsGaps() {
        // 1.0 for 1 h, then 0.5 held only 2 h of a 5 h gap.
        val points = listOf(0L to 1.0, HOUR_MS to 0.5, 6 * HOUR_MS to 0.0)
        assertEquals(1.0 + 0.5 * 2, ValveHours.integrate(points, 0, 7 * HOUR_MS), 1e-9)
        // A point before the window carries into it: held 2 h from −0.5 h → 1.5 h inside.
        assertEquals(1.5, ValveHours.integrate(listOf(-HOUR_MS / 2 to 1.0), 0, 10 * HOUR_MS), 1e-9)
        assertEquals(0.0, ValveHours.integrate(points, 5, 5), 1e-9)
    }

    @Test
    fun weekSumsChannelsAndDegreeDays() {
        val week = ValveHours.week(circuits(0, WEEK_MS, { 0.5 }), weather(0, WEEK_MS, 5.0), 0, WEEK_MS)
        // 2 channels × 0.5 × 168 h.
        assertEquals(168.0, week.valveHours, 1e-6)
        // (15 − 5) K × 7 d.
        assertEquals(70.0, week.degreeDays!!, 1e-6)
        assertEquals(1.0, week.coverage, 1e-6)
        assertEquals(168.0 / 70.0, week.perDegreeDay!!, 1e-9)
    }

    @Test
    fun colderWeekWithMoreValveHoursIsNoWorseAfterAdjustment() {
        val now = 2 * WEEK_MS
        // Previous week: 10 K below base, valves at 0.4. This week: 20 K below base, valves at 0.8.
        val c = circuits(0, WEEK_MS, { 0.4 }) + circuits(WEEK_MS, now, { 0.8 })
        val w = weather(0, WEEK_MS, 5.0) + weather(WEEK_MS, now, -5.0)
        val cmp = ValveHours.compareWeeks(c, w, now)
        assertEquals(0.0, cmp.change!!, 1e-6)
    }

    @Test
    fun lessHeatingAtTheSameWeatherIsANegativeChange() {
        val now = 2 * WEEK_MS
        val c = circuits(0, WEEK_MS, { 0.5 }) + circuits(WEEK_MS, now, { 0.4 })
        val w = weather(0, now, 5.0)
        assertEquals(-0.2, ValveHours.compareWeeks(c, w, now).change!!, 1e-6)
    }

    @Test
    fun noComparisonWithGapsMildWeatherOrNoWeather() {
        val now = 2 * WEEK_MS
        // Only 3 days of the current week recorded.
        val gappy = circuits(0, WEEK_MS, { 0.5 }) + circuits(WEEK_MS, WEEK_MS + 3 * ValveHours.DAY_MS, { 0.5 })
        assertNull(ValveHours.compareWeeks(gappy, weather(0, now, 5.0), now).change)
        // Mild: 14 °C → 1 K × 7 d = 7 Kd is enough; 14.8 °C → 1.4 Kd is not.
        val full = circuits(0, now, { 0.5 })
        assertNull(ValveHours.compareWeeks(full, weather(0, now, 14.8), now).change)
        assertNull(ValveHours.compareWeeks(full, emptyList(), now).change)
        assertNull(ValveHours.compareWeeks(full, emptyList(), now).current.degreeDays)
    }

    @Test
    fun missingValvePositionsAreIgnoredAndValuesClamped() {
        val samples = listOf(
            CircuitSample("DEV-1", 1, 0, null),
            CircuitSample("DEV-1", 1, HOUR_MS, 1.5),
        )
        assertEquals(1.0, ValveHours.week(samples, emptyList(), 0, 2 * HOUR_MS).valveHours, 1e-9)
    }
}
