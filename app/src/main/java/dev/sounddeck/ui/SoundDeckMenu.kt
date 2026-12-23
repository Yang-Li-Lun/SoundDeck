package dev.sounddeck.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

private val menuShape = RoundedCornerShape(24.dp)

@Composable internal fun <T> SettingMenu(
    title: String, tag: String, current: String?, options: List<T>, label: (T) -> String, id: (T) -> String,
    enabled: Boolean, available: Boolean = enabled, select: (T) -> Unit,
) {
    val interactive = enabled && options.isNotEmpty()
    val showValue = available && options.isNotEmpty()
    var expanded by remember(interactive) { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val angle by animateFloatAsState(if (expanded) 180f else 0f, tween(FEEDBACK_MS), label = "menuChevron")
    val outline by animateColorAsState(when {
        expanded -> colors.primary
        showValue -> colors.outlineVariant
        else -> colors.onSurface.copy(alpha = 0.12f)
    }, tween(FEEDBACK_MS), label = "menuOutline")
    Column(Modifier.fillMaxWidth().padding(top = 12.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(4.dp))
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            OutlinedButton(
                onClick = { expanded = true }, enabled = interactive, shape = menuShape,
                border = BorderStroke(1.dp, outline),
                colors = settingButtonColors(locked = showValue && !interactive),
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
                // Reserve the same gap whether the popup fits below or opens above the field.
                modifier = Modifier.padding(vertical = 4.dp).fillMaxWidth().heightIn(min = 48.dp).testTag(tag)
                    .semantics { contentDescription = title; role = Role.DropdownList },
            ) {
                Text(current ?: "尚未回報", Modifier.weight(1f).valueChange(current),
                    style = MaterialTheme.typography.bodyLarge.copy(lineBreak = LineBreak.Heading),
                    fontWeight = FontWeight.Medium)
                Spacer(Modifier.width(8.dp))
                Icon(Icons.Rounded.ExpandMore, null, Modifier.size(20.dp).graphicsLayer { rotationZ = angle })
            }
            SoundDeckMenu(tag, expanded, { expanded = false }, maxWidth, options,
                options.indexOfFirst { label(it) == current }, label, id, interactive, select)
        }
    }
}

@Composable internal fun <T> SoundDeckMenu(
    tag: String, expanded: Boolean, dismiss: () -> Unit, width: Dp, options: List<T>, activeIndex: Int,
    label: (T) -> String, id: (T) -> String, enabled: Boolean, select: (T) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val textStyle = MaterialTheme.typography.bodyLarge.copy(lineBreak = LineBreak.Heading)
    val rowHeight = with(LocalDensity.current) { maxOf(48.dp, textStyle.lineHeight.toDp() + 16.dp) }
    val initialOffset = with(LocalDensity.current) { rowHeight.roundToPx() * (activeIndex - 2).coerceAtLeast(0) }
    val scroll = rememberScrollState(initialOffset)
    LaunchedEffect(expanded, initialOffset) {
        if (expanded) scroll.scrollTo(initialOffset)
    }
    DropdownMenu(
        expanded = expanded && enabled, onDismissRequest = dismiss, scrollState = scroll,
        modifier = Modifier.width(width).heightIn(max = rowHeight * 5 + 16.dp).testTag("${tag}_menu"),
        shape = menuShape, containerColor = colors.surfaceContainerHigh,
        border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.6f)),
        tonalElevation = 0.dp, shadowElevation = 6.dp,
    ) {
        options.forEachIndexed { index, item ->
            val active = index == activeIndex
            DropdownMenuItem(
                text = {
                    Text(label(item), style = textStyle, color = if (active) colors.primary else colors.onSurface,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal)
                },
                trailingIcon = if (active) {{
                    Icon(Icons.Rounded.Check, null, Modifier.size(20.dp), tint = colors.primary)
                }} else null,
                modifier = Modifier.heightIn(min = rowHeight).testTag("${tag}_${id(item)}").semantics { selected = active },
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                enabled = enabled,
                onClick = {
                    dismiss()
                    if (expanded && enabled) select(item)
                },
            )
        }
    }
}
