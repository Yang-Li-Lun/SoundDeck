package dev.sounddeck.data

import dev.sounddeck.protocol.*

enum class ConnectionState(val label: String) {
    DISCONNECTED("尚未連線"), CONNECTING("正在連線"), SYNCING("讀取耳機狀態"), READY("控制已連線"),
    ERROR("連線失敗"), INTERRUPTED("控制連線中斷"), RECOVERING("等待恢復連線")
}

enum class MessageRecovery { REFRESH, RECONNECT }
data class HeadphoneState(
    val connection: ConnectionState = ConnectionState.DISCONNECTED,
    val model: String? = null,
    val controlTransport: ControlTransport? = null,
    val endpointLabel: String? = null,
    val firmware: String? = null,
    val protocolVersion: Long? = null,
    val functions: Set<Int>? = null,
    val noise: NoiseState? = null,
    val noiseSettled: Boolean? = null,
    val left: BatteryReading? = null,
    val right: BatteryReading? = null,
    val case: BatteryReading? = null,
    val dsee: Boolean? = null,
    val dseeAvailable: Boolean? = null,
    val speak: Boolean? = null,
    val speakPreview: Int? = null,
    val speakSettings: SpeakSettings? = null,
    val touchCapability: TouchProtocol.Capability? = null,
    val touchAssignments: TouchProtocol.Assignments? = null,
    val touchAvailability: TouchProtocol.Availability? = null,
    val touchMappings: TouchProtocol.Mappings? = null,
    val directCycle: NoiseCycle? = null,
    val eq: SonyEvent.Equalizer? = null,
    val eqCapability: SonyEvent.EqCapability? = null,
    val eqAvailable: Boolean? = null,
    val eqTarget: ControlAction.Equalizer? = null,
    val codec: String? = null,
    val pending: String? = null,
    val message: String? = null,
    val messageRecovery: MessageRecovery? = null,
    val appliedSettingId: Long? = null,
    val appliedSettingAtMillis: Long = 0,
    val updatedAt: Long? = null,
    val batteryUpdatedAt: Long? = null,
    val earsElapsed: Long? = null,
    val earConnection: SonyEvent.EarConnection? = null,
    val caseElapsed: Long? = null,
    val diagnostics: List<String> = emptyList(),
    val diagnosticsDropped: Long = 0,
) {
    val ready get() = connection == ConnectionState.READY
    val connectionLabel: String get() {
        if (!ready) return connection.label
        val ears = earConnection
        if (ears == null || ears.left == EarLink.UNKNOWN || ears.right == EarLink.UNKNOWN) {
            return when {
                left?.chargingStatus == 0 && right?.charging == true -> "右耳充電中"
                right?.chargingStatus == 0 && left?.charging == true -> "左耳充電中"
                left?.percent != null && right?.percent == null -> "僅左耳回報電量"
                right?.percent != null && left?.percent == null -> "僅右耳回報電量"
                else -> connection.label
            }
        }
        return when {
            ears.left == EarLink.CONNECTED && ears.right == EarLink.CONNECTED -> "雙耳已連線"
            ears.left == EarLink.CONNECTED -> "僅左耳已連線"
            ears.right == EarLink.CONNECTED -> "僅右耳已連線"
            else -> "雙耳未連線"
        }
    }
    val confirmedNoise get() = noise.takeIf { noiseSettled == true }
    val noiseStatusLabel get() = if (noiseSettled == false) "耳機仍在切換中" else confirmedNoise?.mode?.label ?: "環境聲音模式尚未確認"
    internal val noiseControlsAvailable get() = ready && functions?.contains(0x6b) == true && confirmedNoise != null
    internal val eqControlsAvailable get() = ready && functions?.contains(0x50) == true && eq != null && eqCapability != null && eqAvailable == true
    val canControlNoise get() = pending == null && noiseControlsAvailable
    val canControlEq get() = pending == null && eqControlsAvailable
    val customEqPreset get() = eq?.preset?.takeIf { id ->
        id in 0xa0..0xa2 && eqCapability?.presets?.any { it.id == id } == true
    }
    val canAdjustEqBands get() = ready && (pending == null || eqTarget != null) && functions?.contains(0x50) == true &&
        eqAvailable == true && eqCapability?.bands == 6 && eqCapability.steps == 21 &&
        eq?.bands?.size == 6 && eq.bands.all { it in 0..20 } && customEqPreset != null
    val canControlDsee get() = ready && pending == null && functions?.contains(0xe2) == true && dsee != null && dseeAvailable == true
    val canControlSpeak get() = ready && pending == null && functions?.contains(0xfc) == true && speak != null && speakPreview != null
    val canControlSpeakSensitivity get() = ready && pending == null && functions?.contains(0xfc) == true && speakSettings != null
    val touchType get() = TouchProtocol.subtype(functions)
    fun touchKey(side: Int) = touchCapability?.takeIf { it.subtype == touchType }?.keys
        ?.singleOrNull { it.id == side && it.type == 0 && side in 0..1 }
    fun assignedPreset(side: Int): Int? {
        val keys = touchCapability?.takeIf { it.subtype == touchType }?.keys ?: return null
        val current = touchAssignments?.takeIf { it.subtype == touchType && it.presets.size == keys.size } ?: return null
        return current.presets.getOrNull(keys.indexOfFirst { it.id == side })
    }
    fun touchKeyEnabled(side: Int): Boolean {
        if ((if (side == 0) earConnection?.left else earConnection?.right) == EarLink.DISCONNECTED) return false
        val keys = touchCapability?.keys ?: return false
        val status = touchAvailability?.takeIf { it.subtype == touchType && it.enabled.size == keys.size } ?: return false
        return touchKey(side) != null && status.enabled.getOrNull(keys.indexOfFirst { it.id == side }) == true
    }
    fun gestureValue(side: Int, gesture: TouchGesture): Int? {
        val preset = assignedPreset(side) ?: return null
        val info = touchKey(side)?.presets?.get(preset) ?: return null
        if (gesture.code !in info.choices) return info.fixed[gesture.code]
        return touchMappings?.takeIf { it.subtype == touchType }?.presets?.get(preset)?.get(gesture.code)
    }
    fun gestureOptions(side: Int, gesture: TouchGesture): List<Int> {
        val preset = assignedPreset(side) ?: return emptyList()
        val own = touchKey(side)?.presets?.get(preset)?.choices?.get(gesture.code).orEmpty()
        val otherSide = 1 - side
        val shared = assignedPreset(otherSide) == preset
        val other = touchKey(otherSide)?.presets?.get(preset)?.choices?.get(gesture.code).orEmpty()
        // Extended mappings address a preset, so both ears sharing it must allow the change.
        return own.distinct().filter { it in gesture.labels && (!shared || (touchKeyEnabled(otherSide) && it in other)) }
    }
    fun withDiagnostic(text: String): HeadphoneState {
        val dropped = (diagnostics.size + 1 - MAX_DIAGNOSTICS).coerceAtLeast(0)
        return copy(diagnostics = (diagnostics + text.take(512)).takeLast(MAX_DIAGNOSTICS),
            diagnosticsDropped = diagnosticsDropped + dropped)
    }
    fun expireBattery(elapsed: Long): HeadphoneState {
        val earsExpired = earsElapsed != null && elapsed - earsElapsed >= BATTERY_FRESH_MS
        val caseExpired = caseElapsed != null && elapsed - caseElapsed >= BATTERY_FRESH_MS
        if (!earsExpired && !caseExpired) return this
        return copy(left = left.takeUnless { earsExpired }, right = right.takeUnless { earsExpired },
            case = case.takeUnless { caseExpired }, earsElapsed = earsElapsed.takeUnless { earsExpired },
            caseElapsed = caseElapsed.takeUnless { caseExpired })
    }
    fun receive(event: SonyEvent, now: Long, elapsed: Long = now): HeadphoneState = when(event) {
        is SonyEvent.Protocol -> copy(protocolVersion = event.version)
        is SonyEvent.Functions -> copy(functions = event.values)
        is SonyEvent.EarConnection -> if (functions?.contains(0x11) == true) copy(
            earConnection = event,
            left = left.takeIf { earConnection?.left == event.left || (earConnection == null && event.left == EarLink.CONNECTED) },
            right = right.takeIf { earConnection?.right == event.right || (earConnection == null && event.right == EarLink.CONNECTED) },
        ) else this
        is SonyEvent.Identity -> if (event.type == 1) copy(model = event.value) else copy(firmware = event.value)
        is SonyEvent.Noise -> copy(noise = event.value, noiseSettled = event.settled,
            appliedSettingId = if (event.settled) appliedSettingId else null)
        is SonyEvent.Battery -> if (event.earbuds) copy(left = event.left, right = event.right, batteryUpdatedAt = now, earsElapsed = elapsed)
            else copy(case = event.case, batteryUpdatedAt = now, caseElapsed = elapsed)
        is SonyEvent.Dsee -> copy(dsee = event.enabled)
        is SonyEvent.DseeAvailable -> copy(dseeAvailable = event.enabled)
        is SonyEvent.Speak -> copy(speak = event.enabled, speakPreview = event.preview)
        is SonyEvent.SpeakConfiguration -> copy(speakSettings = event.value)
        is TouchProtocol.Capability -> if (event.subtype == touchType) copy(touchCapability = event) else this
        is TouchProtocol.Assignments -> if (event.subtype == touchType) copy(touchAssignments = event) else this
        is TouchProtocol.Availability -> if (event.subtype == touchType) copy(touchAvailability = event) else this
        is TouchProtocol.Mappings -> if (event.subtype == touchType) copy(touchMappings = event) else this
        is TouchProtocol.Cycle -> copy(directCycle = event.value)
        is SonyEvent.Equalizer -> copy(eq = event)
        is SonyEvent.EqCapability -> copy(eqCapability = event)
        is SonyEvent.EqAvailable -> copy(eqAvailable = event.enabled)
        is SonyEvent.Codec -> copy(codec = event.value)
    }.copy(updatedAt = now)

    companion object { const val MAX_DIAGNOSTICS = 1024 }
}

/** Add profiles only after checking their transport and wire variants. */
data class DeviceProfile(val model: String, val serviceUuid: String)
object DeviceProfiles {
    val supported = listOf(DeviceProfile("WF-1000XM5", SonyProtocol.SERVICE_UUID))
    fun find(name: String?) = supported.firstOrNull { it.model.equals(name, ignoreCase = true) }
    fun advertised(name: String?): DeviceProfile? = name?.trim()?.let {
        find(if (it.startsWith("LE_", true)) it.substring(3) else it)
    }
}

sealed interface ControlAction {
    data class Noise(val mode: NoiseMode, val level: Int? = null, val voice: Boolean? = null): ControlAction
    data class Dsee(val enabled: Boolean): ControlAction
    data class Speak(val enabled: Boolean): ControlAction
    data class SpeakDetection(val sensitivity: SpeakSensitivity): ControlAction
    data class SpeakEndTime(val timeout: SpeakTimeout): ControlAction
    data class AssignTouch(val side: Int, val preset: Int): ControlAction
    data class SetGesture(val side: Int, val preset: Int, val gesture: TouchGesture, val function: Int): ControlAction
    data class SetNoiseCycle(val cycle: NoiseCycle): ControlAction
    /** null toggles against the fresh device response, never a cached Widget snapshot. */
    data class VoiceFocus(val enabled: Boolean? = null): ControlAction
    data class Equalizer(val preset: Int, val bands: List<Int> = emptyList()): ControlAction
    data class AmbientStep(val delta: Int): ControlAction { init { require(delta == -1 || delta == 1) } }
    data class AmbientLevel(val level: Int): ControlAction { init { require(level in 1..20) } }
    data object PreviousEqualizer: ControlAction
    data object NextEqualizer: ControlAction
    data object Refresh: ControlAction
}


