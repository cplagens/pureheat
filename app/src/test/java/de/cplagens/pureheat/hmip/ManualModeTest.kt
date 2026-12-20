/*
 * PureHeat – Copyright 2026 Christian Plagens
 * Licensed under the Apache License, Version 2.0 (see LICENSE.md).
 * SPDX-License-Identifier: Apache-2.0
 */
package de.cplagens.pureheat.hmip

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ManualModeTest {
    private fun room(setPoint: Double?, mode: String? = ControlMode.AUTOMATIC) =
        Room("r", "Room", 20.0, setPoint, null, null, valveActualTemperature = null, windowState = null, controlMode = mode, circuits = emptyList(), minTemperature = 5.0, maxTemperature = 30.0)

    @Test
    fun normalizeKeepsTheGridAndTheLimits() {
        assertEquals(21.5, ManualMode.normalize(21.4, 5.0, 30.0), 0.0)
        assertEquals(21.0, ManualMode.normalize(21.2, 5.0, 30.0), 0.0)
        assertEquals(30.0, ManualMode.normalize(31.0, 5.0, 30.0), 0.0)
        assertEquals(5.0, ManualMode.normalize(2.0, 5.0, 30.0), 0.0)
    }

    @Test
    fun startsAtTheCurrentSetpoint() {
        assertEquals(19.5, ManualMode.initial(room(19.5)), 0.0)
        assertEquals(ManualMode.DEFAULT, ManualMode.initial(room(null)), 0.0)
    }

    @Test
    fun appliedOnlyWithManualModeAndTheValue() {
        assertTrue(ManualMode.applied(room(21.0, ControlMode.MANUAL), 21.0))
        assertFalse(ManualMode.applied(room(21.0, ControlMode.AUTOMATIC), 21.0))
        assertFalse(ManualMode.applied(room(20.5, ControlMode.MANUAL), 21.0))
        assertFalse(ManualMode.applied(null, 21.0))
    }
}
