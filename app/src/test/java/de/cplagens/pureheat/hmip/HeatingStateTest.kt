/*
 * PureHeat – Copyright 2026 Christian Plagens
 * Licensed under the Apache License, Version 2.0 (see LICENSE.md).
 * SPDX-License-Identifier: Apache-2.0
 */
package de.cplagens.pureheat.hmip

import org.junit.Assert.assertEquals
import org.junit.Test

class HeatingStateTest {
    private fun circuit(ch: Int, valve: Double) = HeatingCircuit("d1", "Manifold", "FLOOR_TERMINAL_BLOCK_10", ch, null, valve, null)

    private fun room(id: String, valve: Double?, circuits: List<HeatingCircuit>) =
        Room(id, id, 21.0, 21.0, null, valve, null, null, null, circuits)

    @Test
    fun towelRadiatorsCountWithTheirRoomNotExtra() {
        val state = HeatingState(
            rooms = listOf(
                room("living", 0.8, listOf(circuit(1, 0.8), circuit(2, 0.6), circuit(3, 0.7))),
                room("bed", 0.0, listOf(circuit(4, 0.0))),
                room("bath", 0.3, listOf(circuit(5, 0.3))),
                // Radiator thermostats: groups of their own without floor circuits.
                room("towel bath", 1.0, emptyList()),
                room("towel bed", 0.5, emptyList()),
            ),
            unassignedCircuits = emptyList(),
        )
        // living, bath (+ its radiator, once), bed via its open radiator.
        assertEquals(3, state.roomsHeating)
    }
}
