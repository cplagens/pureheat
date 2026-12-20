/*
 * PureHeat – Copyright 2026 Christian Plagens
 * Licensed under the Apache License, Version 2.0 (see LICENSE.md).
 * SPDX-License-Identifier: Apache-2.0
 */
package de.cplagens.pureheat.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import de.cplagens.pureheat.data.RoomOrder
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import de.cplagens.pureheat.R
import de.cplagens.pureheat.data.history.AiringAdvice
import de.cplagens.pureheat.data.model.RoomInsight
import de.cplagens.pureheat.hmip.ControlMode
import de.cplagens.pureheat.hmip.Fault
import de.cplagens.pureheat.hmip.ManualMode
import de.cplagens.pureheat.hmip.FaultKind.Severity
import de.cplagens.pureheat.hmip.HeatingCircuit
import de.cplagens.pureheat.hmip.Room
import de.cplagens.pureheat.data.savings.ValveHours
import java.text.DateFormat
import java.util.Date
import kotlin.math.abs
import kotlin.math.roundToInt

internal val HeatingColor = Color(0xFFE65100)

@Composable
fun DashboardScreen(
    state: UiState.Dashboard,
    onRefresh: () -> Unit,
    onLogout: () -> Unit,
    onOpenProfile: (roomId: String) -> Unit,
    onOpenHistory: (roomId: String) -> Unit,
    onOpenHelp: () -> Unit,
    onOpenInfo: () -> Unit,
    modifier: Modifier = Modifier,
    roomOrder: List<String> = emptyList(),
    hiddenRooms: Set<String> = emptySet(),
    onOpenOrder: () -> Unit = {},
    onOpenHaMapping: () -> Unit = {},
) {
    var openFault by remember { mutableStateOf<Fault?>(null) }
    openFault?.let { FaultDialog(it, onDismiss = { openFault = null }) }
    val faults = state.state?.faults.orEmpty()
    val rooms = RoomOrder.arrange(state.state?.rooms.orEmpty(), { it.id }, { it.label }, roomOrder)
        .filter { it.id !in hiddenRooms }

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineSmall)
                    val open = state.state?.roomsHeating
                    val subtitle = listOfNotNull(
                        open?.let { pluralStringResource(R.plurals.rooms_valve_open, it, it) },
                        state.lastUpdated?.let { DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(it)) },
                    ).joinToString(" · ")
                    if (subtitle.isNotEmpty()) Text(subtitle, style = MaterialTheme.typography.bodySmall)
                    // Outside now and the forecast span of the next 24 h (Open-Meteo, rounded location).
                    val outsideLine = listOfNotNull(
                        state.state?.outsideTemperature?.let { stringResource(R.string.outside_now, it) },
                        state.forecastRange?.let { stringResource(R.string.forecast_24h, it.start, it.endInclusive) },
                    ).joinToString(" · ")
                    if (outsideLine.isNotEmpty()) {
                        Text(outsideLine, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    state.valveHours?.let { ValveHoursLine(it) }
                }
                TextButton(onClick = onRefresh, enabled = !state.loading) { Text(stringResource(R.string.refresh)) }
            }
            Row {
                TextButton(onClick = onOpenHelp, contentPadding = PaddingValues(0.dp)) { Text(stringResource(R.string.help)) }
                Spacer(Modifier.width(16.dp))
                TextButton(onClick = onOpenInfo, contentPadding = PaddingValues(0.dp)) { Text(stringResource(R.string.info)) }
                Spacer(Modifier.width(16.dp))
                TextButton(onClick = onOpenOrder, contentPadding = PaddingValues(0.dp)) { Text(stringResource(R.string.room_order)) }
                if (state.homeAssistant) {
                    Spacer(Modifier.width(16.dp))
                    TextButton(onClick = onOpenHaMapping, contentPadding = PaddingValues(0.dp)) { Text(stringResource(R.string.ha_mapping)) }
                }
            }
            if (!state.capabilities.readProfiles) {
                Text(stringResource(R.string.ha_profiles_unavailable), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (state.demo) {
                Text(stringResource(R.string.demo_banner), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.tertiary)
            }
            if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            state.error?.let { Text(it.asString(), color = MaterialTheme.colorScheme.error) }
            // Faults first: a stuck-open circuit or a dead actuator matters more than everything below.
            FaultBanner(faults, onOpen = { openFault = it }, Modifier.padding(top = 8.dp))
            // The demo records nothing in the background.
            if (!state.demo) {
                BatteryHint(Modifier.padding(top = 8.dp))
                NotificationHint(Modifier.padding(top = 8.dp))
            }
        }

        val unassigned = state.state?.unassignedCircuits.orEmpty()
        // The device name only helps to tell actuators apart; with a single one "Channel 4" is enough.
        val showDevice = (rooms.flatMap { it.circuits } + unassigned).map { it.deviceId }.distinct().size > 1

        val outsideVapour = state.state?.let { AiringAdvice.outsideVapour(it.outsideVapour, it.outsideTemperature, it.outsideHumidity) }

        items(rooms, key = { it.id }) { room ->
            RoomCard(
                room,
                showDevice,
                state.history[room.id],
                outsideVapour,
                state.insights[room.id],
                state.lastUpdated ?: System.currentTimeMillis(),
                onOpenProfile = { onOpenProfile(room.id) }
                    .takeIf { state.capabilities.readProfiles || state.capabilities.manualMode },
                modeOnly = !state.capabilities.readProfiles,
                onOpenHistory = { onOpenHistory(room.id) },
                faults = faults,
                onOpenFault = { openFault = it },
            )
        }

        if (unassigned.isNotEmpty()) {
            item { Text(stringResource(R.string.unassigned_circuits), style = MaterialTheme.typography.titleMedium) }
            items(unassigned, key = { "${it.deviceId}-${it.channelIndex}" }) {
                CircuitRow(it, showDevice, faults.filter { f -> f.matches(it) }, onOpenFault = { f -> openFault = f })
            }
        }

        item {
            TextButton(onClick = onLogout) { Text(stringResource(R.string.logout)) }
        }
    }
}

@Composable
private fun RoomCard(
    room: Room,
    showDevice: Boolean,
    history: RoomHistory?,
    /** Outside water vapour in g/m³, for the airing hint of humid rooms. */
    outsideVapour: Double?,
    insight: RoomInsight?,
    now: Long,
    /** Null when the source can neither read profiles nor set the mode. */
    onOpenProfile: (() -> Unit)?,
    /** The profile screen only offers the manual mode (Home Assistant for now). */
    modeOnly: Boolean,
    onOpenHistory: () -> Unit,
    faults: List<Fault>,
    onOpenFault: (Fault) -> Unit,
) {
    val ctx = LocalContext.current
    // While a circuit of this room is faulty its valve value can't be trusted (stuck open at "0 %").
    val roomError = faults.any { f -> f.kind.severity == Severity.ERROR && room.circuits.any { f.matches(it) } }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Card(
        colors = if (room.isHeating) {
            CardDefaults.cardColors(containerColor = HeatingColor.copy(alpha = 0.12f))
        } else {
            CardDefaults.cardColors()
        },
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(room.label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                // "Valve open" rather than "heating": the system only knows the valve position,
                // not whether warm water actually flows (stuck valve pin, cold supply, …).
                if (roomError) {
                    Text(stringResource(R.string.fault_badge), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelLarge)
                } else if (room.isHeating) {
                    Text(stringResource(R.string.valve_open), color = HeatingColor, style = MaterialTheme.typography.labelLarge)
                }
            }
            Text(
                buildString {
                    append(stringResource(R.string.room_values, room.actualTemperature.fmtTemp(), room.setPointTemperature.fmtTemp()))
                    room.humidity?.let { append(stringResource(R.string.room_humidity, it)) }
                    if (room.windowState == "OPEN") append(stringResource(R.string.room_window_contact_open))
                },
                style = MaterialTheme.typography.bodyMedium,
            )
            // Humid room: does airing dry it now? Not for rooms described without windows.
            if (history?.hasWindows != false) {
                when (AiringAdvice.advise(room.actualTemperature, room.humidity, outsideVapour)) {
                    AiringAdvice.Advice.HELPS -> R.string.airing_helps
                    AiringAdvice.Advice.NOT_NOW -> R.string.airing_not_now
                    null -> null
                }?.let { Text(stringResource(it), style = MaterialTheme.typography.bodySmall, color = muted) }
            }
            if (room.controlMode == ControlMode.MANUAL) {
                Text(
                    stringResource(R.string.manual_badge, room.setPointTemperature ?: ManualMode.DEFAULT),
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.labelLarge,
                )
            }
            if (room.circuits.isEmpty()) {
                room.valvePosition?.let { ValveBar(stringResource(R.string.valve_room), it) }
            } else {
                room.circuits.forEach { c -> CircuitRow(c, showDevice, faults.filter { it.matches(c) }, onOpenFault) }
            }
            history?.stalled?.let { stalled ->
                val hours = (now - stalled.openSince) / (60 * 60 * 1000.0)
                Text(
                    stringResource(R.string.stalled_warning, hours, stalled.temperatureRise),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            RoomHistoryChart(
                history?.samples.orEmpty(),
                now,
                Modifier.fillMaxWidth().clickable(onClick = onOpenHistory),
                windows = history?.windows.orEmpty(),
                bathing = history?.bathing.orEmpty(),
            )
            WindowTexts.dashboardLine(ctx, history?.windows.orEmpty())?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = muted)
            }
            // Rooms without a thermometer (towel radiators) have nothing to learn from.
            if (room.actualTemperature != null) {
                ModelTexts.activeSummary(ctx, insight)?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = muted) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                TextButton(onClick = onOpenHistory, contentPadding = PaddingValues(0.dp)) { Text(stringResource(R.string.history_link)) }
                if (onOpenProfile != null && (modeOnly || room.profiles.isNotEmpty())) {
                    TextButton(onClick = onOpenProfile, contentPadding = PaddingValues(0.dp)) {
                        Text(stringResource(if (modeOnly) R.string.mode_link else R.string.profile_link))
                    }
                }
            }
        }
    }
}

@Composable
private fun CircuitRow(circuit: HeatingCircuit, showDevice: Boolean, faults: List<Fault>, onOpenFault: (Fault) -> Unit) {
    val name = buildString {
        append(circuit.channelLabel ?: stringResource(R.string.channel_n, circuit.channelIndex))
        if (showDevice) append(" · ${circuit.deviceLabel}")
    }
    val position = circuit.valvePosition
    if (position != null) ValveBar(name, position)
    if (faults.isNotEmpty()) {
        faults.forEach { FaultRow(name, it, onOpenFault) }
    } else if (position == null) {
        Text(
            stringResource(R.string.channel_state, name, circuit.valveState ?: stringResource(R.string.unknown)),
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun ValveBar(label: String, position: Double) {
    Column {
        Row {
            Text(label, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.percent, (position * 100).toInt()), style = MaterialTheme.typography.bodySmall)
        }
        LinearProgressIndicator(
            progress = { position.toFloat().coerceIn(0f, 1f) },
            color = HeatingColor,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun Double?.fmtTemp(): String = this?.let { stringResource(R.string.temp_c, it) } ?: "–"

/**
 * Step 7: "Heating time, 7 days: 42 valve hours · 18 % less than the week before (weather-adjusted)".
 * Hidden until a few hours have been recorded; the comparison only when both weeks are usable.
 */
@Composable
private fun ValveHoursLine(cmp: ValveHours.Comparison) {
    if (cmp.current.coverage < MIN_LINE_COVERAGE) return
    val change = cmp.change
    val parts = listOfNotNull(
        stringResource(R.string.valve_hours_week, cmp.current.valveHours),
        change?.let {
            val pct = (abs(it) * 100).roundToInt()
            when {
                pct < SAME_PERCENT -> stringResource(R.string.valve_hours_same)
                it < 0 -> stringResource(R.string.valve_hours_less, pct)
                else -> stringResource(R.string.valve_hours_more, pct)
            }
        },
    )
    Text(parts.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** A day of recordings before the line shows up. */
private const val MIN_LINE_COVERAGE = 1.0 / 7
/** Changes below this count as "about the same" (noise of the model-free comparison). */
internal const val SAME_PERCENT = 3
