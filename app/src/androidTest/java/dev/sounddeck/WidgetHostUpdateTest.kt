package dev.sounddeck

import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetHostView
import android.content.ComponentName
import android.view.View
import android.view.ViewTreeObserver
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import dev.sounddeck.control.SoundDeckWidget
import dev.sounddeck.data.ConnectionState
import dev.sounddeck.data.HeadphoneState
import dev.sounddeck.protocol.BatteryReading
import dev.sounddeck.protocol.NoiseMode
import dev.sounddeck.protocol.NoiseState
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Only the two temporary test-host IDs receive synthetic values; no repository state is changed. */
class WidgetHostUpdateTest {
    @Test fun modeIndicatorSlidesBetweenConfirmedPositionsInAnAttachedHost() {
        val i = InstrumentationRegistry.getInstrumentation()
        val c = i.targetContext
        val info = AppWidgetManager.getInstance(c).installedProviders.single {
            it.provider == ComponentName(c, SoundDeckWidget::class.java)
        }
        val ready = HeadphoneState(connection = ConnectionState.READY, functions = setOf(0x6b),
            noiseSettled = true, noise = NoiseState(NoiseMode.ANC, 12, false, 0))
        lateinit var host: AppWidgetHostView
        fun update(state: HeadphoneState) = host.updateAppWidget(SoundDeckWidget.render(c, state, true))
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                host = AppWidgetHostView(activity)
                host.setAppWidget(AppWidgetManager.INVALID_APPWIDGET_ID, info)
                activity.setContentView(host, LinearLayout.LayoutParams(-1, (300 * c.resources.displayMetrics.density).toInt()))
                update(ready)
            }
            i.waitForIdleSync()
            val indicator = host.findViewById<View>(R.id.widget_mode_indicator)
            val track = host.findViewById<LinearLayout>(R.id.widget_mode_motion)
            val label = host.findViewById<View>(R.id.widget_ambient)
            val ink = host.findViewById<View>(R.id.widget_ink_ambient)
            i.runOnMainSync {
                assertTrue(indicator.isShown && indicator.width > 0)
                update(ready.copy(pending = "等待確認"))
                assertEquals(0, indicator.left)
                assertFalse(track.layoutTransition.isRunning)
            }
            fun change(mode: NoiseMode, target: Int) {
                val frames = mutableListOf<Int>()
                val offsets = mutableListOf<Int>()
                val labelPos = IntArray(2)
                val inkPos = IntArray(2)
                val finished = CountDownLatch(1)
                var start = 0
                var end = 0
                val draw = ViewTreeObserver.OnDrawListener {
                    frames += indicator.left
                    label.getLocationInWindow(labelPos)
                    ink.getLocationInWindow(inkPos)
                    offsets += inkPos[0] - labelPos[0]
                    if (indicator.left == end && !track.layoutTransition.isChangingLayout) finished.countDown()
                }
                i.runOnMainSync {
                    start = indicator.left
                    end = host.findViewById<View>(target).left
                    host.viewTreeObserver.addOnDrawListener(draw)
                    update(ready.copy(noise = NoiseState(mode, 12, false, 1)))
                }
                finished.await(3, TimeUnit.SECONDS)
                i.runOnMainSync {
                    host.viewTreeObserver.removeOnDrawListener(draw)
                    assertSame(indicator, host.findViewById(R.id.widget_mode_indicator))
                    assertEquals("Final position: $frames", end, indicator.left)
                    // Splitting a width into three integer columns and interpolating their bounds can round by a few pixels.
                    assertTrue("Selected text drifted during $mode: $offsets", offsets.isNotEmpty() && offsets.all { it in -4..4 })
                    if (android.animation.ValueAnimator.areAnimatorsEnabled()) {
                        assertTrue("Expected an intermediate position for $mode: $frames",
                            frames.any { it > minOf(start, end) && it < maxOf(start, end) })
                    }
                }
            }
            change(NoiseMode.AMBIENT, R.id.widget_ambient)
            change(NoiseMode.OFF, R.id.widget_off)
            change(NoiseMode.ANC, R.id.widget_anc)
            i.runOnMainSync {
                update(ready.copy(noiseSettled = false))
                assertFalse(indicator.isShown)
                update(HeadphoneState())
                assertFalse(indicator.isShown)
            }
        }
    }

    @Test fun twoExistingHostsReceiveBatteryChangesAndUpdateAllClearsDisconnectedReadings() {
        val i=InstrumentationRegistry.getInstrumentation()
        val c=i.targetContext
        val manager=AppWidgetManager.getInstance(c)
        val host=AppWidgetHost(c,9002)
        val ids=List(2) { host.allocateAppWidgetId() }
        val widgets=mutableListOf<android.appwidget.AppWidgetHostView>()
        i.uiAutomation.adoptShellPermissionIdentity("android.permission.BIND_APPWIDGET")
        val scenario=ActivityScenario.launch(MainActivity::class.java)
        try {
            ids.forEach { assertTrue(manager.bindAppWidgetIdIfAllowed(it,ComponentName(c,SoundDeckWidget::class.java))) }
            scenario.onActivity { activity ->
                host.startListening()
                val container=LinearLayout(activity).apply { orientation=LinearLayout.VERTICAL }
                ids.forEach { id ->
                    val widget=host.createView(activity,id,manager.getAppWidgetInfo(id))
                    widgets+=widget
                    container.addView(widget,LinearLayout.LayoutParams(-1,(220*c.resources.displayMetrics.density).toInt()))
                }
                activity.setContentView(container)
            }
            fun awaitValue(expected: String, level: Int) {
                var matches=false
                repeat(50) {
                    i.waitForIdleSync()
                    i.runOnMainSync {
                        matches=widgets.all { it.findViewById<TextView>(R.id.widget_left)?.text?.toString()==expected }
                    }
                    if(matches) {
                        i.runOnMainSync {
                            widgets.forEach { assertEquals(level,it.findViewById<ImageView>(R.id.widget_left_battery).drawable.level) }
                        }
                        return
                    }
                    Thread.sleep(20)
                }
                val actual=widgets.map { it.findViewById<TextView>(R.id.widget_left)?.text?.toString() }
                fail("Both existing hosts must show $expected; actual=$actual")
            }
            // Finish initial layout/host size selection and provider broadcasts before fixture updates.
            i.waitForIdleSync()
            androidx.test.uiautomator.UiDevice.getInstance(i).waitForIdle()
            awaitValue("--%",0)
            for(percent in listOf(100,19,20,0)) {
                val state=HeadphoneState(connection=ConnectionState.READY,left=BatteryReading(percent,false))
                ids.forEach { manager.updateAppWidget(it,SoundDeckWidget.render(c,state,true)) }
                awaitValue("$percent%",percent*100)
            }
            assertEquals(ConnectionState.DISCONNECTED,c.repository.state.value.connection)
            SoundDeckWidget.updateAll(c)
            awaitValue("--%",0)
        } finally {
            host.stopListening()
            ids.forEach(host::deleteAppWidgetId)
            scenario.close()
            i.uiAutomation.dropShellPermissionIdentity()
        }
    }
}
