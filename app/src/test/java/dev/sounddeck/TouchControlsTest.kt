package dev.sounddeck

import dev.sounddeck.data.*
import dev.sounddeck.protocol.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class TouchControlsTest {
    // Right ear first. Left single tap and repeat tap are customizable; double tap is unrelated.
    private fun capability(type: Int) = bytes(0xf1, type) + (if (type == 14) bytes(1) else byteArrayOf()) +
        bytes(2, 1, 0, 0x20, 1, 0x20, 1, 0, 3, 0x23,
            0, 0, 0x35, 2, 0x35, 1, 2, 1, 0x43, 0, 2, 4, 1, 2, 3, 4, 3, 0x24, 2, 0x24, 0,
            0xff, 1, 0, 0, 0)

    private class Wire(val respond: (Int, List<Int>) -> ByteArray?) : MdrTransport {
        val sent = mutableListOf<List<Int>>()
        val rx = Channel<ByteArray>(32)
        private var sequence = 0
        override suspend fun connect() {}
        override suspend fun read() = rx.receive()
        private suspend fun deliver(table: Int, payload: ByteArray) {
            val frame = MdrFrame(table, sequence, payload)
            sequence = 1 - sequence
            rx.send(MdrCodec.encode(frame))
        }
        override suspend fun write(bytes: ByteArray) {
            val frame = MdrCodec.Decoder().feed(bytes).single()
            if (frame.type == MdrCodec.ACK) return
            val payload = frame.payload.map { it.u() }
            sent += payload
            rx.send(MdrCodec.encode(MdrFrame(MdrCodec.ACK, 1 - frame.sequence, byteArrayOf())))
            respond(frame.type, payload)?.let { deliver(frame.type, it) }
        }
        override fun close() { rx.close() }
    }

    @Test fun truncatedNestedRecordsAndAmbiguousKeyOrderAreRejected() {
        for (type in listOf(3, 14)) {
            val packet = capability(type)
            assertNotNull(SonyProtocol.parse(packet))
            for (length in packet.indices) assertNull(SonyProtocol.parse(packet.copyOf(length)))
            assertNull(SonyProtocol.parse(packet + bytes(0)))
        }
        assertNull(SonyProtocol.parse(bytes(0xf1,3,2,0,0,0,0,0,0,0,0)))
        assertNull(SonyProtocol.parse(bytes(0xfb,3,1,0x35,2,3,0,3,0x24)))
    }

    @Test fun gesturesPreserveOtherActionsAndPresetWritesUseReportedEarOrder() = runBlocking {
        for (type in listOf(3, 14)) {
            var state = HeadphoneState(connection = ConnectionState.READY, functions = setOf(if (type == 3) 0xf3 else 0xfe))
            var applied = 0
            var presets = bytes(0xf7, type, 2, 0x20, 0x35)
            var mappings = bytes(0xfb,type,1,0x35,3,0,2,1,0x43,3,0x24)
            val wire = Wire { table, p ->
                assertEquals(MdrCodec.DATA, table)
                assertEquals(type, p[1])
                when (p[0]) {
                    0xf0 -> capability(type)
                    0xf2 -> bytes(0xf3,type,2,0,0)
                    0xf6 -> presets
                    0xfa -> mappings
                    0xfc -> { mappings = bytes(0xfb, *p.drop(1).toIntArray()); null }
                    0xf8 -> { presets = bytes(0xf7, *p.drop(1).toIntArray()); null }
                    else -> error("Unexpected request $p")
                }
            }
            val controller = SonyController({ state }, { fail(it) }, { applied++ })
            MdrSession(wire, { state = state.receive(it, 1) }).useSession {
                controller.refresh(this)
                assertEquals(0x23, state.gestureValue(1, TouchGesture.REPEAT))
                controller.execute(this, ControlAction.SetGesture(0, 0x35, TouchGesture.CYCLE, 4))
                controller.execute(this, ControlAction.SetGesture(0, 0x35, TouchGesture.REPEAT, 0))
                assertArrayEquals(bytes(0xfb,type,1,0x35,3,0,4,1,0x43,3,0), mappings)
                controller.execute(this, ControlAction.AssignTouch(0, 0xff))
                assertArrayEquals(bytes(0xf7,type,2,0x20,0xff), presets)
                val previousWrites = wire.sent.count { it[0] == 0xfc }
                assertTrue(runCatching {
                    controller.execute(this, ControlAction.SetGesture(0, 0x35, TouchGesture.REPEAT, 0x24))
                }.exceptionOrNull() is IllegalArgumentException)
                assertEquals(previousWrites, wire.sent.count { it[0] == 0xfc })
            }
            assertEquals(3, applied)
        }
    }

    @Test fun disabledSensorCannotWriteAndMismatchedCycleNeverClaimsSuccess() = runBlocking {
        var state = HeadphoneState(connection = ConnectionState.READY, functions = setOf(0x69, 0xf3))
            .receive(SonyProtocol.parse(capability(3))!!, 1)
        val wire = Wire { _, p -> when (p[0]) {
            0xf2 -> bytes(0xf3,3,2,0,1)
            0x66 -> bytes(0x67,0x30,2)
            0x68 -> null
            else -> error("Unexpected $p")
        } }
        var mismatch = ""
        val controller = SonyController({ state }, { mismatch = it }, { fail("Unexpected success") })
        MdrSession(wire, { state = state.receive(it, 1) }).useSession {
            assertTrue(runCatching { controller.execute(this, ControlAction.AssignTouch(0, 0xff)) }.isFailure)
            controller.execute(this, ControlAction.SetNoiseCycle(NoiseCycle.ALL))
        }
        assertEquals(listOf(0xf2,0x66,0x68,0x66), wire.sent.map { it.first() })
        assertEquals(NoiseCycle.NOISE_AMBIENT, state.directCycle)
        assertTrue(mismatch.contains("不同"))
    }

    @Test fun sharedPresetOffersOnlyChoicesAllowedByBothEars() {
        fun key(side: Int, choices: List<Int>) = TouchProtocol.Key(side, 0, mapOf(
            0x35 to TouchProtocol.Preset(emptyMap(), mapOf(3 to choices))))
        val state = HeadphoneState(functions = setOf(0xf3),
            touchAvailability = TouchProtocol.Availability(3, listOf(true,true)),
            touchAssignments = TouchProtocol.Assignments(3, listOf(0x35,0x35)),
            touchCapability = TouchProtocol.Capability(3, listOf(key(0,listOf(0,0x24)), key(1,listOf(0,0x23)))))
        assertEquals(listOf(0), state.gestureOptions(0, TouchGesture.REPEAT))
        assertTrue(state.copy(touchAvailability = TouchProtocol.Availability(3,listOf(true,false)))
            .gestureOptions(0, TouchGesture.REPEAT).isEmpty())
    }

}
