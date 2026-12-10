/*
 * PureHeat – Copyright 2026 Christian Plagens
 * Licensed under the Apache License, Version 2.0 (see LICENSE.md).
 * SPDX-License-Identifier: Apache-2.0
 */
package de.cplagens.pureheat.ha

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** A sensor the user can pick as outside temperature or humidity. */
data class HaSensor(val entityId: String, val label: String, val value: Double?)

enum class HaSensorKind(val deviceClass: String, val units: Set<String>) {
    TEMPERATURE("temperature", setOf("°C")),
    HUMIDITY("humidity", setOf("%")),
}

/** Edits of the [HaMapping] on the mapping screen. Pure Kotlin. */
object HaMappingEdit {

    /** The room (climate address) a circuit is assigned to, or null. */
    fun roomOf(mapping: HaMapping, circuit: String): String? =
        mapping.rooms.firstOrNull { circuit in it.circuits }?.climate

    /**
     * Assigns [circuit] to the room with climate address [roomClimate] (null = unassigned). A circuit
     * belongs to at most one room, so it is removed from every other room first.
     */
    fun assign(mapping: HaMapping, circuit: String, roomClimate: String?): HaMapping = mapping.copy(
        rooms = mapping.rooms.map { r ->
            val without = r.circuits - circuit
            r.copy(circuits = if (r.climate == roomClimate) (without + circuit).sortedWith(CHANNEL_ORDER) else without)
        },
    )

    /**
     * Circuit addresses to show: all HA reports plus assigned ones HA no longer reports (device
     * removed, sensor disabled) – so they can still be unassigned.
     */
    fun circuitAddresses(mapping: HaMapping, reported: Collection<String>): List<String> =
        (reported + mapping.rooms.flatMap { it.circuits }).distinct().sortedWith(CHANNEL_ORDER)

    /**
     * Numeric sensors of the given kind (by `device_class`, else by unit), e.g. an outdoor sensor or
     * a weather integration. Unavailable ones stay in the list (value null) so a saved choice is shown.
     */
    fun sensors(states: JsonArray, kind: HaSensorKind): List<HaSensor> = states.mapNotNull { el ->
        val e = el as? JsonObject ?: return@mapNotNull null
        val id = e.str("entity_id")?.takeIf { it.startsWith("sensor.") } ?: return@mapNotNull null
        val a = e["attributes"] as? JsonObject ?: JsonObject(emptyMap())
        val deviceClass = a.str("device_class")
        val unit = a.str("unit_of_measurement")
        val matches = deviceClass == kind.deviceClass || (deviceClass == null && unit in kind.units)
        if (!matches) return@mapNotNull null
        HaSensor(id, a.str("friendly_name") ?: id, e.str("state")?.toDoubleOrNull())
    }.sortedBy { it.label.lowercase() }

    /** `ABC:2` before `ABC:10`. */
    private val CHANNEL_ORDER = compareBy<String>({ it.substringBefore(':') }, { it.substringAfter(':', "").toIntOrNull() ?: 0 })

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
}
