/*
 * PureHeat – Copyright 2026 Christian Plagens
 * Licensed under the Apache License, Version 2.0 (see LICENSE.md).
 * SPDX-License-Identifier: Apache-2.0
 */
package de.cplagens.pureheat.data.source

import de.cplagens.pureheat.data.CredentialStore
import de.cplagens.pureheat.data.Credentials
import de.cplagens.pureheat.data.demo.DemoHome
import de.cplagens.pureheat.ha.HaCredentialStore
import de.cplagens.pureheat.ha.HaCredentials
import de.cplagens.pureheat.ha.HaMapping
import de.cplagens.pureheat.ha.HaMappingEdit
import de.cplagens.pureheat.ha.HaMappingStore

/** The active data source with what it needs to connect. At most one is stored at a time. */
sealed interface Login {
    val demo: Boolean get() = false

    data class Cloud(val creds: Credentials) : Login {
        override val demo get() = DemoHome.isDemo(creds.sgtin)
    }

    /** Only complete with a confirmed [mapping]; without it the setup is not finished. */
    data class HomeAssistant(val creds: HaCredentials, val mapping: HaMapping) : Login
}

/**
 * One place for "who is logged in": the Homematic IP cloud (incl. demo) or Home Assistant.
 * The cloud wins if both were somehow stored; [clear] drops everything (logout).
 */
class LoginStore(
    private val cloud: CredentialStore,
    private val ha: HaCredentialStore,
    private val haMapping: HaMappingStore,
) {
    fun load(): Login? = cloud.load()?.let(Login::Cloud) ?: loadHomeAssistant()

    private fun loadHomeAssistant(): Login.HomeAssistant? {
        val creds = ha.load() ?: return null
        val mapping = haMapping.load() ?: return null
        return Login.HomeAssistant(creds, mapping)
    }

    fun saveCloud(creds: Credentials) {
        clearHomeAssistant()
        cloud.save(creds)
    }

    fun saveHomeAssistant(creds: HaCredentials, mapping: HaMapping) {
        cloud.clear()
        ha.save(creds)
        haMapping.save(mapping)
    }

    /** Mapping screen: replaces the mapping of the stored Home Assistant login (no-op without one). */
    fun saveHaMapping(mapping: HaMapping) {
        if (ha.load() != null && mapping.rooms.isNotEmpty()) haMapping.save(mapping)
    }

    /** The stored mapping, also without a Home Assistant login (restored from an export). */
    fun haMapping(): HaMapping? = haMapping.load()

    /**
     * Import: with a Home Assistant login the saved mapping is laid over the current one (only
     * known thermostats); without one it is kept as is for the next setup. Cleared on logout and
     * on a cloud login.
     */
    fun restoreHaMapping(saved: HaMapping) {
        val current = if (ha.load() != null) haMapping.load() else null
        val merged = current?.let { HaMappingEdit.restore(it, saved) } ?: saved
        if (merged.rooms.isNotEmpty()) haMapping.save(merged)
    }

    fun clear() {
        cloud.clear()
        clearHomeAssistant()
    }

    private fun clearHomeAssistant() {
        ha.clear()
        haMapping.clear()
    }
}
