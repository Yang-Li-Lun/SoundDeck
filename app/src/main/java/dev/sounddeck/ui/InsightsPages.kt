package dev.sounddeck.ui

import android.app.NotificationManager
import android.os.SystemClock
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import dev.sounddeck.data.*
import dev.sounddeck.repository
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.catch
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

internal fun observedTime(time: Long): String =
    DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(time))

private fun decimal(value: Double) = String.format(Locale.getDefault(), "%.1f", value)

@Composable internal fun BatteryAnalysisPage(state: HeadphoneState, onNotifications: () -> Unit,
    insights: HeadphoneInsights = LocalContext.current.repository.insights,
    device: String? = LocalContext.current.repository.historyDevice) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var days by rememberSaveable { mutableIntStateOf(1) }
    var confirm by rememberSaveable(device) { mutableStateOf(false) }
    val revision by insights.batteryRevision.collectAsStateWithLifecycle()
    var window by remember(device, days) { mutableStateOf<HistoryWindow?>(null) }
    var readFailed by remember(device, days) { mutableStateOf(false) }
    LaunchedEffect(lifecycle, device, days, revision) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                try {
                    window = insights.window(device, DAY * days)
                    readFailed = false
                } catch (_: android.database.SQLException) { readFailed = true; window = null }
                delay(MINUTE)
            }
        }
    }
    Text("電量分析", style = MaterialTheme.typography.headlineSmall)
    SectionCard {
        Text("歷史電量", style = MaterialTheme.typography.titleMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(1, 7, 30).forEach { value ->
                FilterChip(selected = value == days, onClick = { days = value },
                    label = { Text(if (value == 1) "24 小時" else "$value 天") })
            }
        }
        val data = window
        if (data != null) BatteryChart(data)
        else Text(if (readFailed) "無法讀取電量歷史" else "讀取中…")
    }
    SectionCard {
        Text("放電估算", style = MaterialTheme.typography.titleMedium)
        for ((part, live) in listOf(BatteryPart.LEFT to state.left, BatteryPart.RIGHT to state.right)) {
            val rate = window?.rates?.get(part)
            val remaining = rate?.remainingHours(live.takeIf { state.ready })
            InfoRow("${part.label}每小時耗電", rate?.let { "${decimal(it.pointsPerHour)} 個百分點" } ?: "資料不足")
            InfoRow("${part.label}預估剩餘", remaining?.let { "約 ${decimal(it)} 小時" } ?: "資料不足")
        }
        val left = window?.rates?.get(BatteryPart.LEFT)
        val right = window?.rates?.get(BatteryPart.RIGHT)
        val difference = if (left != null && right != null) left.pointsPerHour - right.pointsPerHour else null
        InfoRow("每小時耗電差異", when {
            difference == null -> "資料不足"
            abs(difference) < 0.05 -> "相近（差距 < 0.1 個百分點）"
            else -> "${if (difference > 0) "左耳" else "右耳"}多 ${decimal(abs(difference))} 個百分點"
        })
        Text("各耳在所選期間須累積至少 10 分鐘有效放電與兩次電量下降。剩餘時間須有目前放電回報。",
            style = MaterialTheme.typography.bodySmall)
    }
    SectionCard {
        Text("低電量提醒", style = MaterialTheme.typography.titleMedium)
        val settings by insights.thresholds.collectAsStateWithLifecycle()
        val thresholds = remember { listOf(0, 5, 10, 15, 20, 25, 30) }
        fun thresholdLabel(value: Int) = if (value == 0) "關閉" else "$value% 以下"
        AlertGroup.entries.forEach { group ->
            SettingMenu(group.label, "threshold_${group.name}", thresholdLabel(settings.getValue(group)),
                thresholds, ::thresholdLabel, { it.toString() }, enabled = true) { value ->
                insights.threshold(group, value)
            }
        }
        if (settings.values.any { it > 0 }) {
            val allowed = context.getSystemService(NotificationManager::class.java).areNotificationsEnabled()
            TextButton(onClick = onNotifications) { Text(if (allowed) "系統通知設定" else "允許系統通知") }
        }
    }
    val failure by insights.error.collectAsStateWithLifecycle()
    failure?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    OutlinedButton(enabled = device != null, onClick = { confirm = true }) {
        Text("清除電量歷史")
    }
    if (confirm && device != null) AlertDialog(modifier = Modifier.dialogEntrance(), onDismissRequest = { confirm = false },
        title = { Text("清除電量歷史？") }, text = { Text("將永久刪除此配對記錄所有期間的電量與放電樣本。") },
        confirmButton = { TextButton(onClick = { confirm = false; insights.clear(device) }) { Text("清除") } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("取消") } })
}

@Composable internal fun ConnectionInfoPage(state: HeadphoneState) {
    val repo = LocalContext.current.repository
    val device = repo.historyDevice
    val address = repo.selectedAddress
    val unknown = "無法取得"
    Text("進階連線資訊", style = MaterialTheme.typography.headlineSmall)
    SectionCard {
        Text("耳機回報", style = MaterialTheme.typography.titleMedium)
        InfoRow("型號", state.model ?: unknown)
        InfoRow("韌體版本", state.firmware ?: unknown)
        InfoRow("音訊 Codec", state.codec?.takeUnless { it == "尚未回報" } ?: unknown, animateValue = true)
    }
    SectionCard {
        Text("音訊連線 · Android", style = MaterialTheme.typography.titleMedium)
        key(address) {
            val source = remember(repo, address) { repo.audioProfiles(address).catch { emit(System.currentTimeMillis() to emptyMap()) } }
            val snapshot by source.collectAsStateWithLifecycle(initialValue = null)
            InfoRow("A2DP", snapshot?.second?.get("A2DP")?.label ?: unknown, animateValue = true)
            InfoRow("LE Audio", snapshot?.second?.get("LE_AUDIO")?.label ?: unknown, animateValue = true)
            snapshot?.let { Text("系統連線快照　${observedTime(it.first)}", style = MaterialTheme.typography.bodySmall) }
        }
        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        InfoRow("音訊取樣率", unknown)
        InfoRow("位元深度", unknown)
        InfoRow("聲道", unknown)
        InfoRow("實際音訊位元率", unknown)
    }
    SectionCard {
        Text("控制連線 · App 實測", style = MaterialTheme.typography.titleMedium)
        InfoRow("狀態", state.connectionLabel, animateValue = true)
        val timing by repo.insights.timing.collectAsStateWithLifecycle()
        val current = timing.takeIf { state.ready }
        InfoRow("控制通道", state.controlTransport?.label?.takeIf { state.ready } ?: unknown)
        val start = current?.started
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        var seconds by remember(start) { mutableLongStateOf(0L) }
        LaunchedEffect(lifecycle, start) {
            if (start != null) lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    seconds = (SystemClock.elapsedRealtime() - start) / 1000
                    delay(1000)
                }
            }
        }
        InfoRow("持續時間", if (start == null) unknown else "%d:%02d:%02d".format(seconds / 3600, seconds / 60 % 60, seconds % 60))
        InfoRow("控制命令平均往返", current?.takeIf { it.count > 0 }?.let {
            "${decimal(it.totalNanos / 1_000_000.0 / it.count)} ms（${it.count} 筆）"
        } ?: unknown)
    }
    val revision by repo.insights.linkRevision.collectAsStateWithLifecycle()
    var count by rememberSaveable(device) { mutableIntStateOf(20) }
    var records by remember(device) { mutableStateOf(emptyList<LinkRecord>()) }
    var failed by remember(device) { mutableStateOf(false) }
    LaunchedEffect(device, revision, count) {
        try { records = repo.insights.links(device, count + 1); failed = false }
        catch (_: android.database.SQLException) { failed = true }
    }
    SectionCard {
        Text("連線紀錄", style = MaterialTheme.typography.titleMedium)
        if (failed) Text("無法讀取連線紀錄")
        else if (records.isEmpty()) Text("尚無紀錄")
        else records.take(count).forEach { record ->
            InfoRow(observedTime(record.time), "${record.channel.source} · ${record.channel.label} ${record.event.label}")
        }
        if (records.size > count) TextButton(onClick = { count += 20 }) { Text("顯示更多") }
    }
}
