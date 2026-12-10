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
import org.junit.Test

class HaAutoMappingTest {

    private fun states(vararg entities: String): JsonArray =
        Json.parseToJsonElement(entities.joinToString(",", "[", "]")).jsonArray

    private fun climate(id: String, address: String, name: String) =
        """{"entity_id":"climate.$id","state":"auto","attributes":{"address":"$address","model":"HmIP-WTH-2","friendly_name":"$name"}}"""

    private fun circuit(id: String, address: String, name: String) =
        """{"entity_id":"sensor.$id","state":"40","attributes":{"address":"$address","model":"HmIP-FALMOT-C12","parameter":"LEVEL","unit_of_measurement":"%","friendly_name":"$name"}}"""

    private fun contact(id: String, name: String) =
        """{"entity_id":"binary_sensor.$id","state":"off","attributes":{"device_class":"window","friendly_name":"$name"}}"""

    private fun sensor(id: String, name: String) =
        """{"entity_id":"sensor.$id","state":"3.5","attributes":{"device_class":"temperature","unit_of_measurement":"°C","friendly_name":"$name"}}"""

    private fun HaMapping.room(climate: String) = rooms.first { it.climate == climate }

    @Test
    fun `areas assign circuits and contacts and name the room`() {
        val s = states(
            climate("a", "T1:1", "HmIP-WTH-2 HEATING_CLIMATECONTROL_TRANSCEIVER"),
            climate("b", "T2:1", "HmIP-WTH-2 HEATING_CLIMATECONTROL_TRANSCEIVER"),
            circuit("c2", "F:2", "HmIP-FALMOT-C12 CLIMATECONTROL_FLOOR_TRANSCEIVER ch2"),
            circuit("c3", "F:3", "HmIP-FALMOT-C12 CLIMATECONTROL_FLOOR_TRANSCEIVER ch3"),
            contact("w", "Window"),
        )
        val areas = mapOf(
            "climate.a" to "Kitchen", "climate.b" to "Bath",
            "sensor.c2" to "Bath", "sensor.c3" to "Hall", "binary_sensor.w" to "Kitchen",
        )
        val m = HaAutoMapping.propose(s, areas)
        assertEquals("Kitchen", m.room("T1:1").label)
        assertEquals(listOf("F:2"), m.room("T2:1").circuits)
        assertEquals(emptyList<String>(), m.room("T1:1").circuits) // Hall has no thermostat
        assertEquals(listOf("binary_sensor.w"), m.room("T1:1").windows)
    }

    @Test
    fun `channel names match the distinctive word of a thermostat name`() {
        val s = states(
            climate("a", "T1:1", "Wohnzimmer Thermostat"),
            climate("b", "T2:1", "Bad Thermostat"),
            circuit("c2", "F:2", "HmIP-FALMOT-C12 FBH Wohnzimmer links"),
            circuit("c3", "F:3", "HmIP-FALMOT-C12 Thermostat ch3"),
        )
        val m = HaAutoMapping.propose(s)
        assertEquals(listOf("F:2"), m.room("T1:1").circuits)
        assertEquals(emptyList<String>(), m.room("T2:1").circuits)
    }

    @Test
    fun `channel types and model names never match, even with one thermostat`() {
        val s = states(
            climate("a", "T1:1", "HmIP-WTH-2 HEATING_CLIMATECONTROL_TRANSCEIVER"),
            circuit("c2", "F:2", "HmIP-FALMOT-C12 CLIMATECONTROL_FLOOR_TRANSCEIVER ch2"),
        )
        assertEquals(emptyList<String>(), HaAutoMapping.propose(s).room("T1:1").circuits)
    }

    @Test
    fun `outside sensor only when exactly one says outside`() {
        val one = states(climate("a", "T1:1", "Room"), sensor("aussen_temperatur", "Außentemperatur"), sensor("kitchen", "Kitchen"))
        assertEquals("sensor.aussen_temperatur", HaAutoMapping.propose(one).outsideTemperature)
        val two = states(climate("a", "T1:1", "Room"), sensor("outdoor_1", "Outdoor 1"), sensor("outdoor_2", "Outdoor 2"))
        assertNull(HaAutoMapping.propose(two).outsideTemperature)
    }

    @Test
    fun `fillGaps keeps what the user assigned`() {
        val current = HaMapping(
            rooms = listOf(HaRoom("T1:1", "A", listOf("F:2")), HaRoom("T2:1", "B")),
            outsideTemperature = "sensor.mine",
        )
        val proposal = HaMapping(
            rooms = listOf(HaRoom("T1:1", "A", listOf("F:3")), HaRoom("T2:1", "B", listOf("F:2", "F:4"), listOf("w"))),
            outsideTemperature = "sensor.other",
            outsideHumidity = "sensor.rh",
        )
        val filled = HaAutoMapping.fillGaps(current, proposal)
        assertEquals(listOf("F:2", "F:3"), filled.room("T1:1").circuits)
        assertEquals(listOf("F:4"), filled.room("T2:1").circuits)
        assertEquals(listOf("w"), filled.room("T2:1").windows)
        assertEquals("sensor.mine", filled.outsideTemperature)
        assertEquals("sensor.rh", filled.outsideHumidity)
    }

    @Test
    fun `area template output is parsed leniently`() {
        val parsed = HaClient.parseAreas("climate.a|Kitchen\n\n  sensor.b | Bath room \nbroken\n|Nope\n")
        assertEquals(mapOf("climate.a" to "Kitchen", "sensor.b" to "Bath room"), parsed)
    }
}
