/*
 * PureHeat – Copyright 2026 Christian Plagens
 * Licensed under the Apache License, Version 2.0 (see LICENSE.md).
 * SPDX-License-Identifier: Apache-2.0
 */
package de.cplagens.pureheat.ha

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HaWritesTest {

    private fun refused(block: () -> Unit) = runCatching(block).exceptionOrNull() is IllegalArgumentException

    @Test
    fun `service data for manual and automatic`() {
        assertEquals(
            """{"entity_id":"climate.bath","hvac_mode":"heat"}""",
            HaWrites.hvacMode("climate.bath", HaWrites.HEAT).toString(),
        )
        assertEquals(
            """{"entity_id":"climate.bath","hvac_mode":"auto"}""",
            HaWrites.hvacMode("climate.bath", HaWrites.AUTO).toString(),
        )
        assertEquals(
            """{"entity_id":"climate.bath","temperature":21.5}""",
            HaWrites.temperature("climate.bath", 21.5).toString(),
        )
    }

    @Test
    fun `off and non-climate entities are refused`() {
        assertTrue(refused { HaWrites.hvacMode("climate.bath", "off") })
        assertTrue(refused { HaWrites.hvacMode("switch.heater", HaWrites.HEAT) })
        assertTrue(refused { HaWrites.temperature("light.bath", 21.0) })
    }

    @Test
    fun `profile activation uses only week_program presets`() {
        assertEquals(
            """{"entity_id":"climate.bath","preset_mode":"week_program_3"}""",
            HaWrites.presetMode("climate.bath", "PROFILE_3").toString(),
        )
        assertTrue(refused { HaWrites.profilePreset("PROFILE_0") })
        assertTrue(refused { HaWrites.profilePreset("PROFILE_7") })
        assertTrue(refused { HaWrites.profilePreset("boost") })
        assertTrue(refused { HaWrites.presetMode("switch.heater", "PROFILE_1") })
    }

    @Test
    fun `room id resolves to the mapped climate entity`() {
        val text = requireNotNull(javaClass.getResource("/ha/states_homematicip_local.json")).readText()
        val states = Json.parseToJsonElement(text).jsonArray
        val mapping = HaMapping(rooms = listOf(HaRoom("VCU6354483:1", "Bath", emptyList())))

        assertEquals(
            "climate.hmip_sthd_heating_climatecontrol_transceiver",
            HaStateMapper.climateEntity(states, mapping, "VCU6354483"),
        )
        assertNull(HaStateMapper.climateEntity(states, mapping, "VCU2680226"))
        assertEquals(listOf("boost", "none"), HaStateMapper.presetModes(states, mapping, "VCU6354483"))
        assertEquals(emptyList<String>(), HaStateMapper.presetModes(states, mapping, "VCU2680226"))
    }
}
