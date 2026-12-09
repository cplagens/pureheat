/*
 * PureHeat – Copyright 2026 Christian Plagens
 * Licensed under the Apache License, Version 2.0 (see LICENSE.md).
 * SPDX-License-Identifier: Apache-2.0
 */
package de.cplagens.pureheat.data.diagnosis

import de.cplagens.pureheat.data.history.CircuitSample
import de.cplagens.pureheat.data.history.RoomSample
import de.cplagens.pureheat.data.model.RoomInsight
import de.cplagens.pureheat.hmip.ControlMode
import de.cplagens.pureheat.hmip.HeatingState
import kotlin.math.roundToInt

/** Result of one check line; ordered so that the worst comes first. */
enum class CheckStatus { FAIL, WARN, INFO, OK }

/** Section of the self check. */
enum class CheckGroup { RADIO, DEVICES, CIRCUITS, RECORDING, SETTINGS, MODEL }

/** What a line says; the UI maps each kind to a text (with [CheckItem.args]) and, if any, advice. */
enum class CheckKind(val group: CheckGroup) {
    AP_CONNECTED(CheckGroup.RADIO),
    AP_OFFLINE(CheckGroup.RADIO),
    /** args: duty cycle % */
    DUTY_CYCLE(CheckGroup.RADIO),
    /** args: carrier sense % */
    CARRIER_SENSE(CheckGroup.RADIO),
    /** args: worst dBm */
    SIGNAL_ALL_GOOD(CheckGroup.RADIO),
    /** args: dBm */
    SIGNAL_WEAK(CheckGroup.RADIO),

    /** args: number of devices */
    DEVICES_ALL_GOOD(CheckGroup.DEVICES),
    DEVICE_UNREACHABLE(CheckGroup.DEVICES),
    /** args: hours since the last report */
    DEVICE_SILENT(CheckGroup.DEVICES),
    FIRMWARE_UPDATE(CheckGroup.DEVICES),
    CONFIG_PENDING(CheckGroup.DEVICES),

    /** args: number of circuits */
    CIRCUITS_ALL_GOOD(CheckGroup.CIRCUITS),
    /** args: days, channel label or number */
    CIRCUIT_NEVER_OPEN(CheckGroup.CIRCUITS),
    /** args: hours open, temperature rise K */
    ROOM_NO_HEAT(CheckGroup.CIRCUITS),
    /** args: minutes, days */
    VALVE_PROTECTION(CheckGroup.CIRCUITS),

    /** args: hours since the last recording */
    RECORDING_STOPPED(CheckGroup.RECORDING),
    /** args: days analysed */
    RECORDING_COMPLETE(CheckGroup.RECORDING),
    /** args: number of gaps, longest gap h */
    RECORDING_GAPS(CheckGroup.RECORDING),
    BATTERY_OPTIMIZED(CheckGroup.RECORDING),

    /** args: offset K */
    TEMPERATURE_OFFSET(CheckGroup.SETTINGS),
    /** args: % */
    MINIMUM_VALVE(CheckGroup.SETTINGS),
    /** args: channel index */
    CIRCUIT_UNASSIGNED(CheckGroup.SETTINGS),
    /** args: setpoint °C */
    ROOM_MANUAL(CheckGroup.SETTINGS),
    SETTINGS_ALL_GOOD(CheckGroup.SETTINGS),

    /** args: probe hit rate %, evaluated predictions */
    MODEL_GOOD(CheckGroup.MODEL),
    /** args: probe hit rate %, evaluated predictions */
    MODEL_POOR(CheckGroup.MODEL),
    MODEL_LEARNING(CheckGroup.MODEL),
}

/** One line: [subject] is a device or room label (or null for the whole system). */
data class CheckItem(val kind: CheckKind, val status: CheckStatus, val subject: String? = null, val args: List<Any> = emptyList())

/** What the self check reads; nothing is fetched or written by the check itself. */
data class SelfCheckInput(
    val state: HeatingState,
    /** Room samples of all rooms of the last [SelfCheck.WINDOW_DAYS] days, sorted by time. */
    val roomSamples: List<RoomSample>,
    val circuitSamples: List<CircuitSample>,
    val insights: Map<String, RoomInsight>,
    val now: Long,
    /** Android may delay the background recording (null = unknown, e.g. demo). */
    val batteryOptimized: Boolean? = null,
)

/**
 * Self check (user 2026-12-09): radio, devices, circuits, recording, settings and the room model,
 * read only from the last cloud state and the recorded history. Pure Kotlin.
 */
object SelfCheck {
    const val WINDOW_DAYS = 14
    private const val HOUR = 3_600_000L

    // Radio: Homematic IP counts below about −80 dBm as weak; −85 and worse drops messages.
    const val RSSI_WEAK = -80
    const val RSSI_BAD = -85
    const val DUTY_WARN = 50.0
    const val DUTY_FAIL = 80.0
    const val CARRIER_WARN = 20.0
    const val CARRIER_FAIL = 50.0
    /** A device that hasn't reported for this long is suspicious (thermostats report every few minutes to hours). */
    const val SILENT_HOURS = 12
    /** Recording: the background chain fetches at least hourly; a longer gap is a gap. */
    const val GAP_MINUTES = 90
    const val GAPS_WARN = 3
    const val STOPPED_HOURS = 3
    /** A circuit that didn't open above this in the whole window "never opened". */
    const val NEVER_OPEN_VALVE = 0.05
    const val MIN_DAYS_FOR_CIRCUITS = 7
    /** No heat: valve at least this open for [NO_HEAT_HOURS] with a rise below [NO_HEAT_RISE] K. */
    const val NO_HEAT_VALVE = 0.8
    const val NO_HEAT_HOURS = 4.0
    const val NO_HEAT_RISE = 0.2
    /** Probe run: below this hit rate (with enough predictions) the model is "poor". */
    const val MODEL_POOR_RATE = 0.5
    const val MODEL_MIN_EVALUATED = 6

    fun run(input: SelfCheckInput): List<CheckItem> =
        (radio(input) + devices(input) + circuits(input) + recording(input) + settings(input) + model(input))
            .sortedWith(compareBy({ it.kind.group }, { it.status }))

    fun radio(input: SelfCheckInput): List<CheckItem> = buildList {
        val home = input.state.home
        when (home.connected) {
            true -> add(CheckItem(CheckKind.AP_CONNECTED, CheckStatus.OK))
            false -> add(CheckItem(CheckKind.AP_OFFLINE, CheckStatus.FAIL))
            null -> Unit
        }
        home.dutyCycle?.let {
            add(CheckItem(CheckKind.DUTY_CYCLE, level(it, DUTY_WARN, DUTY_FAIL), args = listOf(it.roundToInt())))
        }
        home.carrierSense?.let {
            add(CheckItem(CheckKind.CARRIER_SENSE, level(it, CARRIER_WARN, CARRIER_FAIL), args = listOf(it.roundToInt())))
        }
        val signals = input.state.devices.filter { !it.isAccessPoint && !it.unreachable }
            .mapNotNull { d -> listOfNotNull(d.rssiDevice, d.rssiPeer).minOrNull()?.let { d to it } }
        val weak = signals.filter { it.second <= RSSI_WEAK }
        weak.sortedBy { it.second }.forEach { (d, rssi) ->
            add(CheckItem(CheckKind.SIGNAL_WEAK, if (rssi <= RSSI_BAD) CheckStatus.FAIL else CheckStatus.WARN, d.label, listOf(rssi)))
        }
        if (signals.isNotEmpty() && weak.isEmpty()) {
            add(CheckItem(CheckKind.SIGNAL_ALL_GOOD, CheckStatus.OK, args = listOf(signals.minOf { it.second })))
        }
    }

    fun devices(input: SelfCheckInput): List<CheckItem> = buildList {
        val devices = input.state.devices
        for (d in devices) {
            if (d.unreachable) {
                add(CheckItem(CheckKind.DEVICE_UNREACHABLE, CheckStatus.FAIL, d.label))
                continue
            }
            d.lastStatusUpdate?.let { last ->
                val hours = ((input.now - last) / HOUR).toInt()
                if (hours >= SILENT_HOURS) add(CheckItem(CheckKind.DEVICE_SILENT, CheckStatus.WARN, d.label, listOf(hours)))
            }
            if (d.configPending) add(CheckItem(CheckKind.CONFIG_PENDING, CheckStatus.WARN, d.label))
            if (d.firmwareUpdateAvailable) add(CheckItem(CheckKind.FIRMWARE_UPDATE, CheckStatus.INFO, d.label))
        }
        if (devices.isNotEmpty() && isEmpty()) add(CheckItem(CheckKind.DEVICES_ALL_GOOD, CheckStatus.OK, args = listOf(devices.size)))
    }

    fun circuits(input: SelfCheckInput): List<CheckItem> = buildList {
        val since = input.now - WINDOW_DAYS * 24 * HOUR
        val byCircuit = input.circuitSamples.filter { it.timestamp >= since }.groupBy { it.deviceId to it.channelIndex }
        val circuits = input.state.rooms.flatMap { r -> r.circuits.map { r to it } }
        for ((room, c) in circuits) {
            val samples = byCircuit[c.deviceId to c.channelIndex].orEmpty()
            if (samples.size < 2) continue
            val days = ((samples.last().timestamp - samples.first().timestamp) / (24 * HOUR)).toInt()
            if (days < MIN_DAYS_FOR_CIRCUITS) continue
            if (samples.all { (it.valvePosition ?: 0.0) <= NEVER_OPEN_VALVE }) {
                add(CheckItem(CheckKind.CIRCUIT_NEVER_OPEN, CheckStatus.WARN, room.label.trim(), listOf(days, c.channelLabel ?: c.channelIndex.toString())))
            }
        }
        val roomsById = input.state.rooms.associateBy { it.id }
        input.roomSamples.filter { it.timestamp >= since }.groupBy { it.roomId }.forEach { (id, samples) ->
            val room = roomsById[id] ?: return@forEach
            if (room.circuits.isEmpty()) return@forEach // towel radiators: no floor circuit to judge
            longestNoHeat(samples)?.let { (hours, rise) ->
                add(CheckItem(CheckKind.ROOM_NO_HEAT, CheckStatus.WARN, room.label.trim(), listOf(hours.roundToInt(), rise)))
            }
        }
        if (circuits.isNotEmpty() && isEmpty()) add(CheckItem(CheckKind.CIRCUITS_ALL_GOOD, CheckStatus.OK, args = listOf(circuits.size)))
        input.state.devices.firstOrNull { it.isFloorActuator && it.valveProtectionMinutes != null && it.valveProtectionDays != null }?.let {
            add(CheckItem(CheckKind.VALVE_PROTECTION, CheckStatus.INFO, args = listOf(it.valveProtectionMinutes!!, it.valveProtectionDays!!)))
        }
    }

    /**
     * Longest stretch with the valve ≥ [NO_HEAT_VALVE] for ≥ [NO_HEAT_HOURS] (after the dead time
     * that is plenty for screed) in which the room rose by less than [NO_HEAT_RISE] K while it was
     * below its setpoint – the actuator or the flow may be the problem. Returns hours and rise.
     */
    fun longestNoHeat(samples: List<RoomSample>): Pair<Double, Double>? {
        var best: Pair<Double, Double>? = null
        var start = -1
        fun close(end: Int) {
            if (start < 0) return
            val a = samples[start]
            val b = samples[end]
            val hours = (b.timestamp - a.timestamp).toDouble() / HOUR
            val t0 = a.actualTemperature
            val t1 = b.actualTemperature
            val below = (b.setPointTemperature ?: Double.NEGATIVE_INFINITY) - (t1 ?: Double.POSITIVE_INFINITY) >= 0.5
            if (hours >= NO_HEAT_HOURS && t0 != null && t1 != null && below && t1 - t0 < NO_HEAT_RISE) {
                if (best == null || hours > best!!.first) best = hours to (t1 - t0)
            }
            start = -1
        }
        for (i in samples.indices) {
            val open = (samples[i].valvePosition ?: 0.0) >= NO_HEAT_VALVE
            val gap = i > 0 && samples[i].timestamp - samples[i - 1].timestamp > GAP_MINUTES * 60_000L
            if (gap) close(i - 1)
            if (open && start < 0) start = i
            if (!open) close(i - 1)
        }
        close(samples.lastIndex)
        return best
    }

    fun recording(input: SelfCheckInput): List<CheckItem> = buildList {
        val times = input.roomSamples.map { it.timestamp }.distinct().sorted()
        val last = times.lastOrNull()
        if (last == null || input.now - last >= STOPPED_HOURS * HOUR) {
            val hours = last?.let { ((input.now - it) / HOUR).toInt() } ?: -1
            add(CheckItem(CheckKind.RECORDING_STOPPED, CheckStatus.FAIL, args = listOf(hours)))
        }
        val gaps = times.zipWithNext { a, b -> b - a }.filter { it > GAP_MINUTES * 60_000L }
        if (gaps.isEmpty() && times.size > 1) {
            val days = ((times.last() - times.first()) / (24 * HOUR)).toInt()
            add(CheckItem(CheckKind.RECORDING_COMPLETE, CheckStatus.OK, args = listOf(days)))
        } else if (gaps.isNotEmpty()) {
            val longest = gaps.max().toDouble() / HOUR
            add(CheckItem(CheckKind.RECORDING_GAPS, if (gaps.size > GAPS_WARN) CheckStatus.WARN else CheckStatus.INFO,
                args = listOf(gaps.size, longest)))
        }
        if (input.batteryOptimized == true) {
            add(CheckItem(CheckKind.BATTERY_OPTIMIZED, if (gaps.size > GAPS_WARN) CheckStatus.WARN else CheckStatus.INFO))
        }
    }

    fun settings(input: SelfCheckInput): List<CheckItem> = buildList {
        val state = input.state
        state.devices.forEach { d ->
            d.temperatureOffset?.takeIf { kotlin.math.abs(it) >= 0.05 }?.let {
                add(CheckItem(CheckKind.TEMPERATURE_OFFSET, CheckStatus.INFO, d.label, listOf(it)))
            }
            d.minimumValvePosition?.takeIf { it > 0.0 }?.let {
                add(CheckItem(CheckKind.MINIMUM_VALVE, CheckStatus.INFO, d.label, listOf((it * 100).roundToInt())))
            }
        }
        state.unassignedCircuits.forEach { c ->
            add(CheckItem(CheckKind.CIRCUIT_UNASSIGNED, CheckStatus.WARN, c.deviceLabel, listOf(c.channelIndex)))
        }
        state.rooms.filter { it.controlMode == ControlMode.MANUAL }.forEach { r ->
            add(CheckItem(CheckKind.ROOM_MANUAL, CheckStatus.INFO, r.label.trim(), listOf(r.setPointTemperature ?: 0.0)))
        }
        if (isEmpty()) add(CheckItem(CheckKind.SETTINGS_ALL_GOOD, CheckStatus.OK))
    }

    fun model(input: SelfCheckInput): List<CheckItem> = buildList {
        for (room in input.state.rooms) {
            if (room.actualTemperature == null) continue // no thermometer, nothing to learn
            val insight = input.insights[room.id]
            val active = insight?.active
            if (active == null) {
                add(CheckItem(CheckKind.MODEL_LEARNING, CheckStatus.INFO, room.label.trim()))
                continue
            }
            val score = if (active.isGreyBox) insight.greyBoxScore else insight.physicsScore
            if (score == null || score.evaluated < MODEL_MIN_EVALUATED) {
                add(CheckItem(CheckKind.MODEL_LEARNING, CheckStatus.INFO, room.label.trim()))
                continue
            }
            val rate = (score.hitRate * 100).roundToInt()
            add(
                if (score.hitRate < MODEL_POOR_RATE) CheckItem(CheckKind.MODEL_POOR, CheckStatus.WARN, room.label.trim(), listOf(rate, score.evaluated))
                else CheckItem(CheckKind.MODEL_GOOD, CheckStatus.OK, room.label.trim(), listOf(rate, score.evaluated)),
            )
        }
    }

    private fun level(value: Double, warn: Double, fail: Double) = when {
        value >= fail -> CheckStatus.FAIL
        value >= warn -> CheckStatus.WARN
        else -> CheckStatus.OK
    }

    /** Worst status of [items] (OK when empty). */
    fun overall(items: List<CheckItem>): CheckStatus = items.minOfOrNull { it.status } ?: CheckStatus.OK
}
