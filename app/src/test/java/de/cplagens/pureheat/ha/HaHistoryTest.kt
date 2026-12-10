/*
 * PureHeat – Copyright 2026 Christian Plagens
 * Licensed under the Apache License, Version 2.0 (see LICENSE.md).
 * SPDX-License-Identifier: Apache-2.0
 */
package de.cplagens.pureheat.ha

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HaHistoryTest {

    private fun json(text: String): JsonArray = Json.parseToJsonElement(text).jsonArray

    private val min = 60_000L
    private val t0 = HaHistory.time("2026-12-09T10:00:00+00:00")!!

    private val current = json(
        """[
        {"entity_id":"climate.bath","state":"auto","attributes":{"address":"T1:1","model":"HmIP-WTH-2","current_temperature":21.0,"temperature":22.0}},
        {"entity_id":"sensor.bath_humidity","state":"55","attributes":{"address":"T1:1","model":"HmIP-WTH-2","parameter":"HUMIDITY"}},
        {"entity_id":"sensor.bath_battery","state":"3.0","attributes":{"address":"T1:0","model":"HmIP-WTH-2","parameter":"OPERATING_VOLTAGE"}},
        {"entity_id":"sensor.fal_level_2","state":"40","attributes":{"address":"F1:2","model":"HmIP-FALMOT-C12","parameter":"LEVEL","unit_of_measurement":"%"}},
        {"entity_id":"binary_sensor.fal_lowbat","state":"off","attributes":{"address":"F1:0","model":"HmIP-FALMOT-C12","parameter":"LOW_BAT"}},
        {"entity_id":"binary_sensor.window","state":"off","attributes":{"address":"W1:1","model":"HmIP-SWDO","parameter":"STATE"}},
        {"entity_id":"sensor.outside","state":"3.5","attributes":{"unit_of_measurement":"°C"}},
        {"entity_id":"light.kitchen","state":"on","attributes":{}}
        ]""",
    )

    private val mapping = HaMapping(
        rooms = listOf(HaRoom("T1:1", "Bath", circuits = listOf("F1:2"), windows = listOf("W1:1"))),
        outsideTemperature = "sensor.outside",
    )

    @Test
    fun `selection asks only for mapped data, climates with attributes`() {
        val s = HaHistory.select(current, mapping)
        assertEquals(listOf("climate.bath"), s.withAttributes)
        assertEquals(
            setOf("sensor.bath_humidity", "sensor.fal_level_2", "binary_sensor.window", "sensor.outside"),
            s.stateOnly.toSet(),
        )
    }

    @Test
    fun `gap grid fills only gaps longer than the limit, away from recorded samples`() {
        val step = 5 * min
        val from = t0
        val to = t0 + 120 * min
        // Samples every 15 min in the first hour, then nothing.
        val existing = listOf(0, 15, 30, 45, 60).map { t0 + it * min }
        val grid = HaHistory.gapGrid(from, to, existing, step, gapMs = 20 * min, marginMs = 4 * min)
        assertEquals((65..120 step 5).map { t0 + it * min }, grid)
        assertTrue(HaHistory.gapGrid(to, from, existing, step, 20 * min, 4 * min).isEmpty())
    }

    @Test
    fun `gap grid on an empty history covers the whole range`() {
        val grid = HaHistory.gapGrid(t0, t0 + 30 * min, emptyList(), 5 * min, 20 * min, 4 * min)
        assertEquals((0..30 step 5).map { t0 + it * min }, grid)
    }

    @Test
    fun `snapshots carry the last state before each time and map to rooms`() {
        val history = json(
            """[
            [
              {"entity_id":"climate.bath","state":"auto","attributes":{"current_temperature":19.5,"temperature":21.0},"last_changed":"2026-12-09T09:00:00+00:00","last_updated":"2026-12-09T09:58:00+00:00"},
              {"entity_id":"climate.bath","state":"auto","attributes":{"current_temperature":20.0,"temperature":21.0},"last_changed":"2026-12-09T09:00:00+00:00","last_updated":"2026-12-09T10:07:30.123456+00:00"}
            ],
            [
              {"entity_id":"sensor.fal_level_2","state":"0","last_changed":"2026-12-09T09:30:00+00:00"},
              {"state":"80","last_changed":"2026-12-09T10:03:00+00:00"}
            ],
            [
              {"entity_id":"sensor.outside","state":"2.0","last_changed":"2026-12-09T10:06:00+00:00"}
            ]
            ]""",
        )
        val at = listOf(t0, t0 + 5 * min, t0 + 10 * min)
        val states = HaHistory.snapshots(current, history, at).map { (t, s) -> t to HaStateMapper.map(s, mapping) }

        assertEquals(at, states.map { it.first })
        val (first, second, third) = states.map { it.second }
        val bath0 = first.rooms.single()
        assertEquals(19.5, bath0.actualTemperature!!, 1e-9)
        assertEquals(0.0, bath0.circuits.single().valvePosition!!, 1e-9)
        assertNull("outside sensor not known yet at 10:00", first.outsideTemperature)
        assertNull("humidity not in the history → unknown, not today's value", bath0.humidity)

        assertEquals(0.8, second.rooms.single().circuits.single().valvePosition!!, 1e-9)
        assertEquals(19.5, second.rooms.single().actualTemperature!!, 1e-9)

        assertEquals(20.0, third.rooms.single().actualTemperature!!, 1e-9)
        assertEquals(2.0, third.outsideTemperature!!, 1e-9)
    }

    @Test
    fun `odd rows are skipped`() {
        val history = json("""[[{"state":"5"}], "x", [{"entity_id":"sensor.outside","state":"1","last_changed":"bad"}]]""")
        val snaps = HaHistory.snapshots(current, history, listOf(t0))
        assertTrue(snaps.single().second.isEmpty())
    }
}
