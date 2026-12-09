/*
 * PureHeat – Copyright 2026 Christian Plagens
 * Licensed under the Apache License, Version 2.0 (see LICENSE.md).
 * SPDX-License-Identifier: Apache-2.0
 */
package de.cplagens.pureheat.ui

import android.content.Context
import android.content.Intent
import android.text.format.DateFormat
import androidx.annotation.StringRes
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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.cplagens.pureheat.R
import de.cplagens.pureheat.data.diagnosis.CheckGroup
import de.cplagens.pureheat.data.diagnosis.CheckItem
import de.cplagens.pureheat.data.diagnosis.CheckKind
import de.cplagens.pureheat.data.diagnosis.CheckStatus
import de.cplagens.pureheat.data.diagnosis.SelfCheck
import de.cplagens.pureheat.hmip.HeatingState
import java.util.Date

/**
 * Self check (Info › Self check): one card per group, worst lines first, tap a line for what to
 * do. Read only – runs on the last fetched state and the recorded history.
 */
@Composable
fun SelfCheckScreen(state: HeatingState?, vm: SelfCheckViewModel, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    LaunchedEffect(state) { if (state != null && ui.items == null) vm.run(state) }
    var expanded by rememberSaveable { mutableStateOf<String?>(null) }

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onBack, contentPadding = PaddingValues(0.dp)) { Text(stringResource(R.string.back)) }
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.selfcheck_title), style = MaterialTheme.typography.titleLarge)
            }
            Text(stringResource(R.string.selfcheck_intro), style = MaterialTheme.typography.bodyMedium)
            if (state == null) Text(stringResource(R.string.selfcheck_no_state), color = MaterialTheme.colorScheme.error)
            if (ui.running) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
            ui.error?.let { Text(it.asString(), color = MaterialTheme.colorScheme.error) }
        }
        val items = ui.items
        if (items != null) {
            item {
                InfoCard {
                    val worst = SelfCheck.overall(items)
                    val count = items.count { it.status == worst }
                    Text(
                        when (worst) {
                            CheckStatus.FAIL -> stringResource(R.string.selfcheck_summary_fail, count)
                            CheckStatus.WARN -> stringResource(R.string.selfcheck_summary_warn, count)
                            else -> stringResource(R.string.selfcheck_summary_ok)
                        },
                        style = MaterialTheme.typography.titleMedium,
                        color = worst.color(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { state?.let(vm::run) }, enabled = state != null && !ui.running) {
                            Text(stringResource(R.string.selfcheck_run_again))
                        }
                        OutlinedButton(onClick = { share(ctx, SelfCheckTexts.report(ctx, items, ui.checkedAt ?: 0L)) }) {
                            Text(stringResource(R.string.selfcheck_share))
                        }
                    }
                }
            }
            items.groupBy { it.kind.group }.forEach { (group, lines) ->
                item(key = group.name) {
                    InfoCard {
                        Text(stringResource(SelfCheckTexts.groupTitle(group)), style = MaterialTheme.typography.titleMedium)
                        lines.forEachIndexed { i, line ->
                            val key = "${group.name}-$i"
                            val advice = SelfCheckTexts.advice(line.kind)?.takeIf { line.status != CheckStatus.OK }
                            Column(
                                Modifier.fillMaxWidth()
                                    .then(if (advice != null) Modifier.clickable { expanded = if (expanded == key) null else key } else Modifier)
                                    .padding(vertical = 4.dp),
                            ) {
                                Row(verticalAlignment = Alignment.Top) {
                                    Text(line.status.symbol(), color = line.status.color(), fontWeight = FontWeight.Bold)
                                    Spacer(Modifier.width(8.dp))
                                    Text(SelfCheckTexts.line(ctx, line), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                                    if (advice != null) Text(if (expanded == key) "▴" else "▾", style = MaterialTheme.typography.labelLarge)
                                }
                                if (advice != null && expanded == key) {
                                    Text(
                                        stringResource(advice),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(start = 20.dp, top = 4.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun CheckStatus.symbol(): String = when (this) {
    CheckStatus.OK -> "✓"
    CheckStatus.INFO -> "ℹ"
    CheckStatus.WARN -> "⚠"
    CheckStatus.FAIL -> "✗"
}

@Composable
private fun CheckStatus.color(): Color = when (this) {
    CheckStatus.OK -> MaterialTheme.colorScheme.primary
    CheckStatus.INFO -> MaterialTheme.colorScheme.onSurfaceVariant
    CheckStatus.WARN -> MaterialTheme.colorScheme.tertiary
    CheckStatus.FAIL -> MaterialTheme.colorScheme.error
}

private fun share(ctx: Context, text: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    ctx.startActivity(Intent.createChooser(send, ctx.getString(R.string.selfcheck_share)))
}

/** Texts of the self check lines, the advice and the shareable report. */
internal object SelfCheckTexts {
    @StringRes
    fun groupTitle(group: CheckGroup): Int = when (group) {
        CheckGroup.RADIO -> R.string.selfcheck_group_radio
        CheckGroup.DEVICES -> R.string.selfcheck_group_devices
        CheckGroup.CIRCUITS -> R.string.selfcheck_group_circuits
        CheckGroup.RECORDING -> R.string.selfcheck_group_recording
        CheckGroup.SETTINGS -> R.string.selfcheck_group_settings
        CheckGroup.MODEL -> R.string.selfcheck_group_model
    }

    @StringRes
    private fun text(kind: CheckKind): Int = when (kind) {
        CheckKind.AP_CONNECTED -> R.string.check_ap_connected
        CheckKind.AP_OFFLINE -> R.string.check_ap_offline
        CheckKind.DUTY_CYCLE -> R.string.check_duty_cycle
        CheckKind.CARRIER_SENSE -> R.string.check_carrier_sense
        CheckKind.SIGNAL_ALL_GOOD -> R.string.check_signal_all_good
        CheckKind.SIGNAL_WEAK -> R.string.check_signal_weak
        CheckKind.DEVICES_ALL_GOOD -> R.string.check_devices_all_good
        CheckKind.DEVICE_UNREACHABLE -> R.string.check_device_unreachable
        CheckKind.DEVICE_SILENT -> R.string.check_device_silent
        CheckKind.FIRMWARE_UPDATE -> R.string.check_firmware_update
        CheckKind.CONFIG_PENDING -> R.string.check_config_pending
        CheckKind.CIRCUITS_ALL_GOOD -> R.string.check_circuits_all_good
        CheckKind.CIRCUIT_NEVER_OPEN -> R.string.check_circuit_never_open
        CheckKind.ROOM_NO_HEAT -> R.string.check_room_no_heat
        CheckKind.VALVE_PROTECTION -> R.string.check_valve_protection
        CheckKind.RECORDING_STOPPED -> R.string.check_recording_stopped
        CheckKind.RECORDING_COMPLETE -> R.string.check_recording_complete
        CheckKind.RECORDING_GAPS -> R.string.check_recording_gaps
        CheckKind.BATTERY_OPTIMIZED -> R.string.check_battery_optimized
        CheckKind.TEMPERATURE_OFFSET -> R.string.check_temperature_offset
        CheckKind.MINIMUM_VALVE -> R.string.check_minimum_valve
        CheckKind.CIRCUIT_UNASSIGNED -> R.string.check_circuit_unassigned
        CheckKind.ROOM_MANUAL -> R.string.check_room_manual
        CheckKind.SETTINGS_ALL_GOOD -> R.string.check_settings_all_good
        CheckKind.MODEL_GOOD -> R.string.check_model_good
        CheckKind.MODEL_POOR -> R.string.check_model_poor
        CheckKind.MODEL_LEARNING -> R.string.check_model_learning
    }

    /** What to do; null where there is nothing to do. */
    @StringRes
    fun advice(kind: CheckKind): Int? = when (kind) {
        CheckKind.AP_OFFLINE -> R.string.advice_ap_offline
        CheckKind.DUTY_CYCLE -> R.string.advice_duty_cycle
        CheckKind.CARRIER_SENSE -> R.string.advice_carrier_sense
        CheckKind.SIGNAL_WEAK -> R.string.advice_signal_weak
        CheckKind.DEVICE_UNREACHABLE -> R.string.advice_device_unreachable
        CheckKind.DEVICE_SILENT -> R.string.advice_device_silent
        CheckKind.FIRMWARE_UPDATE -> R.string.advice_firmware_update
        CheckKind.CONFIG_PENDING -> R.string.advice_config_pending
        CheckKind.CIRCUIT_NEVER_OPEN -> R.string.advice_circuit_never_open
        CheckKind.ROOM_NO_HEAT -> R.string.advice_room_no_heat
        CheckKind.RECORDING_STOPPED -> R.string.advice_recording_stopped
        CheckKind.RECORDING_GAPS, CheckKind.BATTERY_OPTIMIZED -> R.string.advice_recording_gaps
        CheckKind.CIRCUIT_UNASSIGNED -> R.string.advice_circuit_unassigned
        CheckKind.MODEL_POOR -> R.string.advice_model_poor
        else -> null
    }

    /** "Bedroom: Weak signal: −83 dBm". */
    fun line(ctx: Context, item: CheckItem): String {
        val body = if (item.kind == CheckKind.RECORDING_STOPPED && (item.args.firstOrNull() as? Int ?: 0) < 0) {
            ctx.getString(R.string.check_recording_none)
        } else {
            ctx.getString(text(item.kind), *item.args.toTypedArray())
        }
        return item.subject?.let { ctx.getString(R.string.selfcheck_subject_line, it, body) } ?: body
    }

    /** Plain text for sharing (e.g. with the installer): lines with status symbol and advice. */
    fun report(ctx: Context, items: List<CheckItem>, checkedAt: Long): String = buildString {
        val time = "${DateFormat.getDateFormat(ctx).format(Date(checkedAt))} ${DateFormat.getTimeFormat(ctx).format(Date(checkedAt))}"
        appendLine(ctx.getString(R.string.selfcheck_report_title, time))
        items.groupBy { it.kind.group }.forEach { (group, lines) ->
            appendLine()
            appendLine(ctx.getString(groupTitle(group)))
            lines.forEach { item ->
                appendLine("${item.status.symbol()} ${line(ctx, item)}")
                advice(item.kind)?.takeIf { item.status == CheckStatus.WARN || item.status == CheckStatus.FAIL }
                    ?.let { appendLine("   → ${ctx.getString(it)}") }
            }
        }
    }
}
