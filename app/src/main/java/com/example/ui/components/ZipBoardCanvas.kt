package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import com.example.model.GridPoint
import com.example.model.ZipWall
import com.example.model.ZipWorkerTrace
import com.example.ui.theme.SpaceGroteskFontFamily
import com.example.ui.theme.ZipPalette
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

val ZipWorkerColors = listOf(
    Color(0xFF06B6D4), // W1 Cyan
    Color(0xFFF59E0B), // W2 Amber
    Color(0xFFEC4899), // W3 Rose
    Color(0xFF10B981)  // W4 Emerald
)

private data class MarkerTextKey(
    val number: Int,
    val stateKind: Int, // 0 = idle, 1 = next, 2 = done
    val fontSizeTenthsSp: Int
)

private data class WorkerBadgeKey(
    val workerNum: Int,
    val fontSizeTenthsSp: Int
)

private class ActiveExplorer(
    val workerNum: Int,
    val color: Color,
    val head: Offset,
    val dirX: Float,
    val dirY: Float,
    val alpha: Float
)

@Composable
fun ZipBoardCanvas(
    boardSize: Int,
    walls: Set<ZipWall>,
    checkpoints: Map<Int, GridPoint>,
    palette: ZipPalette,
    route: List<GridPoint> = emptyList(),
    nextCheckpoint: Int? = null,
    rainbow: Boolean = false,
    showsHead: Boolean = false,
    allMarkersFilled: Boolean = false,
    hintCells: List<GridPoint> = emptyList(),
    hintTarget: GridPoint? = null,
    hintTargetIsWarning: Boolean = false,
    showsEdgeHandles: Boolean = false,
    workerTraces: List<ZipWorkerTrace> = emptyList(),
    workerRaceProgressProvider: () -> Float = { 1f },
    workerRevealBlendProvider: () -> Float = { 1f },
    animationTimeProvider: () -> Double = { 0.0 },
    routeProgressProvider: (() -> Float)? = null,
    modifier: Modifier = Modifier
) {
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val textLayoutCache = remember(checkpoints, boardSize, palette, density.density, density.fontScale) {
        HashMap<MarkerTextKey, TextLayoutResult>(checkpoints.size * 3)
    }
    val workerBadgeCache = remember(boardSize, density.density, density.fontScale) {
        HashMap<WorkerBadgeKey, TextLayoutResult>(8)
    }

    // Reused buffers/paths so draw frames never allocate Path or HashSet churn
    val routePath = remember { Path() }
    val trailPath = remember { Path() }
    val hintPath = remember { Path() }
    val visitedFlags = remember(boardSize) { BooleanArray(boardSize * boardSize) }
    val explorersToDraw = remember { ArrayList<ActiveExplorer>(8) }
    val workerHeads = remember(boardSize) { HashMap<Int, Color>(8) }

    val densityPx = density.density

    Box(modifier = modifier) {
        // Layer 1: Static board shell, empty cells, walls, edge handles (GPU-cached via drawWithCache)
        Spacer(
            modifier = Modifier
                .fillMaxSize()
                .drawWithCache {
                    val side = min(size.width, size.height)
                    val cell = if (side > 0f && boardSize > 0) side / boardSize.toFloat() else 0f
                    val boardCorner = min(26f * densityPx, cell * 0.34f)
                    val inset = cell * 0.045f
                    val cellSide = max(0f, cell - inset * 2f)
                    val cellCorner = max(4f * densityPx, cell * 0.20f)
                    val cellRadius = CornerRadius(cellCorner, cellCorner)
                    val wallStroke = max(4f * densityPx, cell * 0.11f)
                    val handleRadius = max(2.5f * densityPx, cell * 0.06f)
                    val handleColor = palette.wall.copy(alpha = 0.35f)

                    onDrawBehind {
                        if (side <= 0f || cell <= 0f) return@onDrawBehind

                        drawRoundRect(
                            color = palette.boardBackground,
                            topLeft = Offset.Zero,
                            size = Size(side, side),
                            cornerRadius = CornerRadius(boardCorner, boardCorner)
                        )

                        for (row in 0 until boardSize) {
                            val top = row * cell + inset
                            for (col in 0 until boardSize) {
                                drawRoundRect(
                                    color = palette.cell,
                                    topLeft = Offset(col * cell + inset, top),
                                    size = Size(cellSide, cellSide),
                                    cornerRadius = cellRadius
                                )
                            }
                        }

                        if (showsEdgeHandles) {
                            for (row in 0 until boardSize) {
                                for (col in 0 until boardSize) {
                                    val pt = GridPoint(row, col)
                                    if (col + 1 < boardSize && !walls.contains(ZipWall(pt, GridPoint(row, col + 1)))) {
                                        drawCircle(
                                            color = handleColor,
                                            radius = handleRadius,
                                            center = Offset((col + 1) * cell, (row + 0.5f) * cell)
                                        )
                                    }
                                    if (row + 1 < boardSize && !walls.contains(ZipWall(pt, GridPoint(row + 1, col)))) {
                                        drawCircle(
                                            color = handleColor,
                                            radius = handleRadius,
                                            center = Offset((col + 0.5f) * cell, (row + 1) * cell)
                                        )
                                    }
                                }
                            }
                        }

                        for (wall in walls) {
                            val a = wall.first
                            val b = wall.second
                            val start: Offset
                            val end: Offset
                            if (a.row == b.row) {
                                val x = max(a.column, b.column) * cell
                                val y = (a.row + 0.5f) * cell
                                start = Offset(x, y - cell * 0.40f)
                                end = Offset(x, y + cell * 0.40f)
                            } else {
                                val x = (a.column + 0.5f) * cell
                                val y = max(a.row, b.row) * cell
                                start = Offset(x - cell * 0.40f, y)
                                end = Offset(x + cell * 0.40f, y)
                            }
                            drawLine(
                                color = palette.wall,
                                start = start,
                                end = end,
                                strokeWidth = wallStroke,
                                cap = StrokeCap.Round
                            )
                        }
                    }
                }
        )

        // Layer 2: Dynamic route, visited cell highlights, worker solve races, checkpoints, head
        Canvas(modifier = Modifier.fillMaxSize()) {
            val side = min(size.width, size.height)
            if (side <= 0f) return@Canvas
            val cell = side / boardSize.toFloat()

            val rawProgress = routeProgressProvider?.invoke() ?: route.size.toFloat()
            val clampedProgress = rawProgress.coerceIn(0f, route.size.toFloat())
            val wholeCount = floor(clampedProgress).toInt().coerceIn(0, route.size)
            val frac = (clampedProgress - wholeCount.toFloat()).coerceIn(0f, 1f)

            val hasWorkerTraces = workerTraces.isNotEmpty()
            val raceProgress = if (hasWorkerTraces) workerRaceProgressProvider().coerceIn(0f, 1f) else 1f
            val revealBlend = if (hasWorkerTraces) workerRevealBlendProvider().coerceIn(0f, 1f) else 1f

            val visitedCount = when {
                hasWorkerTraces && revealBlend < 0.05f -> 0
                route.isEmpty() -> 0
                else -> (clampedProgress + 0.55f).toInt().coerceIn(0, route.size)
            }

            visitedFlags.fill(false)
            for (i in 0 until visitedCount) {
                val p = route[i]
                if (p.row in 0 until boardSize && p.column in 0 until boardSize) {
                    visitedFlags[p.row * boardSize + p.column] = true
                }
            }

            workerHeads.clear()
            if (hasWorkerTraces && revealBlend < 1f) {
                for (trace in workerTraces) {
                    val frames = trace.frames
                    if (frames.isEmpty()) continue
                    val cursor = raceProgress * (frames.size - 1)
                    val idx = floor(cursor).toInt().coerceIn(0, frames.lastIndex)
                    val activePath = frames[idx]
                    activePath.lastOrNull()?.let { headCell ->
                        if (headCell.row in 0 until boardSize && headCell.column in 0 until boardSize) {
                            workerHeads[headCell.row * boardSize + headCell.column] =
                                ZipWorkerColors[trace.workerIndex % ZipWorkerColors.size]
                        }
                    }
                }
            }

            fun center(point: GridPoint): Offset = Offset(
                x = (point.column + 0.5f) * cell,
                y = (point.row + 0.5f) * cell
            )

            // Draw ONLY visited cell highlights & worker head cells (static cells already cached in Layer 1)
            val inset = cell * 0.045f
            val cellSide = max(0f, cell - inset * 2f)
            val cellCorner = max(4f * densityPx, cell * 0.20f)
            val cellRadius = CornerRadius(cellCorner, cellCorner)

            for (i in 0 until visitedCount) {
                val pt = route[i]
                drawRoundRect(
                    color = palette.cellVisited,
                    topLeft = Offset(pt.column * cell + inset, pt.row * cell + inset),
                    size = Size(cellSide, cellSide),
                    cornerRadius = cellRadius
                )
            }

            if (workerHeads.isNotEmpty() && revealBlend < 1f) {
                val tintAlpha = 0.20f * (1f - revealBlend)
                for ((packed, wColor) in workerHeads) {
                    val r = packed / boardSize
                    val c = packed % boardSize
                    drawRoundRect(
                        color = wColor.copy(alpha = tintAlpha),
                        topLeft = Offset(c * cell + inset, r * cell + inset),
                        size = Size(cellSide, cellSide),
                        cornerRadius = cellRadius
                    )
                }
            }

            // Multi-worker maze-explorer paths during Parallel Solving Stage 1 + blend
            explorersToDraw.clear()
            if (hasWorkerTraces && revealBlend < 0.99f) {
                val totalWorkers = workerTraces.size
                for (trace in workerTraces) {
                    val frames = trace.frames
                    if (frames.isEmpty()) continue
                    val wColor = ZipWorkerColors[trace.workerIndex % ZipWorkerColors.size]
                    val wAlpha = if (trace.isWinner) 1f else (1f - revealBlend)
                    if (wAlpha <= 0.02f) continue

                    val cursor = raceProgress * (frames.size - 1)
                    val idx = floor(cursor).toInt().coerceIn(0, frames.lastIndex)
                    val nextIdx = min(idx + 1, frames.lastIndex)
                    val frameFrac = (cursor - idx).coerceIn(0f, 1f)

                    val frameA = frames[idx]
                    val frameB = frames[nextIdx]
                    if (frameA.isEmpty()) continue

                    val laneShift = (trace.workerIndex - (totalWorkers - 1) * 0.5f) * cell * 0.07f
                    fun shiftedCenter(pt: GridPoint): Offset {
                        val c = center(pt)
                        return Offset(c.x + laneShift, c.y + laneShift * 0.6f)
                    }

                    val headA = shiftedCenter(frameA.last())
                    val nextTargetCell = frameB.lastOrNull() ?: frameA.last()
                    val headB = shiftedCenter(nextTargetCell)
                    val isAdjacentMove = frameA.last() == nextTargetCell || frameA.last().isAdjacent(nextTargetCell)
                    val interpHead = if (isAdjacentMove) {
                        Offset(
                            x = headA.x + (headB.x - headA.x) * frameFrac,
                            y = headA.y + (headB.y - headA.y) * frameFrac
                        )
                    } else if (frameFrac < 0.5f) {
                        headA
                    } else {
                        headB
                    }

                    trailPath.rewind()
                    val first = shiftedCenter(frameA[0])
                    trailPath.moveTo(first.x, first.y)
                    for (i in 1 until frameA.size) {
                        val pt = shiftedCenter(frameA[i])
                        trailPath.lineTo(pt.x, pt.y)
                    }
                    if (isAdjacentMove && frameB.size > frameA.size && frameFrac > 0.01f) {
                        trailPath.lineTo(interpHead.x, interpHead.y)
                    }

                    drawPath(
                        path = trailPath,
                        color = wColor.copy(alpha = 0.24f * wAlpha),
                        style = Stroke(
                            width = cell * 0.24f,
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round
                        )
                    )
                    drawPath(
                        path = trailPath,
                        color = wColor.copy(alpha = 0.92f * wAlpha),
                        style = Stroke(
                            width = cell * 0.115f,
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round
                        )
                    )

                    var dx = 0f
                    var dy = 1f
                    if (headB != headA) {
                        val dist = hypot(headB.x - headA.x, headB.y - headA.y)
                        if (dist > 0.001f) {
                            dx = (headB.x - headA.x) / dist
                            dy = (headB.y - headA.y) / dist
                        }
                    } else if (frameA.size >= 2) {
                        val prev = shiftedCenter(frameA[frameA.size - 2])
                        val dist = hypot(headA.x - prev.x, headA.y - prev.y)
                        if (dist > 0.001f) {
                            dx = (headA.x - prev.x) / dist
                            dy = (headA.y - prev.y) / dist
                        }
                    }

                    explorersToDraw.add(
                        ActiveExplorer(
                            workerNum = trace.workerIndex + 1,
                            color = wColor,
                            head = interpHead,
                            dirX = dx,
                            dirY = dy,
                            alpha = wAlpha
                        )
                    )
                }
            }

            // Compute current visual route points & tip position
            val routeAlpha = if (hasWorkerTraces) revealBlend else 1f
            var tipOffset: Offset? = null
            var tipDirX = 0f
            var tipDirY = 0.4f

            if (routeAlpha > 0.01f && wholeCount >= 1) {
                val lastWhole = center(route[wholeCount - 1])
                if (wholeCount < route.size && frac > 0.001f) {
                    val nextTarget = center(route[wholeCount])
                    tipOffset = Offset(
                        x = lastWhole.x + (nextTarget.x - lastWhole.x) * frac,
                        y = lastWhole.y + (nextTarget.y - lastWhole.y) * frac
                    )
                    tipDirX = (route[wholeCount].column - route[wholeCount - 1].column).toFloat()
                    tipDirY = (route[wholeCount].row - route[wholeCount - 1].row).toFloat()
                } else {
                    tipOffset = lastWhole
                    if (wholeCount >= 2) {
                        tipDirX = (route[wholeCount - 1].column - route[wholeCount - 2].column).toFloat()
                        tipDirY = (route[wholeCount - 1].row - route[wholeCount - 2].row).toFloat()
                    }
                }
            }

            // Route
            if (routeAlpha > 0.01f && (wholeCount > 1 || (wholeCount == 1 && wholeCount < route.size && frac > 0.001f))) {
                if (rainbow) {
                    val rainbowWidth = max(5f * densityPx, cell * 0.20f)
                    val totalDenom = max(1f, route.size.toFloat())
                    for (i in 0 until wholeCount - 1) {
                        val hue = (i.toFloat() / totalDenom) * 0.86f * 360f
                        drawLine(
                            color = Color.hsv(hue = hue, saturation = 0.72f, value = 1.0f).copy(alpha = routeAlpha),
                            start = center(route[i]),
                            end = center(route[i + 1]),
                            strokeWidth = rainbowWidth,
                            cap = StrokeCap.Round
                        )
                    }
                    if (wholeCount < route.size && frac > 0.001f && tipOffset != null) {
                        val i = wholeCount - 1
                        val hue = (i.toFloat() / totalDenom) * 0.86f * 360f
                        drawLine(
                            color = Color.hsv(hue = hue, saturation = 0.72f, value = 1.0f).copy(alpha = routeAlpha),
                            start = center(route[i]),
                            end = tipOffset,
                            strokeWidth = rainbowWidth,
                            cap = StrokeCap.Round
                        )
                    }
                } else {
                    routePath.rewind()
                    val first = center(route[0])
                    routePath.moveTo(first.x, first.y)
                    for (i in 1 until wholeCount) {
                        val pt = center(route[i])
                        routePath.lineTo(pt.x, pt.y)
                    }
                    if (wholeCount < route.size && frac > 0.001f && tipOffset != null) {
                        routePath.lineTo(tipOffset.x, tipOffset.y)
                    }
                    drawPath(
                        path = routePath,
                        color = palette.accent.copy(alpha = 0.26f * routeAlpha),
                        style = Stroke(
                            width = cell * 0.38f,
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round
                        )
                    )
                    drawPath(
                        path = routePath,
                        color = palette.accent.copy(alpha = routeAlpha),
                        style = Stroke(
                            width = cell * 0.19f,
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round
                        )
                    )
                    drawPath(
                        path = routePath,
                        color = Color.White.copy(alpha = 0.35f * routeAlpha),
                        style = Stroke(
                            width = cell * 0.05f,
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round
                        )
                    )
                }
            }

            // Checkpoint markers
            val showMarkersDone = if (hasWorkerTraces) {
                revealBlend > 0.35f
            } else {
                allMarkersFilled
            }
            for ((number, point) in checkpoints) {
                val pos = center(point)
                val tile = cell * 0.58f
                val half = tile / 2f
                val corner = tile * 0.32f
                val cornerRadius = CornerRadius(corner, corner)
                val topLeft = Offset(pos.x - half, pos.y - half)
                val tileSize = Size(tile, tile)

                val isVisitedPoint = point.row in 0 until boardSize &&
                    point.column in 0 until boardSize &&
                    visitedFlags[point.row * boardSize + point.column]
                val isDone = showMarkersDone || isVisitedPoint
                val isNext = !showMarkersDone && nextCheckpoint == number

                when {
                    isDone -> {
                        drawRoundRect(
                            color = palette.accent,
                            topLeft = topLeft,
                            size = tileSize,
                            cornerRadius = cornerRadius
                        )
                        drawRoundRect(
                            color = Color.White.copy(alpha = 0.40f),
                            topLeft = topLeft,
                            size = tileSize,
                            cornerRadius = cornerRadius,
                            style = Stroke(width = max(1f * densityPx, cell * 0.02f))
                        )
                    }
                    isNext -> {
                        drawRoundRect(
                            color = palette.markerNext,
                            topLeft = topLeft,
                            size = tileSize,
                            cornerRadius = cornerRadius
                        )
                        drawRoundRect(
                            color = palette.accent,
                            topLeft = topLeft,
                            size = tileSize,
                            cornerRadius = cornerRadius,
                            style = Stroke(width = max(2f * densityPx, cell * 0.04f))
                        )
                    }
                    else -> {
                        drawRoundRect(
                            color = palette.markerIdle,
                            topLeft = topLeft,
                            size = tileSize,
                            cornerRadius = cornerRadius
                        )
                    }
                }

                val stateKind = when {
                    isDone -> 2
                    isNext -> 1
                    else -> 0
                }
                val textColor = when (stateKind) {
                    2 -> Color.White
                    1 -> palette.accent
                    else -> palette.markerIdleText
                }
                val fontSizeSp = with(density) { (cell * if (number > 9) 0.25f else 0.30f).toSp() }
                val cacheKey = MarkerTextKey(
                    number = number,
                    stateKind = stateKind,
                    fontSizeTenthsSp = (fontSizeSp.value * 10f).roundToInt()
                )
                val textLayout = textLayoutCache.getOrPut(cacheKey) {
                    textMeasurer.measure(
                        text = number.toString(),
                        style = TextStyle(
                            fontFamily = SpaceGroteskFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = fontSizeSp,
                            color = textColor
                        )
                    )
                }
                drawText(
                    textLayoutResult = textLayout,
                    topLeft = Offset(
                        x = pos.x - textLayout.size.width / 2f,
                        y = pos.y - textLayout.size.height / 2f
                    )
                )
            }

            // Draw 4 maze-walker explorer characters on top of markers
            for (explorer in explorersToDraw) {
                val headRadius = cell * 0.19f
                drawCircle(
                    color = explorer.color.copy(alpha = 0.28f * explorer.alpha),
                    radius = headRadius * 1.45f,
                    center = explorer.head
                )
                drawCircle(
                    color = Color.White.copy(alpha = explorer.alpha),
                    radius = headRadius,
                    center = explorer.head
                )
                drawCircle(
                    color = explorer.color.copy(alpha = explorer.alpha),
                    radius = headRadius,
                    center = explorer.head,
                    style = Stroke(width = max(2.2f * densityPx, cell * 0.045f))
                )

                val eyeR = headRadius * 0.16f
                val sx = -explorer.dirY
                val sy = explorer.dirX
                for (sign in listOf(-1f, 1f)) {
                    val eyePos = Offset(
                        x = explorer.head.x + explorer.dirX * headRadius * 0.28f + sx * headRadius * 0.36f * sign,
                        y = explorer.head.y + explorer.dirY * headRadius * 0.28f + sy * headRadius * 0.36f * sign
                    )
                    drawCircle(
                        color = explorer.color.copy(alpha = explorer.alpha),
                        radius = eyeR,
                        center = eyePos
                    )
                }

                val badgeRadius = headRadius * 0.56f
                val badgeCenter = Offset(
                    x = explorer.head.x + headRadius * 0.72f,
                    y = explorer.head.y - headRadius * 0.72f
                )
                drawCircle(
                    color = explorer.color.copy(alpha = explorer.alpha),
                    radius = badgeRadius,
                    center = badgeCenter
                )
                val badgeSp = with(density) { (badgeRadius * 1.25f).toSp() }
                val bKey = WorkerBadgeKey(explorer.workerNum, (badgeSp.value * 10f).roundToInt())
                val bLayout = workerBadgeCache.getOrPut(bKey) {
                    textMeasurer.measure(
                        text = explorer.workerNum.toString(),
                        style = TextStyle(
                            fontFamily = SpaceGroteskFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = badgeSp,
                            color = Color.White
                        )
                    )
                }
                drawText(
                    textLayoutResult = bLayout,
                    topLeft = Offset(
                        x = badgeCenter.x - bLayout.size.width / 2f,
                        y = badgeCenter.y - bLayout.size.height / 2f
                    ),
                    alpha = explorer.alpha
                )
            }

            // Directional head character
            val activeHead = if (wholeCount in 1..route.size) route[wholeCount - 1] else null
            val onCheckpoint = activeHead != null && checkpoints.values.contains(activeHead) && frac < 0.15f
            if (showsHead && !rainbow && tipOffset != null && !onCheckpoint) {
                val radius = cell * 0.22f
                drawCircle(color = Color.White, radius = radius, center = tipOffset)
                drawCircle(
                    color = palette.accent,
                    radius = radius,
                    center = tipOffset,
                    style = Stroke(width = max(2f * densityPx, cell * 0.04f))
                )

                val eyeRadius = radius * 0.17f
                val sx = -tipDirY
                val sy = tipDirX

                for (sign in listOf(-1f, 1f)) {
                    val eyeCenter = Offset(
                        x = tipOffset.x + tipDirX * radius * 0.30f + sx * radius * 0.40f * sign,
                        y = tipOffset.y + tipDirY * radius * 0.30f + sy * radius * 0.40f * sign
                    )
                    drawOval(
                        color = palette.eye,
                        topLeft = Offset(eyeCenter.x - eyeRadius, eyeCenter.y - eyeRadius),
                        size = Size(eyeRadius * 2f, eyeRadius * 2.4f)
                    )
                }
            }
        }

        // Layer 3: Lightweight animated overlay (pulsing next-checkpoint ring & hint effects)
        // Isolating pulse ticks here prevents Layer 1 & Layer 2 from redrawing every frame when idle!
        val nextPoint = if (nextCheckpoint != null && !allMarkersFilled && workerTraces.isEmpty()) {
            checkpoints[nextCheckpoint]
        } else {
            null
        }
        if (nextPoint != null || hintCells.size > 1 || hintTarget != null) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val side = min(size.width, size.height)
                if (side <= 0f) return@Canvas
                val cell = side / boardSize.toFloat()

                fun center(point: GridPoint): Offset = Offset(
                    x = (point.column + 0.5f) * cell,
                    y = (point.row + 0.5f) * cell
                )

                val animationTimeSeconds = animationTimeProvider()
                val pulse = ((sin(animationTimeSeconds * 3.2) + 1.0) / 2.0).toFloat()

                if (hintCells.size > 1) {
                    hintPath.rewind()
                    val first = center(hintCells[0])
                    hintPath.moveTo(first.x, first.y)
                    for (i in 1 until hintCells.size) {
                        val pt = center(hintCells[i])
                        hintPath.lineTo(pt.x, pt.y)
                    }
                    val dashSpacing = cell * 0.30f
                    drawPath(
                        path = hintPath,
                        color = palette.hint.copy(alpha = 0.90f),
                        style = Stroke(
                            width = cell * 0.14f,
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round,
                            pathEffect = PathEffect.dashPathEffect(
                                intervals = floatArrayOf(1f, dashSpacing),
                                phase = -(animationTimeSeconds.toFloat() * cell * 0.5f)
                            )
                        )
                    )
                    for (i in 1 until hintCells.size) {
                        val pos = center(hintCells[i])
                        val radius = cell * (0.11f + 0.04f * pulse)
                        drawCircle(color = palette.hint, radius = radius, center = pos)
                    }
                }

                if (nextPoint != null) {
                    val pos = center(nextPoint)
                    val tile = cell * 0.58f
                    val half = tile / 2f
                    val corner = tile * 0.32f
                    val grow = tile * (0.10f + 0.10f * pulse)
                    drawRoundRect(
                        color = palette.accent.copy(alpha = 0.75f - 0.40f * pulse),
                        topLeft = Offset(pos.x - half - grow, pos.y - half - grow),
                        size = Size(tile + grow * 2f, tile + grow * 2f),
                        cornerRadius = CornerRadius(corner + grow, corner + grow),
                        style = Stroke(width = max(2f * densityPx, cell * 0.045f))
                    )
                }

                if (hintTarget != null) {
                    val pos = center(hintTarget)
                    val targetSide = cell * (0.82f + 0.06f * pulse)
                    val targetCorner = targetSide * 0.28f
                    drawRoundRect(
                        color = if (hintTargetIsWarning) palette.danger else palette.hint,
                        topLeft = Offset(pos.x - targetSide / 2f, pos.y - targetSide / 2f),
                        size = Size(targetSide, targetSide),
                        cornerRadius = CornerRadius(targetCorner, targetCorner),
                        style = Stroke(width = max(3f * densityPx, cell * 0.06f))
                    )
                }
            }
        }
    }
}
