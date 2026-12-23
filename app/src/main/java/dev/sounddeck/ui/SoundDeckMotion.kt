package dev.sounddeck.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

internal const val FEEDBACK_MS = 160
private const val PAGE_MS = 210

// Replace the animation with the content so a rapid switch cannot finish an old transition.
@Composable internal fun revealProgress(
    trigger: Any?, durationMillis: Int, playInitially: Boolean = true,
): State<Float> {
    var mounted by remember { mutableStateOf(false) }
    val progress = remember(trigger) { Animatable(if (playInitially || mounted) 0f else 1f) }
    LaunchedEffect(progress) {
        mounted = true
        if (progress.value < 1f) progress.animateTo(1f, tween(durationMillis, easing = LinearOutSlowInEasing))
    }
    return progress.asState()
}

@Composable internal fun Modifier.pageEntrance(page: Int, direction: Int, rail: Boolean): Modifier {
    val progress by revealProgress(page, PAGE_MS)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    return graphicsLayer {
        val remaining = 1f - progress
        val distance = 14.dp.toPx() * remaining
        if (direction == 0 || rail) {
            translationY = if (direction == 0) distance * 0.6f else distance * direction
            translationX = 0f
        } else {
            translationX = distance * direction * if (rtl) -1f else 1f
            translationY = 0f
        }
    }
}

@Composable internal fun Modifier.navigationIcon(selected: Boolean): Modifier {
    val emphasis by animateFloatAsState(if (selected) 1f else 0f,
        spring(dampingRatio = 0.72f, stiffness = 650f), label = "navigationIcon")
    return graphicsLayer {
        scaleX = 1f + emphasis * 0.1f
        scaleY = scaleX
        translationY = -1.dp.toPx() * emphasis
    }
}

// Only the latest reading is composed. No invented intermediate values or duplicate controls.
@Composable internal fun Modifier.valueChange(value: Any?, playInitially: Boolean = false): Modifier {
    val progress by revealProgress(value, FEEDBACK_MS, playInitially)
    return graphicsLayer {
        translationY = 3.dp.toPx() * (1f - progress)
    }
}

@Composable internal fun Modifier.dialogEntrance(): Modifier {
    val progress by revealProgress(Unit, 210)
    return graphicsLayer {
        alpha = progress
        scaleX = 0.96f + 0.04f * progress
        scaleY = scaleX
        translationY = 10.dp.toPx() * (1f - progress)
    }
}
