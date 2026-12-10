/*
 * PureHeat – Copyright 2026 Christian Plagens
 * Licensed under the Apache License, Version 2.0 (see LICENSE.md).
 * SPDX-License-Identifier: Apache-2.0
 */
package de.cplagens.pureheat.ha

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.OffsetDateTime

/**
 * History backfill from the HA recorder (`GET /api/history/period`), pure Kotlin.
 *
 * Instead of a second mapping for history rows, it rebuilds `/api/states`-like snapshots on a time
 * grid (each entity's last known state at that moment) and lets [HaStateMapper] turn them into
 * [de.cplagens.pureheat.hmip.HeatingState]s – so live data and backfill can't drift apart.
 * Static attributes ([STATIC_ATTRIBUTES]) come from the current states, since the minimal history
 * response leaves them out; values never do, so an unknown past stays unknown.
 */
object HaHistory {

    /** Entities to ask the recorder for. Climates need their attributes (temperatures live there). */
    data class Selection(val withAttributes: List<String>, val stateOnly: List<String>) {
        val isEmpty get() = withAttributes.isEmpty() && stateOnly.isEmpty()
    }

    fun select(states: JsonArray, mapping: HaMapping): Selection {
        val climates = mapping.rooms.map { it.climate }.toSet()
        val windows = mapping.rooms.flatMap { it.windows }.toSet()
        val outside = setOfNotNull(mapping.outsideTemperature, mapping.outsideHumidity)
        val withAttrs = mutableListOf<String>()
        val stateOnly = mutableListOf<String>()
        for (e in states.mapNotNull { it as? JsonObject }) {
            val id = e.str("entity_id") ?: continue
            val a = e.attrs
            val address = a.str("address")
            val parameter = a.str("parameter")
            when {
                id.startsWith("climate.") && address in climates -> withAttrs += id
                address in climates && parameter in ROOM_PARAMETERS -> stateOnly += id
                a.str("model")?.contains("-FAL", ignoreCase = true) == true && parameter in CIRCUIT_PARAMETERS -> stateOnly += id
                (address ?: id) in windows && (parameter == null || parameter == "STATE") -> stateOnly += id
                id in outside -> stateOnly += id
            }
        }
        return Selection(withAttrs.distinct(), stateOnly.distinct())
    }

    private val ROOM_PARAMETERS = setOf("HUMIDITY", "WINDOW_STATE")
    private val CIRCUIT_PARAMETERS = setOf("LEVEL", "STATE")

    /**
     * Grid points (multiples of [stepMs]) in [from, to] that lie in a gap of the recorded
     * [existing] timestamps longer than [gapMs], at least [marginMs] away from any recorded sample.
     * Without gaps nothing is fetched, so the normal 15-minute background rhythm costs no requests.
     */
    fun gapGrid(from: Long, to: Long, existing: List<Long>, stepMs: Long, gapMs: Long, marginMs: Long): List<Long> {
        if (to <= from) return emptyList()
        val inside = existing.filter { it in (from - marginMs)..(to + marginMs) }.sorted()
        val bounds = listOf(from - marginMs) + inside + listOf(to + marginMs)
        val result = mutableListOf<Long>()
        for ((a, b) in bounds.zipWithNext()) {
            if (b - a <= gapMs) continue
            var t = Math.floorDiv(a + marginMs + stepMs - 1, stepMs) * stepMs
            while (t <= b - marginMs) {
                if (t in from..to) result += t
                t += stepMs
            }
        }
        return result
    }

    /**
     * For each time in [at] (ascending) an `/api/states`-like array: every entity of [history] with
     * its last state at or before that time, attributes = current ones overlaid with the historic
     * ones. Entities without a known state at that time are left out (their values stay unknown).
     */
    fun snapshots(current: JsonArray, history: JsonArray, at: List<Long>): List<Pair<Long, JsonArray>> {
        val currentAttrs = current.mapNotNull { it as? JsonObject }
            .mapNotNull { e -> e.str("entity_id")?.let { id -> id to JsonObject(e.attrs.filterKeys { it in STATIC_ATTRIBUTES }) } }
            .toMap()
        val series = history.mapNotNull { list ->
            val rows = (list as? JsonArray)?.mapNotNull { it as? JsonObject } ?: return@mapNotNull null
            val id = rows.firstNotNullOfOrNull { it.str("entity_id") } ?: return@mapNotNull null
            val base = currentAttrs[id] ?: JsonObject(emptyMap())
            val points = rows.mapNotNull { r ->
                val t = time(r.str("last_updated")) ?: time(r.str("last_changed")) ?: return@mapNotNull null
                val attrs = (r["attributes"] as? JsonObject)?.let { JsonObject(base + it) } ?: base
                t to JsonObject(mapOf("entity_id" to JsonPrimitive(id), "state" to (r["state"] ?: JsonPrimitive("unknown")), "attributes" to attrs))
            }.sortedBy { it.first }
            points.takeIf { it.isNotEmpty() }
        }
        val cursor = IntArray(series.size) { -1 }
        return at.sorted().map { t ->
            val entities = series.mapIndexedNotNull { i, points ->
                while (cursor[i] + 1 < points.size && points[cursor[i] + 1].first <= t) cursor[i]++
                points.getOrNull(cursor[i])?.second
            }
            t to JsonArray(entities)
        }
    }

    /** Attributes that describe the entity, not its value – safe to carry into the past. */
    private val STATIC_ATTRIBUTES = setOf("address", "model", "parameter", "unit_of_measurement", "device_class", "friendly_name")

    /** HA's ISO timestamps (`2026-12-09T10:00:00.123456+00:00`) → epoch ms. */
    fun time(s: String?): Long? = s?.let { runCatching { OffsetDateTime.parse(it).toInstant().toEpochMilli() }.getOrNull() }

    private val JsonObject.attrs: JsonObject get() = (this["attributes"] as? JsonObject) ?: JsonObject(emptyMap())
    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
}
