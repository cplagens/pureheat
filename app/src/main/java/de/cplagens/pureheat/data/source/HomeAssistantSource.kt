/*
 * PureHeat – Copyright 2026 Christian Plagens
 * Licensed under the Apache License, Version 2.0 (see LICENSE.md).
 * SPDX-License-Identifier: Apache-2.0
 */
package de.cplagens.pureheat.data.source

import de.cplagens.pureheat.ha.HaClient
import de.cplagens.pureheat.ha.HaMapping
import de.cplagens.pureheat.ha.HaStateMapper
import de.cplagens.pureheat.hmip.HeatingProfile
import de.cplagens.pureheat.hmip.HeatingState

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

    override suspend fun loadProfile(roomId: String, index: String, profileId: String): HeatingProfile = unsupported()
    override suspend fun saveProfile(profile: HeatingProfile) = unsupported()
    override suspend fun renameProfile(current: HeatingProfile, name: String) = unsupported()
    override suspend fun activateProfile(roomId: String, index: String) = unsupported()
    override suspend fun setManual(roomId: String, temperature: Double) = unsupported()
    override suspend fun setAutomatic(roomId: String) = unsupported()

    private fun unsupported(): Nothing = throw UnsupportedOperationException("Not available via Home Assistant yet")

    companion object {
        val CAPABILITIES = SourceCapabilities(
            circuitValves = true, readProfiles = false, writeProfiles = false, activateProfile = false,
            manualMode = false, faults = true, deviceDiagnostics = false,
        )
    }
}
