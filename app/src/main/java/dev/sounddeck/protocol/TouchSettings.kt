package dev.sounddeck.protocol

enum class SpeakTimeout(val code: Int, val label: String) {
    SHORT(0, "短（約 5 秒）"), STANDARD(1, "標準（約 15 秒）"), LONG(2, "長（約 30 秒）"), MANUAL(3, "不自動結束")
}

enum class NoiseCycle(val code: Int, val label: String) {
    ALL(1, "降噪 → 環境聲 → 關閉"), NOISE_AMBIENT(2, "降噪 ↔ 環境聲"),
    NOISE_OFF(3, "降噪 ↔ 關閉"), AMBIENT_OFF(4, "環境聲 ↔ 關閉")
}

enum class TouchGesture(val code: Int, val title: String, val labels: Map<Int, String>) {
    CYCLE(0, "輕按切換組合", NoiseCycle.entries.associate { it.code to it.label }),
    REPEAT(3, "連續點按（4 下以上）", mapOf(0x23 to "提高音量", 0x24 to "降低音量", 0 to "無功能"))
}

object TouchProtocol {
    val presetLabels = mapOf(0x00 to "環境聲音控制", 0x35 to "環境聲音控制與 Quick Access",
        0x43 to "環境聲音控制（Quick Access 限傳統藍牙）", 0x20 to "播放控制",
        0x22 to "播放控制（語音助理受限）", 0x21 to "曲目控制", 0x10 to "音量控制", 0xff to "不指派")

    fun subtype(functions: Set<Int>?) = when {
        functions?.contains(0xfe) == true -> 0x0e
        functions?.contains(0xf3) == true -> 3
        else -> null
    }

    data class Preset(val fixed: Map<Int, Int>, val choices: Map<Int, List<Int>>)
    data class Key(val id: Int, val type: Int, val presets: Map<Int, Preset>)
    data class Capability(val subtype: Int, val keys: List<Key>) : SonyEvent
    data class Assignments(val subtype: Int, val presets: List<Int>) : SonyEvent
    data class Mappings(val subtype: Int, val presets: Map<Int, Map<Int, Int>>) : SonyEvent
    data class Availability(val subtype: Int, val enabled: List<Boolean>) : SonyEvent
    data class Cycle(val value: NoiseCycle) : SonyEvent

    fun parse(b: List<Int>): SonyEvent? {
        val type = b[1]
        if (type !in listOf(3, 0x0e)) return null
        return when (b[0]) {
            0xf1 -> parseCapability(b)
            0xf3, 0xf5 -> if (b.size >= 3 && b.size == 3 + b[2] && b.drop(3).all { it in 0..1 })
                Availability(type, b.drop(3).map { it == 0 }) else null
            0xf7, 0xf9 -> if (b.size >= 3 && b.size == 3 + b[2]) Assignments(type, b.drop(3)) else null
            0xfb, 0xfd -> parseMappings(b)
            else -> null
        }
    }

    private fun parseCapability(b: List<Int>): Capability? {
        var pos = 2
        if (b[1] == 0x0e && b.getOrNull(pos++) !in 0..2) return null
        val count = b.getOrNull(pos++) ?: return null
        val keys = mutableListOf<Key>()
        repeat(count) {
            if (pos + 4 > b.size) return null
            val id = b[pos++]
            val type = b[pos++]
            pos++ // Default preset is separate from the current assignment.
            val presets = mutableMapOf<Int, Preset>()
            repeat(b[pos++]) {
                if (pos + 3 > b.size) return null
                val code = b[pos++]
                val fixedCount = b[pos++]
                val choiceCount = b[pos++]
                if (fixedCount + choiceCount == 0 || pos + 2 * fixedCount > b.size) return null
                val fixed = mutableMapOf<Int, Int>()
                repeat(fixedCount) { if (fixed.put(b[pos++], b[pos++]) != null) return null }
                val choices = mutableMapOf<Int, List<Int>>()
                repeat(choiceCount) {
                    if (pos + 3 > b.size) return null
                    val gesture = b[pos++]
                    pos++ // Factory function. Only an extended parameter reports the active selection.
                    val size = b[pos++]
                    if (pos + size > b.size || choices.put(gesture, b.subList(pos, pos + size)) != null) return null
                    pos += size
                }
                if (presets.put(code, Preset(fixed, choices)) != null) return null
            }
            if (keys.any { it.id == id }) return null
            keys += Key(id, type, presets)
        }
        return Capability(b[1], keys).takeIf { pos == b.size }
    }

    private fun parseMappings(b: List<Int>): Mappings? {
        val presets = mutableMapOf<Int, Map<Int, Int>>()
        var pos = 3
        repeat(b.getOrNull(2) ?: return null) {
            if (pos + 2 > b.size) return null
            val preset = b[pos++]
            val count = b[pos++]
            if (pos + 2 * count > b.size) return null
            val actions = mutableMapOf<Int, Int>()
            repeat(count) { if (actions.put(b[pos++], b[pos++]) != null) return null }
            if (presets.put(preset, actions) != null) return null
        }
        return Mappings(b[1], presets).takeIf { pos == b.size }
    }
}
