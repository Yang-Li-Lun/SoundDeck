package dev.sounddeck

import dev.sounddeck.data.*
import dev.sounddeck.protocol.*
import org.junit.Assert.*
import org.junit.Test

class BatteryAnalysisTest {
    private val samples = (0..10).map { minute ->
        BatteryPoint("one", BatteryPart.LEFT, minute * MINUTE, minute * MINUTE, 60 - minute / 5, 0)
    }

    @Test fun timeWeightedRateIncludesFlatReportsAndEtaNeedsCurrentDischarge() {
        val rate = dischargeRate(samples)!!
        assertEquals(12.0, rate.pointsPerHour, 0.0001)
        assertEquals(5.0, rate.remainingHours(BatteryReading(60, false))!!, 0.0001)
        assertNull(rate.remainingHours(BatteryReading(60, true)))
        assertNull(rate.remainingHours(BatteryReading(60, false, chargingStatus = 3)))
        assertNull(rate.remainingHours(null))
    }

    @Test fun boundariesExcludeBothAdjacentIntervalsRatherThanBridgingMissingObservations() {
        val boundary = samples[5]
        for (invalid in listOf(boundary.copy(status = 1), boundary.copy(status = 2), boundary.copy(status = 3),
            boundary.copy(status = null), boundary.copy(percent = null), boundary.copy(session = "two"),
            boundary.copy(time = 100 * MINUTE), boundary.copy(elapsed = 80 * MINUTE),
            boundary.copy(percent = 99), boundary.copy(part = BatteryPart.RIGHT))) {
            assertNull(dischargeRate(samples.toMutableList().apply { set(5, invalid) }))
        }
        assertFalse(samples.last().follows(samples.first()))
        assertNull(dischargeRate(samples.dropLast(1)))
        assertNull(dischargeRate(samples.map { it.copy(percent = 70) }))
        assertNull(dischargeRate(samples.mapIndexed { i, p -> p.copy(percent = if (i == 10) 10 else 100) }))
    }

    @Test fun caseReportsDoNotRenewEarFreshnessAndZeroIsAValidReading() {
        val ears = SonyEvent.Battery(BatteryReading(0, false), BatteryReading(20, false), null, true)
        val case = SonyEvent.Battery(null, null, BatteryReading(40, true), false)
        val s = HeadphoneState().receive(ears, 0).receive(case, 2 * MINUTE)
        assertEquals(0, s.expireBattery(179_999).left?.percent)
        val expired = s.expireBattery(180_000)
        assertNull(expired.left); assertNull(expired.right); assertEquals(40, expired.case?.percent)
        assertEquals(40, expired.expireBattery(299_999).case?.percent)
        assertNull(expired.expireBattery(300_000).case)
        val reversed = HeadphoneState().receive(case, 0).receive(ears, 120_000).expireBattery(180_000)
        assertNull(reversed.case)
        assertEquals(0, reversed.left?.percent)
        assertEquals(20, reversed.right?.percent)
    }

    @Test fun unknownFullChargingAndRepeatedLowCannotTriggerAndBothEarsMustRecover() {
        val low = BatteryReading(10, false)
        val high = BatteryReading(80, false)
        assertEquals(AlertDecision.WAIT, alertDecision(listOf(low), 0, false))
        assertEquals(AlertDecision.NOTIFY, alertDecision(listOf(null, low), 10, false))
        assertEquals(AlertDecision.WAIT, alertDecision(listOf(low, high), 20, true))
        assertEquals(AlertDecision.WAIT, alertDecision(listOf(null, high), 20, true))
        assertEquals(AlertDecision.WAIT, alertDecision(listOf(BatteryReading(5, true), BatteryReading(0, null)), 20, false))
        assertEquals(AlertDecision.REARM, alertDecision(listOf(high, high), 20, true))
    }

    @Test fun audioRequiresTheSelectedAddressOrConfirmedGroupRegardlessOfControlTransport() {
        val peer = AudioPeer("audio", 7)
        assertEquals(AudioRelation.UNKNOWN, AudioEndpointSnapshot(listOf(peer)).relation("control"))
        assertEquals(AudioRelation.GROUP, AudioEndpointSnapshot(listOf(peer), 7).relation("control"))
        assertEquals(AudioRelation.ADDRESS, AudioEndpointSnapshot(listOf(peer)).relation("AUDIO"))
        assertEquals(AudioRelation.EMPTY, AudioEndpointSnapshot(emptyList()).relation("control"))
    }
}
