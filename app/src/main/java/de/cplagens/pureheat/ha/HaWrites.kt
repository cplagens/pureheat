/*
 * PureHeat – Copyright 2026 Christian Plagens
 * Licensed under the Apache License, Version 2.0 (see LICENSE.md).
 * SPDX-License-Identifier: Apache-2.0
 */
package de.cplagens.pureheat.ha

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Service data of the few climate writes the app makes (pure Kotlin). */
object HaWrites {
    const val HEAT = "heat"
    const val AUTO = "auto"

    /** `climate.set_hvac_mode`: only [HEAT] (manual) or [AUTO] (weekly profile) – never `off`. */
    fun hvacMode(entityId: String, mode: String): JsonObject {
        require(mode == HEAT || mode == AUTO) { "hvac_mode $mode is not allowed" }
        return JsonObject(mapOf("entity_id" to climate(entityId), "hvac_mode" to JsonPrimitive(mode)))
    }

    /** `climate.set_temperature` with a single setpoint. */
    fun temperature(entityId: String, temperature: Double): JsonObject =
        JsonObject(mapOf("entity_id" to climate(entityId), "temperature" to JsonPrimitive(temperature)))

    private fun climate(entityId: String): JsonPrimitive {
        require(entityId.startsWith("climate.")) { "Not a climate entity: $entityId" }
        return JsonPrimitive(entityId)
    }
}
