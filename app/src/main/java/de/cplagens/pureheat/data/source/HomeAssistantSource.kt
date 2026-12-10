/*
 * PureHeat – Copyright 2026 Christian Plagens
 * Licensed under the Apache License, Version 2.0 (see LICENSE.md).
 * SPDX-License-Identifier: Apache-2.0
 */
package de.cplagens.pureheat.data.source

import de.cplagens.pureheat.R
import de.cplagens.pureheat.ha.HaClient
import de.cplagens.pureheat.ha.HaHistory
import de.cplagens.pureheat.ha.HaMapping
import de.cplagens.pureheat.ha.HaSchedule
import de.cplagens.pureheat.ha.HaStateMapper
import de.cplagens.pureheat.ha.HaWrites
import de.cplagens.pureheat.hmip.ControlMode
import de.cplagens.pureheat.hmip.HeatingProfile
import de.cplagens.pureheat.hmip.HeatingState
import de.cplagens.pureheat.hmip.HmipClient
import de.cplagens.pureheat.hmip.ManualMode
import de.cplagens.pureheat.hmip.Room
import de.cplagens.pureheat.ui.UiText
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import java.time.Instant

/**
 * Home Assistant with the Homematic(IP) Local integration. Writes (whitelist in [HaClient]): manual
 * mode / back to automatic (concept phase 5), week profile edits and activation (phase 6).
 * Renaming is not offered; [capabilities] hides it and the call refuses.
 */
class HomeAssistantSource(
    private val client: HaClient,
    private val mapping: () -> HaMapping,
) : HeatingSource {

    override val capabilities = CAPABILITIES

    override suspend fun fetchState(): HeatingState = HaStateMapper.map(client.states(), mapping())

    /** WebSocket subscription to exactly the entities the mapping uses (as for the backfill). */
    override fun changes(): Flow<Unit> = flow {
        val selection = HaHistory.select(client.states(), mapping())
        if (selection.isEmpty) return@flow
        emitAll(client.entityChanges(selection.withAttributes + selection.stateOnly))
    }

    /** From the HA recorder, one day per request pair (climates with attributes, the rest minimal). */
    override suspend fun history(at: List<Long>, sink: suspend (List<Pair<Long, HeatingState>>) -> Unit): Boolean {
        if (at.isEmpty()) return true
        val current = client.states()
        val m = mapping()
        val selection = HaHistory.select(current, m)
        if (selection.isEmpty) return true
        val sorted = at.sorted()
        for (chunk in sorted.groupBy { Math.floorDiv(it, DAY_MS) }.values) {
            val start = Instant.ofEpochMilli(chunk.first())
            val end = Instant.ofEpochMilli(chunk.last() + 1)
            val full = client.history(start, end, selection.withAttributes, attributes = true)
            val minimal = client.history(start, end, selection.stateOnly, attributes = false)
            val snapshots = HaHistory.snapshots(current, JsonArray(full + minimal), chunk)
            sink(snapshots.map { (t, s) -> t to HaStateMapper.map(s, m) })
        }
        return true
    }

    /** `get_schedule_profile` of the room's thermostat (the room ID is its device address). */
    override suspend fun loadProfile(roomId: String, index: String, profileId: String): HeatingProfile {
        val response = client.callService(
            "homematicip_local", "get_schedule_profile", HaSchedule.request(mappedDevice(roomId), index),
            returnResponse = true,
        )
        val days = (response as? JsonObject)?.get("service_response") as? JsonObject
            ?: throw HmipClient.HmipException(UiText.Res(R.string.err_profile_mismatch))
        return HaSchedule.parse(days, roomId, index)
    }

    /**
     * `set_schedule_profile`; the integration writes to the CCU in the background, so this waits
     * until a read gives the new days (or the time is up) before the repository's read-back compare.
     */
    override suspend fun saveProfile(profile: HeatingProfile) {
        val device = mappedDevice(profile.groupId)
        client.callService("homematicip_local", "set_schedule_profile", HaSchedule.saveRequest(device, profile))
        repeat(READ_BACK_TRIES) {
            val stored = loadProfile(profile.groupId, profile.index, profile.profileId.orEmpty())
            if (profile.days.all { (day, d) -> stored.days[day] == d }) return
            delay(READ_BACK_DELAY_MS)
        }
    }

    override fun parseBackup(raw: JsonObject, roomId: String, index: String): HeatingProfile =
        HaSchedule.parse(raw, roomId, index)

    /** Homematic(IP) Local keeps no profile names (`P1`…`P6` only). */
    override suspend fun renameProfile(current: HeatingProfile, name: String) = unsupported()

    /**
     * `climate.set_preset_mode week_program_n` (aiohomematic: writes ACTIVE_PROFILE, switches to
     * auto). Only when the entity offers that preset; then waits for the read-back.
     */
    override suspend fun activateProfile(roomId: String, index: String) {
        val states = client.states()
        val entity = HaStateMapper.climateEntity(states, mapping(), roomId)
            ?: throw HmipClient.HmipException(UiText.Res(R.string.err_ha_room_unmapped))
        if (HaWrites.profilePreset(index) !in HaStateMapper.presetModes(states, mapping(), roomId)) {
            throw HmipClient.HmipException(UiText.Res(R.string.err_ha_profile_switch_unavailable))
        }
        client.callService("climate", "set_preset_mode", HaWrites.presetMode(entity, index))
        if (!awaitRoom(roomId) { it?.activeProfile == index }) {
            throw HmipClient.HmipException(UiText.Res(R.string.err_ha_profile_not_activated))
        }
    }

    /** `hvac_mode` heat first: a setpoint in auto mode would only last until the next switch point. */
    override suspend fun setManual(roomId: String, temperature: Double) {
        require(temperature in MIN_SETPOINT..MAX_SETPOINT) { "Setpoint $temperature out of range" }
        val entity = climateEntity(roomId)
        client.callService("climate", "set_hvac_mode", HaWrites.hvacMode(entity, HaWrites.HEAT))
        client.callService("climate", "set_temperature", HaWrites.temperature(entity, temperature))
        awaitRoom(roomId) { ManualMode.applied(it, temperature) }
    }

    override suspend fun setAutomatic(roomId: String) {
        client.callService("climate", "set_hvac_mode", HaWrites.hvacMode(climateEntity(roomId), HaWrites.AUTO))
        awaitRoom(roomId) { it?.controlMode == ControlMode.AUTOMATIC }
    }

    private fun mappedDevice(roomId: String): String =
        roomId.takeIf { id -> mapping().rooms.any { HaStateMapper.roomId(it.climate) == id } }
            ?: throw HmipClient.HmipException(UiText.Res(R.string.err_ha_room_unmapped))

    private suspend fun climateEntity(roomId: String): String =
        HaStateMapper.climateEntity(client.states(), mapping(), roomId)
            ?: throw HmipClient.HmipException(UiText.Res(R.string.err_ha_room_unmapped))

    /**
     * HA updates the entity only after the CCU confirms, so the caller's single read-back could see
     * the old state. Waits until [done] holds or the time is up; the caller then compares anyway.
     */
    private suspend fun awaitRoom(roomId: String, done: (Room?) -> Boolean): Boolean {
        repeat(READ_BACK_TRIES) {
            if (done(fetchState().rooms.firstOrNull { it.id == roomId })) return true
            delay(READ_BACK_DELAY_MS)
        }
        return false
    }

    private fun unsupported(): Nothing = throw UnsupportedOperationException("Not available via Home Assistant yet")

    companion object {
        private const val DAY_MS = 24 * 3_600_000L
        private const val READ_BACK_TRIES = 8
        private const val READ_BACK_DELAY_MS = 1_500L
        /** Hard limits of the Homematic thermostats, independent of what the entity reports. */
        private const val MIN_SETPOINT = 4.5
        private const val MAX_SETPOINT = 30.5

        val CAPABILITIES = SourceCapabilities(
            circuitValves = true, readProfiles = true, writeProfiles = true, renameProfiles = false, activateProfile = true,
            manualMode = true, faults = true, deviceDiagnostics = false,
        )
    }
}
