package com.stealthlock.compose.ui.lock

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stealthlock.compose.ui.theme.ObsidianColors
import kotlin.math.hypot

private val PATTERN_MIDPOINTS = mapOf(
    (0 to 2) to 1, (2 to 0) to 1,
    (0 to 6) to 3, (6 to 0) to 3,
    (2 to 8) to 5, (8 to 2) to 5,
    (6 to 8) to 7, (8 to 6) to 7,
    (0 to 8) to 4, (8 to 0) to 4,
    (2 to 6) to 4, (6 to 2) to 4,
    (1 to 7) to 4, (7 to 1) to 4,
    (3 to 5) to 4, (5 to 3) to 4
)

@Composable
fun PatternCanvasComposable(
    hideLines: Boolean,
    errorText: String?,
    onPatternComplete: (List<Int>) -> Unit,
    onClearError: () -> Unit,
    modifier: Modifier = Modifier,
    persistSelectionOnComplete: Boolean = false,
    clearTrigger: Int = 0,
    canvasSize: Dp = 264.dp
) {
    val haptic = LocalHapticFeedback.current
    val selectedNodes = remember { mutableStateListOf<Int>() }
    var dragPosition by remember { mutableStateOf<Offset?>(null) }

    LaunchedEffect(clearTrigger) {
        if (clearTrigger > 0) {
            selectedNodes.clear()
            dragPosition = null
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(modifier = Modifier.height(22.dp), contentAlignment = Alignment.Center) {
            if (errorText != null) {
                Text(
                    text = errorText,
                    color = ObsidianColors.ErrorCrimson,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Canvas(
            modifier = Modifier
                .size(canvasSize)
                .pointerInput(hideLines, persistSelectionOnComplete) {
                    val width = size.width.toFloat()
                    val height = size.height.toFloat()
                    val positions = listOf(0.18f, 0.50f, 0.82f)

                    fun centerFor(index: Int): Offset {
                        val col = index % 3
                        val row = index / 3
                        return Offset(positions[col] * width, positions[row] * height)
                    }

                    fun hitNode(pos: Offset, radius: Float): Int? {
                        var closestIdx: Int? = null
                        var closestDist = radius
                        for (i in 0..8) {
                            val c = centerFor(i)
                            val dist = hypot(pos.x - c.x, pos.y - c.y)
                            if (dist <= closestDist) {
                                closestDist = dist
                                closestIdx = i
                            }
                        }
                        return closestIdx
                    }

                    fun appendNode(next: Int) {
                        if (next in selectedNodes) return
                        val prev = selectedNodes.lastOrNull()
                        if (prev != null) {
                            val mid = PATTERN_MIDPOINTS[prev to next]
                            if (mid != null && mid !in selectedNodes) {
                                selectedNodes.add(mid)
                            }
                        }
                        selectedNodes.add(next)
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }

                    detectDragGestures(
                        onDragStart = { start ->
                            selectedNodes.clear()
                            onClearError()
                            dragPosition = start
                            hitNode(start, width * 0.135f)?.let { appendNode(it) }
                        },
                        onDrag = { change, _ ->
                            change.consume()
                            dragPosition = change.position
                            hitNode(change.position, width * 0.095f)?.let { appendNode(it) }
                        },
                        onDragEnd = {
                            dragPosition = null
                            if (selectedNodes.isNotEmpty()) {
                                val result = selectedNodes.toList()
                                onPatternComplete(result)
                                if (!persistSelectionOnComplete) {
                                    selectedNodes.clear()
                                }
                            }
                        },
                        onDragCancel = {
                            dragPosition = null
                            if (!persistSelectionOnComplete) {
                                selectedNodes.clear()
                            }
                        }
                    )
                }
        ) {
            val positions = listOf(0.18f, 0.50f, 0.82f)
            fun centerFor(index: Int): Offset {
                val col = index % 3
                val row = index / 3
                return Offset(positions[col] * size.width, positions[row] * size.height)
            }

            if (!hideLines && selectedNodes.isNotEmpty()) {
                val path = Path().apply {
                    val first = centerFor(selectedNodes.first())
                    moveTo(first.x, first.y)
                    selectedNodes.drop(1).forEach { idx ->
                        val c = centerFor(idx)
                        lineTo(c.x, c.y)
                    }
                    dragPosition?.let { lineTo(it.x, it.y) }
                }
                drawPath(
                    path = path,
                    color = if (errorText != null) ObsidianColors.ErrorCrimson else ObsidianColors.PrimaryCobalt,
                    style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
            }

            for (i in 0..8) {
                val c = centerFor(i)
                val active = !hideLines && (i in selectedNodes)
                val accent = if (errorText != null) ObsidianColors.ErrorCrimson else ObsidianColors.PrimaryCobalt

                if (active) {
                    drawCircle(
                        color = accent.copy(alpha = 0.20f),
                        radius = 18.dp.toPx(),
                        center = c
                    )
                    drawCircle(
                        color = accent,
                        radius = 18.dp.toPx(),
                        center = c,
                        style = Stroke(width = 1.5.dp.toPx())
                    )
                }

                drawCircle(
                    color = if (active) accent else Color.White.copy(alpha = 0.34f),
                    radius = if (active) 6.dp.toPx() else 5.dp.toPx(),
                    center = c
                )
            }
        }
    }
}
