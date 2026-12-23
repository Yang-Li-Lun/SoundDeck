package dev.sounddeck

import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.sounddeck.data.*
import dev.sounddeck.protocol.*
import dev.sounddeck.ui.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Fixture rendering / callback test only, never packaged as a demo or headset acceptance. */
@RunWith(AndroidJUnit4::class)
class SyntheticControlUiTest {
    @get:Rule val compose = createComposeRule()
    @Test fun timeoutAndTouchSettingsAreReachableFromTheirPages() {
        val actions = mutableListOf<ControlAction>()
        val base = HeadphoneState(connection = ConnectionState.READY, functions = setOf(0xfc, 0xf3),
            speakSettings = SpeakSettings(SpeakSensitivity.HIGH, 1))
        val preset = TouchProtocol.Preset(emptyMap(), mapOf(0 to listOf(1,2), 3 to listOf(0,0x24)))
        val state = base.copy(
            touchCapability = TouchProtocol.Capability(3, listOf(TouchProtocol.Key(0,0,mapOf(0x35 to preset, 0xff to preset)))),
            touchAvailability = TouchProtocol.Availability(3, listOf(true)),
            touchAssignments = TouchProtocol.Assignments(3, listOf(0x35)),
            touchMappings = TouchProtocol.Mappings(3, mapOf(0x35 to mapOf(0 to 2, 3 to 0x24))))
        compose.setContent { SoundDeckTheme {
            SoundDeckScreen(state,true,{},{},{actions.add(it)},{},{},{},{},{})
        } }
        compose.onNodeWithTag("speak_timeout").performScrollTo().performClick()
        compose.onNodeWithTag("speak_timeout_STANDARD").assertIsSelected()
        compose.onNodeWithTag("speak_timeout_MANUAL").performClick()
        assertEquals(ControlAction.SpeakEndTime(SpeakTimeout.MANUAL), actions.last())
        compose.onNodeWithTag("nav_2").performClick()
        compose.onNodeWithTag("touch_0").performScrollTo().performClick()
        compose.onNodeWithTag("touch_0_53").assertIsSelected()
        compose.onNodeWithTag("touch_0_255").performClick()
        assertEquals(ControlAction.AssignTouch(0, 0xff), actions.last())
        compose.onNodeWithTag("touch_0_CYCLE").performScrollTo().performClick()
        compose.onNodeWithTag("touch_0_CYCLE_2").assertIsSelected()
        compose.onNodeWithTag("touch_0_CYCLE_1").performClick()
        assertEquals(ControlAction.SetGesture(0,0x35,TouchGesture.CYCLE,1), actions.last())
        compose.onNodeWithTag("touch_0_REPEAT").performScrollTo().performClick()
        compose.onNodeWithTag("touch_0_REPEAT_0").performClick()
        assertEquals(ControlAction.SetGesture(0,0x35,TouchGesture.REPEAT,0), actions.last())
        compose.onNodeWithTag("repeat_practice").assertDoesNotExist()
    }
    @Test fun sensitivityWaitsForReadbackAndUpdatesFromExternalNotification() {
        var state by mutableStateOf(HeadphoneState(connection=ConnectionState.READY,functions=setOf(0xfc),
            speak=false,speakPreview=1,speakSettings=SpeakSettings(SpeakSensitivity.AUTO,3)))
        val actions=mutableListOf<ControlAction>()
        compose.setContent { SoundDeckTheme {
            SoundDeckScreen(state,true,{},{},{actions.add(it)},{},{},{},{},{})
        } }
        compose.onNodeWithTag("speak_sensitivity").performScrollTo().performClick()
        val anchor = compose.onNodeWithTag("speak_sensitivity").fetchSemanticsNode().boundsInRoot
        val popup = compose.onNodeWithTag("speak_sensitivity_menu").fetchSemanticsNode().boundsInRoot
        assertEquals(anchor.width, popup.width, 1f)
        compose.onNodeWithTag("speak_sensitivity_AUTO").assertIsSelected().assertIsDisplayed()
        compose.onNodeWithTag("speak_sensitivity_HIGH").assertIsNotSelected()
        compose.onNodeWithTag("speak_sensitivity_HIGH").performClick()
        assertEquals(ControlAction.SpeakDetection(SpeakSensitivity.HIGH),actions.single())
        compose.onNodeWithText("自動").assertExists()
        compose.onNodeWithTag("applied_pill").assertDoesNotExist()
        compose.runOnIdle { state=state.copy(pending="等待確認") }
        compose.onNodeWithTag("speak_sensitivity").assertIsNotEnabled()
        compose.runOnIdle { state=state.copy(pending=null,message="耳機回報與要求不同") }
        compose.onNodeWithText("自動").assertExists()
        compose.runOnIdle { state=state.receive(SonyEvent.SpeakConfiguration(SpeakSettings(SpeakSensitivity.LOW,3)),1) }
        compose.onNodeWithText("低靈敏度").assertExists()
        compose.onNodeWithTag("speak_sensitivity").performClick()
        compose.onNodeWithTag("speak_sensitivity_LOW").assertIsSelected()
        compose.runOnIdle { state=HeadphoneState() }
        compose.onNodeWithTag("speak_sensitivity_menu").assertDoesNotExist()
        compose.onNodeWithTag("speak_sensitivity").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("低靈敏度").assertDoesNotExist()
    }
    @Test fun voiceFocusAppCallbackDoesNotOptimisticallyChangeReportedState() {
        val actions=mutableListOf<ControlAction>()
        val state=HeadphoneState(connection=ConnectionState.READY,functions=setOf(0x6b),
            noiseSettled = true, noise=NoiseState(NoiseMode.AMBIENT,15,false,1))
        compose.setContent { SoundDeckTheme {
            SoundDeckScreen(state,true,{},{},{actions.add(it)},{},{},{},{},{})
        } }
        compose.onNodeWithTag("switch_聚焦人聲").performScrollTo()
        val toggle=compose.onNode(isToggleable() and hasAnyAncestor(hasTestTag("switch_聚焦人聲")))
        toggle.performClick()
        assertEquals(ControlAction.VoiceFocus(true),actions.single())
        toggle.assertIsOff()
    }
    @Test fun controlsDispatchDesiredActionAndWaitForReportedState() {
        val actions = mutableListOf<ControlAction>()
        val state = HeadphoneState(connection = ConnectionState.READY, model = "WF-1000XM5", functions = setOf(0x6b),
            noiseSettled = true, noise = NoiseState(NoiseMode.ANC, 12, false, 0))
        compose.setContent {
            SoundDeckTheme("light", false) {
                SoundDeckScreen(state, true, {}, {}, { actions.add(it) }, {}, {}, {}, {}, {})
            }
        }
        compose.onNodeWithTag("mode_AMBIENT").performScrollTo().performClick()
        assertEquals(ControlAction.Noise(NoiseMode.AMBIENT), actions.single())
        compose.onNodeWithTag("mode_ANC").assertIsSelected()
        compose.onNodeWithTag("mode_AMBIENT").assertIsNotSelected()
    }
    @Test fun pendingTransactionDisablesCompetingControls() {
        var state by mutableStateOf(HeadphoneState(connection = ConnectionState.READY, functions = setOf(0x6b),
            noiseSettled = true, noise = NoiseState(NoiseMode.AMBIENT, 12, false, 1)))
        compose.setContent { SoundDeckTheme("dark", false) {
            SoundDeckScreen(state, true, {}, {}, {}, {}, {}, {}, {}, {})
        } }
        compose.onNodeWithTag("switch_聚焦人聲").performScrollTo()
        val controls = listOf("mode_ANC", "ambient_level", "switch_聚焦人聲").map { compose.onNodeWithTag(it) }
        val before = controls.map { it.captureToImage().asAndroidBitmap() }
        compose.runOnIdle { state = state.copy(pending = "等待耳機確認…") }
        controls.take(2).forEach { it.assertIsNotEnabled() }
        compose.onNode(isToggleable() and hasAnyAncestor(hasTestTag("switch_聚焦人聲"))).assertIsNotEnabled()
        controls.forEachIndexed { index, control ->
            assertTrue("Control $index changed appearance while pending", before[index].sameAs(control.captureToImage().asAndroidBitmap()))
        }
    }
    @Test fun rejectedAmbientAdjustmentRestoresTheReportedLevel() {
        var state by mutableStateOf(HeadphoneState(connection = ConnectionState.READY, functions = setOf(0x6b),
            noiseSettled = true, noise = NoiseState(NoiseMode.AMBIENT, 5, false, 1)))
        val actions = mutableListOf<ControlAction>()
        compose.setContent { SoundDeckTheme("light", false) {
            SoundDeckScreen(state, true, {}, {}, { actions.add(it) }, {}, {}, {}, {}, {})
        } }
        compose.onNodeWithTag("ambient_level").performScrollTo()
            .performSemanticsAction(SemanticsActions.SetProgress) { it(15f) }
        assertEquals(ControlAction.AmbientLevel(15), actions.single())
        compose.runOnIdle { state = state.copy(pending = "等待耳機確認…") }
        compose.onNodeWithTag("ambient_level").assertIsNotEnabled()
        compose.runOnIdle { state = state.copy(pending = null, message = "耳機回報與要求不同") }
        compose.onNodeWithText("5 / 20").assertExists()
        compose.onNodeWithText("15 / 20").assertDoesNotExist()
        compose.onNodeWithTag("ambient_level").assertIsEnabled()
    }

    @Test fun unsettledNoiseShowsTransitionAndDisablesControlsUntilConfirmed() {
        var state by mutableStateOf(HeadphoneState(connection = ConnectionState.READY, functions = setOf(0x6b),
            noise = NoiseState(NoiseMode.AMBIENT, 12, true, 1), noiseSettled = false))
        compose.setContent { SoundDeckTheme {
            SoundDeckScreen(state, true, {}, {}, {}, {}, {}, {}, {}, {})
        } }
        compose.onNodeWithText("耳機仍在切換中").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("mode_AMBIENT").assertIsNotEnabled()
        compose.onNodeWithTag("ambient_level").assertIsNotEnabled()
        compose.runOnIdle { state = state.copy(noiseSettled = true) }
        compose.onNodeWithText("耳機仍在切換中").assertDoesNotExist()
        compose.onNodeWithTag("mode_AMBIENT").assertIsEnabled()
        compose.onNodeWithTag("ambient_level").assertIsEnabled()
    }

    @Test fun compactEqWheelExpandsAndSelectsFromLongList() {
        val actions=mutableListOf<ControlAction>()
        val presets=listOf(0,0x10,0x11,0x12,0x13,0x14,0x15,0x16,0x17,0x18,0xa0,0xa1,0xa2).map { EqPreset(it,"") }
        val state=HeadphoneState(connection=ConnectionState.READY,functions=setOf(0x50,0xe2,0xfc),
            eq=SonyEvent.Equalizer(0xa1,List(6){10}),eqAvailable=true,eqCapability=SonyEvent.EqCapability(6,21,presets),
            dsee=false,dseeAvailable=true,speak=false,speakPreview=0)
        compose.setContent { SoundDeckTheme {
            SoundDeckScreen(state,true,{},{},{actions.add(it)},{},{},{},{},{})
        } }
        compose.onNodeWithTag("nav_1").performClick()
        val wheel = compose.onNodeWithTag("eq_presets").performScrollTo().assertHeightIsEqualTo(78.dp)
        val rows = listOf(0xa0, 0xa1, 0xa2).map { id ->
            compose.onNodeWithText(EqPresetNames.label(id), useUnmergedTree = true)
                .assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        }
        val middle = wheel.fetchSemanticsNode().boundsInRoot.center
        rows.forEach { assertEquals(middle.x, it.center.x, 1f) }
        assertEquals(middle.y, rows[1].center.y, 1f)
        assertTrue(rows[0].bottom < rows[1].top && rows[1].bottom < rows[2].top)
        val menu = compose.onNodeWithTag("eq_preset_menu")
        fun option(id: Int) = compose.onNode(hasText(EqPresetNames.label(id)) and hasAnyAncestor(hasTestTag("eq_preset_menu")))
        menu.assertDoesNotExist()
        wheel.performTouchInput { click() }
        assertEquals(wheel.fetchSemanticsNode().boundsInRoot.width, menu.fetchSemanticsNode().boundsInRoot.width, 1f)
        option(0xa1).assertIsDisplayed().assertIsSelected().performClick()
        menu.assertDoesNotExist()
        compose.runOnIdle { assertTrue(actions.isEmpty()) }
        wheel.performTouchInput { click(center.copy(y = height * 0.85f)) }
        option(0).performScrollTo().assertIsDisplayed().assertIsNotSelected()
        option(0xa2).performScrollTo().assertIsDisplayed().performClick()
        menu.assertDoesNotExist()
        compose.runOnIdle { assertEquals(ControlAction.Equalizer(0xa2),actions.single()) }
        compose.onNodeWithTag("switch_DSEE").performScrollTo()
        compose.onNode(isToggleable() and hasAnyAncestor(hasTestTag("switch_DSEE"))).performClick()
        assertEquals(ControlAction.Dsee(true),actions.last())
        compose.onNodeWithTag("switch_Speak-to-Chat").assertDoesNotExist()
        compose.onNodeWithTag("nav_0").performClick()
        compose.onNodeWithTag("switch_Speak-to-Chat").performScrollTo()
        compose.onNode(isToggleable() and hasAnyAncestor(hasTestTag("switch_Speak-to-Chat"))).performClick()
        assertEquals(ControlAction.Speak(true),actions.last())
    }

    @Test fun eqWheelWrapsBothWaysWithoutHighlightingAPress() {
        val presets = listOf(0, 0x10, 0xa1, 0xa2).map { EqPreset(it, "") }
        val selections = mutableListOf<Int>()
        var current by mutableIntStateOf(0)
        compose.setContent { SoundDeckTheme("dark", false) {
            EqPresetWheel(presets, current, true) { selections.add(it); current = it }
        } }
        val wheel = compose.onNodeWithTag("eq_presets")
        fun assertCentered(id: Int) {
            val label = EqPresetNames.label(id)
            wheel.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, label))
            val row = compose.onNodeWithText(label, useUnmergedTree = true).fetchSemanticsNode()
            assertEquals(wheel.fetchSemanticsNode().boundsInRoot.center.y, row.boundsInRoot.center.y, 1f)
        }
        assertCentered(0)
        wheel.performTouchInput { swipeDown() }
        assertCentered(0xa2)
        wheel.performTouchInput { swipeUp() }
        assertCentered(0)
        wheel.performTouchInput { swipeUp() }
        assertCentered(0x10)
        val before = wheel.captureToImage().asAndroidBitmap()
        wheel.performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(160)
        val pressed = wheel.captureToImage().asAndroidBitmap()
        wheel.performTouchInput { up() }
        assertTrue("No press background", before.sameAs(pressed))
        compose.onNodeWithTag("eq_preset_menu").assertIsDisplayed()
        compose.runOnIdle { assertEquals(listOf(0xa2, 0, 0x10), selections) }
    }

    @Test fun eqWheelSwipesSettleOnceAndFollowHeadsetReadback() {
        val presets = listOf(0, 0x10, 0xa0, 0xa1, 0xa2).map { EqPreset(it, "") }
        var state by mutableStateOf(HeadphoneState(connection = ConnectionState.READY, functions = setOf(0x50),
            eq = SonyEvent.Equalizer(0xa0, List(6) { 10 }), eqAvailable = true,
            eqCapability = SonyEvent.EqCapability(6, 21, presets)))
        val actions = mutableListOf<ControlAction>()
        compose.setContent { SoundDeckTheme("dark", false) {
            SoundDeckScreen(state, true, {}, {}, {
                actions.add(it)
                state = state.copy(pending = "等待確認")
            }, {}, {}, {}, {}, {})
        } }
        compose.onNodeWithTag("nav_1").performClick()
        val wheel = compose.onNodeWithTag("eq_presets").performScrollTo()
        fun assertCentered(id: Int) {
            val label = EqPresetNames.label(id)
            wheel.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, label))
            val row = compose.onNodeWithText(label, useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode()
            assertEquals(wheel.fetchSemanticsNode().boundsInRoot.center.y, row.boundsInRoot.center.y, 1f)
        }
        assertCentered(0xa0)
        val context = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
        val folder = java.io.File(context.getExternalFilesDir(null), "validation-${BuildConfig.VERSION_NAME}").apply { mkdirs() }
        folder.resolve("synthetic-eq-wheel.png").outputStream().use {
            compose.onRoot().captureToImage().asAndroidBitmap().compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
        }
        fun pageOffset() = compose.onNodeWithTag("page_scroll").fetchSemanticsNode()
            .config[SemanticsProperties.VerticalScrollAxisRange].value()
        val initialOffset = pageOffset()
        wheel.performTouchInput {
            down(center.copy(y = height * 0.95f))
            moveTo(center.copy(y = height * 0.05f), delayMillis = 450)
        }
        compose.runOnIdle { assertTrue(actions.isEmpty()) }
        wheel.performTouchInput { advanceEventTime(200); up() }
        wheel.assertIsNotEnabled()
        assertEquals(initialOffset, pageOffset(), 1f)
        compose.runOnIdle {
            assertEquals(ControlAction.Equalizer(0xa1), actions.single())
            state = state.copy(pending = null, message = "耳機回報與要求不同")
        }
        assertCentered(0xa0)
        wheel.performTouchInput { swipeDown() }
        wheel.assertIsNotEnabled()
        val waiting = wheel.captureToImage().asAndroidBitmap()
        assertEquals(initialOffset, pageOffset(), 1f)
        compose.runOnIdle {
            assertEquals(2, actions.size)
            val request = actions.last() as ControlAction.Equalizer
            assertEquals(ControlAction.Equalizer(0x10), request)
            state = state.copy(pending = null, eq = SonyEvent.Equalizer(request.preset, List(6) { 10 }))
        }
        assertCentered(state.eq!!.preset)
        assertTrue("Neighbour labels should already be visible before confirmation",
            waiting.sameAs(wheel.captureToImage().asAndroidBitmap()))
        compose.runOnIdle { state = state.copy(eq = SonyEvent.Equalizer(0xa1, List(6) { 10 })) }
        assertCentered(0xa1)
        wheel.performClick()
        compose.onNodeWithTag("eq_preset_menu").assertIsDisplayed()
        compose.runOnIdle { state = state.copy(eqAvailable = false) }
        compose.onNodeWithTag("eq_preset_menu").assertDoesNotExist()
        wheel.assertIsNotEnabled().performTouchInput { click() }
        compose.onNodeWithTag("eq_preset_menu").assertDoesNotExist()
        compose.runOnIdle { assertEquals(2, actions.size) }
    }

    @Test fun manualProfilesShowActiveNameAndSaveSliderChangesToThatProfile() {
        val context = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = context.getSharedPreferences("test_manual_eq_profiles", android.content.Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        val actions = mutableListOf<ControlAction>()
        val presets = listOf(0xa0, 0xa1, 0xa2).map { EqPreset(it, "") }
        var state by mutableStateOf(HeadphoneState(connection=ConnectionState.READY, functions=setOf(0x50),
            eq=SonyEvent.Equalizer(0xa0,List(6){10}), eqAvailable=true,
            eqCapability=SonyEvent.EqCapability(6,21,presets)))
        var screenInstance by mutableIntStateOf(0)
        fun finishEqWrite(confirmed: Boolean) {
            compose.runOnIdle {
                val target = state.eqTarget!!
                state = state.copy(
                    eq = if (confirmed) SonyEvent.Equalizer(target.preset, target.bands) else state.eq,
                    pending = null,
                    eqTarget = null,
                )
            }
        }
        compose.setContent {
            val host = androidx.compose.ui.platform.LocalContext.current
            val isolated = remember(host) {
                object : android.content.ContextWrapper(host) {
                    override fun getSharedPreferences(name: String, mode: Int): android.content.SharedPreferences =
                        if (name == "manual_eq_profiles") prefs else super.getSharedPreferences(name, mode)
                }
            }
            CompositionLocalProvider(androidx.compose.ui.platform.LocalContext provides isolated) {
                key(screenInstance) {
                    SoundDeckTheme { SoundDeckScreen(state,true,{},{},{ action ->
                        actions.add(action)
                        state = state.copy(pending = "等待確認", eqTarget = action as ControlAction.Equalizer)
                    },{},{},{},{},{}) }
                }
            }
        }
        compose.onNodeWithTag("nav_1").performClick()
        val profiles = compose.onNodeWithTag("manual_eq_profiles")
        repeat(5) { index ->
            compose.runOnIdle { state = state.copy(eq=SonyEvent.Equalizer(0xa0,List(6){index+it})) }
            profiles.performScrollTo().assertTextEquals("選擇方案").performClick()
            compose.onNodeWithText("關閉").assertDoesNotExist()
            compose.onNodeWithText("新增方案").performClick()
            compose.onNode(hasSetTextAction()).performTextInput("EQ$index")
            compose.onNodeWithText("儲存").performClick()
            compose.onNodeWithText("新增方案").assertDoesNotExist()
            profiles.assertTextEquals("EQ$index")
        }
        profiles.performClick()
        compose.onNodeWithText("新增方案").assertIsNotEnabled()
        compose.onNodeWithContentDescription("編輯EQ2").assertDoesNotExist()
        compose.onNodeWithText("EQ2").performTouchInput { longClick() }
        compose.onNode(hasSetTextAction()).performTextReplacement("Travel")
        compose.onNodeWithText("儲存").performClick()
        compose.runOnIdle { assertTrue(actions.isEmpty()) }
        compose.onNodeWithText("Travel").performClick()
        profiles.assertIsNotEnabled()
        compose.runOnIdle { assertEquals(ControlAction.Equalizer(0xa0,List(6){2+it}), actions.last()) }
        finishEqWrite(confirmed = false)
        profiles.assertTextEquals("EQ4").performClick()
        compose.onNodeWithText("Travel").performClick()
        finishEqWrite(confirmed = true)
        profiles.assertTextEquals("Travel")

        compose.onNodeWithTag("eq_band_1").performScrollTo()
            .performSemanticsAction(SemanticsActions.SetProgress) { it(5f) }
        compose.onNodeWithTag("eq_band_0").performScrollTo()
            .performSemanticsAction(SemanticsActions.SetProgress) { it(-3f) }
        val updated = listOf(7, 15, 4, 5, 6, 7)
        compose.runOnIdle {
            assertEquals(ControlAction.Equalizer(0xa0, updated), actions.last())
            assertEquals(updated.joinToString(","), prefs.getString("bands_3", null))
            assertEquals("4,5,6,7,8,9", prefs.getString("bands_5", null))
        }
        finishEqWrite(confirmed = true)
        compose.runOnIdle { screenInstance++ }
        compose.onNodeWithTag("nav_1").performClick()
        profiles.assertTextEquals("Travel")

        for (id in listOf(0xa1, 0xa2)) {
            compose.runOnIdle { state = state.copy(eq=SonyEvent.Equalizer(id,List(6){10})) }
            profiles.assertDoesNotExist()
            compose.onNodeWithTag("eq_band_1").assertIsEnabled()
                .performSemanticsAction(SemanticsActions.SetProgress) { it(5f) }
            finishEqWrite(confirmed = true)
        }
        compose.runOnIdle {
            state = state.copy(eq = SonyEvent.Equalizer(0xa0, List(6) { 10 }))
        }
        profiles.assertTextEquals("選擇方案")
        compose.onNodeWithTag("eq_band_1").assertIsEnabled()
            .performSemanticsAction(SemanticsActions.SetProgress) { it(3f) }
        compose.runOnIdle { assertEquals(updated.joinToString(","), prefs.getString("bands_3", null)) }
        prefs.edit().clear().commit()
    }

    @Test fun fixedPresetLocksBandsAndCustomDragRestoresReadbackOnFailure() {
        var state by mutableStateOf(HeadphoneState(connection=ConnectionState.READY, functions=setOf(0x50),
            eq=SonyEvent.Equalizer(0x10,List(6){10}), eqAvailable=true,
            eqCapability=SonyEvent.EqCapability(6,21,listOf(EqPreset(0x10,""),EqPreset(0xa1,"")))))
        val actions=mutableListOf<ControlAction>()
        compose.setContent { SoundDeckTheme {
            SoundDeckScreen(state,true,{},{},{ action ->
                actions.add(action)
                state=state.copy(pending="等待確認",eqTarget=action as ControlAction.Equalizer)
            },{},{},{},{},{})
        } }
        compose.onNodeWithTag("nav_1").performClick()
        compose.onNodeWithTag("eq_apply").assertDoesNotExist()
        compose.onNodeWithTag("eq_bands").performScrollTo()
        compose.onNodeWithTag("eq_band_0").assertIsNotEnabled()
        compose.onNodeWithTag("eq_band_1").assertIsNotEnabled()
            .performSemanticsAction(SemanticsActions.SetProgress) { assertFalse(it(4f)) }
        compose.runOnIdle {
            assertTrue(actions.isEmpty())
            state=state.copy(eq=SonyEvent.Equalizer(0xa1,List(6){10}))
        }
        val band=compose.onNodeWithTag("eq_band_0").performScrollTo().assertIsEnabled()
        val bounds=band.fetchSemanticsNode().boundsInRoot
        assertTrue("Clear Bass is horizontal",bounds.width>bounds.height*2)
        band.performSemanticsAction(SemanticsActions.SetProgress) { it(6f) }
        assertEquals(ControlAction.Equalizer(0xa1,listOf(16,10,10,10,10,10)),actions.last())
        band.assertIsEnabled()
        compose.onNodeWithTag("eq_presets").assertIsNotEnabled()
        compose.onNodeWithTag("eq_band_1").performSemanticsAction(SemanticsActions.SetProgress) { it(-3f) }
        assertEquals(ControlAction.Equalizer(0xa1,listOf(16,7,10,10,10,10)),actions.last())
        compose.runOnIdle { state=state.copy(eq=SonyEvent.Equalizer(0xa1,List(6){12})) }
        compose.onNodeWithTag("eq_gain_0").assertTextEquals("+6")
        compose.onNodeWithTag("eq_confirmed_0").assertTextEquals("耳機已確認：+2")
        compose.onNodeWithTag("eq_gain_1").assertTextEquals("-3")
        compose.onNodeWithTag("eq_confirmed_1").assertTextEquals("已確認\n+2")
        compose.runOnIdle { state=state.copy(pending=null,eqTarget=null,message="耳機回報與要求不同") }
        compose.onNodeWithTag("eq_gain_0").assertTextEquals("+2")
        compose.onNodeWithTag("eq_gain_1").assertTextEquals("+2")
        compose.runOnIdle { state=HeadphoneState() }
        compose.onNodeWithTag("eq_band_0").assertDoesNotExist()
        compose.runOnIdle { state=HeadphoneState(connection=ConnectionState.READY,functions=setOf(0x50),
            eq=SonyEvent.Equalizer(0xa1,List(6){8}),eqAvailable=true,
            eqCapability=SonyEvent.EqCapability(6,21,listOf(EqPreset(0xa1,"")))) }
        compose.onNodeWithTag("eq_gain_0").assertTextEquals("-2")
    }

    @Test fun verticalEqSwipeUpIncreasesGain() {
        var state by mutableStateOf(HeadphoneState(connection=ConnectionState.READY,functions=setOf(0x50),
            eq=SonyEvent.Equalizer(0xa1,List(6){10}),eqAvailable=true,
            eqCapability=SonyEvent.EqCapability(6,21,listOf(EqPreset(0xa1,"")))))
        val actions=mutableListOf<ControlAction.Equalizer>()
        compose.setContent { SoundDeckTheme {
            SoundDeckScreen(state,true,{},{},{ action ->
                val target=action as ControlAction.Equalizer
                actions.add(target); state=state.copy(eqTarget=target,pending="等待確認")
            },{},{},{},{},{})
        } }
        compose.onNodeWithTag("nav_1").performClick()
        compose.onNodeWithTag("eq_bands").performScrollTo()
        val band = compose.onNodeWithTag("eq_band_2").performScrollTo()
        val scrollBefore = compose.onNodeWithTag("page_scroll").fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()
        band.performTouchInput { down(center); moveTo(center.copy(y=top+12), delayMillis=300) }
        assertTrue("upward drag sends a higher gain",actions.isNotEmpty() && actions.last().bands[2]>10)
        compose.onNodeWithTag("eq_gain_2").assertTextEquals("+${actions.last().bands[2]-10}")
        compose.onNodeWithTag("eq_confirmed_2").assertTextEquals("已確認\n0")
        assertEquals("drag must not scroll the page",scrollBefore,
            compose.onNodeWithTag("page_scroll").fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value(),0f)
        band.performTouchInput { moveTo(center.copy(y=bottom-12), delayMillis=300); up() }
        assertTrue("downward drag sends a lower gain",actions.last().bands[2]<10)
        assertTrue("all six bands are retained",actions.all { it.bands.size==6 })
        assertTrue("only 1 kHz changes",actions.all { it.bands.filterIndexed { index,_ -> index!=2 }.all { it==10 } })
        val context=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
        val folder=java.io.File(context.getExternalFilesDir(null),"validation-${BuildConfig.VERSION_NAME}").apply { mkdirs() }
        folder.resolve("synthetic-vertical-eq.png").outputStream().use {
            compose.onRoot().captureToImage().asAndroidBitmap().compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)
        }
    }

    @Test fun allSixSlidersKeepWireOrderAndIntegerSteps() {
        var state by mutableStateOf(HeadphoneState(connection=ConnectionState.READY,functions=setOf(0x50),
            eq=SonyEvent.Equalizer(0xa1,List(6){10}),eqAvailable=true,
            eqCapability=SonyEvent.EqCapability(6,21,listOf(EqPreset(0x10,""),EqPreset(0xa1,"")))))
        val actions=mutableListOf<ControlAction.Equalizer>()
        compose.setContent { SoundDeckTheme {
            SoundDeckScreen(state,true,{},{},{ action ->
                val target=action as ControlAction.Equalizer
                actions.add(target); state=state.copy(eqTarget=target,pending="等待確認")
            },{},{},{},{},{})
        } }
        compose.onNodeWithTag("nav_1").performClick()
        val gains=listOf(-10,-6,-2,3,7,10)
        gains.forEachIndexed { i,gain ->
            compose.onNodeWithTag("eq_band_$i").performScrollTo()
                .performSemanticsAction(SemanticsActions.SetProgress) { it(gain.toFloat()) }
            val expected=gains.mapIndexed { index,value -> if(index<=i) value+10 else 10 }
            assertEquals(ControlAction.Equalizer(0xa1,expected),actions.last())
            compose.onNodeWithTag("eq_gain_$i").assertTextEquals(if(gain>0) "+$gain" else "$gain")
        }
        assertArrayEquals(byteArrayOf(0x58,0,0xa1.toByte(),6,0,4,8,13,17,20),
            SonyProtocol.setEq(actions.last().preset,actions.last().bands))
        val band=compose.onNodeWithTag("eq_band_1").performScrollTo()
        band.performSemanticsAction(SemanticsActions.SetProgress) { it(2.6f) }
        assertEquals(13,actions.last().bands[1])
        band.performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        band.performKeyInput { pressKey(Key.DirectionUp) }
        assertEquals(14,actions.last().bands[1])
        band.performKeyInput { pressKey(Key.DirectionDown) }
        assertEquals(13,actions.last().bands[1])
        band.performKeyInput { pressKey(Key.MoveEnd) }
        assertEquals(20,actions.last().bands[1])
        band.performKeyInput { pressKey(Key.MoveHome) }
        assertEquals(0,actions.last().bands[1])
        compose.runOnIdle { state=state.copy(eqAvailable=false) }
        val count=actions.size
        band.assertIsNotEnabled().performSemanticsAction(SemanticsActions.SetProgress) { assertFalse(it(8f)) }
        band.performTouchInput { swipe(center,center.copy(y=top+12)) }
        // A disabled slider lets the page scroll; settle its fling before disposing the fixture.
        compose.runOnIdle { assertEquals(count,actions.size) }
    }
}
