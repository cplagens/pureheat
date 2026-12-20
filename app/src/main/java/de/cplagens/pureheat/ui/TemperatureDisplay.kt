/*
 * PureHeat – Copyright 2026 Christian Plagens
 * Licensed under the Apache License, Version 2.0 (see LICENSE.md).
 * SPDX-License-Identifier: Apache-2.0
 */
package de.cplagens.pureheat.ui

import de.cplagens.pureheat.data.history.RoomSample
import de.cplagens.pureheat.hmip.Room

/** Temperature to show in the UI, preferring the room sensor and falling back to the valve sensor. */
internal val Room.displayActualTemperature: Double?
    get() = actualTemperature ?: valveActualTemperature

/** Applies the same fallback independently to every recorded history datapoint. */
internal val RoomSample.displayActualTemperature: Double?
    get() = actualTemperature ?: valveActualTemperature
