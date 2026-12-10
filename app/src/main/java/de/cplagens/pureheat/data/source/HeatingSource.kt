/*
 * PureHeat – Copyright 2026 Christian Plagens
 * Licensed under the Apache License, Version 2.0 (see LICENSE.md).
 * SPDX-License-Identifier: Apache-2.0
 */
package de.cplagens.pureheat.data.source

import de.cplagens.pureheat.hmip.HeatingProfile
import de.cplagens.pureheat.hmip.HeatingState

/**
 * Where the heating state comes from, at domain level: everything below [HeatingState] (history,
 * models, probe run, comfort planner) doesn't care. Today only the Homematic IP cloud
 * ([HmipCloudSource], also used for the demo); a local source can follow without touching the rest.
 *
 * Write calls only where the user asked for them, always behind a confirmation in the UI.
 */
interface HeatingSource {
    /** Which features the UI may offer for this source. */
    val capabilities: SourceCapabilities

    suspend fun fetchState(): HeatingState

    /**
     * Past states at the times [at] (ascending), handed to [sink] in chunks of at most a day so the
     * caller can store them as they come. Returns false if the source keeps no history (the cloud).
     */
    suspend fun history(at: List<Long>, sink: suspend (List<Pair<Long, HeatingState>>) -> Unit): Boolean = false

    suspend fun loadProfile(roomId: String, index: String, profileId: String): HeatingProfile

    /** Writes the days of [profile]; the caller reads back and compares. */
    suspend fun saveProfile(profile: HeatingProfile)

    /** Writes [current] unchanged except for its name. */
    suspend fun renameProfile(current: HeatingProfile, name: String)

    suspend fun activateProfile(roomId: String, index: String)

    /** Fixed [temperature] that stays; the weekly profile is paused. */
    suspend fun setManual(roomId: String, temperature: Double)

    /** Back to the weekly profile. */
    suspend fun setAutomatic(roomId: String)
}

data class SourceCapabilities(
    /** Per-channel valve of the floor heating actuator. */
    val circuitValves: Boolean,
    val readProfiles: Boolean,
    val writeProfiles: Boolean,
    val activateProfile: Boolean,
    val manualMode: Boolean,
    val faults: Boolean,
    val deviceDiagnostics: Boolean,
) {
    companion object {
        val ALL = SourceCapabilities(
            circuitValves = true, readProfiles = true, writeProfiles = true, activateProfile = true,
            manualMode = true, faults = true, deviceDiagnostics = true,
        )
    }
}
