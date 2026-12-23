package dev.sounddeck.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.sounddeck.data.*
import kotlin.math.abs

private val styles = listOf("實線", "虛線", "點線")

@Composable internal fun BatteryChart(data: HistoryWindow) {
    var mask by rememberSaveable { mutableIntStateOf(7) }
    val palette = MaterialTheme.colorScheme
    val colors = listOf(palette.primary, palette.tertiary, palette.onSurfaceVariant)
    val grid = palette.outlineVariant
    val visible = remember(data, mask) { data.series.filterKeys { mask and (1 shl it.ordinal) != 0 } }
    var picked by remember(data.from, mask) { mutableStateOf<BatteryPoint?>(null) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        BatteryPart.entries.forEach { part ->
            val bit = 1 shl part.ordinal
            FilterChip(mask and bit != 0, { if (mask != bit) mask = mask xor bit },
                label = { Text("${part.label}·${styles[part.ordinal]}") })
        }
    }
    val hasValues = remember(visible) { visible.values.any { series -> series.any { it.percent != null } } }
    if (!hasValues) {
        Text("所選期間與部位沒有有效電量回報", modifier = Modifier.padding(vertical = 16.dp))
        return
    }
    // A background refresh of the same period keeps the trace steady.
    val reveal by revealProgress(mask to (data.until - data.from), 360)
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Column(Modifier.height(160.dp).padding(end = 6.dp), verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.End) {
            listOf("100%", "50%", "0%").forEach { Text(it, style = MaterialTheme.typography.labelSmall) }
        }
        Box(Modifier.weight(1f).height(160.dp).semantics { contentDescription = "電量折線圖，點選時間查看耳機回報" }
            .pointerInput(visible, data.from) {
                detectTapGestures { tap ->
                    val time = data.from + ((data.until - data.from) * (tap.x / size.width).coerceIn(0f, 1f)).toLong()
                    picked = visible.values.asSequence().flatMap { it.asSequence() }
                        .filter { it.percent != null }.minByOrNull { abs(it.time - time) }
                }
            }) {
            Spacer(Modifier.fillMaxSize().drawWithCache {
                val w = size.width
                val margin = 3.dp.toPx()
                val h = (size.height - margin * 2).coerceAtLeast(0f)
                fun x(time: Long) = ((time - data.from).toDouble() / (data.until - data.from) * w).toFloat()
                fun y(level: Int) = margin + h * (1f - level / 100f)
                val lines = mutableListOf<Triple<Path, Color, Stroke>>()
                val dots = mutableListOf<Pair<Offset, Color>>()
                visible.forEach { (part, series) ->
                    val path = Path()
                    val color = colors[part.ordinal]
                    val effect = when (part) {
                        BatteryPart.LEFT -> null
                        BatteryPart.RIGHT -> PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 4.dp.toPx()))
                        BatteryPart.CASE -> PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 3.dp.toPx()))
                    }
                    var previous: BatteryPoint? = null
                    for (point in series) {
                        val level = point.percent
                        if (level == null) { previous = null; continue }
                        val px = x(point.time)
                        val py = y(level)
                        val last = previous
                        if (last == null || !point.follows(last)) {
                            path.moveTo(px, py)
                            dots += Offset(px, py) to color
                        } else path.lineTo(px, py)
                        previous = point
                    }
                    lines += Triple(path, color, Stroke(width = 2.dp.toPx(), pathEffect = effect))
                }
                onDrawBehind {
                    listOf(0, 50, 100).forEach { drawLine(grid, Offset(0f, y(it)), Offset(w, y(it))) }
                    fun trace(opacity: Float) {
                        lines.forEach { (path, color, stroke) -> drawPath(path, color, alpha = opacity, style = stroke) }
                        dots.forEach { (at, color) -> drawCircle(color, 2.dp.toPx(), at, alpha = opacity) }
                    }
                    if (reveal >= 1f) trace(1f) else {
                        trace(0.4f)
                        clipRect(right = w * reveal) { trace(1f) }
                    }
                }
            })
            picked?.let { point ->
                val marker by revealProgress(point, FEEDBACK_MS)
                Canvas(Modifier.fillMaxSize()) {
                    val x = ((point.time - data.from).toDouble() / (data.until - data.from) * size.width).toFloat()
                    val margin = 3.dp.toPx()
                    val y = margin + (size.height - 2 * margin) * (1f - (point.percent ?: return@Canvas) / 100f)
                    drawLine(grid, Offset(x, y * (1f - marker)), Offset(x, y + (size.height - y) * marker), 2.dp.toPx())
                    drawCircle(colors[point.part.ordinal], (2.dp.toPx() + 2.dp.toPx() * marker), Offset(x, y))
                }
            }
        }
    }
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(observedTime(data.from), style = MaterialTheme.typography.labelSmall)
        Text(observedTime(data.until), style = MaterialTheme.typography.labelSmall)
    }
    val selected = picked
    if (selected != null) {
        Text(observedTime(selected.time), Modifier.valueChange(selected, playInitially = true),
            style = MaterialTheme.typography.titleSmall)
        visible.forEach { (part, series) ->
            series.find { it.time == selected.time && it.session == selected.session && it.elapsed == selected.elapsed }?.let { p ->
                InfoRow(part.label, (p.percent?.let { "$it%" } ?: "未知") + " · " + when (p.status) {
                    0 -> "未充電"; 1 -> "充電中"; 3 -> "已充滿"; else -> "充電狀態未知"
                })
            }
        }
    }
}
