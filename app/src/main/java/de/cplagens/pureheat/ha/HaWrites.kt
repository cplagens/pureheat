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

    /**
     * Preset of Homematic(IP) Local that activates weekly profile [index] (`PROFILE_1`…`PROFILE_6`):
     * `week_program_n` writes the thermostat's ACTIVE_PROFILE (and switches to auto, boost off).
     */
    fun profilePreset(index: String): String {
        val n = index.removePrefix("PROFILE_").toIntOrNull()
        require(index.startsWith("PROFILE_") && n != null && n in 1..6) { "Profile index $index is not allowed" }
        return "week_program_$n"
    }

    /** `climate.set_preset_mode`, only with a [profilePreset] (no boost, away, …). */
    fun presetMode(entityId: String, index: String): JsonObject =
        JsonObject(mapOf("entity_id" to climate(entityId), "preset_mode" to JsonPrimitive(profilePreset(index))))

    private fun climate(entityId: String): JsonPrimitive {
        require(entityId.startsWith("climate.")) { "Not a climate entity: $entityId" }
        return JsonPrimitive(entityId)
    }
}
