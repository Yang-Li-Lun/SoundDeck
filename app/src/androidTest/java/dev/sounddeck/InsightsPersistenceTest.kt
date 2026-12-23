package dev.sounddeck

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.os.Process
import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import dev.sounddeck.data.*
import dev.sounddeck.protocol.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class InsightsPersistenceTest {
    /** Run seed and reopen in separate instrumentation processes for a cold-restart check. */
    @Test fun persistedSamplesAndDismissedAlerts() = runBlocking {
        val inst = InstrumentationRegistry.getInstrumentation()
        val ctx = inst.targetContext
        val args = InstrumentationRegistry.getArguments()
        val phase = args.getString("historyPhase")
        val fixture = "history-test-" + (args.getString("historyId") ?: UUID.randomUUID().toString())
        val name = "$fixture.db"
        val device = fixture
        val manager = ctx.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 33 && !manager.areNotificationsEnabled())
            inst.uiAutomation.grantRuntimePermission(ctx.packageName, Manifest.permission.POST_NOTIFICATIONS)
        val prefs = ctx.getSharedPreferences(fixture, Context.MODE_PRIVATE)
        fun posted(id: Int) = manager.activeNotifications.any { it.tag == device && it.id == id }
        suspend fun awaitPosted(id: Int, expected: Boolean) = withTimeout(5_000) {
            while (posted(id) != expected) delay(25)
        }
        val earId = 201 + AlertGroup.EARS.ordinal
        val caseId = 201 + AlertGroup.CASE.ordinal
        var db = DeviceHistory(ctx, name)
        var insights = HeadphoneInsights(ctx, db, fixture)
        suspend fun report(event: SonyEvent.Battery) {
            val before = insights.batteryRevision.value
            insights.record(device, "first-session", System.currentTimeMillis(), SystemClock.elapsedRealtime(), event) { true }
            withTimeout(5_000) { insights.batteryRevision.first { it > before } }
            assertNull(insights.error.value)
        }
        val low = SonyEvent.Battery(BatteryReading(10, false), BatteryReading(40, false), null, true)
        val case = SonyEvent.Battery(null, null, BatteryReading(7, true), false)
        var keep = false
        try {
            if (phase != "reopen") {
                assertTrue(insights.thresholds.value.values.all { it == 0 })
                insights.threshold(AlertGroup.EARS, 15)
                report(low)
                report(case)
                awaitPosted(earId, true)
                assertFalse(posted(caseId))
                manager.cancel(device, earId)
                awaitPosted(earId, false)
                db.link(device, System.currentTimeMillis(), LinkChannel.BLE, LinkEvent.CONNECT)
                db.link(device, System.currentTimeMillis(), LinkChannel.A2DP, LinkEvent.CONNECT)
                db.link(device, System.currentTimeMillis(), LinkChannel.BLE, LinkEvent.DISCONNECT)
                db.link(device, System.currentTimeMillis(), LinkChannel.RFCOMM, LinkEvent.CONNECT)
                assertTrue(prefs.edit().putInt("seedPid", Process.myPid()).commit())
                if (phase == "seed") { keep = true; return@runBlocking }
                db.close(); db = DeviceHistory(ctx, name); insights = HeadphoneInsights(ctx, db, fixture)
            }
            if (phase == "reopen") assertNotEquals(Process.myPid(), prefs.getInt("seedPid", Process.myPid()))
            val points = db.battery(device, 0, System.currentTimeMillis())
            assertEquals(listOf(10, 40, 7), points.map { it.percent })
            assertEquals(listOf(0, 0, 1), points.map { it.status })
            assertTrue(db.battery("other-device", 0, System.currentTimeMillis()).isEmpty())
            val links = db.links(device, System.currentTimeMillis(), 10)
            assertEquals(listOf(LinkEvent.RECONNECT, LinkEvent.DISCONNECT, LinkEvent.CONNECT, LinkEvent.CONNECT), links.map { it.event })
            assertEquals(LinkChannel.A2DP, links[2].channel)
            assertEquals(15, insights.thresholds.value[AlertGroup.EARS])
            insights.threshold(AlertGroup.EARS, 20)
            report(low)
            assertFalse(posted(earId))
            insights.threshold(AlertGroup.CASE, 10)
            report(case)
            assertFalse(posted(caseId))
            report(case.copy(case = BatteryReading(7, false)))
            awaitPosted(caseId, true)
            val before = insights.batteryRevision.value
            insights.clear(device)
            withTimeout(5_000) { insights.batteryRevision.first { it > before } }
            assertTrue(db.battery(device, 0, System.currentTimeMillis()).isEmpty())
            assertEquals(4, db.links(device, System.currentTimeMillis(), 10).size)
            report(low)
            assertFalse(posted(earId))
            report(low.copy(left = BatteryReading(30, false)))
            report(low)
            awaitPosted(earId, true)
        } finally {
            db.close()
            if (!keep) {
                manager.cancel(device, earId); manager.cancel(device, caseId)
                ctx.deleteDatabase(name); ctx.deleteSharedPreferences(fixture)
            }
        }
    }
}
