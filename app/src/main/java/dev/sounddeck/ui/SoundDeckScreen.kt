@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package dev.sounddeck.ui

import androidx.compose.foundation.background
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.tween
import androidx.compose.ui.semantics.*
import kotlinx.coroutines.delay
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextAlign
import dev.sounddeck.BuildConfig
import dev.sounddeck.data.*
import dev.sounddeck.protocol.*
import kotlin.math.roundToInt

@Composable fun SoundDeckScreen(
    state: HeadphoneState, permissionGranted: Boolean,
    onConnect: () -> Unit, onDisconnect: () -> Unit, onAction: (ControlAction) -> Unit,
    onBluetoothSettings: () -> Unit, onAppSettings: () -> Unit, onNotifications: () -> Unit,
    onExport: () -> Unit, onDismissMessage: () -> Unit, onLicenses: () -> Unit = {}, onDismissApplied: (Long) -> Unit = {},
) {
    var page by rememberSaveable { mutableIntStateOf(0) }
    var direction by remember { mutableIntStateOf(0) }
    fun navigate(target: Int) {
        if (target != page) {
            direction = target.compareTo(page)
            page = target
        }
    }
    BackHandler(enabled = page > 2) { navigate(2) }
    val manualProfiles = rememberManualEqProfiles(state.eq, busy = state.pending != null)
    val labels = remember { listOf("聆聽", "音效", "設定") }
    val icons = remember { listOf(Icons.Rounded.Headphones, Icons.Rounded.Equalizer, Icons.Rounded.Tune) }
    val selectedTab = page.coerceAtMost(2)
    val scroll = key(page) { rememberScrollState() }
    Surface(Modifier.fillMaxSize()) {
    // Own system bars / cutouts once; children must not apply them a second time.
    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
        val shortWindow = maxHeight < 480.dp
        val rail = maxWidth >= 840.dp || shortWindow
        val wide = maxWidth >= 840.dp && !shortWindow
        Scaffold(contentWindowInsets = WindowInsets(0,0,0,0),
            topBar = { if (!shortWindow) ScreenHeader(state, onAction, showStatus = page != 0) },
            bottomBar = { Column {
                state.message?.let { message -> Surface(Modifier.valueChange(message, playInitially = true),
                    color = MaterialTheme.colorScheme.secondaryContainer) {
                    Row(Modifier.fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(message, Modifier.weight(1f).heightIn(max = if (shortWindow) 56.dp else 96.dp).verticalScroll(rememberScrollState()).testTag("message_banner"),
                            style = MaterialTheme.typography.bodyMedium)
                        when (state.messageRecovery) {
                            MessageRecovery.REFRESH -> if (state.ready) TextButton(
                                onClick = { onAction(ControlAction.Refresh) }, enabled = state.pending == null,
                                contentPadding = PaddingValues(horizontal = 8.dp), modifier = Modifier.testTag("message_refresh")) {
                                Text("重新整理")
                            }
                            MessageRecovery.RECONNECT -> if (!state.ready && state.connection != ConnectionState.CONNECTING &&
                                state.connection != ConnectionState.SYNCING && state.connection != ConnectionState.RECOVERING) TextButton(
                                onClick = onConnect, contentPadding = PaddingValues(horizontal = 8.dp),
                                modifier = Modifier.testTag("message_reconnect")) { Text("重新連線") }
                            null -> Unit
                        }
                        IconButton(onClick = onDismissMessage) { Icon(Icons.Rounded.Close, "關閉訊息") }
                    }
                } }
                if (!rail) NavigationBar(windowInsets = WindowInsets(0,0,0,0), modifier = Modifier.testTag("bottom_navigation")) {
                    labels.forEachIndexed { i, label -> NavigationBarItem(selected = selectedTab == i, onClick = { navigate(i) },
                        icon = { Icon(icons[i], null, Modifier.navigationIcon(selectedTab == i)) },
                        label = { Text(label) }, modifier = Modifier.testTag("nav_$i")) }
                }
            } },
        ) { padding ->
            BoxWithConstraints(Modifier.padding(padding).consumeWindowInsets(padding).fillMaxSize()) {
            val feedbackHeight = if (!state.ready || state.message != null) 0.dp else with(LocalDensity.current) { MaterialTheme.typography.bodyMedium.lineHeight.toDp() } + 28.dp
            val eqViewportHeight = maxHeight - feedbackHeight
            Row(Modifier.fillMaxSize().padding(bottom = feedbackHeight)) {
                if (rail) NavigationRail(windowInsets = WindowInsets(0,0,0,0), modifier = Modifier.verticalScroll(rememberScrollState()).testTag("side_navigation")) {
                    labels.forEachIndexed { i, label -> NavigationRailItem(selected = selectedTab == i, onClick = { navigate(i) },
                        icon = { Icon(icons[i], label, Modifier.navigationIcon(selectedTab == i)) },
                        label = if (shortWindow) null else { { Text(label) } }, modifier = Modifier.testTag("nav_$i")) }
                }
                Column(Modifier.weight(1f).clipToBounds().pageEntrance(page, direction, rail).verticalScroll(scroll).testTag("page_scroll")
                    .padding(horizontal = if (wide) 24.dp else 16.dp).padding(top = 8.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (shortWindow) ScreenHeader(state, onAction, showStatus = page != 0)
                    when(page) {
                        0 -> if (wide) Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                HeadphoneCard(state, permissionGranted, onConnect, onDisconnect); BatteryRow(state)
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                NoiseCard(state, onAction)
                                SpeakCard(state, onAction)
                            }
                        } else {
                            HeadphoneCard(state, permissionGranted, onConnect, onDisconnect)
                            BatteryRow(state)
                            NoiseCard(state, onAction)
                            SpeakCard(state, onAction)
                        }
                        1 -> {
                            EqualizerCard(state, onAction, eqViewportHeight, manualProfiles)
                            SectionCard {
                                SettingSwitch("DSEE", state.dsee, state.canControlDsee, state.whenIdle.canControlDsee) {
                                    onAction(ControlAction.Dsee(it))
                                }
                            }
                        }
                        2 -> {
                            SectionCard {
                                ActionRow("電量分析", "", Icons.Rounded.BatteryFull) { navigate(3) }
                                ActionRow("進階連線資訊", "", Icons.Rounded.Bluetooth) { navigate(4) }
                            }
                            TouchCard(state, onAction)
                            SectionCard {
                                SectionTitle(Icons.Rounded.Bluetooth, "連線與權限")
                                ActionRow("通知設定", "", Icons.Rounded.Notifications, onNotifications)
                                ActionRow("系統藍牙設定", "", Icons.Rounded.Bluetooth, onBluetoothSettings)
                                ActionRow("App 權限", if (permissionGranted) "附近裝置已允許" else "需要附近裝置權限", Icons.Rounded.Security, onAppSettings)
                            }
                            SectionCard {
                                OutlinedButton(onClick = onExport, modifier = Modifier.fillMaxWidth().padding(top = 12.dp).testTag("export_diagnostics")) {
                                    Icon(Icons.Rounded.SaveAlt, null); Spacer(Modifier.width(8.dp)); Text("匯出診斷")
                                }
                            }
                            Text("SoundDeck ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            TextButton(onClick = onLicenses, modifier = Modifier.testTag("licenses")) { Text("開源授權") }
                        }
                        3, 4 -> {
                            TextButton(onClick = { navigate(2) }) { Text("返回設定") }
                            if (page == 3) BatteryAnalysisPage(state, onNotifications) else ConnectionInfoPage(state)
                        }
                    }
                }
            }
            AppliedSettingPill(state.appliedSettingId, state.appliedSettingAtMillis, state.message == null && state.pending == null,
                onDismissApplied, Modifier.align(Alignment.BottomCenter).height(feedbackHeight).padding(bottom = 8.dp))
            }
        }
    }
}

}

@Composable private fun ScreenHeader(state: HeadphoneState, action: (ControlAction) -> Unit, showStatus: Boolean) {
    Surface {
        FlowRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("SoundDeck", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(vertical = 8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (state.ready) IconButton(onClick = { action(ControlAction.Refresh) }, enabled = state.pending == null) {
                    Icon(Icons.Rounded.Refresh, "重新讀取", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (showStatus) StatusPill(state.ready, state.connectionLabel)
            }
        }
    }
}

@Composable private fun StatusPill(ready: Boolean, label: String) {
    val colors = MaterialTheme.colorScheme
    val container by animateColorAsState(if (ready) colors.primaryContainer else colors.surfaceContainerHigh,
        tween(220), label = "connectionBackground")
    val dot by animateColorAsState(if (ready) colors.primary else colors.outline,
        tween(FEEDBACK_MS), label = "connectionIndicator")
    Surface(color = container, shape = RoundedCornerShape(50)) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.size(6.dp).background(dot, CircleShape))
            Text(label, Modifier.valueChange(label), style = MaterialTheme.typography.labelSmall)
        }
    }
}
@Composable private fun HeadphoneCard(state: HeadphoneState, permission: Boolean, connect: () -> Unit, disconnect: () -> Unit) {
    val busy = state.connection == ConnectionState.CONNECTING || state.connection == ConnectionState.SYNCING ||
        state.connection == ConnectionState.RECOVERING
    SectionCard {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp),
            itemVerticalAlignment = Alignment.CenterVertically) {
            SectionTitle(Icons.Rounded.Headphones, state.model ?: "WF-1000XM5")
            StatusPill(state.ready, state.connection.label)
        }
        Spacer(Modifier.height(12.dp))
        if (state.ready || busy) OutlinedButton(onClick = disconnect, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            if (busy) { CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp); Spacer(Modifier.width(8.dp)) }
            Text(if (state.connection == ConnectionState.RECOVERING) "取消恢復連線" else if (busy) "取消連線" else "中斷連線")
        } else Button(onClick = connect, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("connect")) {
            Icon(Icons.Rounded.Bluetooth, null); Spacer(Modifier.width(8.dp)); Text(if (permission) "連接耳機" else "授權並連線")
        }
    }
}
@Composable private fun BatteryRow(state: HeadphoneState) {
    val links = state.earConnection.takeIf { state.ready }
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        BatteryCard("左耳", state.left, Modifier.weight(1f), links?.left)
        BatteryCard("充電盒", state.case, Modifier.weight(1f))
        BatteryCard("右耳", state.right, Modifier.weight(1f), links?.right)
    }
}

@Composable private fun BatteryCard(label: String, reading: BatteryReading?, modifier: Modifier, link: EarLink? = null) {
    val linkLabel = if (link == EarLink.DISCONNECTED) "未連線" else null
    val chargingLabel = reading?.takeIf { it.charging == true || it.chargingStatus == 3 }?.statusLabel
    Surface(modifier.fillMaxHeight().testTag("battery_$label").semantics(mergeDescendants = true) {},
        shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.padding(horizontal = 8.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium)
            val details = listOfNotNull(linkLabel, chargingLabel).joinToString(" · ")
            val percent = reading?.percent
            Column(Modifier.valueChange(percent to details), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (percent != null) Text("$percent%", style = MaterialTheme.typography.titleLarge, maxLines = 1,
                    autoSize = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = MaterialTheme.typography.titleLarge.fontSize))
                else Text("暫無電量資料", style = MaterialTheme.typography.bodyMedium)
                if (details.isNotEmpty()) Text(details, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

// Use idle availability only for styling. The actual pending state still locks input.
private val HeadphoneState.whenIdle get() = if (pending == null) this else copy(pending = null)

@Composable private fun NoiseCard(state: HeadphoneState, action: (ControlAction) -> Unit) {
    val idle = state.whenIdle
    val ambient = state.noise?.mode == NoiseMode.AMBIENT
    val reportedLevel = (state.noise?.level ?: 1).coerceIn(1,20)
    var level by remember(reportedLevel, state.pending) { mutableFloatStateOf(reportedLevel.toFloat()) }
    SectionCard {
        SectionTitle(Icons.Rounded.GraphicEq, "環境聲音控制")
        Spacer(Modifier.height(12.dp))
        ModeSelector(state.confirmedNoise?.mode, state.canControlNoise, idle.canControlNoise) { action(ControlAction.Noise(it)) }
        if (state.noiseSettled == false) Text(state.noiseStatusLabel, style = MaterialTheme.typography.labelSmall)
        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("環境聲音強度", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            Text(state.noise?.let { "${it.level} / 20" } ?: "— / 20", Modifier.valueChange(state.noise?.level),
                color = MaterialTheme.colorScheme.primary)
        }
        Slider(value = level, onValueChange = { level = it }, valueRange = 1f..20f, steps = 18,
            enabled = state.canControlNoise && ambient,
            colors = sliderColors(locked = ambient && idle.canControlNoise && !state.canControlNoise),
            onValueChangeFinished = {
                action(ControlAction.AmbientLevel(level.roundToInt()))
                level = reportedLevel.toFloat()
            }, modifier = Modifier.testTag("ambient_level"))
        if (level.roundToInt() != reportedLevel) Text("調整至 ${level.roundToInt()}", style = MaterialTheme.typography.labelSmall)
        SettingSwitch("聚焦人聲", state.noise?.voice, state.canControlNoise && ambient, idle.canControlNoise && ambient) {
            action(ControlAction.VoiceFocus(it))
        }
    }
}

@Composable private fun SpeakCard(state: HeadphoneState, action: (ControlAction) -> Unit) {
    val idle = state.whenIdle
    SectionCard {
        SettingSwitch("Speak-to-Chat", state.speak, state.canControlSpeak, idle.canControlSpeak) { action(ControlAction.Speak(it)) }
        SettingMenu("語音偵測靈敏度", "speak_sensitivity", state.speakSettings?.sensitivity?.label,
            SpeakSensitivity.entries, { it.label }, { it.name }, state.canControlSpeakSensitivity, idle.canControlSpeakSensitivity) {
            action(ControlAction.SpeakDetection(it))
        }
        SettingMenu("停止說話後結束", "speak_timeout",
            SpeakTimeout.entries.find { it.code == state.speakSettings?.modeOutTime }?.label,
            SpeakTimeout.entries, { it.label }, { it.name }, state.canControlSpeakSensitivity, idle.canControlSpeakSensitivity) {
            action(ControlAction.SpeakEndTime(it))
        }
    }
}

@Composable private fun TouchCard(state: HeadphoneState, action: (ControlAction) -> Unit) {
    SectionCard {
        SectionTitle(Icons.Rounded.TouchApp, "耳機觸控")
        val pending = state.pending != null
        if (state.touchType == null && state.directCycle == null) {
            Text(if (state.ready) "耳機未回報觸控設定能力" else "連線後顯示耳機支援的配置",
                style = MaterialTheme.typography.bodyMedium)
        }
        for (side in 0..1) {
            val key = state.touchKey(side) ?: continue
            val preset = state.assignedPreset(side)
            val sideName = if (side == 0) "左耳" else "右耳"
            val available = state.ready && state.touchKeyEnabled(side)
            val canAssign = available && preset in key.presets
            val presetNames = TouchProtocol.presetLabels
            val currentName = preset?.let { presetNames[it] ?: "其他配置（%02X）".format(it) }
            SettingMenu("${sideName}功能", "touch_$side", currentName,
                key.presets.keys.filter { it in presetNames }, { presetNames.getValue(it) }, { it.toString() },
                canAssign && !pending, canAssign) { action(ControlAction.AssignTouch(side, it)) }
            if (preset !in key.presets) continue
            for (gesture in TouchGesture.entries) {
                if (gesture == TouchGesture.CYCLE && state.directCycle != null) continue
                val current = state.gestureValue(side, gesture)
                val options = state.gestureOptions(side, gesture)
                val label = gesture.labels[current]
                if (options.isEmpty() && label == null) continue
                val title = "$sideName · ${gesture.title}"
                if (options.any { it != current } && preset != null) {
                    val canChange = available && current in key.presets[preset]?.choices?.get(gesture.code).orEmpty()
                    SettingMenu(title, "touch_${side}_${gesture.name}", label, options,
                        { gesture.labels.getValue(it) }, { it.toString() }, canChange && !pending, canChange) {
                        action(ControlAction.SetGesture(side, preset, gesture, it))
                    }
                } else InfoRow(title, label ?: "尚未回報")
            }
        }
        if (state.touchMappings?.presets?.containsKey(state.assignedPreset(0)) == true &&
            state.assignedPreset(0) == state.assignedPreset(1))
            Text("兩耳使用同一配置，手勢設定會一併套用。", style = MaterialTheme.typography.bodySmall)
        if (state.functions?.contains(0x69) == true) {
            val canCycle = state.ready && state.directCycle != null
            SettingMenu("輕按切換組合", "touch_cycle", state.directCycle?.label,
                NoiseCycle.entries, { it.label }, { it.name }, canCycle && !pending, canCycle) {
                action(ControlAction.SetNoiseCycle(it))
            }
        }
    }
}

@Composable private fun EqualizerCard(
    state: HeadphoneState,
    action: (ControlAction) -> Unit,
    viewportHeight: androidx.compose.ui.unit.Dp,
    manualProfiles: ManualEqProfileStore,
) {
    val eq = state.eq
    val cap = state.eqCapability
    val values = state.eqTarget?.bands ?: eq?.bands
    val bands = remember(values) { values.orEmpty().map { it - 10 } }
    val isManual = eq?.preset == MANUAL_EQ_PRESET
    val activeProfile = if (isManual) manualProfiles.activeProfile(values) else null
    val canEdit = state.canAdjustEqBands && (!isManual || manualProfiles.applying == null)
    val direct = state.eqTarget != null && manualProfiles.applying == null
    val adjustable = state.whenIdle.canAdjustEqBands
    val gainColor = if (adjustable) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
    val labelHeight = with(LocalDensity.current) { MaterialTheme.typography.labelMedium.lineHeight.toDp() }
    val sliderHeight = (viewportHeight - labelHeight * 6 - 32.dp).coerceIn(48.dp, 200.dp)
    val reported = remember(eq?.bands) {
        eq?.bands?.takeIf { it.size == 6 && it.all { value -> value in 0..20 } }?.map { it - 10 }
    }
    val change: (Int, Float) -> Unit = { band, value ->
        val gain = value.coerceIn(-10f, 10f).roundToInt() + 10
        val profile = activeProfile?.let { active -> manualProfiles.profiles.firstOrNull { it.slot == active.slot } }
        val current = profile?.bands ?: values.orEmpty()
        if (canEdit && gain != current[band]) {
            val updated = current.toMutableList().apply { this[band] = gain }
            if (profile != null) manualProfiles.save(profile.copy(bands = updated))
            action(ControlAction.Equalizer(state.customEqPreset!!, updated))
        }
    }
    SectionCard {
        SectionTitle(Icons.Rounded.Equalizer, "等化器")
        Spacer(Modifier.height(12.dp))
        EqPresetWheel(cap?.presets.orEmpty(), state.eqTarget?.preset ?: eq?.preset, state.canControlEq,
            pending = state.pending != null) {
            action(ControlAction.Equalizer(it))
        }
        if (eq?.preset == MANUAL_EQ_PRESET) {
            ManualEqProfiles(manualProfiles, activeProfile, eq.bands, enabled = canEdit && state.canControlEq,
                available = adjustable) { profile ->
                if (eq.bands == profile.bands) {
                    manualProfiles.select(profile)
                } else {
                    manualProfiles.applying = profile
                    action(ControlAction.Equalizer(MANUAL_EQ_PRESET, profile.bands))
                }
            }
        }
        if (bands.size == 6 && bands.all { it in -10..10 }) {
            Spacer(Modifier.height(12.dp))
            BoxWithConstraints(Modifier.fillMaxWidth().testTag("eq_bands")) {
                val minimumWidth = maxOf(48.dp, 44.dp * LocalDensity.current.fontScale)
                val columns = (maxWidth / minimumWidth).toInt().coerceIn(1, 5)
                val labels = remember { listOf("400\nHz", "1\nkHz", "2.5\nkHz", "6.3\nkHz", "16\nkHz") }
                val rows = remember(columns) { (1..5).toList().chunked(columns) }
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    // Wire order stays Clear Bass, 400 Hz, 1 kHz, 2.5 kHz, 6.3 kHz, 16 kHz.
                    rows.forEach { row ->
                        Row(Modifier.fillMaxWidth()) {
                            row.forEach { i ->
                                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(eqGainLabel(bands[i]), style = MaterialTheme.typography.titleMedium,
                                        color = gainColor, modifier = Modifier.testTag("eq_gain_$i"))
                                    EqVerticalSlider(bands[i], reported?.get(i), labels[i - 1].replace('\n', ' '),
                                        canEdit, { change(i, it.toFloat()) },
                                        Modifier.fillMaxWidth().height(sliderHeight).testTag("eq_band_$i"),
                                        direct = direct, adjustable = adjustable)
                                    Text(labels[i - 1], textAlign = TextAlign.Center, style = MaterialTheme.typography.labelMedium)
                                    if (reported?.get(i) != bands[i]) Text("已確認\n${reported?.get(i)?.let(::eqGainLabel) ?: "—"}", textAlign = TextAlign.Center,
                                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.testTag("eq_confirmed_$i"))
                                }
                            }
                            repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
            HorizontalDivider(Modifier.padding(vertical = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Clear Bass", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                Text(eqGainLabel(bands[0]), style = MaterialTheme.typography.titleMedium,
                    color = gainColor, modifier = Modifier.testTag("eq_gain_0"))
            }
            ClearBassSlider(bands[0], reported?.get(0), canEdit, adjustable, direct) { change(0, it) }
            if (reported?.get(0) != bands[0]) Text("耳機已確認：${reported?.get(0)?.let(::eqGainLabel) ?: "—"}", style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag("eq_confirmed_0"))
        }
        val status = when {
            state.eqTarget != null -> "等待耳機確認"
            state.eqAvailable == false -> "耳機回報目前無法調整 EQ。"
            !state.ready -> null
            eq != null && eq.preset !in 0xa0..0xa2 -> "此預設的頻段已鎖定。"
            !adjustable -> "目前無法調整 EQ。"
            else -> null
        }
        if (status != null) Text(status,
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 12.dp))
    }
}


@Composable private fun sliderColors(locked: Boolean): SliderColors {
    val defaults = SliderDefaults.colors()
    return if (locked) defaults.copy(
        disabledThumbColor = defaults.thumbColor,
        disabledActiveTrackColor = defaults.activeTrackColor,
        disabledInactiveTrackColor = defaults.inactiveTrackColor,
        disabledActiveTickColor = defaults.activeTickColor,
        disabledInactiveTickColor = defaults.inactiveTickColor,
    ) else defaults
}

@Composable private fun ClearBassSlider(
    value: Int, confirmed: Int?, enabled: Boolean, adjustable: Boolean, direct: Boolean, change: (Float) -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val position by eqThumbPosition(value, direct)
    val colors = sliderColors(locked = adjustable && !enabled)
    Slider(if (direct) value.toFloat() else position, change, enabled = enabled, valueRange = -10f..10f, steps = 19,
        interactionSource = interaction, colors = colors,
        thumb = { slider ->
            // Allow sub-step positions while rendering an animation. Input is still quantized by change().
            SideEffect { slider.shouldAutoSnap = false }
            SliderDefaults.Thumb(interaction, enabled = enabled, colors = colors, thumbSize = DpSize(4.dp, 48.dp))
        },
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("eq_band_0").semantics {
            contentDescription = "Clear Bass"
            stateDescription = "目前 ${eqGainLabel(value)}，耳機已確認 ${confirmed?.let(::eqGainLabel) ?: "未知"}"
        })
}

@Composable internal fun SectionCard(content: @Composable ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.padding(16.dp), content = content)
    }
}
@Composable private fun SectionTitle(icon: ImageVector, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
        Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
    }
}
@Composable internal fun settingButtonColors(locked: Boolean): ButtonColors {
    val defaults = ButtonDefaults.outlinedButtonColors()
    return if (locked) defaults.copy(disabledContentColor = defaults.contentColor) else defaults
}

@Composable private fun SettingSwitch(
    title: String, checked: Boolean?, enabled: Boolean, available: Boolean, onChange: (Boolean) -> Unit,
) {
    Row(Modifier.fillMaxWidth().testTag("switch_$title"), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            if (checked == null) Text("尚未回報", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        val defaults = SwitchDefaults.colors()
        val colors = if (available && !enabled) defaults.copy(
            disabledCheckedThumbColor = defaults.checkedThumbColor,
            disabledCheckedTrackColor = defaults.checkedTrackColor,
            disabledCheckedBorderColor = defaults.checkedBorderColor,
            disabledUncheckedThumbColor = defaults.uncheckedThumbColor,
            disabledUncheckedTrackColor = defaults.uncheckedTrackColor,
            disabledUncheckedBorderColor = defaults.uncheckedBorderColor,
        ) else defaults
        Switch(checked = checked == true, onCheckedChange = onChange, enabled = enabled, colors = colors)
    }
}
@Composable private fun ActionRow(title: String, subtitle: String, icon: ImageVector, onClick: () -> Unit) {
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    val emphasis by animateFloatAsState(if (pressed) 1f else 0f, tween(if (pressed) 80 else FEEDBACK_MS), label = "actionPress")
    // Content sets the height; no button intrinsic-height assumptions or clipped labels.
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
        .testTag("settings_$title").clickable(interactionSource = interactions, role = Role.Button, onClick = onClick)
        .padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
            if (subtitle.isNotEmpty()) Text(subtitle, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(icon, null, modifier = Modifier.size(20.dp).testTag("settings_icon_$title")
            .graphicsLayer { scaleX = 1f - 0.12f * emphasis; scaleY = scaleX },
            tint = MaterialTheme.colorScheme.primary)
    }
}

@Composable private fun AppliedSettingPill(id: Long?, createdAtMillis: Long, allowed: Boolean, dismiss: (Long) -> Unit, modifier: Modifier) {
    var visible by remember { mutableStateOf(false) }
    val currentDismiss by rememberUpdatedState(dismiss)
    LaunchedEffect(id, allowed) {
        val remaining = (1000 - (android.os.SystemClock.elapsedRealtime() - createdAtMillis)).coerceIn(0, 1000)
        visible = id != null && allowed && remaining > 0
        if (id != null && allowed) {
            delay(remaining)
            visible = false
            delay(250)
            currentDismiss(id)
        }
    }
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        AnimatedVisibility(visible, enter = fadeIn(tween(120)) + slideInVertically(tween(180)) { it / 3 },
            exit = fadeOut(tween(250)) + slideOutVertically(tween(200)) { it / 5 }) {
            Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.inverseSurface,
                contentColor = MaterialTheme.colorScheme.inverseOnSurface, shadowElevation = 3.dp,
                modifier = Modifier.padding(horizontal = 12.dp).testTag("applied_pill")
                    .semantics { liveRegion = LiveRegionMode.Polite }) {
                Text("耳機回報設定相符", Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
@Composable internal fun InfoRow(label: String, value: String, animateValue: Boolean = false) {
    val reading = if (animateValue) Modifier.valueChange(value) else Modifier
    if (LocalDensity.current.fontScale > 1.3f) Column(Modifier.fillMaxWidth().padding(top = 10.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, reading, style = MaterialTheme.typography.bodyMedium)
    } else Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, Modifier.weight(2f).then(reading), style = MaterialTheme.typography.bodyMedium)
    }
}
