package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.tween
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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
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
import androidx.compose.ui.graphics.graphicsLayer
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.example.model.GridPoint
import com.example.model.MoveResult
import com.example.model.ZipHintKind
import com.example.model.ZipPuzzle
import com.example.model.ZipSolveMode
import com.example.ui.theme.LocalZipPalette
import com.example.viewmodel.ZipGameUiState
import com.example.viewmodel.ZipSolutionSpeed
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot

@Composable
fun ZipBoardSurface(
    uiState: ZipGameUiState,
    hapticsEnabled: Boolean,
    onTouchBegan: (GridPoint) -> MoveResult,
    onMove: (GridPoint) -> MoveResult,
    onTogglePause: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalZipPalette.current
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val currentUiState by rememberUpdatedState(uiState)
    val currentHapticsEnabled by rememberUpdatedState(hapticsEnabled)
    val currentOnTouchBegan by rememberUpdatedState(onTouchBegan)
    val currentOnMove by rememberUpdatedState(onMove)

    var trackedPuzzle by remember { mutableStateOf<ZipPuzzle?>(null) }
    var prevPathSize by remember { mutableIntStateOf(uiState.path.size) }
    var prevRejectionCount by remember { mutableIntStateOf(uiState.rejectionCount) }
    var prevComplete by remember { mutableStateOf(uiState.isComplete) }

    val userRouteAnim = remember { Animatable(uiState.path.size.toFloat()) }
    val bumpShakeX = remember { Animatable(0f) }

    LaunchedEffect(uiState.puzzle, uiState.path.size) {
        val puzzleChanged = trackedPuzzle !== uiState.puzzle
        if (puzzleChanged) {
            trackedPuzzle = uiState.puzzle
            prevPathSize = uiState.path.size
            prevComplete = uiState.isComplete
            userRouteAnim.snapTo(uiState.path.size.toFloat())
            return@LaunchedEffect
        }

        val newSize = uiState.path.size
        val delta = newSize - prevPathSize
        prevPathSize = newSize

        when {
            newSize == 0 -> {
                userRouteAnim.snapTo(0f)
            }
            delta in 1..2 -> {
                if (userRouteAnim.value < (newSize - 2).toFloat().coerceAtLeast(1f)) {
                    userRouteAnim.snapTo((newSize - 1).toFloat().coerceAtLeast(1f))
                }
                userRouteAnim.animateTo(
                    targetValue = newSize.toFloat(),
                    animationSpec = tween(durationMillis = 40, easing = LinearOutSlowInEasing)
                )
            }
            delta in -2..-1 -> {
                userRouteAnim.animateTo(
                    targetValue = newSize.toFloat(),
                    animationSpec = tween(durationMillis = 35, easing = LinearOutSlowInEasing)
                )
            }
            delta == 0 && userRouteAnim.value != newSize.toFloat() -> {
                userRouteAnim.animateTo(
                    targetValue = newSize.toFloat(),
                    animationSpec = tween(durationMillis = 30, easing = LinearOutSlowInEasing)
                )
            }
            delta != 0 -> {
                userRouteAnim.snapTo(newSize.toFloat())
            }
        }
    }

    LaunchedEffect(uiState.rejectionCount) {
        if (uiState.rejectionCount > prevRejectionCount) {
            if (currentHapticsEnabled) {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            }
            val amp = with(density) { 5.dp.toPx() }
            bumpShakeX.snapTo(0f)
            bumpShakeX.animateTo(
                targetValue = 0f,
                animationSpec = keyframes {
                    durationMillis = 200
                    -amp at 40
                    amp * 0.8f at 85
                    -amp * 0.5f at 130
                    amp * 0.25f at 165
                    0f at 200
                }
            )
        }
        prevRejectionCount = uiState.rejectionCount
    }

    LaunchedEffect(uiState.isComplete) {
        if (uiState.isComplete && !prevComplete && currentHapticsEnabled) {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        }
        prevComplete = uiState.isComplete
    }

    // Lifecycle-aware 60fps clock so background navigation screens never spin CPU/GPU frames
    var animTime by remember { mutableDoubleStateOf(0.0) }
    val isClockRunning = !uiState.isComplete && !uiState.isPaused && !uiState.isGenerating
    LaunchedEffect(isClockRunning, lifecycleOwner) {
        if (!isClockRunning) return@LaunchedEffect
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            val startNanos = withFrameNanos { it }
            while (true) {
                withFrameNanos { now ->
                    animTime = (now - startNanos) / 1_000_000_000.0
                }
            }
        }
    }

    // Worker maze exploration + smooth solution sweep progress (draw-phase only!)
    var solutionDrawProgress by remember { mutableFloatStateOf(0f) }
    var workerRaceProgress by remember { mutableFloatStateOf(1f) }
    var workerRevealBlend by remember { mutableFloatStateOf(1f) }
    var lastPlaybackId by remember { mutableIntStateOf(-1) }
    val currentSpeed by rememberUpdatedState(uiState.solutionSpeed)

    val activeWorkerTraces = uiState.solveMetrics?.workerTraces.orEmpty()

    LaunchedEffect(
        uiState.isShowingSolution,
        uiState.solutionPlaybackId,
        uiState.revealedRoute.size,
        activeWorkerTraces.size,
        lifecycleOwner
    ) {
        if (!uiState.isShowingSolution) {
            solutionDrawProgress = 0f
            workerRaceProgress = 1f
            workerRevealBlend = 1f
            return@LaunchedEffect
        }
        val target = uiState.revealedRoute.size.toFloat()
        if (target <= 0f) {
            solutionDrawProgress = 0f
            workerRaceProgress = 0f
            workerRevealBlend = 0f
            return@LaunchedEffect
        }

        val hasWorkerTraces = activeWorkerTraces.isNotEmpty()
        if (uiState.solutionPlaybackId != lastPlaybackId) {
            lastPlaybackId = uiState.solutionPlaybackId
            if (currentSpeed == ZipSolutionSpeed.INSTANT) {
                workerRaceProgress = 1f
                workerRevealBlend = 1f
                solutionDrawProgress = target
            } else if (hasWorkerTraces) {
                workerRaceProgress = 0f
                workerRevealBlend = 0f
                solutionDrawProgress = target
            } else {
                workerRaceProgress = 1f
                workerRevealBlend = 1f
                solutionDrawProgress = 1f
            }
        }

        if (currentSpeed == ZipSolutionSpeed.INSTANT) {
            workerRaceProgress = 1f
            workerRevealBlend = 1f
            solutionDrawProgress = target
            return@LaunchedEffect
        }

        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var lastFrameNanos = withFrameNanos { it }
            val maxRaceFrames = activeWorkerTraces.maxOfOrNull { maxOf(2, it.frames.size) } ?: 2

            while (workerRaceProgress < 1f || workerRevealBlend < 1f || solutionDrawProgress < target) {
                withFrameNanos { now ->
                    val dt = ((now - lastFrameNanos).coerceIn(0L, 100_000_000L)) / 1_000_000_000f
                    lastFrameNanos = now
                    val speed = currentSpeed
                    if (speed == ZipSolutionSpeed.INSTANT) {
                        workerRaceProgress = 1f
                        workerRevealBlend = 1f
                        solutionDrawProgress = target
                    } else if (hasWorkerTraces && (workerRaceProgress < 1f || workerRevealBlend < 1f)) {
                        val framesPerSecond = speed.cellsPerSecond * 1.15f
                        if (workerRaceProgress < 1f) {
                            workerRaceProgress = (workerRaceProgress + (dt * framesPerSecond) / maxRaceFrames.toFloat())
                                .coerceAtMost(1f)
                        } else {
                            workerRevealBlend = (workerRevealBlend + dt * 2.4f).coerceAtMost(1f)
                        }
                        solutionDrawProgress = target
                    } else {
                        solutionDrawProgress = (solutionDrawProgress + dt * speed.cellsPerSecond)
                            .coerceAtMost(target)
                    }
                }
            }
        }
    }

    val shape = RoundedCornerShape(28.dp)
    val borderColor = Color.White.copy(alpha = if (palette.isDark) 0.09f else 0.52f)

    BoxWithConstraints(
        modifier = modifier
            .aspectRatio(1f)
            .graphicsLayer { translationX = bumpShakeX.value }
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
            hintTargetIsWarning = uiState.hint?.kind == ZipHintKind.REWIND,
            workerTraces = if (uiState.isShowingSolution) activeWorkerTraces else emptyList(),
            workerRaceProgressProvider = { workerRaceProgress },
            workerRevealBlendProvider = { workerRevealBlend },
            animationTimeProvider = { animTime },
            routeProgressProvider = {
                if (currentUiState.isShowingSolution) {
                    solutionDrawProgress
                } else {
                    userRouteAnim.value
                }
            },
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
                        var lastCell: GridPoint? = currentUiState.path.lastOrNull()
                        var lastRejectedCell: GridPoint? = null
                        if (startCell != null) {
                            val beginRes = currentOnTouchBegan(startCell)
                            if (beginRes != MoveResult.REJECTED) {
                                lastCell = startCell
                                lastRejectedCell = null
                                if (currentHapticsEnabled && beginRes != MoveResult.COMPLETED) {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                            } else if (startCell != lastCell) {
                                lastRejectedCell = startCell
                            }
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
                                if (pt == lastCell) {
                                    lastRejectedCell = null
                                    continue
                                }
                                if (pt == lastRejectedCell) continue
                                val moveRes = currentOnMove(pt)
                                if (moveRes != MoveResult.REJECTED) {
                                    lastCell = pt
                                    lastRejectedCell = null
                                    if (currentHapticsEnabled && moveRes != MoveResult.COMPLETED) {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                } else {
                                    lastRejectedCell = pt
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
