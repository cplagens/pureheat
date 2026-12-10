/*
 * PureHeat – Copyright 2026 Christian Plagens
 * Licensed under the Apache License, Version 2.0 (see LICENSE.md).
 * SPDX-License-Identifier: Apache-2.0
 */
package de.cplagens.pureheat.ha

import de.cplagens.pureheat.ha.HaWsProtocol.Message
import org.junit.Assert.assertEquals
import org.junit.Test

class HaWsProtocolTest {
    @Test
    fun outgoingMessages() {
        assertEquals("""{"type":"auth","access_token":"tok\"en"}""", HaWsProtocol.auth("tok\"en"))
        assertEquals(
            """{"id":1,"type":"subscribe_entities","entity_ids":["climate.a","sensor.b"]}""",
            HaWsProtocol.subscribe(listOf("sensor.b", "climate.a")),
        )
    }

    @Test
    fun authFlow() {
        assertEquals(Message.AuthRequired, HaWsProtocol.parse("""{"type":"auth_required","ha_version":"2026.12.0"}"""))
        assertEquals(Message.AuthOk, HaWsProtocol.parse("""{"type":"auth_ok","ha_version":"2026.12.0"}"""))
        assertEquals(Message.AuthInvalid, HaWsProtocol.parse("""{"type":"auth_invalid","message":"Invalid access token"}"""))
    }

    @Test
    fun results() {
        assertEquals(Message.Result(1, true), HaWsProtocol.parse("""{"id":1,"type":"result","success":true,"result":null}"""))
        assertEquals(
            Message.Result(1, false),
            HaWsProtocol.parse("""{"id":1,"type":"result","success":false,"error":{"code":"unknown_command"}}"""),
        )
    }

    @Test
    fun initialSnapshotIsNoChange() {
        val initial = """{"id":1,"type":"event","event":{"a":{"climate.a":{"s":"auto","a":{},"c":"x","lc":1.0}}}}"""
        assertEquals(Message.Event(1, changed = false), HaWsProtocol.parse(initial))
    }

    @Test
    fun changesAndRemovals() {
        val change = """{"id":1,"type":"event","event":{"c":{"climate.a":{"+":{"a":{"current_temperature":21.4}}}}}}"""
        assertEquals(Message.Event(1, changed = true), HaWsProtocol.parse(change))
        assertEquals(Message.Event(1, changed = true), HaWsProtocol.parse("""{"id":1,"type":"event","event":{"r":["sensor.b"]}}"""))
    }

    @Test
    fun garbageIsIgnored() {
        assertEquals(Message.Other, HaWsProtocol.parse("not json"))
        assertEquals(Message.Other, HaWsProtocol.parse("[1,2]"))
        assertEquals(Message.Other, HaWsProtocol.parse("""{"type":"pong","id":3}"""))
        assertEquals(Message.Event(null, changed = false), HaWsProtocol.parse("""{"type":"event"}"""))
    }
}
