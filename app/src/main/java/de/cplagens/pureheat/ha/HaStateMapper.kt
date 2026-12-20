/*
 * PureHeat – Copyright 2026 Christian Plagens
 * Licensed under the Apache License, Version 2.0 (see LICENSE.md).
 * SPDX-License-Identifier: Apache-2.0
 */
package de.cplagens.pureheat.ha

import de.cplagens.pureheat.hmip.ControlMode
import de.cplagens.pureheat.hmip.Fault
import de.cplagens.pureheat.hmip.FaultKind
import de.cplagens.pureheat.hmip.Faults
import de.cplagens.pureheat.hmip.GeoPoint
import de.cplagens.pureheat.hmip.HeatingCircuit
import de.cplagens.pureheat.hmip.HeatingState
import de.cplagens.pureheat.hmip.ProfileRef
import de.cplagens.pureheat.hmip.Room
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull

/**
 * Which Home Assistant entities make up the rooms. The room ↔ circuit link lives in the CCU (direct
 * links / heating groups) and is not visible in HA, so the user confirms it on a mapping screen.
 * Everything is keyed by Homematic channel address (`<device>:<channel>`), never by entity_id:
 * entity IDs and names are localised and can be renamed in HA.
 */
@Serializable
data class HaMapping(
    val rooms: List<HaRoom>,
    /** entity_id of a sensor with the outside temperature in °C. */
    val outsideTemperature: String? = null,
    /** entity_id of a sensor with the outside relative humidity in %. */
    val outsideHumidity: String? = null,
)

@Serializable
data class HaRoom(
    /** Channel address of the room's climate entity (wall thermostat), e.g. `000A1B2C3D4E5F:1`. */
    val climate: String,
    val label: String,
    /** Channel addresses of the floor heating outputs of this room. */
    val circuits: List<String> = emptyList(),
    /** Keys of the room's window/door contacts (channel address, or entity_id for non-Homematic sensors). */
    val windows: List<String> = emptyList(),
)

/** A window or door contact the user can assign to a room; [state] as the cloud names it: OPEN, TILTED, CLOSED. */
data class HaWindow(val key: String, val label: String, val state: String?)

/**
 * Turns `GET /api/states` of a Home Assistant with the **Homematic(IP) Local** integration into a
 * [HeatingState]. Pure Kotlin and lenient like [de.cplagens.pureheat.hmip.HeatingStateParser]: every
 * attribute optional, unknown entities ignored. Works from `/api/states` alone – every Homematic
 * entity carries `address`, `model` and (for data points) `parameter`.
 */
object HaStateMapper {

    /** Room IDs in the DB: the thermostat's device address, so they stay stable across HA renames. */
    fun roomId(climateAddress: String): String = climateAddress.substringBefore(':')

    /** entity_id of the climate entity behind [roomId] (see [roomId]), null if unmapped or gone. */
    fun climateEntity(states: JsonArray, mapping: HaMapping, roomId: String): String? =
        climate(states, mapping, roomId)?.entityId

    /** `preset_modes` of the climate entity behind [roomId]; empty if unmapped or none offered. */
    fun presetModes(states: JsonArray, mapping: HaMapping, roomId: String): List<String> =
        (climate(states, mapping, roomId)?.attrs?.get("preset_modes") as? JsonArray).orEmpty()
            .mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }

    private fun climate(states: JsonArray, mapping: HaMapping, roomId: String): JsonObject? {
        val address = mapping.rooms.firstOrNull { roomId(it.climate) == roomId }?.climate ?: return null
        return states.mapNotNull { it as? JsonObject }
            .firstOrNull { it.entityId?.startsWith("climate.") == true && it.attrs.str("address") == address }
    }

    fun map(states: JsonArray, mapping: HaMapping): HeatingState {
        val entities = states.mapNotNull { it as? JsonObject }
        val climates = entities.filter { it.entityId?.startsWith("climate.") == true }
            .associateBy { it.attrs.str("address") }
        val circuitsByAddress = circuits(entities)
        val windowsByKey = windows(entities)

        val assigned = mutableSetOf<String>()
        val rooms = mapping.rooms.map { r ->
            val climate = climates[r.climate]?.takeUnless { it.unavailable }
            val a = climate?.attrs ?: JsonObject(emptyMap())
            val roomCircuits = r.circuits.mapNotNull { circuitsByAddress[it] }
            assigned += r.circuits
            Room(
                id = roomId(r.climate),
                label = r.label,
                actualTemperature = a.dbl("current_temperature"),
                setPointTemperature = a.dbl("temperature"),
                humidity = a.int("current_humidity") ?: humiditySensor(entities, r.climate),
                valvePosition = null,
                valveActualTemperature = null,
                windowState = combinedWindowState(
                    r.windows.mapNotNull { windowsByKey[it]?.state } + listOfNotNull(thermostatWindow(entities, r.climate)),
                ),
                controlMode = when (climate?.state) {
                    "auto" -> ControlMode.AUTOMATIC
                    "heat" -> ControlMode.MANUAL
                    else -> null
                },
                circuits = roomCircuits.sortedWith(compareBy({ it.deviceId }, { it.channelIndex })),
                activeProfile = activeProfile(a),
                profiles = (a["available_profiles"] as? JsonArray).orEmpty().mapNotNull { el ->
                    val p = (el as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return@mapNotNull null
                    val n = profileNumber(p) ?: return@mapNotNull null
                    ProfileRef(index = "PROFILE_$n", profileId = p, name = null, visible = true)
                }.sortedBy { it.index },
                minTemperature = a.dbl("min_temp") ?: 5.0,
                maxTemperature = a.dbl("max_temp") ?: 30.0,
            )
        }.sortedBy { it.label.lowercase() }

        val zone = entities.firstOrNull { it.entityId == "zone.home" }?.attrs
        return HeatingState(
            rooms = rooms,
            unassignedCircuits = circuitsByAddress.filterKeys { it !in assigned }.values
                .sortedWith(compareBy({ it.deviceId }, { it.channelIndex })),
            outsideTemperature = mapping.outsideTemperature?.let { id -> entities.firstOrNull { it.entityId == id }?.number },
            outsideHumidity = mapping.outsideHumidity?.let { id -> entities.firstOrNull { it.entityId == id }?.number }
                ?.let { Math.round(it).toInt() },
            location = zone?.let { z ->
                val lat = z.dbl("latitude")
                val lon = z.dbl("longitude")
                if (lat != null && lon != null) GeoPoint.rounded(lat, lon) else null
            },
            faults = Faults.sorted(faults(entities, mapping, rooms)),
        )
    }

    /** All floor heating outputs, keyed by channel address. A valve level wins over an on/off state. */
    fun circuits(entities: List<JsonObject>): Map<String, HeatingCircuit> {
        val result = linkedMapOf<String, HeatingCircuit>()
        for (e in entities) {
            val a = e.attrs
            val model = a.str("model") ?: continue
            if (!isFloorActuator(model)) continue
            val address = a.str("address") ?: continue
            val channel = address.substringAfter(':', "").toIntOrNull() ?: continue
            if (channel < 1) continue
            // FAL230-C10: a pump/boiler output has the same STATE data point; it is not a circuit.
            if (a.str("friendly_name")?.contains("PUMP", ignoreCase = true) == true) continue
            val position = when (a.str("parameter")) {
                "LEVEL" -> e.number?.let { if (a.str("unit_of_measurement") == "%" || it > 1.0) it / 100.0 else it }
                "STATE" -> when (e.state) { "on" -> 1.0; "off" -> 0.0; else -> null }
                else -> continue
            }?.coerceIn(0.0, 1.0)
            val isLevel = a.str("parameter") == "LEVEL"
            if (!isLevel && address in result) continue
            result[address] = HeatingCircuit(
                deviceId = address.substringBefore(':'),
                deviceLabel = model,
                deviceType = model,
                channelIndex = channel,
                channelLabel = null,
                // Thermal on/off actuators (FAL230/FAL24) give only on/off → 1.0 / 0.0.
                valvePosition = position,
                valveState = null,
            )
        }
        return result
    }

    private fun isFloorActuator(model: String) = model.contains("-FAL", ignoreCase = true)

    /**
     * Window and door contacts, keyed by Homematic channel address or, for sensors of other
     * integrations (no `address`), by entity_id: binary sensors with a window/door device class and
     * the `STATE` of Homematic contacts (HmIP-SWDO/-SWDM: on/off, HmIP-SRH: closed/tilted/open).
     */
    fun windows(entities: List<JsonObject>): Map<String, HaWindow> {
        val result = linkedMapOf<String, HaWindow>()
        for (e in entities) {
            val id = e.entityId ?: continue
            val a = e.attrs
            val homematicContact = a.str("model")?.let { m -> WINDOW_MODELS.any { m.contains(it, ignoreCase = true) } } == true &&
                a.str("parameter") == "STATE"
            val contact = when {
                id.startsWith("binary_sensor.") -> a.str("device_class") in WINDOW_CLASSES || homematicContact
                id.startsWith("sensor.") -> homematicContact
                else -> false
            }
            if (!contact) continue
            val key = a.str("address") ?: id
            if (key !in result) result[key] = HaWindow(key, a.str("friendly_name") ?: id, windowState(e))
        }
        return result
    }

    private val WINDOW_CLASSES = setOf("window", "door", "opening", "garage_door")
    private val WINDOW_MODELS = listOf("-SWDO", "-SWDM", "-SRH")

    private fun windowState(e: JsonObject): String? =
        if (e.attrs.str("value_state") == "not valid") null
        else when (e.state?.lowercase()) {
            "on", "open" -> "OPEN"
            "tilted" -> "TILTED"
            "off", "closed" -> "CLOSED"
            else -> null
        }

    /** `WINDOW_STATE` of the thermostat channel (set by a direct link to a contact in the CCU), if HA shows it. */
    private fun thermostatWindow(entities: List<JsonObject>, climateAddress: String): String? = entities.firstOrNull {
        it.attrs.str("address") == climateAddress && it.attrs.str("parameter") == "WINDOW_STATE"
    }?.let(::windowState)

    /** Open wins over tilted over closed; null when no contact gives a state. */
    fun combinedWindowState(states: List<String>): String? =
        listOf("OPEN", "TILTED", "CLOSED").firstOrNull { it in states }

    private fun faults(entities: List<JsonObject>, mapping: HaMapping, rooms: List<Room>): List<Fault> {
        val roomOfDevice = buildMap {
            for (r in mapping.rooms) {
                put(r.climate.substringBefore(':'), roomId(r.climate))
                r.circuits.forEach { putIfAbsent(it.substringBefore(':'), roomId(r.climate)) }
            }
        }
        val labels = rooms.associate { it.id to it.label }
        val byDevice = entities.filter { it.entityId?.startsWith("binary_sensor.") == true && it.state == "on" }
            .filter { it.attrs.str("value_state") != "not valid" }
            .groupBy { it.attrs.str("address")?.substringBefore(':') }
        return buildList {
            for ((device, flags) in byDevice) {
                device ?: continue
                val model = flags.firstNotNullOfOrNull { it.attrs.str("model") } ?: device
                if (!isFloorActuator(model) && device !in roomOfDevice) continue
                val roomId = roomOfDevice[device]
                fun fault(kind: FaultKind, code: String, channel: Int? = null) =
                    Fault(kind, code, device, model, channelIndex = channel, roomId = roomId, roomLabel = labels[roomId])
                val params = flags.mapNotNull { f -> f.attrs.str("parameter")?.let { it to f } }
                if (params.any { it.first == "UNREACH" }) {
                    add(fault(FaultKind.UNREACHABLE, "UNREACH"))
                    continue
                }
                for ((p, f) in params) {
                    val channel = f.attrs.str("address")?.substringAfter(':', "")?.toIntOrNull()?.takeIf { it > 0 }
                    when {
                        p == "LOW_BAT" -> add(fault(FaultKind.LOW_BATTERY, p))
                        p == "EMERGENCY_OPERATION" -> add(fault(FaultKind.EMERGENCY, p, channel))
                        p.startsWith("ERROR_") || p in DEVICE_ALARMS -> add(fault(FaultKind.DEVICE, p, channel))
                    }
                }
            }
        }
    }

    private val DEVICE_ALARMS = setOf("HUMIDITY_ALARM", "DEW_POINT_ALARM", "SABOTAGE")

    private fun humiditySensor(entities: List<JsonObject>, address: String): Int? = entities.firstOrNull {
        it.attrs.str("address") == address && it.attrs.str("parameter") == "HUMIDITY"
    }?.number?.let { Math.round(it).toInt() }

    private fun activeProfile(a: JsonObject): String? {
        val n = a.str("current_schedule_profile")?.let(::profileNumber) ?: a.int("device_active_profile_index")
        return n?.takeIf { it in 1..6 }?.let { "PROFILE_$it" }
    }

    /** "P3" → 3 */
    private fun profileNumber(p: String): Int? = p.removePrefix("P").toIntOrNull()?.takeIf { it in 1..6 }

    private val JsonObject.entityId: String? get() = str("entity_id")
    private val JsonObject.state: String? get() = str("state")
    private val JsonObject.attrs: JsonObject get() = (this["attributes"] as? JsonObject) ?: JsonObject(emptyMap())
    private val JsonObject.unavailable: Boolean get() = state == "unavailable" || state == "unknown"
    private val JsonObject.number: Double?
        get() = if (unavailable || attrs.str("value_state") == "not valid") null else state?.toDoubleOrNull()

    private fun JsonElement?.prim(): JsonPrimitive? = this as? JsonPrimitive
    private fun JsonObject.str(key: String): String? = this[key].prim()?.takeIf { it.isString }?.content
    private fun JsonObject.dbl(key: String): Double? = this[key].prim()?.doubleOrNull
    private fun JsonObject.int(key: String): Int? = this[key].prim()?.intOrNull ?: dbl(key)?.toInt()
}
