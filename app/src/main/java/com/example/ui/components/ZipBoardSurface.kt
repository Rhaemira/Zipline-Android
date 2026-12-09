package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.example.model.GridPoint
import com.example.model.MoveResult
import com.example.ui.theme.LocalZipPalette
import com.example.viewmodel.ZipGameUiState
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.min

@Composable
fun ZipBoardSurface(
    uiState: ZipGameUiState,
    hapticsEnabled: Boolean,
    onTouchBegan: (GridPoint) -> Unit,
    onMove: (GridPoint) -> MoveResult,
    onTogglePause: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalZipPalette.current
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current

    val currentUiState by rememberUpdatedState(uiState)
    val currentHapticsEnabled by rememberUpdatedState(hapticsEnabled)

    // Haptics triggers on path change, rejection, and completion
    LaunchedEffect(uiState.path.size) {
        if (currentHapticsEnabled && uiState.hasStarted && !uiState.isComplete) {
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }
    LaunchedEffect(uiState.rejectionCount) {
        if (currentHapticsEnabled && uiState.rejectionCount > 0) {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        }
    }
    LaunchedEffect(uiState.isComplete) {
        if (currentHapticsEnabled && uiState.isComplete) {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        }
    }

    var animTime by remember { mutableDoubleStateOf(0.0) }
    val isAnimating = !uiState.isComplete && !uiState.isPaused && !uiState.isGenerating
    LaunchedEffect(isAnimating) {
        if (!isAnimating) return@LaunchedEffect
        val startNanos = withFrameNanos { it }
        while (true) {
            withFrameNanos { now ->
                animTime = (now - startNanos) / 1_000_000_000.0
            }
        }
    }

    val shape = RoundedCornerShape(28.dp)
    val borderColor = Color.White.copy(alpha = if (palette.isDark) 0.09f else 0.52f)

    BoxWithConstraints(
        modifier = modifier
            .aspectRatio(1f)
            .shadow(
                elevation = if (palette.isDark) 12.dp else 8.dp,
                shape = shape,
                ambientColor = Color.Black.copy(alpha = if (palette.isDark) 0.35f else 0.12f),
                spotColor = Color.Black.copy(alpha = if (palette.isDark) 0.35f else 0.12f)
            )
            .clip(shape)
            .border(1.dp, borderColor, shape)
            .testTag("puzzle_board")
            .semantics {
                contentDescription = "Puzzle board, ${uiState.puzzle.size} by ${uiState.puzzle.size}"
                stateDescription = "${uiState.path.size} of ${uiState.puzzle.cellCount} cells filled"
            }
    ) {
        val sidePx = with(density) { minOf(maxWidth, maxHeight).toPx() }

        fun coreCell(location: Offset, cellSize: Float, requireCore: Boolean): GridPoint? {
            val count = currentUiState.puzzle.size
            if (location.x < 0f || location.y < 0f) return null
            val col = (location.x / cellSize).toInt()
            val row = (location.y / cellSize).toInt()
            if (row !in 0 until count || col !in 0 until count) return null
            if (requireCore) {
                val offsetX = abs(location.x - (col + 0.5f) * cellSize)
                val offsetY = abs(location.y - (row + 0.5f) * cellSize)
                if (offsetX > cellSize * 0.40f || offsetY > cellSize * 0.40f) return null
            }
            return GridPoint(row, col)
        }

        fun canGrab(location: Offset, cellSize: Float): Boolean {
            if (!currentUiState.canPlay) return false
            val cell = coreCell(location, cellSize, requireCore = false) ?: return false
            val path = currentUiState.path
            val head = path.lastOrNull()
            return if (head == null) {
                currentUiState.puzzle.numberAt(cell) == 1
            } else {
                path.contains(cell) || head.isAdjacent(cell)
            }
        }

        ZipBoardCanvas(
            boardSize = uiState.puzzle.size,
            walls = uiState.puzzle.walls,
            checkpoints = uiState.puzzle.checkpoints,
            palette = palette,
            route = uiState.displayedRoute,
            nextCheckpoint = if (!uiState.isShowingSolution && !uiState.isComplete) {
                uiState.nextCheckpoint
            } else {
                null
            },
            rainbow = uiState.isShowingSolution,
            showsHead = !uiState.isShowingSolution,
            allMarkersFilled = uiState.isShowingSolution || uiState.isComplete,
            hintCells = uiState.hint?.cells.orEmpty(),
            hintTarget = uiState.hint?.target,
            hintTargetIsWarning = uiState.hint?.kind == com.example.model.ZipHintKind.REWIND,
            animationTimeSeconds = animTime,
            modifier = Modifier
                .fillMaxSize()
                .then(if (uiState.isPaused) Modifier.blur(14.dp) else Modifier)
                .pointerInput(uiState.puzzle.size, sidePx) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val cellSize = sidePx / currentUiState.puzzle.size.toFloat()
                        if (!canGrab(down.position, cellSize)) return@awaitEachGesture

                        down.consume()
                        var lastLocation = down.position
                        val startCell = coreCell(down.position, cellSize, requireCore = false)
                        var lastCell: GridPoint? = null
                        if (startCell != null) {
                            onTouchBegan(startCell)
                            lastCell = currentUiState.path.lastOrNull() ?: startCell
                        }

                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Main)
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            change.consume()

                            val loc = change.position
                            val cSize = sidePx / currentUiState.puzzle.size.toFloat()
                            val dist = hypot(loc.x - lastLocation.x, loc.y - lastLocation.y)
                            val steps = maxOf(1, ceil(dist / (cSize / 4f)).toInt())

                            for (step in 1..steps) {
                                val fraction = step.toFloat() / steps.toFloat()
                                val sample = Offset(
                                    x = lastLocation.x + (loc.x - lastLocation.x) * fraction,
                                    y = lastLocation.y + (loc.y - lastLocation.y) * fraction
                                )
                                val pt = coreCell(sample, cSize, requireCore = true) ?: continue
                                if (pt == lastCell) continue
                                val moveRes = onMove(pt)
                                if (moveRes != MoveResult.REJECTED) {
                                    lastCell = currentUiState.path.lastOrNull() ?: pt
                                }
                            }
                            lastLocation = loc
                        }
                    }
                }
        )

        AnimatedVisibility(
            visible = uiState.isPaused,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(palette.boardBackground.copy(alpha = 0.65f))
                    .clickable(onClick = onTogglePause)
                    .testTag("resume_overlay"),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayCircle,
                        contentDescription = "Resume",
                        tint = palette.accent,
                        modifier = Modifier.size(56.dp)
                    )
                    Text(
                        text = "Paused",
                        style = MaterialTheme.typography.titleLarge,
                        color = palette.accent
                    )
                    Text(
                        text = "Tap to resume",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
