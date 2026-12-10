/*
 * PureHeat – Copyright 2026 Christian Plagens
 * Licensed under the Apache License, Version 2.0 (see LICENSE.md).
 * SPDX-License-Identifier: Apache-2.0
 */
package de.cplagens.pureheat.data.source

import de.cplagens.pureheat.ha.HaClient
import de.cplagens.pureheat.ha.HaHistory
import de.cplagens.pureheat.ha.HaMapping
import de.cplagens.pureheat.ha.HaStateMapper
import de.cplagens.pureheat.hmip.HeatingProfile
import de.cplagens.pureheat.hmip.HeatingState
import kotlinx.serialization.json.JsonArray
import java.time.Instant

/**
 * Home Assistant with the Homematic(IP) Local integration, **read-only** for now (concept phase 2):
 * profiles and manual mode follow in later phases, so the UI hides them via [capabilities] and the
 * write calls refuse.
 */
class HomeAssistantSource(
    private val client: HaClient,
    private val mapping: () -> HaMapping,
) : HeatingSource {

    override val capabilities = CAPABILITIES

    override suspend fun fetchState(): HeatingState = HaStateMapper.map(client.states(), mapping())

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

    override suspend fun loadProfile(roomId: String, index: String, profileId: String): HeatingProfile = unsupported()
    override suspend fun saveProfile(profile: HeatingProfile) = unsupported()
    override suspend fun renameProfile(current: HeatingProfile, name: String) = unsupported()
    override suspend fun activateProfile(roomId: String, index: String) = unsupported()
    override suspend fun setManual(roomId: String, temperature: Double) = unsupported()
    override suspend fun setAutomatic(roomId: String) = unsupported()

    private fun unsupported(): Nothing = throw UnsupportedOperationException("Not available via Home Assistant yet")

    companion object {
        private const val DAY_MS = 24 * 3_600_000L

        val CAPABILITIES = SourceCapabilities(
            circuitValves = true, readProfiles = false, writeProfiles = false, activateProfile = false,
            manualMode = false, faults = true, deviceDiagnostics = false,
        )
    }
}
