/*
 * PureHeat – Copyright 2026 Christian Plagens
 * Licensed under the Apache License, Version 2.0 (see LICENSE.md).
 * SPDX-License-Identifier: Apache-2.0
 */
package de.cplagens.pureheat.hmip

import kotlin.math.abs
import kotlin.math.roundToInt

/** `controlMode` of a heating group. */
object ControlMode {
    /** Follows the active weekly profile. */
    const val AUTOMATIC = "AUTOMATIC"
    /** Fixed setpoint that stays until changed (user 2026-12-09: "manual mode"). */
    const val MANUAL = "MANUAL"
    /** Absence/eco mode of the whole home (set in the official app). */
    const val ECO = "ECO"
}

/**
 * Manual mode: a fixed setpoint per room, the weekly profile paused until the room goes back to
 * [ControlMode.AUTOMATIC]. Pure Kotlin.
 */
object ManualMode {
    /** Steps of the thermostats. */
    const val STEP = 0.5
    /** Used when the room reports no setpoint. */
    const val DEFAULT = 21.0

    /** [value] rounded to the [STEP] grid and kept within the room's limits. */
    fun normalize(value: Double, min: Double, max: Double): Double =
        ((value / STEP).roundToInt() * STEP).coerceIn(min, max)

    /** Starting value for the editor: the room's current setpoint, else [DEFAULT]. */
    fun initial(room: Room): Double = normalize(room.setPointTemperature ?: DEFAULT, room.minTemperature, room.maxTemperature)

    /** The cloud state matches the requested manual setpoint. */
    fun applied(room: Room?, temperature: Double): Boolean =
        room?.controlMode == ControlMode.MANUAL &&
            room.setPointTemperature?.let { abs(it - temperature) < 0.05 } == true
}
