/*
 * PureHeat – Copyright 2026 Christian Plagens
 * Licensed under the Apache License, Version 2.0 (see LICENSE.md).
 * SPDX-License-Identifier: Apache-2.0
 */
package de.cplagens.pureheat.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.cplagens.pureheat.R
import de.cplagens.pureheat.ha.HaMappingEdit
import de.cplagens.pureheat.ha.HaSensor
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Home Assistant mapping: assigns the floor heating circuits to rooms (the link lives in the CCU and
 * is not visible in HA) and picks the outside sensors. Laid out like the room order screen.
 */
@Composable
fun HaMappingScreen(vm: HaMappingViewModel, onBack: () -> Unit, onSaved: () -> Unit, modifier: Modifier = Modifier) {
    val s by vm.ui.collectAsStateWithLifecycle()
    val mapping = s.mapping
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onBack, contentPadding = PaddingValues(0.dp)) { Text(stringResource(R.string.back)) }
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.ha_mapping_title), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                TextButton(onClick = { vm.save(); onSaved() }, enabled = s.changed) { Text(stringResource(R.string.save)) }
            }
            if (s.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            s.error?.let { Text(it.asString(), color = MaterialTheme.colorScheme.error) }
        }
        if (mapping == null) return@LazyColumn

        if (s.proposal != null) {
            item {
                OutlinedButton(onClick = vm::suggest) { Text(stringResource(R.string.ha_mapping_suggest)) }
                Text(
                    when (val n = s.suggested) {
                        null -> stringResource(R.string.ha_mapping_suggest_hint)
                        0 -> stringResource(R.string.ha_mapping_suggest_none)
                        else -> stringResource(R.string.ha_mapping_suggest_done, n)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        item {
            Text(stringResource(R.string.ha_mapping_circuits), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(if (s.circuits.isEmpty() && !s.loading) R.string.ha_mapping_no_circuits else R.string.ha_mapping_circuits_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        val roomOptions = listOf<Pair<String?, String>>(null to "") + mapping.rooms.map { it.climate to it.label.trim() }
        items(s.circuits, key = { it.first }) { (address, circuit) ->
            val device = circuit?.deviceType ?: address.substringBefore(':')
            val channel = address.substringAfter(':', "").toIntOrNull() ?: 0
            val detail = when {
                circuit == null -> stringResource(R.string.ha_mapping_gone)
                circuit.valvePosition != null -> stringResource(R.string.ha_mapping_valve, (circuit.valvePosition * 100).roundToInt())
                else -> null
            }
            val room = HaMappingEdit.roomOf(mapping, address)
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 4.dp)) {
                    Text(stringResource(R.string.ha_mapping_circuit, device, channel), style = MaterialTheme.typography.titleSmall)
                    if (detail != null) {
                        Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Picker(
                        selected = room,
                        options = roomOptions,
                        emptyLabel = stringResource(R.string.ha_mapping_unassigned),
                        onSelect = { vm.assign(address, it) },
                    )
                }
            }
        }

        item {
            Text(stringResource(R.string.ha_mapping_windows), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(if (s.windows.isEmpty() && !s.loading) R.string.ha_mapping_no_windows else R.string.ha_mapping_windows_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        items(s.windows, key = { "w:" + it.first }) { (key, window) ->
            val detail = when (window?.state) {
                null -> if (window == null) stringResource(R.string.ha_mapping_gone) else null
                "OPEN" -> stringResource(R.string.ha_mapping_window_open)
                "TILTED" -> stringResource(R.string.ha_mapping_window_tilted)
                else -> stringResource(R.string.ha_mapping_window_closed)
            }
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 4.dp)) {
                    Text(window?.label ?: key, style = MaterialTheme.typography.titleSmall)
                    if (detail != null) {
                        Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Picker(
                        selected = HaMappingEdit.roomOfWindow(mapping, key),
                        options = roomOptions,
                        emptyLabel = stringResource(R.string.ha_mapping_unassigned),
                        onSelect = { vm.assignWindow(key, it) },
                    )
                }
            }
        }

        item {
            Text(stringResource(R.string.ha_mapping_outside), style = MaterialTheme.typography.titleMedium)
        }
        item {
            SensorCard(stringResource(R.string.ha_mapping_outside_temperature), mapping.outsideTemperature, s.temperatureSensors, "°C", vm::setOutsideTemperature)
        }
        item {
            SensorCard(stringResource(R.string.ha_mapping_outside_humidity), mapping.outsideHumidity, s.humiditySensors, "%", vm::setOutsideHumidity)
        }
    }
}

@Composable
private fun SensorCard(title: String, selected: String?, sensors: List<HaSensor>, unit: String, onSelect: (String?) -> Unit) {
    val options = listOf<Pair<String?, String>>(null to "") + sensors.map { s ->
        s.entityId to (s.value?.let { "${s.label} (${String.format(Locale.getDefault(), "%.1f", it)} $unit)" } ?: s.label)
    } + listOfNotNull(selected?.takeIf { id -> sensors.none { it.entityId == id } }?.let { it to it })
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 4.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Picker(selected, options, stringResource(R.string.ha_mapping_none), onSelect)
        }
    }
}

/** Text button with the current choice that opens a menu; key null = the [emptyLabel] entry. */
@Composable
private fun Picker(selected: String?, options: List<Pair<String?, String>>, emptyLabel: String, onSelect: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    fun label(key: String?, text: String) = if (key == null) emptyLabel else text
    Box {
        TextButton(onClick = { open = true }, contentPadding = PaddingValues(0.dp)) {
            Text(options.firstOrNull { it.first == selected }?.let { label(it.first, it.second) } ?: emptyLabel)
            Text(" ▾")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            for ((key, text) in options) {
                DropdownMenuItem(
                    text = { Text(label(key, text)) },
                    onClick = { open = false; onSelect(key) },
                )
            }
        }
    }
}
