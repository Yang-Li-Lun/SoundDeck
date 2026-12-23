package dev.sounddeck

import dev.sounddeck.data.HeadphoneState
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.util.spi.ToolProvider
import org.junit.Assert.*
import org.junit.Test

class ProjectContractTest {
    @Test fun bundledNoticesMatchPublicSource() {
        fun normalized(file: File) = file.readText().replace("\r\n", "\n").trim()
        val assets = File("src/main/assets")
        val notices = normalized(File(assets, "THIRD_PARTY_NOTICES.txt"))
        val mit = normalized(File(assets, "sony-headphones-client-MIT.txt"))
        assertEquals(normalized(File("../THIRD_PARTY_NOTICES.md")), notices)
        assertTrue(mit.startsWith("MIT License") && mit.contains("mos9527") && notices.contains(mit))
    }

    @Test fun presentationDoesNotAccessTheWireDirectly() {
        val domain = requireNotNull(HeadphoneState::class.java.protectionDomain)
        val classes = File(domain.codeSource.location.toURI())
        val output = StringWriter()
        val writer = PrintWriter(output)
        val result = ToolProvider.findFirst("jdeps").orElseThrow().run(writer, writer,
            "-verbose:class", "-filter:none", "-include", "dev[.]sounddeck[.]((control|ui)[.].*|[^.]+)",
            classes.absolutePath)
        assertEquals(output.toString().take(500), 0, result)
        val edges = output.toString().lineSequence().filter { " -> " in it }.toList()
        for (entry in listOf("MainActivity", "control.SoundDeckWidget", "control.NoiseTileService", "control.ControlService")) {
            assertTrue("Missing compiled entry point: $entry", edges.any { it.trimStart().startsWith("dev.sounddeck.$entry ") })
        }
        val forbidden = setOf("data.SonyController", "data.BluetoothTransport", "data.BluetoothGattDriver",
            "protocol.MdrSession", "protocol.MdrTransport", "protocol.GattMdrTransport", "protocol.GattDriver")
            .map { "dev.sounddeck.$it" } + listOf("android.bluetooth.BluetoothGatt", "android.bluetooth.BluetoothSocket")
        val violations = edges.filter { it.substringAfter(" -> ").trimStart().substringBefore(' ').substringBefore('$') in forbidden }
        assertTrue(violations.joinToString("\n"), violations.isEmpty())
    }
}
