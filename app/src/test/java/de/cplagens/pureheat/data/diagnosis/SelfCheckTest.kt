/*
 * PureHeat – Copyright 2026 Christian Plagens
 * Licensed under the Apache License, Version 2.0 (see LICENSE.md).
 * SPDX-License-Identifier: Apache-2.0
 */
package de.cplagens.pureheat.data.diagnosis

import de.cplagens.pureheat.data.history.CircuitSample
import de.cplagens.pureheat.data.history.RoomSample
import de.cplagens.pureheat.hmip.ControlMode
import de.cplagens.pureheat.hmip.DeviceDiagnostics
import de.cplagens.pureheat.hmip.HeatingCircuit
import de.cplagens.pureheat.hmip.HeatingState
import de.cplagens.pureheat.hmip.HomeDiagnostics
import de.cplagens.pureheat.hmip.Room
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SelfCheckTest {
    private val hour = 3_600_000L
    private val now = 20 * 24 * hour

    private fun circuit(ch: Int) = HeatingCircuit("fal", "Manifold", "FLOOR_TERMINAL_BLOCK_8", ch, null, 0.0, "ADAPTION_DONE")
    private fun room(id: String, circuits: List<HeatingCircuit>, mode: String = ControlMode.AUTOMATIC) =
        Room(id, id, 21.0, 21.0, null, 0.0, null, null, mode, circuits)

    private fun device(label: String, rssi: Int?, last: Long = now - hour, type: String = "BRAND_WALL_MOUNTED_THERMOSTAT") =
        DeviceDiagnostics(label, label, type, rssiDevice = rssi, lastStatusUpdate = last)

    private fun input(
        state: HeatingState,
        rooms: List<RoomSample> = emptyList(),
        circuits: List<CircuitSample> = emptyList(),
        battery: Boolean? = null,
    ) = SelfCheckInput(state, rooms, circuits, emptyMap(), now, battery)

    private fun kinds(items: List<CheckItem>) = items.map { it.kind }

    @Test
    fun weakSignalIsFlaggedAndAllGoodOtherwise() {
        val weak = HeatingState(emptyList(), emptyList(), devices = listOf(device("A", -58), device("B", -83), device("C", -90)))
        val items = SelfCheck.radio(input(weak))
        assertEquals(listOf(CheckStatus.FAIL, CheckStatus.WARN), items.filter { it.kind == CheckKind.SIGNAL_WEAK }.map { it.status })
        assertEquals("C", items.first { it.kind == CheckKind.SIGNAL_WEAK }.subject)

        val good = HeatingState(emptyList(), emptyList(), devices = listOf(device("A", -58), device("B", -77)),
            home = HomeDiagnostics(connected = true, dutyCycle = 2.0, carrierSense = 3.0))
        val ok = SelfCheck.radio(input(good))
        assertTrue(ok.all { it.status == CheckStatus.OK })
        assertEquals(listOf<Any>(-77), ok.first { it.kind == CheckKind.SIGNAL_ALL_GOOD }.args)
    }

    @Test
    fun busyRadioAndOfflineAccessPoint() {
        val s = HeatingState(emptyList(), emptyList(), home = HomeDiagnostics(connected = false, dutyCycle = 85.0, carrierSense = 25.0))
        val items = SelfCheck.radio(input(s)).associateBy { it.kind }
        assertEquals(CheckStatus.FAIL, items.getValue(CheckKind.AP_OFFLINE).status)
        assertEquals(CheckStatus.FAIL, items.getValue(CheckKind.DUTY_CYCLE).status)
        assertEquals(CheckStatus.WARN, items.getValue(CheckKind.CARRIER_SENSE).status)
    }

    @Test
    fun silentUnreachableAndPendingDevices() {
        val s = HeatingState(emptyList(), emptyList(), devices = listOf(
            device("old", -60, last = now - 30 * hour),
            device("gone", -60).copy(unreachable = true, lastStatusUpdate = now - 100 * hour),
            device("cfg", -60).copy(configPending = true, firmwareUpdateAvailable = true),
        ))
        val items = SelfCheck.devices(input(s))
        assertEquals(listOf(CheckKind.DEVICE_SILENT, CheckKind.DEVICE_UNREACHABLE, CheckKind.CONFIG_PENDING, CheckKind.FIRMWARE_UPDATE), kinds(items))
        assertEquals(listOf<Any>(30), items.first().args)
        // The unreachable device gets one line only.
        assertEquals(1, items.count { it.subject == "gone" })
        assertEquals(listOf(CheckKind.DEVICES_ALL_GOOD), kinds(SelfCheck.devices(input(HeatingState(emptyList(), emptyList(), devices = listOf(device("ok", -60)))))))
    }

    @Test
    fun circuitThatNeverOpened() {
        val s = HeatingState(listOf(room("bed", listOf(circuit(1), circuit(2)))), emptyList())
        val samples = (0..10).flatMap { d ->
            val t = now - (10 - d) * 24 * hour
            listOf(CircuitSample("fal", 1, t, if (d % 2 == 0) 0.6 else 0.0), CircuitSample("fal", 2, t, 0.0))
        }
        val items = SelfCheck.circuits(input(s, circuits = samples))
        val never = items.single { it.kind == CheckKind.CIRCUIT_NEVER_OPEN }
        assertEquals(listOf<Any>(10, "2"), never.args)
    }

    @Test
    fun noHeatDespiteOpenValve() {
        // 6 h fully open, room below its setpoint, rises only 0.1 K.
        val samples = (0..24).map { i -> RoomSample("r", now - (24 - i) * 15 * 60_000L, 19.0 + i * 0.004, 21.0, 1.0) }
        val (hours, rise) = SelfCheck.longestNoHeat(samples)!!
        assertEquals(6.0, hours, 1e-9)
        assertTrue(rise < 0.2)
        // A normal heat-up is not reported.
        assertNull(SelfCheck.longestNoHeat(samples.mapIndexed { i, s -> s.copy(actualTemperature = 19.0 + i * 0.05) }))
        // Holding at the setpoint is not reported either.
        assertNull(SelfCheck.longestNoHeat(samples.map { it.copy(setPointTemperature = 19.2) }))
    }

    @Test
    fun recordingGapsAndStop() {
        val s = HeatingState(emptyList(), emptyList())
        val steady = (0..200).map { RoomSample("r", now - (200 - it) * 30 * 60_000L, 20.0, 21.0, 0.0) }
        assertEquals(listOf(CheckKind.RECORDING_COMPLETE), kinds(SelfCheck.recording(input(s, rooms = steady))))
        // Four 2 h gaps (three samples missing each time).
        val gappy = steady.filterIndexed { i, _ -> i % 50 !in 10..12 }
        val gaps = SelfCheck.recording(input(s, rooms = gappy, battery = true))
        assertEquals(listOf(CheckKind.RECORDING_GAPS, CheckKind.BATTERY_OPTIMIZED), kinds(gaps))
        assertEquals(CheckStatus.WARN, gaps.first().status) // 4 gaps > 3
        val stopped = SelfCheck.recording(input(s, rooms = steady.map { it.copy(timestamp = it.timestamp - 5 * hour) }))
        assertEquals(CheckStatus.FAIL, stopped.first { it.kind == CheckKind.RECORDING_STOPPED }.status)
    }

    @Test
    fun settingsNotes() {
        val s = HeatingState(
            rooms = listOf(room("bath", emptyList(), ControlMode.MANUAL)),
            unassignedCircuits = listOf(circuit(5)),
            devices = listOf(device("t", -60).copy(temperatureOffset = -0.5)),
        )
        assertEquals(
            setOf(CheckKind.TEMPERATURE_OFFSET, CheckKind.CIRCUIT_UNASSIGNED, CheckKind.ROOM_MANUAL),
            kinds(SelfCheck.settings(input(s))).toSet(),
        )
        assertEquals(listOf(CheckKind.SETTINGS_ALL_GOOD), kinds(SelfCheck.settings(input(HeatingState(emptyList(), emptyList())))))
    }

    @Test
    fun worstFirstWithinEachGroup() {
        val s = HeatingState(emptyList(), emptyList(), devices = listOf(device("A", -60), device("B", -88)),
            home = HomeDiagnostics(connected = true))
        val items = SelfCheck.run(input(s))
        assertEquals(CheckStatus.FAIL, items.first().status)
        assertEquals(CheckStatus.FAIL, SelfCheck.overall(items))
    }
}
