package dev.sounddeck.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import androidx.core.database.sqlite.transaction
import dev.sounddeck.protocol.ControlTransport
import dev.sounddeck.protocol.SonyEvent

internal enum class LinkEvent(val label: String) {
    CONNECT("已連線"), DISCONNECT("已斷線"), RECONNECT("已重連")
}
internal enum class LinkChannel(val source: String, val label: String) {
    BLE("控制", "BLE GATT"), RFCOMM("控制", "RFCOMM"), A2DP("Android 音訊", "A2DP"), LE_AUDIO("Android 音訊", "LE Audio");
    companion object {
        fun control(route: ControlTransport) = when (route) { ControlTransport.BLE -> BLE; ControlTransport.RFCOMM -> RFCOMM }
    }
}
internal data class LinkRecord(val time: Long, val event: LinkEvent, val channel: LinkChannel)

/** Private observations for a single installation. Endpoint keys and session IDs are random local IDs. */
internal class DeviceHistory(context: Context, name: String = "device-history.db") :
    SQLiteOpenHelper(context, name, null, 1) {
    private var lastPrune = 0L

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE battery (device TEXT NOT NULL, session TEXT NOT NULL, part TEXT NOT NULL, time INTEGER NOT NULL, elapsed INTEGER NOT NULL, percent INTEGER, status INTEGER)")
        db.execSQL("CREATE INDEX battery_window ON battery(device,time)")
        db.execSQL("CREATE TABLE links (device TEXT NOT NULL, time INTEGER NOT NULL, event TEXT NOT NULL, route TEXT NOT NULL)")
        db.execSQL("CREATE INDEX link_window ON links(device,time)")
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = error("Unknown history schema")

    private fun prune(now: Long) {
        if (now - lastPrune in 0 until DAY) return
        val args = arrayOf((now - 30 * DAY).toString())
        writableDatabase.delete("battery", "time < ?", args)
        writableDatabase.delete("links", "time < ?", args)
        lastPrune = now
    }

    fun record(device: String, session: String, time: Long, elapsed: Long, event: SonyEvent.Battery) {
        writableDatabase.transaction {
            prune(time)
            val parts = if (event.earbuds) listOf(BatteryPart.LEFT to event.left, BatteryPart.RIGHT to event.right)
                else listOf(BatteryPart.CASE to event.case)
            for ((part, reading) in parts) {
                // A missing value is a gap marker. Never substitute the other report or an older percent.
                insertOrThrow("battery", null, ContentValues().apply {
                    put("device", device); put("session", session); put("time", time); put("elapsed", elapsed)
                    put("part", part.name); put("percent", reading?.percent); put("status", reading?.chargingStatus)
                })
            }
        }
    }

    fun battery(device: String, since: Long, until: Long): List<BatteryPoint> = readableDatabase.rawQuery(
        "SELECT session,part,time,elapsed,percent,status FROM battery WHERE device=? AND time BETWEEN ? AND ? ORDER BY rowid",
        arrayOf(device, since.toString(), until.toString())
    ).use { cursor -> buildList {
        while (cursor.moveToNext()) add(BatteryPoint(cursor.getString(0), BatteryPart.valueOf(cursor.getString(1)),
            cursor.getLong(2), cursor.getLong(3), if (cursor.isNull(4)) null else cursor.getInt(4),
            if (cursor.isNull(5)) null else cursor.getInt(5)))
    } }

    fun link(device: String, time: Long, channel: LinkChannel, event: LinkEvent) {
        prune(time)
        val audio = channel == LinkChannel.A2DP || channel == LinkChannel.LE_AUDIO
        val routes = if (audio) listOf(channel.name, channel.name) else listOf(LinkChannel.BLE.name, LinkChannel.RFCOMM.name)
        val previous = readableDatabase.rawQuery(
            "SELECT event FROM links WHERE device=? AND route IN (?,?) ORDER BY rowid DESC LIMIT 1",
            arrayOf(device, routes[0], routes[1])).use { if (it.moveToFirst()) LinkEvent.valueOf(it.getString(0)) else null }
        if (audio && previous != null && (previous == LinkEvent.DISCONNECT) == (event == LinkEvent.DISCONNECT)) return
        val reconnected = event == LinkEvent.CONNECT && previous != null
        writableDatabase.insertOrThrow("links", null, ContentValues().apply {
            put("device", device); put("time", time); put("route", channel.name)
            put("event", if (reconnected) LinkEvent.RECONNECT.name else event.name)
        })
    }

    fun links(device: String, now: Long, limit: Int): List<LinkRecord> = readableDatabase.rawQuery(
        "SELECT time,event,route FROM links WHERE device=? AND time BETWEEN ? AND ? ORDER BY rowid DESC LIMIT ?",
        arrayOf(device, (now - 30 * DAY).toString(), now.toString(), limit.toString())
    ).use { cursor -> buildList {
        while (cursor.moveToNext()) add(LinkRecord(cursor.getLong(0), LinkEvent.valueOf(cursor.getString(1)),
            LinkChannel.valueOf(cursor.getString(2))))
    } }

    fun clearBattery(device: String) { writableDatabase.delete("battery", "device=?", arrayOf(device)) }
}
