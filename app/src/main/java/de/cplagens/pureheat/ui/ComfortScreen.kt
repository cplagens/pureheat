/*
 * PureHeat – Copyright 2026 Christian Plagens
 * Licensed under the Apache License, Version 2.0 (see LICENSE.md).
 * SPDX-License-Identifier: Apache-2.0
 */
package de.cplagens.pureheat.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.cplagens.pureheat.R
import de.cplagens.pureheat.data.comfort.ComfortEditing
import de.cplagens.pureheat.data.comfort.ComfortPreset
import de.cplagens.pureheat.data.comfort.ComfortReview
import de.cplagens.pureheat.data.comfort.ComfortSuggestion
import de.cplagens.pureheat.hmip.ProfileDay
import de.cplagens.pureheat.hmip.ProfileRef
import de.cplagens.pureheat.hmip.Room
import de.cplagens.pureheat.hmip.Weekday
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Step 6: when should the room be warm? Same week view and day editor as the heating profile, but
 * the bars are comfort windows. Saved on the phone only; nothing is written to the heating.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ComfortScreen(
    room: Room,
    /** All rooms; the others are targets for "Copy to other rooms". */
    allRooms: List<Room>,
    vm: ComfortViewModel,
    onBack: () -> Unit,
    /** Hands the suggested days of the active profile to the profile editor (not saved there yet). */
    onApplySuggestion: (ProfileRef, Map<Weekday, ProfileDay>) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by vm.ui.collectAsStateWithLifecycle()
    LaunchedEffect(room.id) { vm.start(room) }
    var expandedDay by rememberSaveable { mutableStateOf<Weekday?>(null) }
    var copyDay by rememberSaveable { mutableStateOf<Weekday?>(null) }
    val week = state.edited
    val otherRooms = allRooms.filter { it.id != room.id }

    copyDay?.let { day ->
        CopyToRoomsDialog(
            day = day,
            otherRooms = otherRooms,
            onConfirm = { rooms, days ->
                vm.copyToRooms(rooms, days)
                copyDay = null
            },
            onDismiss = { copyDay = null },
        )
    }

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onBack, contentPadding = PaddingValues(0.dp)) { Text(stringResource(R.string.back)) }
                Spacer(Modifier.width(8.dp))
                Text(room.label.trim(), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            }
            Text(stringResource(R.string.comfort_title), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(R.string.comfort_intro),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
            state.error?.let { Text(it.asString(), color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp)) }
            state.message?.let { Text(it.asString(), color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 8.dp)) }
        }

        if (week != null) {
            item {
                val days = week.mapValues { ComfortEditing.toProfileDay(it.value) }
                val range = temperatureRange(days.values)
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(stringResource(R.string.comfort_week_hint), style = MaterialTheme.typography.labelLarge)
                        HourAxis(Modifier.padding(start = 32.dp))
                        Weekday.entries.forEach { day ->
                            val d = days[day]
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.clickable { expandedDay = if (expandedDay == day) null else day },
                            ) {
                                Text(
                                    stringResource(day.shortRes),
                                    fontWeight = if (expandedDay == day) FontWeight.Bold else FontWeight.Normal,
                                    modifier = Modifier.width(32.dp),
                                )
                                if (d != null) {
                                    DayBar(d, range, Modifier.weight(1f).height(28.dp))
                                } else {
                                    Text(stringResource(R.string.comfort_day_empty), style = MaterialTheme.typography.bodySmall)
                                }
                            }
                            if (expandedDay == day) {
                                Text(stringResource(R.string.comfort_presets), style = MaterialTheme.typography.labelLarge)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    PresetButton(R.string.comfort_preset_workday) { vm.applyPreset(day, ComfortPreset.WORKDAY) }
                                    PresetButton(R.string.comfort_preset_home_office) { vm.applyPreset(day, ComfortPreset.HOME_OFFICE) }
                                    PresetButton(R.string.comfort_preset_weekend) { vm.applyPreset(day, ComfortPreset.WEEKEND) }
                                }
                                if (d != null) {
                                    DayEditor(
                                        day = day,
                                        value = d,
                                        range = range,
                                        room = room,
                                        heatUpRate = null,
                                        onChange = { vm.updateDay(day, ComfortEditing.fromProfileDay(it)) },
                                        onCopy = { targets -> vm.copyDay(day, targets) },
                                        comfort = true,
                                    )
                                    if (otherRooms.isNotEmpty()) {
                                        TextButton(onClick = { copyDay = day }, contentPadding = PaddingValues(0.dp)) {
                                            Text(stringResource(R.string.comfort_copy_rooms))
                                        }
                                    }
                                }
                                HorizontalDivider()
                            }
                        }
                    }
                }
            }

            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button(onClick = vm::save, enabled = state.dirty && !state.loading) { Text(stringResource(R.string.save)) }
                    if (state.dirty && !state.original.isNullOrEmpty()) {
                        TextButton(onClick = vm::discard) { Text(stringResource(R.string.discard)) }
                    }
                }
                if (room.profiles.isNotEmpty()) {
                    TextButton(
                        onClick = { vm.takeOverProfile(room) },
                        enabled = !state.loading,
                        contentPadding = PaddingValues(0.dp),
                    ) { Text(stringResource(R.string.comfort_take_profile)) }
                }
            }

            item {
                val active = room.profiles.firstOrNull { it.index == room.activeProfile }
                ComparisonCard(
                    suggestion = state.suggestion,
                    missing = state.suggestionMissing,
                    onApply = active?.let { ref ->
                        { s: ComfortSuggestion ->
                            // The suggestion belongs to these windows: keep them (local only).
                            if (state.dirty) vm.save()
                            onApplySuggestion(ref, s.profile.filterKeys { it in s.changedDays })
                        }
                    },
                )
            }
        }
    }
}

/** Step 6: the planner's suggestion against the current profile, simulated over the last week. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ComparisonCard(suggestion: ComfortSuggestion?, missing: UiText?, onApply: ((ComfortSuggestion) -> Unit)?) {
    val ctx = LocalContext.current
    val res = LocalResources.current
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.comfort_compare_title), style = MaterialTheme.typography.titleSmall)
            Text(stringResource(R.string.comfort_compare_intro), style = MaterialTheme.typography.bodySmall, color = muted)
            if (suggestion == null) {
                if (missing != null) Text(missing.asString(), style = MaterialTheme.typography.bodySmall)
                else LinearProgressIndicator(Modifier.fillMaxWidth())
                return@Column
            }
            val cur = suggestion.comparison.current
            val sug = suggestion.comparison.suggested
            Text(stringResource(R.string.comfort_compare_kept, (cur.comfortKept * 100).roundToInt(), (sug.comfortKept * 100).roundToInt()))
            Text(stringResource(R.string.comfort_compare_valve, cur.valveHours, sug.valveHours))
            Text(stringResource(R.string.comfort_compare_mean, cur.meanTemperature, sug.meanTemperature))

            val currentColor = MaterialTheme.colorScheme.tertiary
            val suggestedColor = MaterialTheme.colorScheme.primary
            val currentPoints = remember(suggestion) { cur.curve.map { it.time to it.temperature } }
            val suggestedPoints = remember(suggestion) { sug.curve.map { it.time to it.temperature } }
            val temps = currentPoints.map { it.second } + suggestedPoints.map { it.second }
            if (temps.size >= 2) {
                var selected by remember { mutableStateOf<Long?>(null) }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Legend(stringResource(R.string.comfort_compare_legend_current), currentColor, dashed = true)
                    Legend(stringResource(R.string.comfort_compare_legend_suggested), suggestedColor, dashed = false)
                }
                TimeSeriesChart(
                    series = listOf(
                        ChartSeries("current", currentColor, currentPoints, dashed = true),
                        ChartSeries("suggested", suggestedColor, suggestedPoints),
                    ),
                    start = suggestion.start,
                    end = suggestion.end,
                    yMin = floor(temps.min()) - 0.5,
                    yMax = ceil(temps.max()) + 0.5,
                    selected = selected,
                    onSelect = { selected = it },
                    yLabel = { res.getString(R.string.temp_c0, it) },
                    modifier = Modifier.fillMaxWidth().height(140.dp),
                )
                TimeAxis(suggestion.start, suggestion.end)
            }
            Text(
                stringResource(R.string.comfort_compare_changed, suggestion.changedDays.size),
                style = MaterialTheme.typography.bodySmall,
                color = muted,
            )
            if (suggestion.unreachable > 0) {
                Text(
                    stringResource(R.string.comfort_compare_unreachable, suggestion.unreachable),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            if (suggestion.outsideEstimated) {
                Text(
                    stringResource(R.string.comfort_compare_outside_estimated, ComfortReview.FALLBACK_OUTSIDE),
                    style = MaterialTheme.typography.bodySmall,
                    color = muted,
                )
            }
            if (onApply != null && suggestion.changedDays.isNotEmpty()) {
                Button(onClick = { onApply(suggestion) }) { Text(stringResource(R.string.comfort_apply)) }
                Text(stringResource(R.string.comfort_apply_hint), style = MaterialTheme.typography.bodySmall, color = muted)
            }
        }
    }
}

/** Picks the rooms and weekdays (default: the open [day]) that get this room's comfort windows. Local only. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CopyToRoomsDialog(
    day: Weekday,
    otherRooms: List<Room>,
    onConfirm: (List<Room>, Set<Weekday>) -> Unit,
    onDismiss: () -> Unit,
) {
    var selected by rememberSaveable { mutableStateOf(emptyList<String>()) }
    // Saved as names: a list of strings survives the saved-state bundle without custom savers.
    var dayNames by rememberSaveable { mutableStateOf(listOf(day.name)) }
    val days = dayNames.mapNotNull { n -> Weekday.entries.firstOrNull { it.name == n } }.toSet()
    fun setDays(set: Set<Weekday>) { dayNames = set.map { it.name } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.comfort_copy_rooms_title)) },
        text = {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(otherRooms.size) { i ->
                    val r = otherRooms[i]
                    val toggle = { selected = if (r.id in selected) selected - r.id else selected + r.id }
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable(onClick = toggle)) {
                        Checkbox(checked = r.id in selected, onCheckedChange = { toggle() })
                        Text(r.label.trim())
                    }
                }
                item { HorizontalDivider(Modifier.padding(vertical = 4.dp)) }
                item { Text(stringResource(R.string.comfort_copy_rooms_days), style = MaterialTheme.typography.labelLarge) }
                item {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Weekday.entries.forEach { d ->
                            FilterChip(
                                selected = d in days,
                                onClick = { setDays(if (d in days) days - d else days + d) },
                                label = { Text(stringResource(d.shortRes)) },
                            )
                        }
                    }
                }
                item {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = { setDays(Weekday.WORKDAYS) }) { Text(stringResource(R.string.editor_workdays)) }
                        TextButton(onClick = { setDays(Weekday.WEEKEND) }) { Text(stringResource(R.string.editor_weekend)) }
                        TextButton(onClick = { setDays(Weekday.entries.toSet()) }) { Text(stringResource(R.string.editor_all_days)) }
                    }
                }
                item {
                    Text(
                        stringResource(R.string.comfort_copy_rooms_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(otherRooms.filter { it.id in selected }, days) },
                enabled = selected.isNotEmpty() && days.isNotEmpty(),
            ) { Text(stringResource(R.string.comfort_copy_rooms_confirm)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun PresetButton(label: Int, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, contentPadding = PaddingValues(horizontal = 12.dp)) { Text(stringResource(label)) }
}
