package dev.sounddeck

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.sounddeck.data.ConnectionState
import dev.sounddeck.data.HeadphoneState
import dev.sounddeck.protocol.*
import dev.sounddeck.ui.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class BatteryPresentationTest {
    @get:Rule val compose = createComposeRule()

    private fun show(state: HeadphoneState, font: Float = 1f, width: Int = 360) {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, font)) {
                Box(Modifier.size(width.dp, 800.dp)) {
                    SoundDeckTheme { SoundDeckScreen(state, true, {}, {}, {}, {}, {}, {}, {}, {}) }
                }
            }
        }
    }

    private fun card(label: String) = compose.onNodeWithTag("battery_$label")

    private fun assertOneRow() {
        card("左耳").performScrollTo()
        val cards = listOf("左耳", "充電盒", "右耳").map { card(it).assertIsDisplayed().fetchSemanticsNode().boundsInRoot }
        cards.zipWithNext().forEach { (a, b) ->
            assertTrue(a.right < b.left)
            assertEquals(a.top, b.top, 1f)
            assertEquals(a.bottom, b.bottom, 1f)
            assertEquals(a.width, b.width, 1f)
        }
        compose.onAllNodesWithText("100%", useUnmergedTree = true).fetchSemanticsNodes().forEach { node ->
            val layouts = mutableListOf<TextLayoutResult>()
            node.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(layouts)
            assertEquals(1, layouts.single().lineCount)
            assertTrue(!layouts.single().hasVisualOverflow)
        }
    }

    @Test fun fullBatteriesShareOneRowWithCaseInMiddle() {
        val full = BatteryReading(100, false)
        show(HeadphoneState(connection = ConnectionState.READY,
            earConnection = SonyEvent.EarConnection(EarLink.CONNECTED, EarLink.CONNECTED),
            left = full, right = full, case = full), font = 0.9f, width = 400)
        assertOneRow()
        card("左耳").assertTextEquals("左耳", "100%")
        card("充電盒").assertTextEquals("充電盒", "100%")
        card("右耳").assertTextEquals("右耳", "100%")
    }

    @Test fun singleLeftWithChargingRightAndUnknownCase() {
        show(HeadphoneState(connection = ConnectionState.READY,
            earConnection = SonyEvent.EarConnection(EarLink.CONNECTED, EarLink.DISCONNECTED),
            left = BatteryReading(82, false), right = BatteryReading(64, true)))
        val model = compose.onNodeWithText("WF-1000XM5").fetchSemanticsNode().boundsInRoot
        val control = compose.onNodeWithText("控制已連線").fetchSemanticsNode().boundsInRoot
        assertTrue(model.right <= control.left && model.center.y in control.top..control.bottom)
        assertOneRow()
        card("左耳").assertTextEquals("左耳", "82%")
        card("右耳").assertTextEquals("右耳", "64%", "未連線 · 充電中")
        card("充電盒").assertTextEquals("充電盒", "暫無電量資料")
    }

    @Test fun singleRightAtLargeFontPreservesZeroAndChargingWithoutPercent() {
        show(HeadphoneState(connection = ConnectionState.READY,
            earConnection = SonyEvent.EarConnection(EarLink.DISCONNECTED, EarLink.CONNECTED),
            left = BatteryReading(null, true), right = BatteryReading(0, false),
            case = BatteryReading(100, false, chargingStatus = 3)), font = 2f, width = 320)
        assertOneRow()
        card("左耳").performScrollTo().assertTextEquals("左耳", "暫無電量資料", "未連線 · 充電中")
        card("右耳").performScrollTo().assertTextEquals("右耳", "0%")
        card("充電盒").performScrollTo().assertTextEquals("充電盒", "100%", "已充滿")
    }

    @Test fun absentReportsDoNotImplyAnEarIsDisconnected() {
        show(HeadphoneState(connection = ConnectionState.READY, right = BatteryReading(42, false)))
        compose.onNodeWithText("控制已連線").assertIsDisplayed()
        card("左耳").assertTextEquals("左耳", "暫無電量資料")
        card("右耳").assertTextEquals("右耳", "42%")
    }
}
