/*
 * PureHeat – Copyright 2026 Christian Plagens
 * Licensed under the Apache License, Version 2.0 (see LICENSE.md).
 * SPDX-License-Identifier: Apache-2.0
 */
package de.cplagens.pureheat.data

import de.cplagens.pureheat.data.history.RoomSample
import org.junit.Assert.assertEquals
import org.junit.Test

class PollingPolicyTest {
    private fun s(room: String, valve: Double?, setPoint: Double? = 21.0, actual: Double? = 21.0) =
        RoomSample(room, 0, actual, setPoint, valve)

    @Test
    fun valveMovingMeansActive() {
        val prev = listOf(s("a", 0.0), s("b", 0.5))
        val now = listOf(s("a", 0.0), s("b", 0.7))
        assertEquals(PollingPolicy.DEFAULT_ACTIVE_MINUTES, PollingPolicy.nextDelayMinutes(now, prev, localHour = 3))
    }

    @Test
    fun setpointChangeMeansActive() {
        val prev = listOf(s("a", 0.0, 17.0))
        val now = listOf(s("a", 0.0, 21.0))
        assertEquals(PollingPolicy.DEFAULT_ACTIVE_MINUTES, PollingPolicy.nextDelayMinutes(now, prev, localHour = 12))
    }

    @Test
    fun quickTemperatureDropMeansActive() {
        // e.g. a window opened at night
        val prev = listOf(s("a", 0.0, 15.0, actual = 23.2))
        val now = listOf(s("a", 0.0, 15.0, actual = 22.7))
        assertEquals(PollingPolicy.DEFAULT_ACTIVE_MINUTES, PollingPolicy.nextDelayMinutes(now, prev, localHour = 23))
    }

    @Test
    fun stableDayAndNight() {
        val prev = listOf(s("a", 1.0), s("b", 0.0))
        val now = listOf(s("a", 0.95), s("b", 0.0)) // small wobble stays "stable"
        assertEquals(PollingPolicy.DEFAULT_STABLE_MINUTES, PollingPolicy.nextDelayMinutes(now, prev, localHour = 14))
        assertEquals(PollingPolicy.DEFAULT_NIGHT_MINUTES, PollingPolicy.nextDelayMinutes(now, prev, localHour = 23))
        assertEquals(PollingPolicy.DEFAULT_NIGHT_MINUTES, PollingPolicy.nextDelayMinutes(now, prev, localHour = 4))
        assertEquals(PollingPolicy.DEFAULT_STABLE_MINUTES, PollingPolicy.nextDelayMinutes(now, prev, localHour = 5))
    }

    @Test
    fun noPreviousRecordingIsStable() {
        assertEquals(PollingPolicy.DEFAULT_STABLE_MINUTES, PollingPolicy.nextDelayMinutes(listOf(s("a", 1.0)), emptyList(), 10))
    }

    @Test
    fun missingValuesAreIgnored() {
        val prev = listOf(s("a", null, null))
        val now = listOf(s("a", 1.0, 25.0))
        assertEquals(PollingPolicy.DEFAULT_STABLE_MINUTES, PollingPolicy.nextDelayMinutes(now, prev, 10))
    }

    @Test
    fun customIntervalDerivesStableAndNight() {
        val prev = listOf(s("a", 1.0), s("b", 0.0))
        val now = listOf(s("a", 0.95), s("b", 0.0))
        assertEquals(10L, PollingPolicy.nextDelayMinutes(now, prev, localHour = 12, activeMinutes = 5))
        assertEquals(20L, PollingPolicy.nextDelayMinutes(now, prev, localHour = 23, activeMinutes = 5))
        assertEquals(5L, PollingPolicy.nextDelayMinutes(listOf(s("a", 0.0), s("b", 0.7)), listOf(s("a", 0.0), s("b", 0.5)), localHour = 23, activeMinutes = 5))
    }
}
