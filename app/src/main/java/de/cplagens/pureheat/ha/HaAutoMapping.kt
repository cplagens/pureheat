/*
 * PureHeat – Copyright 2026 Christian Plagens
 * Licensed under the Apache License, Version 2.0 (see LICENSE.md).
 * SPDX-License-Identifier: Apache-2.0
 */
package de.cplagens.pureheat.ha

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Mapping proposal for Home Assistant (phase 3): the room ↔ circuit link lives in the CCU (direct
 * links / heating groups), not in HA, so it is guessed from what HA does show – first the **area**
 * of the entities (CCU rooms become HA areas), then the **names** (a channel named "Living room" in
 * the CCU). Only unambiguous matches are proposed; everything else stays for the mapping screen.
 * Pure Kotlin.
 */
object HaAutoMapping {

    /**
     * One room per thermostat (label: its area if it is the only thermostat there, else its HA name),
     * circuits and window contacts assigned where unambiguous, outside sensors picked by name.
     * [areas]: entity_id → area name ([HaClient.areas]; empty when not available).
     */
    fun propose(states: JsonArray, areas: Map<String, String> = emptyMap()): HaMapping {
        val entities = states.mapNotNull { it as? JsonObject }
        val climates = entities.filter { it.str("entity_id")?.startsWith("climate.") == true }
            .mapNotNull { c ->
                val address = c.attrs.str("address") ?: return@mapNotNull null
                Triple(address, c.attrs.str("friendly_name") ?: address, areas[c.str("entity_id")])
            }
        val climatesPerArea = climates.mapNotNull { it.third }.groupingBy { it }.eachCount()
        val rooms = climates.map { (address, name, area) ->
            HaRoom(climate = address, label = area?.takeIf { climatesPerArea[it] == 1 } ?: name)
        }
        val targets = climates.map { (address, name, area) -> Target(address, area, listOf(name)) }
        val modelWords = entities.mapNotNull { it.attrs.str("model") }.flatMap { words(it) }.toSet()

        val circuitKeys = HaStateMapper.circuits(entities).keys
        val windowKeys = HaStateMapper.windows(entities).keys
        val circuitRoom = circuitKeys.associateWith { match(it, entities, areas, targets, modelWords) }
        val windowRoom = windowKeys.associateWith { match(it, entities, areas, targets, modelWords) }

        return HaMapping(
            rooms = rooms.map { r ->
                r.copy(
                    circuits = circuitKeys.filter { circuitRoom[it] == r.climate },
                    windows = windowKeys.filter { windowRoom[it] == r.climate },
                )
            }.sortedBy { it.label.lowercase() },
            outsideTemperature = outside(states, HaSensorKind.TEMPERATURE, areas),
            outsideHumidity = outside(states, HaSensorKind.HUMIDITY, areas),
        )
    }

    /**
     * Fills only the gaps of [current] from [proposal]: unassigned circuits and contacts, empty
     * outside sensors. What the user assigned is never changed.
     */
    fun fillGaps(current: HaMapping, proposal: HaMapping): HaMapping {
        var result = current
        for (room in proposal.rooms) {
            if (result.rooms.none { it.climate == room.climate }) continue
            for (c in room.circuits) if (HaMappingEdit.roomOf(result, c) == null) result = HaMappingEdit.assign(result, c, room.climate)
            for (w in room.windows) if (HaMappingEdit.roomOfWindow(result, w) == null) result = HaMappingEdit.assignWindow(result, w, room.climate)
        }
        return result.copy(
            outsideTemperature = result.outsideTemperature ?: proposal.outsideTemperature,
            outsideHumidity = result.outsideHumidity ?: proposal.outsideHumidity,
        )
    }

    private class Target(val climate: String, val area: String?, val names: List<String>)

    /**
     * The room for a circuit/contact [key] (channel address or entity_id): the only thermostat in
     * the same area, else the only room whose distinctive name word appears in the entity names.
     */
    private fun match(
        key: String,
        entities: List<JsonObject>,
        areas: Map<String, String>,
        targets: List<Target>,
        modelWords: Set<String>,
    ): String? {
        val own = entities.filter { it.attrs.str("address") == key || it.str("entity_id") == key }
        val ownAreas = own.mapNotNull { areas[it.str("entity_id")] }.toSet()
        if (ownAreas.size == 1) {
            val inArea = targets.filter { it.area == ownAreas.first() }
            if (inArea.size == 1) return inArea.first().climate
        }
        val ownWords = own.mapNotNull { it.attrs.str("friendly_name") }.flatMap { words(it) }.toSet()
        val hits = targets.filter { t -> distinctive(t, targets, modelWords).any { token -> ownWords.any { w -> hit(w, token) } } }
        return hits.singleOrNull()?.climate
    }

    /** Words of a room's names (and area) that no other room has and that are not model names. */
    private fun distinctive(t: Target, all: List<Target>, modelWords: Set<String>): Set<String> {
        val others = all.filter { it !== t }.flatMap { o -> (o.names + listOfNotNull(o.area)).flatMap { words(it) } }.toSet()
        return (t.names + listOfNotNull(t.area)).flatMap { words(it) }
            .filter { it.length >= 3 && it.any(Char::isLetter) && it !in others && it !in modelWords && it !in GENERIC }
            .toSet()
    }

    private fun hit(word: String, token: String) = word == token || (token.length >= 4 && word.contains(token))

    /** The only sensor of [kind] whose name, entity_id or area says "outside". */
    private fun outside(states: JsonArray, kind: HaSensorKind, areas: Map<String, String>): String? =
        HaMappingEdit.sensors(states, kind).filter { s ->
            val text = "${s.entityId} ${s.label} ${areas[s.entityId].orEmpty()}".lowercase()
            OUTSIDE.any { it in text }
        }.singleOrNull()?.entityId

    /** Lower-case words; CCU channel types (`HEATING_CLIMATECONTROL_TRANSCEIVER`) are dropped first. */
    private fun words(text: String): List<String> =
        text.replace(CHANNEL_TYPE, " ").lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }

    private val CHANNEL_TYPE = Regex("\\b[A-Z][A-Z0-9]*(?:_[A-Z0-9]+)+\\b")

    /** Words that name the device or data point, not the room. */
    private val GENERIC = setOf(
        "thermostat", "wandthermostat", "heizung", "heating", "fussbodenheizung", "floor", "channel", "kanal",
        "level", "state", "valve", "ventil", "temperature", "temperatur", "humidity", "luftfeuchte", "window",
        "fenster", "contact", "maintenance", "battery", "batterie", "schedule", "zeitplan",
    )

    private val OUTSIDE = listOf("outdoor", "outside", "aussen", "außen", "exterior", "exterieur", "extérieur", "esterno", "buiten")

    private val JsonObject.attrs: JsonObject get() = this["attributes"] as? JsonObject ?: JsonObject(emptyMap())

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
}
