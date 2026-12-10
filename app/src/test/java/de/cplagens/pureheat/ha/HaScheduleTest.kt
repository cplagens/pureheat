/*
 * PureHeat – Copyright 2026 Christian Plagens
 * Licensed under the Apache License, Version 2.0 (see LICENSE.md).
 * SPDX-License-Identifier: Apache-2.0
 */
package de.cplagens.pureheat.ha

import de.cplagens.pureheat.hmip.HeatingPeriod
import de.cplagens.pureheat.hmip.ProfileDay
import de.cplagens.pureheat.hmip.Weekday
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HaScheduleTest {

    /** Shape of `get_schedule_profile` → `service_response` (Homematic(IP) Local 2.13, simulator). */
    private val response = Json.parseToJsonElement(
        """
        {"MONDAY": {"base_temperature": 17.0, "periods": [
            {"starttime": "17:00", "endtime": "22:00", "temperature": 21.0},
            {"starttime": "06:00", "endtime": "09:00", "temperature": 21.5}]},
         "SATURDAY": {"base_temperature": 21.0, "periods": [{"starttime": "00:00", "endtime": "24:00", "temperature": 21.0}], "extra": 1},
         "TUESDAY": {"periods": []},
         "HOLIDAY": {"base_temperature": 12.0}}
        """,
    ).jsonObject

    private fun refused(block: () -> Unit) = runCatching(block).exceptionOrNull() is IllegalArgumentException

    @Test
    fun `parses days, sorts periods, skips unreadable days`() {
        val p = HaSchedule.parse(response, "VCU0000001", "PROFILE_2")
        assertEquals("VCU0000001", p.groupId)
        assertEquals("P2", p.profileId)
        assertEquals(setOf(Weekday.MONDAY, Weekday.SATURDAY), p.days.keys)
        assertEquals(
            ProfileDay(17.0, listOf(HeatingPeriod(360, 540, 21.5), HeatingPeriod(1020, 1320, 21.0))),
            p.days[Weekday.MONDAY],
        )
        assertEquals(1440, p.days.getValue(Weekday.SATURDAY).periods.single().end)
    }

    @Test
    fun `save request writes edited days and keeps the rest`() {
        val p = HaSchedule.parse(response, "VCU0000001", "PROFILE_2")
        val edited = p.copy(days = p.days + (Weekday.SATURDAY to ProfileDay(19.5, listOf(HeatingPeriod(330, 480, 22.0)))))
        val req = HaSchedule.saveRequest("VCU0000001", edited)
        assertEquals("VCU0000001", req["device_address"]!!.jsonPrimitive.content)
        assertEquals("P2", req["profile"]!!.jsonPrimitive.content)
        val data = req["simple_profile_data"]!!.jsonObject
        val sat = data["SATURDAY"]!!.jsonObject
        assertEquals("19.5", sat["base_temperature"].toString())
        assertEquals("1", sat["extra"].toString())
        assertEquals(
            """{"starttime":"05:30","endtime":"08:00","temperature":22.0}""",
            sat["periods"]!!.jsonArray.single().toString(),
        )
        // Days the app couldn't read go back unchanged.
        assertEquals(response["TUESDAY"], data["TUESDAY"])
        assertEquals(response["HOLIDAY"], data["HOLIDAY"])
        // Round trip: what we send parses to what we edited.
        assertEquals(edited.days, HaSchedule.parse(data, "VCU0000001", "PROFILE_2").days)
    }

    @Test
    fun `profile names and addresses are checked`() {
        assertEquals("P1", HaSchedule.profileName("PROFILE_1"))
        assertNull(HaSchedule.profileName("PROFILE_7"))
        assertNull(HaSchedule.profileName("PROFILE_x"))
        assertTrue(refused { HaSchedule.request("VCU0000001", "PROFILE_0") })
        assertTrue(refused { HaSchedule.request("VCU0000001:1", "PROFILE_1") })
        assertTrue(refused { HaSchedule.request(" ", "PROFILE_1") })
        assertEquals(
            """{"device_address":"VCU0000001","profile":"P3"}""",
            HaSchedule.request("VCU0000001", "PROFILE_3").toString(),
        )
    }

    @Test
    fun `schedule services are whitelisted, others are not`() {
        HaClient.checkAllowed("homematicip_local", "get_schedule_profile")
        HaClient.checkAllowed("homematicip_local", "set_schedule_profile")
        assertTrue(refused { HaClient.checkAllowed("homematicip_local", "set_schedule") })
        assertTrue(refused { HaClient.checkAllowed("homematicip_local", "copy_schedule") })
    }
}
