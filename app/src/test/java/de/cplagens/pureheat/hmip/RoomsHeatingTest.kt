/*
 * PureHeat – Copyright 2026 Christian Plagens
 * Licensed under the Apache License, Version 2.0 (see LICENSE.md).
 * SPDX-License-Identifier: Apache-2.0
 */
package de.cplagens.pureheat.hmip

import org.junit.Assert.assertEquals
import org.junit.Test

class RoomsHeatingTest {
    private fun circuit(open: Double) = HeatingCircuit("D", "Actuator", "FLOOR_TERMINAL_BLOCK", 1, null, open, null)

    private fun floor(id: String, label: String, open: Double) =
        Room(id, label, 21.0, 21.0, null, open, null, null, null, listOf(circuit(open)))

    private fun radiator(id: String, label: String, open: Double) =
        Room(id, label, 21.0, 21.0, null, open, null, null, null, emptyList())

    private fun count(vararg rooms: Room) = HeatingState(rooms.toList(), emptyList()).roomsHeating

    @Test
    fun radiatorCountsForItsRoom() {
        assertEquals(1, count(floor("1", "WC", 0.0), radiator("2", "Towel radiator WC", 0.4)))
    }

    @Test
    fun roomWithFloorAndRadiatorOpenCountsOnce() {
        assertEquals(1, count(floor("1", "WC", 0.5), radiator("2", "Towel radiator WC", 0.4)))
    }

    @Test
    fun closedRoomsAndOrphanRadiators() {
        assertEquals(0, count(floor("1", "WC", 0.0), radiator("2", "Towel radiator WC", 0.0)))
        // Without a matching room the radiator group is a room of its own.
        assertEquals(2, count(floor("1", "Kitchen", 0.3), radiator("2", "Towel radiator", 0.2)))
    }
}
