package dev.sounddeck.data

import dev.sounddeck.protocol.BatteryReading
import kotlin.math.abs

internal const val MINUTE = 60_000L
internal const val DAY = 24 * 60 * MINUTE
// The existing idle refresh is once a minute. A missing component gets its own expiry.
internal const val BATTERY_FRESH_MS = 3 * MINUTE

internal enum class BatteryPart(val label: String) { LEFT("左耳"), RIGHT("右耳"), CASE("充電盒") }

internal data class BatteryPoint(
    val session: String, val part: BatteryPart, val time: Long, val elapsed: Long,
    val percent: Int?, val status: Int?,
) {
    fun follows(previous: BatteryPoint): Boolean {
        val interval = elapsed - previous.elapsed
        val wallInterval = time - previous.time
        return session == previous.session && part == previous.part && interval in 1..BATTERY_FRESH_MS &&
            wallInterval in 0..BATTERY_FRESH_MS && abs(wallInterval - interval) <= 5_000
    }
}

internal data class DischargeRate(val pointsPerHour: Double) {
    fun remainingHours(reading: BatteryReading?): Double? =
        reading?.takeIf { it.chargingStatus == 0 }?.percent?.div(pointsPerHour)
}

/** Input is one component in reception order. Equal levels contribute observed time. */
internal fun dischargeRate(points: List<BatteryPoint>): DischargeRate? {
    var duration = 0L
    var drop = 0
    var declines = 0
    for (index in 1 until points.size) {
        val a = points[index - 1]
        val b = points[index]
        if (!b.follows(a) || a.status != 0 || b.status != 0) continue
        val before = a.percent ?: continue
        val after = b.percent ?: continue
        if (after > before) continue
        duration += b.elapsed - a.elapsed
        drop += before - after
        if (after < before) declines++
    }
    if (duration < 10 * MINUTE || declines < 2) return null
    return DischargeRate(drop * 60.0 * MINUTE / duration)
}

internal enum class AlertGroup(val label: String) { EARS("耳機"), CASE("充電盒") }
internal enum class AlertDecision { WAIT, NOTIFY, REARM }

internal fun alertDecision(readings: List<BatteryReading?>, threshold: Int, latched: Boolean): AlertDecision {
    if (threshold <= 0) return AlertDecision.WAIT
    if (latched && readings.all { (it?.percent ?: -1) > threshold }) return AlertDecision.REARM
    if (!latched && readings.any { it?.chargingStatus == 0 && it.percent in 0..threshold }) return AlertDecision.NOTIFY
    return AlertDecision.WAIT
}
