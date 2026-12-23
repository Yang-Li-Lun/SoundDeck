package dev.sounddeck

import dev.sounddeck.data.*
import dev.sounddeck.protocol.*
import org.junit.Assert.*
import org.junit.Test

class SingleEarTest {
    private val ready = HeadphoneState(connection = ConnectionState.READY, functions = setOf(0x11))

    private fun HeadphoneState.packet(vararg payload: Int) =
        receive(requireNotNull(SonyProtocol.parse(bytes(*payload))), 1)

    @Test fun singleEarStartDockSwapAndRejoin() {
        var state = ready.packet(0x13, 1, 0, 1)
        assertEquals("僅右耳已連線", state.connectionLabel)
        state = state.packet(0x15, 1, 1, 1).packet(0x25, 1, 82, 0, 75, 0)
        assertEquals("雙耳已連線", state.connectionLabel)
        state = state.packet(0x15, 1, 1, 0)
        assertEquals("僅左耳已連線", state.connectionLabel)
        assertEquals(82, state.left?.percent)
        assertNull(state.right)
        state = state.packet(0x25, 1, 80, 0, 76, 1).packet(0x15, 1, 1, 0)
        assertEquals(true, state.right?.charging)
        state = state.packet(0x15, 1, 0, 1)
        assertNull(state.left)
        assertNull(state.right)
        assertEquals("僅右耳已連線", state.connectionLabel)
        assertEquals("雙耳未連線", state.packet(0x15, 1, 0, 0).connectionLabel)
        assertEquals("雙耳已連線", state.packet(0x15, 1, 1, 1).connectionLabel)
        assertEquals(ConnectionState.DISCONNECTED.label, HeadphoneState().connectionLabel)
    }

    @Test fun firstConnectionReportKeepsActiveEarBattery() {
        val state = ready.packet(0x25, 1, 82, 0, 75, 0)
        assertEquals(82, state.packet(0x13, 1, 1, 0).left?.percent)
        assertEquals(75, state.packet(0x13, 1, 0, 1).right?.percent)
    }

    @Test fun incompleteEvidenceDoesNotImplyDocking() {
        assertNull(SonyProtocol.parse(bytes(0x15, 1, 1)))
        assertNull(SonyProtocol.parse(bytes(0x15, 1, 2, 1)))
        assertEquals(ready.connection.label, ready.packet(0x13, 1, 1, 255).connectionLabel)
        val legacy = ready.copy(functions = setOf(0x29)).packet(0x15, 1, 0, 1)
        assertNull(legacy.earConnection)
        val single = legacy.packet(0x25, 9, 255, 255, 40, 0, 20, 20)
        assertEquals("僅右耳回報電量", single.connectionLabel)
        assertEquals("僅左耳回報電量", single.packet(0x25, 1, 42, 0, 255, 0).connectionLabel)
        assertEquals(legacy.connection.label, single.expireBattery(1 + BATTERY_FRESH_MS).connectionLabel)
        assertEquals("左耳充電中", single.packet(0x25, 1, 90, 1, 39, 0).connectionLabel)
    }
}
