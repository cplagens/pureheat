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

class HaMappingEditTest {

    private val mapping = HaMapping(
        rooms = listOf(
            HaRoom("A:1", "Bath", listOf("F:2", "F:10")),
            HaRoom("B:1", "Kitchen", listOf("F:4")),
        ),
    )

    private fun states(vararg entities: String): JsonArray =
        Json.parseToJsonElement(entities.joinToString(",", "[", "]")).jsonArray

    private fun sensor(id: String, state: String, attrs: String) =
        """{"entity_id":"$id","state":"$state","attributes":{$attrs}}"""

    @Test
    fun `assign moves a circuit between rooms and keeps channel order`() {
        val moved = HaMappingEdit.assign(mapping, "F:4", "A:1")
        assertEquals(listOf("F:2", "F:4", "F:10"), moved.rooms[0].circuits)
        assertEquals(emptyList<String>(), moved.rooms[1].circuits)
        assertEquals("A:1", HaMappingEdit.roomOf(moved, "F:4"))
    }

    @Test
    fun `assign to null unassigns and assigning twice does not duplicate`() {
        val none = HaMappingEdit.assign(mapping, "F:2", null)
        assertNull(HaMappingEdit.roomOf(none, "F:2"))
        assertEquals(listOf("F:10"), none.rooms[0].circuits)
        val twice = HaMappingEdit.assign(mapping, "F:2", "A:1")
        assertEquals(listOf("F:2", "F:10"), twice.rooms[0].circuits)
    }

    @Test
    fun `circuit list keeps assigned circuits HA no longer reports`() {
        assertEquals(listOf("F:1", "F:2", "F:4", "F:10"), HaMappingEdit.circuitAddresses(mapping, listOf("F:4", "F:1", "F:2")))
    }

    @Test
    fun `sensors by device class or unit, sorted by name`() {
        val s = states(
            sensor("sensor.out", "3.5", "\"device_class\":\"temperature\",\"friendly_name\":\"Outside\""),
            sensor("sensor.legacy", "4", "\"unit_of_measurement\":\"°C\",\"friendly_name\":\"Balcony\""),
            sensor("sensor.hum", "80", "\"device_class\":\"humidity\",\"friendly_name\":\"Outside humidity\""),
            sensor("sensor.gone", "unavailable", "\"device_class\":\"temperature\""),
            sensor("sensor.power", "12", "\"device_class\":\"power\",\"unit_of_measurement\":\"%\""),
            sensor("climate.room", "auto", "\"device_class\":\"temperature\""),
        )
        val temps = HaMappingEdit.sensors(s, HaSensorKind.TEMPERATURE)
        assertEquals(listOf("sensor.legacy", "sensor.out", "sensor.gone"), temps.map { it.entityId })
        assertEquals(3.5, temps[1].value!!, 1e-9)
        assertNull(temps[2].value)
        assertEquals(listOf("sensor.hum"), HaMappingEdit.sensors(s, HaSensorKind.HUMIDITY).map { it.entityId })
    }

    @Test
    fun restoreWithoutSavedKeepsBase() {
        assertEquals(mapping, HaMappingEdit.restore(mapping, null))
    }

    @Test
    fun restoreTakesSavedRoomsForKnownThermostatsOnly() {
        val proposal = HaMapping(
            rooms = listOf(HaRoom("A:1", "Bad"), HaRoom("B:1", "Küche", listOf("F:2")), HaRoom("C:1", "Hall")),
            outsideHumidity = "sensor.hum",
        )
        val saved = mapping.copy(
            rooms = mapping.rooms + HaRoom("Z:1", "Gone", listOf("F:9")),
            outsideTemperature = "sensor.out",
        )
        val r = HaMappingEdit.restore(proposal, saved)
        assertEquals(
            listOf(
                HaRoom("A:1", "Bath", listOf("F:2", "F:10")),
                HaRoom("B:1", "Kitchen", listOf("F:4")),
                HaRoom("C:1", "Hall"),
            ),
            r.rooms,
        )
        assertEquals("sensor.out", r.outsideTemperature)
        assertEquals("sensor.hum", r.outsideHumidity)
    }

    @Test
    fun restoreRemovesSavedCircuitsFromUnsavedRooms() {
        val base = HaMapping(rooms = listOf(HaRoom("A:1", "Bath"), HaRoom("C:1", "Hall", listOf("F:2", "F:7"))))
        val r = HaMappingEdit.restore(base, mapping)
        assertEquals(listOf("F:7"), r.rooms.single { it.climate == "C:1" }.circuits)
    }

    @Test
    fun windowsAssignToOneRoomAndRestore() {
        val m = HaMapping(rooms = listOf(HaRoom("A:1", "Bath", windows = listOf("W:1")), HaRoom("C:1", "Hall")))
        val moved = HaMappingEdit.assignWindow(m, "W:1", "C:1")
        assertEquals("C:1", HaMappingEdit.roomOfWindow(moved, "W:1"))
        assertEquals(emptyList<String>(), moved.rooms[0].windows)
        assertNull(HaMappingEdit.roomOfWindow(HaMappingEdit.assignWindow(moved, "W:1", null), "W:1"))
        assertEquals(listOf("W:1", "X:1"), HaMappingEdit.windowKeys(moved, listOf("X:1")).sorted())

        val saved = HaMapping(rooms = listOf(HaRoom("A:1", "Bath", windows = listOf("W:1"))))
        val r = HaMappingEdit.restore(moved, saved)
        assertEquals(listOf("W:1"), r.rooms.single { it.climate == "A:1" }.windows)
        assertEquals(emptyList<String>(), r.rooms.single { it.climate == "C:1" }.windows)
    }
}
