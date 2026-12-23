package dev.sounddeck

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.*
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import dev.sounddeck.data.*
import dev.sounddeck.protocol.BatteryReading
import dev.sounddeck.protocol.EqPreset
import dev.sounddeck.protocol.SonyEvent
import dev.sounddeck.ui.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class SoundDeckMotionTest {
    @get:Rule val compose = createComposeRule()

    @Test fun diagnosticUpdatesDoNotChangeDisplayState() {
        val initial = HeadphoneState()
        val update = initial.copy(updatedAt = 1, batteryUpdatedAt = 2, earsElapsed = 3, caseElapsed = 4,
            diagnostics = listOf("trace"), diagnosticsDropped = 1)
        assertEquals(initial.displayState(), update.displayState())
        assertEquals(listOf("trace"), update.diagnostics)
        assertNotEquals(initial.displayState(), update.copy(left = BatteryReading(91, false)).displayState())
    }

    @Test fun presetChangeMovesAllSixThumbsWithoutSendingIntermediateValues() {
        val actions = mutableListOf<ControlAction>()
        var state by mutableStateOf(HeadphoneState(connection = ConnectionState.READY, functions = setOf(0x50),
            eq = SonyEvent.Equalizer(0xa1, List(6) { 4 }), eqAvailable = true,
            eqCapability = SonyEvent.EqCapability(6, 21, listOf(EqPreset(0xa1, ""), EqPreset(0xa2, "")))))
        compose.setContent { SoundDeckTheme("dark", false) {
            SoundDeckScreen(state, true, {}, {}, { actions.add(it) }, {}, {}, {}, {}, {})
        } }
        compose.onNodeWithTag("nav_1").performClick()
        val sliders = (0..5).map { compose.onNodeWithTag("eq_band_$it") }
        sliders.first().performScrollTo()
        fun frames() = sliders.map { it.assertIsDisplayed().captureToImage().asAndroidBitmap() }
        val before = frames()
        compose.mainClock.autoAdvance = false
        try {
            compose.runOnUiThread { state = state.copy(pending = "等待確認") }
            compose.mainClock.advanceTimeBy(180)
            val pending = frames()
            sliders.forEachIndexed { i, slider ->
                slider.assertIsNotEnabled()
                assertTrue("Band $i flashed while waiting", before[i].sameAs(pending[i]))
            }
            compose.runOnUiThread { state = state.copy(pending = null, eq = SonyEvent.Equalizer(0xa2, List(6) { 16 })) }
            compose.mainClock.advanceTimeBy(112)
            val during = frames()
            compose.mainClock.advanceTimeBy(300)
            val after = frames()
            sliders.indices.forEach { i ->
                compose.onNodeWithTag("eq_gain_$i").assertTextEquals("+6")
                assertFalse("Band $i never moved", before[i].sameAs(during[i]))
                assertFalse("Band $i skipped the transition", during[i].sameAs(after[i]))
            }
            compose.runOnUiThread { state = state.copy(eqTarget = ControlAction.Equalizer(0xa2, List(6) { 4 })) }
            compose.mainClock.advanceTimeBy(32)
            assertTrue("Direct edits must not lag", before[1].sameAs(sliders[1].captureToImage().asAndroidBitmap()))
            compose.runOnIdle { assertTrue(actions.isEmpty()) }
        } finally { compose.mainClock.autoAdvance = true }
    }

    @Test fun rapidTabChangesKeepOnlyTheLastPageAndNeverSendCommands() {
        val actions = mutableListOf<ControlAction>()
        compose.setContent { SoundDeckTheme("light", false) {
            SoundDeckScreen(HeadphoneState(), true, {}, {}, { actions.add(it) }, {}, {}, {}, {}, {})
        } }
        fun left() = compose.onNodeWithTag("page_scroll").fetchSemanticsNode().positionInRoot.x
        val resting = left()
        compose.mainClock.autoAdvance = false
        try {
            compose.onNodeWithTag("nav_1").performClick()
            compose.mainClock.advanceTimeBy(48)
            assertTrue(left() > resting)
            compose.onNodeWithTag("nav_2").performClick()
            compose.mainClock.advanceTimeBy(48)
            compose.onNodeWithTag("eq_presets").assertDoesNotExist()
            compose.onNodeWithTag("nav_0").performClick()
            compose.mainClock.advanceTimeBy(48)
            assertTrue(left() < resting)
            compose.mainClock.advanceTimeBy(400)
            assertEquals(resting, left(), 1f)
            compose.onNodeWithTag("connect").assertIsDisplayed()
            compose.onNodeWithText("電量分析").assertDoesNotExist()
            compose.onAllNodesWithTag("page_scroll").assertCountEquals(1)
            assertTrue(actions.isEmpty())
        } finally { compose.mainClock.autoAdvance = true }
    }

    @Test fun batteryChangesKeepTheLatestReadingAndStableCardBounds() {
        var percent by mutableIntStateOf(91)
        compose.setContent { SoundDeckTheme("dark", false) {
            SoundDeckScreen(HeadphoneState(connection = ConnectionState.READY, left = BatteryReading(percent, false)),
                true, {}, {}, {}, {}, {}, {}, {}, {})
        } }
        val card = compose.onNodeWithTag("battery_左耳")
        val before = card.fetchSemanticsNode().boundsInRoot
        fun top(value: Int) = compose.onNodeWithText("$value%", useUnmergedTree = true)
            .fetchSemanticsNode().positionInRoot.y
        val baseline = top(91)
        compose.mainClock.autoAdvance = false
        try {
            compose.runOnUiThread { percent = 88 }
            compose.mainClock.advanceTimeBy(48)
            card.assertTextEquals("左耳", "88%")
            assertTrue(top(88) > baseline)
            compose.runOnUiThread { percent = 82 }
            compose.mainClock.advanceTimeBy(32)
            card.assertTextEquals("左耳", "82%")
            assertEquals(before, card.fetchSemanticsNode().boundsInRoot)
            compose.mainClock.advanceTimeBy(250)
            assertEquals(baseline, top(82), 1f)
        } finally { compose.mainClock.autoAdvance = true }
    }

    @Test fun chartRevealsItsTraceAndKeepsTheTappedReading() {
        val points = listOf(0L, MINUTE).map { BatteryPoint("sample", BatteryPart.LEFT, it, it, 50, 0) }
        val data = HistoryWindow(0, MINUTE, mapOf(BatteryPart.LEFT to points), emptyMap())
        compose.mainClock.autoAdvance = false
        try {
            compose.setContent { SoundDeckTheme("dark", false) { Column { BatteryChart(data) } } }
            val chart = compose.onNodeWithContentDescription("電量折線圖", substring = true)
            fun tailColor() = chart.captureToImage().asAndroidBitmap().let { it.getPixel(it.width * 9 / 10, it.height / 2) }
            compose.mainClock.advanceTimeBy(48)
            val early = tailColor()
            compose.mainClock.advanceTimeBy(450)
            assertNotEquals(early, tailColor())
            chart.performTouchInput { click(center) }
            compose.mainClock.advanceTimeBy(48)
            compose.onNodeWithText("50% · 未充電").assertExists()
        } finally { compose.mainClock.autoAdvance = true }
    }
}

class DisabledMotionTest {
    @get:Rule val compose = createComposeRule(effectContext = object : MotionDurationScale {
        override val scaleFactor = 0f
    })

    @Test fun zeroDurationScaleFinishesWithoutWaitingForTheNormalDuration() {
        var page by mutableIntStateOf(0)
        lateinit var progress: State<Float>
        compose.setContent { progress = revealProgress(page, 260) }
        compose.mainClock.autoAdvance = false
        try {
            compose.runOnUiThread { page++ }
            compose.mainClock.advanceTimeBy(48)
            compose.runOnIdle { assertEquals(1f, progress.value, 0f) }
        } finally { compose.mainClock.autoAdvance = true }
    }
}
