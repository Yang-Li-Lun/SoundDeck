package dev.sounddeck.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import dev.sounddeck.protocol.EqPreset
import kotlin.math.abs

// Keep the remainder of a long swipe inside the wheel when it reaches a neighbouring preset.
private object WheelScrollBoundary : NestedScrollConnection {
    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource) =
        Offset(0f, available.y)

    override suspend fun onPostFling(consumed: Velocity, available: Velocity) = Velocity(0f, available.y)
}

@Composable internal fun EqPresetWheel(
    presets: List<EqPreset>, current: Int?, enabled: Boolean, pending: Boolean = false, onSelect: (Int) -> Unit,
) {
    val options = remember(presets) { presets.distinctBy { it.id } }
    val confirmed = options.indexOfFirst { it.id == current }
    val colors = MaterialTheme.colorScheme
    if (current == null || options.isEmpty() || (options.size == 1 && confirmed == 0)) {
        Box(Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("eq_presets").semantics { disabled() },
            contentAlignment = Alignment.Center) {
            Text(current?.let { (options.getOrNull(confirmed) ?: EqPreset(it, "")).displayName } ?: "等待耳機回報預設",
                style = MaterialTheme.typography.titleMedium, color = colors.onSurfaceVariant)
        }
        return
    }

    val rows = remember(options, current) {
        // Only the two immediate neighbours can be selected. An unlisted report is display-only.
        val ring = if (confirmed >= 0) options else options + EqPreset(current, "")
        val center = if (confirmed >= 0) confirmed else ring.lastIndex
        (-2..2).map { ring[Math.floorMod(center + it, ring.size)] }
    }
    val wheelStep = 26.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
    val select by rememberUpdatedState(onSelect)
    key(options) {
        val pager = remember(current) { PagerState(1) { 3 } }
        var expanded by remember(enabled, current) { mutableStateOf(false) }
        // Re-align with the headset after a pending command, including a rejected change.
        LaunchedEffect(pager, enabled) {
            if (!enabled) return@LaunchedEffect
            if (pager.currentPage != 1 || pager.currentPageOffsetFraction != 0f) pager.scrollToPage(1)
            snapshotFlow { pager.settledPage }.collect { page ->
                if (page != 1) select(rows[page + 1].id)
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            Box(Modifier.fillMaxWidth().height(wheelStep * 3).testTag("eq_presets")
                .nestedScroll(WheelScrollBoundary)
                .clickable(interactionSource = null, indication = null, enabled = enabled,
                    role = Role.DropdownList, onClickLabel = "展開預設清單") {
                    if (!pager.isScrollInProgress) expanded = true
                }
                .semantics {
                    contentDescription = "等化器預設"
                    stateDescription = rows[2].displayName
                }, contentAlignment = Alignment.Center) {
                VerticalPager(state = pager, modifier = Modifier.fillMaxSize(), userScrollEnabled = enabled, overscrollEffect = null,
                    contentPadding = PaddingValues(vertical = wheelStep), pageSize = PageSize.Fixed(wheelStep)) { index ->
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        // Draw the next label just outside the viewport. It follows the edge page
                        // into view without allowing a single swipe to skip a preset.
                        if (index != 1) {
                            val direction = index - 1
                            Text(rows[index + 1 + direction].displayName, Modifier.clearAndSetSemantics {}.graphicsLayer {
                                translationY = direction * wheelStep.roundToPx().toFloat()
                                alpha = if (enabled || pending) 0.32f else 0.32f * 0.38f
                                scaleX = 0.84f
                                scaleY = scaleX
                            }, style = MaterialTheme.typography.titleMedium, color = colors.onSurface,
                                fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Text(rows[index + 1].displayName, Modifier.graphicsLayer {
                            val distance = abs(pager.getOffsetDistanceInPages(index)).coerceAtMost(1f)
                            alpha = (1f - 0.68f * distance) * if (enabled || pending) 1f else 0.38f
                            scaleX = 1f - 0.16f * distance
                            scaleY = scaleX
                        }, style = MaterialTheme.typography.titleMedium, color = colors.onSurface,
                            fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            SoundDeckMenu("eq_preset", expanded, { expanded = false }, maxWidth, options, confirmed,
                { it.displayName }, { it.id.toString() }, enabled) { option ->
                if (option.id != current) select(option.id)
            }
        }
    }
}
