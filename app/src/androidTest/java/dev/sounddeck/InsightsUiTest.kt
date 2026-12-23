package dev.sounddeck

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import dev.sounddeck.data.*
import dev.sounddeck.protocol.*
import dev.sounddeck.ui.*
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.util.UUID

class InsightsUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun darkChartInspectsReportedValuesAndDeletionRequiresConfirmation() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val fixture = "chart-test-" + UUID.randomUUID()
        val db = DeviceHistory(ctx, "$fixture.db")
        val insights = HeadphoneInsights(ctx, db, fixture)
        val now = System.currentTimeMillis()
        try {
            db.record(fixture, "session", now - 2 * DAY, 1,
                SonyEvent.Battery(BatteryReading(73, false), BatteryReading(16, true), null, true))
            compose.setContent {
                SoundDeckTheme("dark", false) {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        BatteryAnalysisPage(HeadphoneState(), {}, insights, fixture)
                    }
                }
            }
            compose.onNodeWithText("所選期間與部位沒有有效電量回報").assertExists()
            for (period in listOf("7 天", "30 天")) {
                compose.onNodeWithText(period).performScrollTo().performClick()
                compose.waitUntil(5_000) { compose.onAllNodesWithContentDescription("電量折線圖", substring = true).fetchSemanticsNodes().isNotEmpty() }
                compose.onNodeWithContentDescription("電量折線圖", substring = true).performScrollTo().performTouchInput { click(center) }
                compose.onNodeWithText("73% · 未充電").assertExists()
                compose.onNodeWithText("16% · 充電中").assertExists()
            }
            compose.onNodeWithText("清除電量歷史").performScrollTo().performClick()
            compose.onNodeWithText("取消").performClick()
            assertEquals(2, db.battery(fixture, 0, now).size)
            compose.onNodeWithText("清除電量歷史").performScrollTo().performClick()
            compose.onNodeWithText("清除").performClick()
            compose.waitUntil(5_000) { compose.onAllNodesWithText("所選期間與部位沒有有效電量回報").fetchSemanticsNodes().isNotEmpty() }
        } finally {
            db.close(); ctx.deleteDatabase("$fixture.db"); ctx.deleteSharedPreferences(fixture)
        }
    }

    @Test fun bothPagesOpenFromSettingsAndControlRouteIsLabeledSeparately() {
        val state = HeadphoneState(connection = ConnectionState.READY, model = "Synthetic", firmware = "fixture",
            codec = "AAC", controlTransport = ControlTransport.BLE)
        compose.setContent { SoundDeckTheme { SoundDeckScreen(state, true, {}, {}, {}, {}, {}, {}, {}, {}) } }
        compose.onNodeWithTag("nav_2").performClick()
        compose.onNodeWithText("電量分析").performScrollTo().performClick()
        compose.onNodeWithText("放電估算").assertExists()
        for (group in AlertGroup.entries) {
            val tag = "threshold_${group.name}"
            val field = compose.onNodeWithTag(tag).performScrollTo().performClick()
            val menu = compose.onNodeWithTag("${tag}_menu").assertIsDisplayed()
            assertEquals(field.fetchSemanticsNode().boundsInRoot.width, menu.fetchSemanticsNode().boundsInRoot.width, 1f)
            compose.onNode(isSelected() and hasAnyAncestor(hasTestTag("${tag}_menu"))).assertIsDisplayed()
            compose.onNodeWithTag("${tag}_30").performScrollTo().assertIsDisplayed()
            androidx.test.uiautomator.UiDevice.getInstance(InstrumentationRegistry.getInstrumentation()).pressBack()
            menu.assertDoesNotExist()
        }
        compose.onNodeWithText("返回設定").performScrollTo().performClick()
        compose.onNodeWithText("進階連線資訊").performScrollTo().performClick()
        for (text in listOf("耳機回報", "AAC", "音訊連線 · Android", "A2DP", "LE Audio",
            "控制連線 · App 實測", "BLE GATT", "控制命令平均往返")) compose.onNodeWithText(text).assertExists()
    }
}
