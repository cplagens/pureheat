/*
 * PureHeat – Copyright 2026 Christian Plagens
 * Licensed under the Apache License, Version 2.0 (see LICENSE.md).
 * SPDX-License-Identifier: Apache-2.0
 */
package de.cplagens.pureheat.ha

import de.cplagens.pureheat.hmip.ControlMode
import de.cplagens.pureheat.hmip.FaultKind
import de.cplagens.pureheat.hmip.GeoPoint
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HaStateMapperTest {

    private fun fixture(): JsonArray {
        val text = requireNotNull(javaClass.getResource("/ha/states_homematicip_local.json")).readText()
        return Json.parseToJsonElement(text).jsonArray
    }

    private fun states(vararg entities: String): JsonArray =
        Json.parseToJsonElement(entities.joinToString(",", "[", "]")).jsonArray

    private fun entity(id: String, state: String, attrs: String) =
        """{"entity_id":"$id","state":"$state","attributes":{$attrs}}"""

    @Test
    fun `fixture maps rooms, profiles and circuits`() {
        val mapping = HaMapping(
            rooms = listOf(
                HaRoom("VCU6354483:1", "Bath", listOf("VCU1954019:2", "VCU1954019:3")),
                HaRoom("VCU2680226:1", "Kitchen", listOf("VCU1954019:4")),
            ),
        )
        val s = HaStateMapper.map(fixture(), mapping)

        assertEquals(listOf("Bath", "Kitchen"), s.rooms.map { it.label })
        val bath = s.rooms[0]
        assertEquals("VCU6354483", bath.id)
        assertEquals(4.5, bath.setPointTemperature!!, 1e-9)
        assertEquals(0.0, bath.actualTemperature!!, 1e-9)
        assertEquals(5.0, bath.minTemperature, 1e-9)
        assertEquals(30.0, bath.maxTemperature, 1e-9)
        assertNull("state off is neither auto nor manual", bath.controlMode)
        assertEquals((1..6).map { "PROFILE_$it" }, bath.profiles.map { it.index })
        assertEquals("P2", bath.profiles[1].profileId)
        assertEquals("PROFILE_1", bath.activeProfile)
        assertEquals(listOf(2, 3), bath.circuits.map { it.channelIndex })
        assertTrue(bath.circuits.all { it.valvePosition == 0.0 && it.deviceType == "HmIP-FAL230-C10" })
        // Channels 2–10 are circuits, channel 1 is the pump output → 9 − 3 assigned = 6 unassigned.
        assertEquals((5..10).toList(), s.unassignedCircuits.map { it.channelIndex })
        assertTrue(s.faults.isEmpty())
    }

    @Test
    fun `propose has one room per thermostat and no guessed circuits without areas or room names`() {
        val m = HaAutoMapping.propose(fixture())
        assertEquals(setOf("VCU6354483:1", "VCU2680226:1"), m.rooms.map { it.climate }.toSet())
        assertTrue(m.rooms.all { it.circuits.isEmpty() && it.label.isNotBlank() })
    }

    @Test
    fun `valve level in percent wins over on-off state`() {
        val s = HaStateMapper.map(
            states(
                entity("binary_sensor.a", "on", """"address":"DEV1:3","model":"HmIP-FALMOT-C12","parameter":"STATE""""),
                entity("sensor.b", "42", """"address":"DEV1:3","model":"HmIP-FALMOT-C12","parameter":"LEVEL","unit_of_measurement":"%""""),
                entity("sensor.c", "unavailable", """"address":"DEV1:4","model":"HmIP-FALMOT-C12","parameter":"LEVEL","unit_of_measurement":"%""""),
            ),
            HaMapping(emptyList()),
        )
        val c = s.unassignedCircuits.associateBy { it.channelIndex }
        assertEquals(0.42, c.getValue(3).valvePosition!!, 1e-9)
        assertNull(c.getValue(4).valvePosition)
    }

    @Test
    fun `control mode, humidity sensor, outside sensors and location`() {
        val s = HaStateMapper.map(
            states(
                entity("climate.x", "auto", """"address":"TH1:1","model":"HmIP-WTH-2","current_temperature":20.5,"temperature":21.0"""),
                entity("sensor.h", "48.6", """"address":"TH1:1","model":"HmIP-WTH-2","parameter":"HUMIDITY""""),
                entity("sensor.out_t", "3.4", """"unit_of_measurement":"°C""""),
                entity("sensor.out_h", "81", """"unit_of_measurement":"%""""),
                entity("zone.home", "0", """"latitude":52.123456,"longitude":9.876543"""),
            ),
            HaMapping(listOf(HaRoom("TH1:1", "Living")), outsideTemperature = "sensor.out_t", outsideHumidity = "sensor.out_h"),
        )
        val r = s.rooms.single()
        assertEquals(ControlMode.AUTOMATIC, r.controlMode)
        assertEquals(49, r.humidity)
        assertEquals(20.5, r.actualTemperature!!, 1e-9)
        assertEquals(3.4, s.outsideTemperature!!, 1e-9)
        assertEquals(81, s.outsideHumidity)
        assertEquals(GeoPoint(52.12, 9.88), s.location)
    }

    @Test
    fun `missing or unavailable thermostat leaves the room empty`() {
        val s = HaStateMapper.map(
            states(entity("climate.x", "unavailable", """"address":"TH1:1","temperature":21.0""")),
            HaMapping(listOf(HaRoom("TH1:1", "A"), HaRoom("TH2:1", "B"))),
        )
        assertEquals(2, s.rooms.size)
        assertTrue(s.rooms.all { it.setPointTemperature == null && it.controlMode == null })
    }

    @Test
    fun `faults of room devices and floor actuators, unreachable suppresses the rest`() {
        val s = HaStateMapper.map(
            states(
                entity("binary_sensor.bat", "on", """"address":"TH1:0","model":"HmIP-WTH-2","parameter":"LOW_BAT""""),
                entity("binary_sensor.u", "on", """"address":"FAL1:0","model":"HmIP-FAL230-C10","parameter":"UNREACH""""),
                entity("binary_sensor.d", "on", """"address":"FAL1:0","model":"HmIP-FAL230-C10","parameter":"HUMIDITY_ALARM""""),
                entity("binary_sensor.e", "on", """"address":"FAL2:5","model":"HmIP-FALMOT-C12","parameter":"EMERGENCY_OPERATION""""),
                // Not valid (simulator) and devices outside the heating are ignored.
                entity("binary_sensor.n", "on", """"address":"TH2:0","model":"HmIP-WTH-2","parameter":"LOW_BAT","value_state":"not valid""""),
                entity("binary_sensor.o", "on", """"address":"SW1:0","model":"HmIP-PS","parameter":"LOW_BAT""""),
            ),
            HaMapping(listOf(HaRoom("TH1:1", "Living", listOf("FAL2:5")), HaRoom("TH2:1", "Bath"))),
        )
        val byDevice = s.faults.groupBy { it.deviceId }
        assertEquals(setOf("TH1", "FAL1", "FAL2"), byDevice.keys)
        assertEquals(FaultKind.LOW_BATTERY, byDevice.getValue("TH1").single().kind)
        assertEquals("Living", byDevice.getValue("TH1").single().roomLabel)
        assertEquals(FaultKind.UNREACHABLE, byDevice.getValue("FAL1").single().kind)
        val emergency = byDevice.getValue("FAL2").single()
        assertEquals(FaultKind.EMERGENCY, emergency.kind)
        assertEquals(5, emergency.channelIndex)
        assertEquals("TH1", emergency.roomId)
    }

    @Test
    fun `window contacts by device class or Homematic model, open wins`() {
        val st = states(
            entity("climate.living", "auto", """"address":"TH1:1""""),
            entity("climate.bath", "auto", """"address":"TH2:1""""),
            entity("climate.hall", "auto", """"address":"TH3:1""""),
            entity("binary_sensor.swdo", "off", """"address":"W1:1","model":"HmIP-SWDO-2","parameter":"STATE","friendly_name":"Living window""""),
            entity("sensor.srh", "tilted", """"address":"W2:1","model":"HmIP-SRH","parameter":"STATE""""),
            entity("binary_sensor.zigbee_door", "on", """"device_class":"door""""),
            entity("binary_sensor.motion", "on", """"device_class":"motion""""),
            entity("binary_sensor.fal_state", "on", """"address":"F:2","model":"HmIP-FAL230-C10","parameter":"STATE""""),
            entity("binary_sensor.th3_window", "on", """"address":"TH3:1","parameter":"WINDOW_STATE""""),
        )
        val windows = HaStateMapper.windows(st.map { it as kotlinx.serialization.json.JsonObject })
        assertEquals(setOf("W1:1", "W2:1", "binary_sensor.zigbee_door"), windows.keys)
        assertEquals("Living window", windows.getValue("W1:1").label)

        val mapping = HaMapping(
            rooms = listOf(
                HaRoom("TH1:1", "Living", windows = listOf("W1:1", "W2:1")),
                HaRoom("TH2:1", "Bath", windows = listOf("W1:1", "binary_sensor.zigbee_door")),
                HaRoom("TH3:1", "Hall"),
                HaRoom("TH4:1", "Attic", windows = listOf("gone")),
            ),
        )
        val byLabel = HaStateMapper.map(st, mapping).rooms.associate { it.label to it.windowState }
        assertEquals("TILTED", byLabel["Living"])
        assertEquals("OPEN", byLabel["Bath"])
        assertEquals("thermostat WINDOW_STATE", "OPEN", byLabel["Hall"])
        assertNull(byLabel["Attic"])
    }
}
