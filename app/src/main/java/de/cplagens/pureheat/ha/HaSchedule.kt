/*
 * PureHeat – Copyright 2026 Christian Plagens
 * Licensed under the Apache License, Version 2.0 (see LICENSE.md).
 * SPDX-License-Identifier: Apache-2.0
 */
package de.cplagens.pureheat.ha

import de.cplagens.pureheat.hmip.HeatingPeriod
import de.cplagens.pureheat.hmip.HeatingProfile
import de.cplagens.pureheat.hmip.HeatingProfileCodec
import de.cplagens.pureheat.hmip.ProfileDay
import de.cplagens.pureheat.hmip.Weekday
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.put

/**
 * Week profiles via the Homematic(IP) Local services `get_schedule_profile` /
 * `set_schedule_profile` (pure Kotlin). Both use the "simple" shape
 * `{"MONDAY": {"base_temperature": 17.0, "periods": [{"starttime": "06:00", "endtime": "09:00", "temperature": 21.0}]}}`
 * (checked against Homematic(IP) Local 2.13, 2026-12-10). The services take the device address of
 * the thermostat (= the room ID, see [HaStateMapper.roomId]) and the profile name `P1`…`P6`.
 */
object HaSchedule {

    /** `PROFILE_n` (the app's index) → `Pn`; null for anything outside 1…6. */
    fun profileName(index: String): String? =
        index.removePrefix("PROFILE_").toIntOrNull()?.takeIf { it in 1..6 }?.let { "P$it" }

    /** Service data of `get_schedule_profile`. */
    fun request(deviceAddress: String, index: String): JsonObject = JsonObject(
        mapOf("device_address" to address(deviceAddress), "profile" to JsonPrimitive(name(index))),
    )

    /** Service data of `set_schedule_profile` with the days of [profile]. */
    fun saveRequest(deviceAddress: String, profile: HeatingProfile): JsonObject = JsonObject(
        mapOf(
            "device_address" to address(deviceAddress),
            "profile" to JsonPrimitive(name(profile.index)),
            "simple_profile_data" to encode(profile),
        ),
    )

    /**
     * The `service_response` of `get_schedule_profile` (or a stored backup of it) → profile. Days
     * that can't be read are left out like in [HeatingProfileCodec]; [HeatingProfile.raw] keeps the
     * response so unknown keys survive a save.
     */
    fun parse(response: JsonObject, roomId: String, index: String): HeatingProfile {
        val days = buildMap {
            for ((key, el) in response) {
                val day = Weekday.entries.firstOrNull { it.name == key } ?: continue
                val obj = el as? JsonObject ?: continue
                val base = obj.dbl(BASE) ?: continue
                val periods = (obj["periods"] as? JsonArray).orEmpty().mapNotNull { p ->
                    val po = p as? JsonObject ?: return@mapNotNull null
                    HeatingPeriod(
                        start = HeatingProfileCodec.parseTime(po.str("starttime")) ?: return@mapNotNull null,
                        end = HeatingProfileCodec.parseTime(po.str("endtime")) ?: return@mapNotNull null,
                        temperature = po.dbl(TEMPERATURE) ?: return@mapNotNull null,
                    )
                }.sortedBy { it.start }
                put(day, ProfileDay(base, periods))
            }
        }
        return HeatingProfile(groupId = roomId, index = index, profileId = profileName(index), days = days, raw = response)
    }

    /** Edited days written into [HeatingProfile.raw]; days the app couldn't read stay as they were. */
    fun encode(profile: HeatingProfile): JsonObject {
        val out = profile.raw.toMutableMap()
        for ((day, d) in profile.days) {
            val old = profile.raw[day.name] as? JsonObject ?: JsonObject(emptyMap())
            out[day.name] = JsonObject(
                old + mapOf(
                    BASE to JsonPrimitive(d.baseTemperature),
                    "periods" to buildJsonArray {
                        d.periods.forEach { p ->
                            add(buildJsonObject {
                                put("starttime", HeatingProfileCodec.formatTime(p.start))
                                put("endtime", HeatingProfileCodec.formatTime(p.end))
                                put(TEMPERATURE, p.temperature)
                            })
                        }
                    },
                ),
            )
        }
        return JsonObject(out)
    }

    private const val BASE = "base_temperature"
    private const val TEMPERATURE = "temperature"

    private fun name(index: String) = requireNotNull(profileName(index)) { "Unknown profile $index" }

    /** A bare device address (`VCU…`, no channel): the services address the device, not a channel. */
    private fun address(deviceAddress: String): JsonPrimitive {
        require(deviceAddress.isNotBlank() && ':' !in deviceAddress) { "Not a device address: $deviceAddress" }
        return JsonPrimitive(deviceAddress)
    }

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
    private fun JsonObject.dbl(key: String): Double? = (this[key] as? JsonPrimitive)?.doubleOrNull
    private fun JsonArray?.orEmpty(): List<JsonElement> = this ?: emptyList()
}
