/*
 * PureHeat – Copyright 2026 Christian Plagens
 * Licensed under the Apache License, Version 2.0 (see LICENSE.md).
 * SPDX-License-Identifier: Apache-2.0
 */
package de.cplagens.pureheat.ui

import de.cplagens.pureheat.data.history.RoomSample
import de.cplagens.pureheat.hmip.Room
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TemperatureDisplayTest {
    @Test
    fun roomDisplayTemperaturePrefersRoomSensorAndFallsBackToValve() {
        assertEquals(20.5, room(actual = 20.5, valve = 22.0).displayActualTemperature!!, 0.0)
        assertEquals(22.0, room(actual = null, valve = 22.0).displayActualTemperature!!, 0.0)
        assertNull(room(actual = null, valve = null).displayActualTemperature)
    }

    @Test
    fun everyHistoryDatapointUsesValveTemperatureOnlyWhenRoomTemperatureIsMissing() {
        val samples = listOf(
            RoomSample("r", 1L, actualTemperature = 20.5, setPointTemperature = null, valvePosition = null, valveActualTemperature = 22.0),
            RoomSample("r", 2L, actualTemperature = null, setPointTemperature = null, valvePosition = null, valveActualTemperature = 22.5),
            RoomSample("r", 3L, actualTemperature = null, setPointTemperature = null, valvePosition = null),
        )

        assertEquals(listOf<Double?>(20.5, 22.5, null), samples.map { it.displayActualTemperature })
    }

    private fun room(actual: Double?, valve: Double?) = Room(
        id = "r",
        label = "Room",
        actualTemperature = actual,
        setPointTemperature = null,
        humidity = null,
        valvePosition = null,
        valveActualTemperature = valve,
        windowState = null,
        controlMode = null,
        circuits = emptyList(),
    )
}
