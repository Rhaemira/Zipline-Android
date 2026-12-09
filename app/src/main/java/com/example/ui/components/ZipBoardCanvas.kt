package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import com.example.model.GridPoint
import com.example.model.ZipWall
import com.example.ui.theme.SpaceGroteskFontFamily
import com.example.ui.theme.ZipPalette
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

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
    showsEdgeHandles: Boolean = false,
    hintCells: List<GridPoint> = emptyList(),
    hintTarget: GridPoint? = null,
    hintTargetIsWarning: Boolean = false,
    animationTimeSeconds: Double = 0.0,
    modifier: Modifier = Modifier
) {
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current

    Canvas(modifier = modifier) {
        val side = min(size.width, size.height)
        val cell = side / boardSize.toFloat()
        val visited = route.toHashSet()

        fun center(point: GridPoint): Offset = Offset(
            x = (point.column + 0.5f) * cell,
            y = (point.row + 0.5f) * cell
        )

        // Board background
        val boardCorner = min(26f * density.density, cell * 0.34f)
        drawRoundRect(
            color = palette.boardBackground,
            topLeft = Offset.Zero,
            size = Size(side, side),
            cornerRadius = CornerRadius(boardCorner, boardCorner)
        )

        // Cells
        val inset = cell * 0.045f
        val cellCorner = max(4f * density.density, cell * 0.20f)
        for (row in 0 until boardSize) {
            for (col in 0 until boardSize) {
                val pt = GridPoint(row, col)
                drawRoundRect(
                    color = if (visited.contains(pt)) palette.cellVisited else palette.cell,
                    topLeft = Offset(col * cell + inset, row * cell + inset),
                    size = Size(cell - inset * 2f, cell - inset * 2f),
                    cornerRadius = CornerRadius(cellCorner, cellCorner)
                )
            }
        }

        // Edge handles (editor, wall mode)
        if (showsEdgeHandles) {
            val handleRadius = max(2.5f * density.density, cell * 0.06f)
            val handleColor = palette.wall.copy(alpha = 0.35f)
            for (row in 0 until boardSize) {
                for (col in 0 until boardSize) {
                    val pt = GridPoint(row, col)
                    if (col + 1 < boardSize) {
                        val wall = ZipWall(pt, GridPoint(row, col + 1))
                        if (!walls.contains(wall)) {
                            drawCircle(
                                color = handleColor,
                                radius = handleRadius,
                                center = Offset((col + 1) * cell, (row + 0.5f) * cell)
                            )
                        }
                    }
                    if (row + 1 < boardSize) {
                        val wall = ZipWall(pt, GridPoint(row + 1, col))
                        if (!walls.contains(wall)) {
                            drawCircle(
                                color = handleColor,
                                radius = handleRadius,
                                center = Offset((col + 0.5f) * cell, (row + 1) * cell)
                            )
                        }
                    }
                }
            }
        }

        // Walls
        val wallStroke = max(4f * density.density, cell * 0.11f)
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

        // Route
        if (route.size > 1) {
            if (rainbow) {
                val rainbowWidth = max(5f * density.density, cell * 0.20f)
                for (i in 0 until route.size - 1) {
                    val hue = (i.toFloat() / route.size.toFloat()) * 0.86f * 360f
                    drawLine(
                        color = Color.hsv(hue = hue, saturation = 0.72f, value = 1.0f),
                        start = center(route[i]),
                        end = center(route[i + 1]),
                        strokeWidth = rainbowWidth,
                        cap = StrokeCap.Round
                    )
                }
            } else {
                val path = Path().apply {
                    val first = center(route[0])
                    moveTo(first.x, first.y)
                    for (i in 1 until route.size) {
                        val pt = center(route[i])
                        lineTo(pt.x, pt.y)
                    }
                }
                drawPath(
                    path = path,
                    color = palette.accent.copy(alpha = 0.28f),
                    style = Stroke(
                        width = cell * 0.38f,
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round
                    )
                )
                drawPath(
                    path = path,
                    color = palette.accent,
                    style = Stroke(
                        width = cell * 0.19f,
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round
                    )
                )
                drawPath(
                    path = path,
                    color = Color.White.copy(alpha = 0.35f),
                    style = Stroke(
                        width = cell * 0.05f,
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round
                    )
                )
            }
        }

        val pulse = ((sin(animationTimeSeconds * 3.2) + 1.0) / 2.0).toFloat()

        // Hint ghost route
        if (hintCells.size > 1) {
            val hintPath = Path().apply {
                val first = center(hintCells[0])
                moveTo(first.x, first.y)
                for (i in 1 until hintCells.size) {
                    val pt = center(hintCells[i])
                    lineTo(pt.x, pt.y)
                }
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

        // Checkpoint markers
        for ((number, point) in checkpoints) {
            val pos = center(point)
            val tile = cell * 0.58f
            val half = tile / 2f
            val corner = tile * 0.32f
            val topLeft = Offset(pos.x - half, pos.y - half)

            val isDone = allMarkersFilled || visited.contains(point)
            val isNext = !allMarkersFilled && nextCheckpoint == number

            if (isNext) {
                val grow = tile * (0.10f + 0.10f * pulse)
                drawRoundRect(
                    color = palette.accent.copy(alpha = 0.75f - 0.40f * pulse),
                    topLeft = Offset(topLeft.x - grow, topLeft.y - grow),
                    size = Size(tile + grow * 2f, tile + grow * 2f),
                    cornerRadius = CornerRadius(corner + grow, corner + grow),
                    style = Stroke(width = max(2f * density.density, cell * 0.045f))
                )
            }

            when {
                isDone -> {
                    drawRoundRect(
                        color = palette.accent,
                        topLeft = topLeft,
                        size = Size(tile, tile),
                        cornerRadius = CornerRadius(corner, corner)
                    )
                    drawRoundRect(
                        color = Color.White.copy(alpha = 0.40f),
                        topLeft = topLeft,
                        size = Size(tile, tile),
                        cornerRadius = CornerRadius(corner, corner),
                        style = Stroke(width = max(1f * density.density, cell * 0.02f))
                    )
                }
                isNext -> {
                    drawRoundRect(
                        color = palette.markerNext,
                        topLeft = topLeft,
                        size = Size(tile, tile),
                        cornerRadius = CornerRadius(corner, corner)
                    )
                    drawRoundRect(
                        color = palette.accent,
                        topLeft = topLeft,
                        size = Size(tile, tile),
                        cornerRadius = CornerRadius(corner, corner),
                        style = Stroke(width = max(2f * density.density, cell * 0.04f))
                    )
                }
                else -> {
                    drawRoundRect(
                        color = palette.markerIdle,
                        topLeft = topLeft,
                        size = Size(tile, tile),
                        cornerRadius = CornerRadius(corner, corner)
                    )
                }
            }

            val textColor = when {
                isDone -> Color.White
                isNext -> palette.accent
                else -> palette.markerIdleText
            }
            val fontSizeSp = with(density) { (cell * if (number > 9) 0.25f else 0.30f).toSp() }
            val textLayout = textMeasurer.measure(
                text = number.toString(),
                style = TextStyle(
                    fontFamily = SpaceGroteskFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = fontSizeSp,
                    color = textColor
                )
            )
            drawText(
                textLayoutResult = textLayout,
                topLeft = Offset(
                    x = pos.x - textLayout.size.width / 2f,
                    y = pos.y - textLayout.size.height / 2f
                )
            )
        }

        // Hint target ring
        if (hintTarget != null) {
            val pos = center(hintTarget)
            val targetSide = cell * (0.82f + 0.06f * pulse)
            val targetCorner = targetSide * 0.28f
            drawRoundRect(
                color = if (hintTargetIsWarning) palette.danger else palette.hint,
                topLeft = Offset(pos.x - targetSide / 2f, pos.y - targetSide / 2f),
                size = Size(targetSide, targetSide),
                cornerRadius = CornerRadius(targetCorner, targetCorner),
                style = Stroke(width = max(3f * density.density, cell * 0.06f))
            )
        }

        // Directional head character
        val head = route.lastOrNull()
        if (showsHead && !rainbow && head != null && !checkpoints.values.contains(head)) {
            val pos = center(head)
            val radius = cell * 0.22f
            drawCircle(color = Color.White, radius = radius, center = pos)
            drawCircle(
                color = palette.accent,
                radius = radius,
                center = pos,
                style = Stroke(width = max(2f * density.density, cell * 0.04f))
            )

            var fx = 0f
            var fy = 0.4f
            if (route.size > 1) {
                val prev = route[route.size - 2]
                fx = (head.column - prev.column).toFloat()
                fy = (head.row - prev.row).toFloat()
            }
            val sx = -fy
            val sy = fx
            val eyeRadius = radius * 0.17f

            for (sign in listOf(-1f, 1f)) {
                val eyeCenter = Offset(
                    x = pos.x + fx * radius * 0.30f + sx * radius * 0.40f * sign,
                    y = pos.y + fy * radius * 0.30f + sy * radius * 0.40f * sign
                )
                drawOval(
                    color = palette.eye,
                    topLeft = Offset(eyeCenter.x - eyeRadius, eyeCenter.y - eyeRadius),
                    size = Size(eyeRadius * 2f, eyeRadius * 2.4f)
                )
            }
        }
    }
}
