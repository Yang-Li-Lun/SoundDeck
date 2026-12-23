package dev.sounddeck.data

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.content.edit
import dev.sounddeck.R
import dev.sounddeck.control.ControlService
import dev.sounddeck.protocol.SonyEvent
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.UUID

internal data class ControlTiming(val started: Long, val count: Long = 0, val totalNanos: Long = 0)
internal data class HistoryWindow(
    val from: Long, val until: Long, val series: Map<BatteryPart, List<BatteryPoint>>,
    val rates: Map<BatteryPart, DischargeRate?>,
)

internal class HeadphoneInsights(private val context: Context, private val db: DeviceHistory = DeviceHistory(context),
                                preferencesName: String = "insights") {
    private val preferences = context.getSharedPreferences(preferencesName, Context.MODE_PRIVATE)
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private val worker = Dispatchers.IO.limitedParallelism(1)
    private val scope = CoroutineScope(SupervisorJob() + worker)
    val batteryRevision = MutableStateFlow(0L)
    val linkRevision = MutableStateFlow(0L)
    val error = MutableStateFlow<String?>(null)
    val timing = MutableStateFlow<ControlTiming?>(null)
    private val settings = MutableStateFlow(AlertGroup.entries.associateWith { preferences.getInt(it.name, 0) })
    val thresholds = settings.asStateFlow()

    fun deviceKey(address: String): String = preferences.getString("device.$address", null)
        ?: UUID.randomUUID().toString().also { id -> preferences.edit { putString("device.$address", id) } }

    private fun write(action: () -> Unit) {
        scope.launch {
            try { action() } catch (_: RuntimeException) { error.value = "無法儲存或處理本機紀錄。" }
        }
    }

    fun record(device: String, session: String, time: Long, elapsed: Long, event: SonyEvent.Battery,
               currentSession: () -> Boolean) = write {
        db.record(device, session, time, elapsed, event)
        try {
            if (currentSession() && SystemClock.elapsedRealtime() - elapsed in 0 until BATTERY_FRESH_MS)
                checkAlert(device, event)
        } finally { batteryRevision.update { it + 1 } }
    }

    fun link(device: String, time: Long, channel: LinkChannel, event: LinkEvent) = write {
        db.link(device, time, channel, event)
        linkRevision.update { it + 1 }
    }

    suspend fun window(device: String?, duration: Long): HistoryWindow = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val series = device?.let { db.battery(it, now - duration, now).groupBy(BatteryPoint::part) }.orEmpty()
        HistoryWindow(now - duration, now, series, series.filterKeys { it != BatteryPart.CASE }.mapValues { dischargeRate(it.value) })
    }

    suspend fun links(device: String?, count: Int) = withContext(Dispatchers.IO) {
        device?.let { db.links(it, System.currentTimeMillis(), count) }.orEmpty()
    }

    fun clear(device: String) = write {
        db.clearBattery(device)
        batteryRevision.update { it + 1 }
    }

    fun threshold(group: AlertGroup, percent: Int) = write {
        require(percent in 0..100)
        if (settings.value[group] == percent) return@write
        preferences.edit {
            putInt(group.name, percent)
            if (percent == 0) {
                val prefix = "low.${group.name}."
                preferences.all.keys.filter { it.startsWith(prefix) }.forEach { key ->
                    notifications.cancel(key.removePrefix(prefix), 201 + group.ordinal)
                    remove(key)
                }
            }
        }
        settings.update { it + (group to percent) }
    }

    private fun checkAlert(device: String, event: SonyEvent.Battery) {
        val group = if (event.earbuds) AlertGroup.EARS else AlertGroup.CASE
        val threshold = settings.value.getValue(group)
        val parts = if (event.earbuds) listOf(BatteryPart.LEFT to event.left, BatteryPart.RIGHT to event.right)
            else listOf(BatteryPart.CASE to event.case)
        val latch = "low.${group.name}.$device"
        when (alertDecision(parts.map { it.second }, threshold, preferences.getBoolean(latch, false))) {
            AlertDecision.WAIT -> return
            AlertDecision.REARM -> {
                notifications.cancel(device, 201 + group.ordinal)
                preferences.edit { remove(latch) }
            }
            AlertDecision.NOTIFY -> {
                if (!notifications.areNotificationsEnabled()) return
                val channel = "battery-low"
                notifications.createNotificationChannel(NotificationChannel(channel, "低電量提醒", NotificationManager.IMPORTANCE_DEFAULT))
                if (notifications.getNotificationChannel(channel)?.importance == NotificationManager.IMPORTANCE_NONE) return
                val details = parts.mapNotNull { (part, reading) -> reading?.percent?.let { "${part.label} $it%" } }.joinToString(" · ")
                val alert = NotificationCompat.Builder(context, channel).setSmallIcon(R.drawable.ic_headphones)
                    .setContentTitle("${group.label}低電量").setContentText(details).setAutoCancel(true)
                    .setOnlyAlertOnce(true).setContentIntent(ControlService.openApp(context)).build()
                // Commit on the history worker before posting so even immediate process death cannot repeat the alert.
                check(preferences.edit().putBoolean(latch, true).commit())
                try { notifications.notify(device, 201 + group.ordinal, alert) } catch (_: SecurityException) {
                    preferences.edit { remove(latch) }
                }
            }
        }
    }
}
