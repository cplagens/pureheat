/*
 * PureHeat – Copyright 2026 Christian Plagens
 * Licensed under the Apache License, Version 2.0 (see LICENSE.md).
 * SPDX-License-Identifier: Apache-2.0
 */
package de.cplagens.pureheat.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.cplagens.pureheat.PureHeatApp
import de.cplagens.pureheat.data.source.Login
import de.cplagens.pureheat.ha.HaAutoMapping
import de.cplagens.pureheat.ha.HaClient
import de.cplagens.pureheat.ha.HaHttp
import de.cplagens.pureheat.ha.HaMapping
import de.cplagens.pureheat.ha.HaMappingEdit
import de.cplagens.pureheat.ha.HaSensor
import de.cplagens.pureheat.ha.HaSensorKind
import de.cplagens.pureheat.ha.HaStateMapper
import de.cplagens.pureheat.ha.HaWindow
import de.cplagens.pureheat.hmip.HeatingCircuit
import de.cplagens.pureheat.hmip.toUiText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

data class HaMappingState(
    val loading: Boolean = true,
    val error: UiText? = null,
    /** Edited copy; stored only on save. */
    val mapping: HaMapping? = null,
    /** Circuit address → what HA reports now (null: no longer reported). */
    val circuits: List<Pair<String, HeatingCircuit?>> = emptyList(),
    /** Window contact key → what HA reports now (null: no longer reported). */
    val windows: List<Pair<String, HaWindow?>> = emptyList(),
    val temperatureSensors: List<HaSensor> = emptyList(),
    val humiditySensors: List<HaSensor> = emptyList(),
    val changed: Boolean = false,
    /** Auto-mapping from areas and names; [HaMappingViewModel.suggest] fills the gaps from it. */
    val proposal: HaMapping? = null,
    /** Assignments added by the last [HaMappingViewModel.suggest] (0: nothing found), null: not run. */
    val suggested: Int? = null,
)

/**
 * Mapping screen of the Home Assistant source: which floor heating circuit belongs to which room and
 * which sensors give the outside values. Reads `/api/states` once; writes only the local mapping.
 */
class HaMappingViewModel(app: Application) : AndroidViewModel(app) {
    private val logins = (app as PureHeatApp).logins
    private val _ui = MutableStateFlow(HaMappingState())
    val ui: StateFlow<HaMappingState> = _ui.asStateFlow()

    init {
        load()
    }

    private fun load() {
        val login = logins.load() as? Login.HomeAssistant ?: return
        _ui.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            try {
                val c = login.creds
                val client = HaClient(c.baseUrl, c.token, HaHttp.client(c.pin))
                val states = client.states()
                val entities = states.mapNotNull { it as? JsonObject }
                val proposal = HaAutoMapping.propose(states, client.areas())
                val reported = HaStateMapper.circuits(entities)
                val windows = HaStateMapper.windows(entities)
                // Keep edits made before a reload.
                val mapping = _ui.value.mapping ?: login.mapping
                _ui.update {
                    it.copy(
                        loading = false,
                        mapping = mapping,
                        proposal = proposal,
                        circuits = HaMappingEdit.circuitAddresses(mapping, reported.keys).map { a -> a to reported[a] },
                        windows = HaMappingEdit.windowKeys(mapping, windows.keys).map { k -> k to windows[k] }
                            .sortedBy { (k, w) -> (w?.label ?: k).lowercase() },
                        temperatureSensors = HaMappingEdit.sensors(states, HaSensorKind.TEMPERATURE),
                        humiditySensors = HaMappingEdit.sensors(states, HaSensorKind.HUMIDITY),
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(loading = false, error = e.toUiText(), mapping = it.mapping ?: login.mapping) }
            }
        }
    }

    /** Drops unsaved edits and reads HA again (screen left). */
    fun reload() {
        _ui.value = HaMappingState()
        load()
    }

    fun assign(circuit: String, roomClimate: String?) = edit { HaMappingEdit.assign(it, circuit, roomClimate) }

    fun assignWindow(window: String, roomClimate: String?) = edit { HaMappingEdit.assignWindow(it, window, roomClimate) }

    /** Fills unassigned circuits, contacts and empty outside sensors from the proposal; keeps the rest. */
    fun suggest() {
        val s = _ui.value
        val current = s.mapping ?: return
        val proposal = s.proposal ?: return
        val filled = HaAutoMapping.fillGaps(current, proposal)
        val added = assignments(filled) - assignments(current)
        _ui.update { it.copy(mapping = filled, changed = it.changed || added > 0, suggested = added) }
    }

    private fun assignments(m: HaMapping) = m.rooms.sumOf { it.circuits.size + it.windows.size } +
        listOfNotNull(m.outsideTemperature, m.outsideHumidity).size

    fun setOutsideTemperature(entityId: String?) = edit { it.copy(outsideTemperature = entityId) }

    fun setOutsideHumidity(entityId: String?) = edit { it.copy(outsideHumidity = entityId) }

    /** Stores the mapping; the repository builds a new source from it on the next fetch. */
    fun save() {
        val mapping = _ui.value.mapping ?: return
        logins.saveHaMapping(mapping)
        _ui.update { it.copy(changed = false) }
    }

    private fun edit(change: (HaMapping) -> HaMapping) =
        _ui.update { s -> s.mapping?.let { s.copy(mapping = change(it), changed = true) } ?: s }
}
