package com.example.recognition

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import com.example.model.GridPoint
import com.example.model.NormalizedPoint
import com.example.model.RecognizedBoard
import com.example.model.ZipQuad
import com.example.model.ZipWall
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

sealed class ZipBoardRecognitionException(message: String) : Exception(message) {
    class InvalidImage : ZipBoardRecognitionException(
        "The selected image could not be processed."
    )
    class UnsupportedBoardSize : ZipBoardRecognitionException(
        "Choose a board size between 4×4 and 8×8."
    )
    class RectificationFailed : ZipBoardRecognitionException(
        "The board area couldn't be straightened. Move the corners so they sit on the corners of the board."
    )
}

data class ZipPreparedImage(
    val bitmap: Bitmap,
    val quad: ZipQuad,
    val estimatedSize: Int
)

object ZipBoardRecognitionService {
    private const val ANALYSIS_SIDE = 480
    private const val BOARD_SIDE = 1200

    private data class NumberCandidate(
        val number: Int,
        val confidence: Float
    )

    suspend fun prepare(context: Context, uri: Uri): ZipPreparedImage = withContext(Dispatchers.Default) {
        val bitmap = ZipImageTools.uprightBitmap(context, uri, maxPixelSize = 2400)
            ?: throw ZipBoardRecognitionException.InvalidImage()

        val gridMatch = detectGridQuad(bitmap)
        if (gridMatch != null) {
            ZipPreparedImage(
                bitmap = bitmap,
                quad = gridMatch.first,
                estimatedSize = gridMatch.second
            )
        } else {
            val quad = ZipQuad.centeredSquare(bitmap.width, bitmap.height)
            val size = estimateBoardSize(bitmap, quad) ?: 6
            ZipPreparedImage(
                bitmap = bitmap,
                quad = quad,
                estimatedSize = size
            )
        }
    }

    fun detectQuad(bitmap: Bitmap): ZipQuad? = detectGridQuad(bitmap)?.first

    private fun detectGridQuad(bitmap: Bitmap): Pair<ZipQuad, Int>? {
        val origW = bitmap.width
        val origH = bitmap.height
        if (origW < 64 || origH < 64) return null

        val maxDim = max(origW, origH)
        val scale = 384.0 / maxDim.toDouble()
        val sw = max(32, (origW * scale).roundToInt())
        val sh = max(32, (origH * scale).roundToInt())

        val gray = ZipImageTools.grayscale(bitmap, sw, sh)

        val gx = DoubleArray(sh * (sw - 1))
        for (y in 0 until sh) {
            val rowOff = y * sw
            val outOff = y * (sw - 1)
            for (x in 0 until sw - 1) {
                gx[outOff + x] = abs(gray[rowOff + x + 1] - gray[rowOff + x]).toDouble()
            }
        }

        val gy = DoubleArray((sh - 1) * sw)
        for (y in 0 until sh - 1) {
            val rowA = y * sw
            val rowB = (y + 1) * sw
            val outOff = y * sw
            for (x in 0 until sw) {
                gy[outOff + x] = abs(gray[rowB + x] - gray[rowA + x]).toDouble()
            }
        }

        fun percentile(values: MutableList<Double>, q: Double): Double {
            if (values.isEmpty()) return 0.0
            values.sort()
            val idx = ((values.size - 1) * q).roundToInt().coerceIn(0, values.size - 1)
            return values[idx]
        }

        val yScan0 = (sh * 0.08).toInt()
        val yScan1 = (sh * 0.82).toInt()
        if (yScan1 <= yScan0 + 8) return null

        val colProfile = DoubleArray(sw - 1)
        val scratch = ArrayList<Double>(max(sw, sh))

        for (x in 0 until sw - 1) {
            scratch.clear()
            for (y in yScan0 until yScan1) {
                scratch.add(gx[y * (sw - 1) + x])
            }
            colProfile[x] = percentile(scratch, 0.65)
        }

        val leftLim = max(8, (sw * 0.14).toInt())
        val rightLim = min(sw - 9, (sw * 0.86).toInt())
        if (rightLim <= leftLim) return null

        val xlSet = HashSet<Int>()
        (0 until leftLim).sortedByDescending { colProfile[it] }.take(4).forEach { xlSet.add(it) }
        for (x in 0 until leftLim) {
            if (colProfile[x] > 6.0) {
                xlSet.add(x)
                break
            }
        }

        val xrSet = HashSet<Int>()
        (rightLim until sw - 1).sortedByDescending { colProfile[it] }.take(4).forEach { xrSet.add(it + 1) }
        for (x in (sw - 2) downTo rightLim) {
            if (colProfile[x] > 6.0) {
                xrSet.add(x + 1)
                break
            }
        }

        val xlCands = xlSet.sorted()
        val xrCands = xrSet.sorted()

        var bestScore = -1e9
        var bestBox: IntArray? = null // xl, y0, xr, y1
        var bestN = 6

        val rowEdge = DoubleArray(sh - 1)
        val rowEdgeHi = DoubleArray(sh - 1)
        val colTop = DoubleArray(sw - 1)
        val colBot = DoubleArray(sw - 1)

        fun hasTopAndBottomVerticalLines(
            xl: Int,
            xr: Int,
            y0: Int,
            y1: Int,
            n: Int,
            hStep: Double,
            vStep: Double
        ): Boolean {
            val topBandY0 = y0 + max(2, (hStep * 0.15).toInt())
            val topBandY1 = y0 + max(4, (hStep * 0.85).toInt())
            val botBandY0 = y1 - max(4, (hStep * 0.85).toInt())
            val botBandY1 = y1 - max(2, (hStep * 0.15).toInt())
            if (topBandY1 <= topBandY0 || botBandY1 <= botBandY0) return false

            for (x in xl until min(xr, sw - 1)) {
                scratch.clear()
                for (y in topBandY0 until topBandY1) scratch.add(gx[y * (sw - 1) + x])
                colTop[x] = percentile(scratch, 0.55)

                scratch.clear()
                for (y in botBandY0 until botBandY1) scratch.add(gx[y * (sw - 1) + x])
                colBot[x] = percentile(scratch, 0.55)
            }

            val topVLines = ArrayList<Double>(n)
            val botVLines = ArrayList<Double>(n)
            for (k in 1 until n) {
                val center = (xl + k * vStep).roundToInt()
                var tPeak = 0.0
                var bPeak = 0.0
                for (x in max(0, center - 1)..min(sw - 2, center + 1)) {
                    tPeak = max(tPeak, colTop[x])
                    bPeak = max(bPeak, colBot[x])
                }
                topVLines.add(tPeak)
                botVLines.add(bPeak)
            }
            topVLines.sort()
            botVLines.sort()
            return topVLines[topVLines.size / 2] >= 3.0 && botVLines[botVLines.size / 2] >= 3.0
        }

        for (xl in xlCands) {
            for (xr in xrCands) {
                val bw = xr - xl
                if (bw < sw * 0.72 || bw > sw * 0.99) continue
                val centerErr = abs((xl + xr) * 0.5 - sw * 0.5) / sw.toDouble()
                if (centerErr > 0.06) continue

                val xIn0 = xl + max(3, (bw * 0.04).toInt())
                val xIn1 = xr - max(3, (bw * 0.04).toInt())
                if (xIn1 <= xIn0 + 10) continue

                for (y in 0 until sh - 1) {
                    scratch.clear()
                    val rowOff = y * sw
                    for (x in xIn0 until xIn1) scratch.add(gy[rowOff + x])
                    scratch.sort()
                    val cnt = scratch.size
                    rowEdge[y] = scratch[((cnt - 1) * 0.60).toInt().coerceIn(0, cnt - 1)]
                    rowEdgeHi[y] = scratch[((cnt - 1) * 0.85).toInt().coerceIn(0, cnt - 1)]
                }

                for (bhScale in doubleArrayOf(0.985, 1.0, 1.015)) {
                    val bh = (bw * bhScale).roundToInt()
                    if (bh >= sh - 8) continue
                    val yStart = (sh * 0.04).toInt()
                    val yEnd = sh - bh - (sh * 0.04).toInt()
                    if (yEnd <= yStart) continue

                    for (y0 in yStart until yEnd step 2) {
                        val y1 = y0 + bh
                        var topE = 0.0
                        for (y in max(0, y0 - 1)..min(sh - 2, y0 + 1)) topE = max(topE, rowEdgeHi[y])
                        var botE = 0.0
                        for (y in max(0, y1 - 1)..min(sh - 2, y1 + 1)) botE = max(botE, rowEdgeHi[y])
                        if (topE < 5.0 || botE < 5.0) continue

                        for (n in 4..8) {
                            val hStep = bh.toDouble() / n.toDouble()
                            val vStep = bw.toDouble() / n.toDouble()

                            val hLines = ArrayList<Double>(n)
                            val hMids = ArrayList<Double>(n)
                            for (k in 1 until n) {
                                val center = (y0 + k * hStep).roundToInt()
                                var peak = 0.0
                                for (y in max(0, center - 1)..min(sh - 2, center + 1)) {
                                    peak = max(peak, rowEdge[y])
                                }
                                hLines.add(peak)
                            }
                            for (k in 0 until n) {
                                val mid = (y0 + (k + 0.5) * hStep).roundToInt().coerceIn(0, sh - 2)
                                hMids.add(rowEdge[mid])
                            }
                            hLines.sort()
                            hMids.sort()
                            val minHLine = hLines[0]
                            val medHLine = hLines[hLines.size / 2]
                            val medHMid = hMids[hMids.size / 2]
                            if (medHLine <= medHMid + 1.5 || minHLine <= medHMid + 0.8) continue

                            val vLines = ArrayList<Double>(n)
                            val vMids = ArrayList<Double>(n)
                            for (k in 1 until n) {
                                val center = (xl + k * vStep).roundToInt()
                                var peak = 0.0
                                for (x in max(0, center - 1)..min(sw - 2, center + 1)) {
                                    peak = max(peak, colProfile[x])
                                }
                                vLines.add(peak)
                            }
                            for (k in 0 until n) {
                                val mid = (xl + (k + 0.5) * vStep).roundToInt().coerceIn(0, sw - 2)
                                vMids.add(colProfile[mid])
                            }
                            vLines.sort()
                            vMids.sort()
                            val minVLine = vLines[0]
                            val medVLine = vLines[vLines.size / 2]
                            val medVMid = vMids[vMids.size / 2]
                            if (medVLine <= medVMid + 1.2 || minVLine <= medVMid + 0.6) continue

                            var outsidePenalty = 0.0
                            if (y0 - hStep >= 2.0) {
                                val yk = (y0 - hStep).roundToInt()
                                var extTop = 0.0
                                for (y in max(0, yk - 1)..min(sh - 2, yk + 1)) extTop = max(extTop, rowEdge[y])
                                if (extTop > medHMid + 2.0 && extTop > 0.5 * medHLine) outsidePenalty += 0.65
                            }
                            if (y1 + hStep < sh - 2.0) {
                                val yk = (y1 + hStep).roundToInt()
                                var extBot = 0.0
                                for (y in max(0, yk - 1)..min(sh - 2, yk + 1)) extBot = max(extBot, rowEdge[y])
                                if (extBot > medHMid + 2.0 && extBot > 0.5 * medHLine) outsidePenalty += 0.65
                            }

                            val hContrast = (0.5 * medHLine + 0.5 * minHLine - medHMid) / (medHLine + medHMid + 1.0)
                            val vContrast = (0.5 * medVLine + 0.5 * minVLine - medVMid) / (medVLine + medVMid + 1.0)
                            val areaBonus = (bw.toDouble() / sw.toDouble()) * 0.25
                            val squareBonus = -abs(bhScale - 1.0) - centerErr * 0.5
                            val score = hContrast + vContrast + areaBonus + squareBonus - outsidePenalty

                            if (score > bestScore &&
                                hasTopAndBottomVerticalLines(xl, xr, y0, y1, n, hStep, vStep)
                            ) {
                                bestScore = score
                                bestBox = intArrayOf(xl, y0, xr, y1)
                                bestN = n
                            }
                        }
                    }
                }
            }
        }

        val box = bestBox ?: return null
        var bestRefScore = -1e9
        var bestRef = box

        for (dxl in -3..3) {
            for (dxr in -3..3) {
                val xl = box[0] + dxl
                val xr = box[2] + dxr
                val bw = xr - xl
                if (xl < 1 || xr >= sw - 1 || bw < sw * 0.70) continue

                val xIn0 = xl + max(3, (bw * 0.04).toInt())
                val xIn1 = xr - max(3, (bw * 0.04).toInt())
                if (xIn1 <= xIn0 + 8) continue

                for (y in 0 until sh - 1) {
                    scratch.clear()
                    val rowOff = y * sw
                    for (x in xIn0 until xIn1) scratch.add(gy[rowOff + x])
                    scratch.sort()
                    val cnt = scratch.size
                    rowEdge[y] = scratch[((cnt - 1) * 0.60).toInt().coerceIn(0, cnt - 1)]
                    rowEdgeHi[y] = scratch[((cnt - 1) * 0.85).toInt().coerceIn(0, cnt - 1)]
                }

                for (dy0 in -3..3) {
                    for (dy1 in -3..3) {
                        val y0 = box[1] + dy0
                        val y1 = box[3] + dy1
                        val bh = y1 - y0
                        if (y0 < 1 || y1 >= sh - 1 || abs(bh - bw) > bw * 0.04) continue

                        val hStep = bh.toDouble() / bestN.toDouble()
                        val vStep = bw.toDouble() / bestN.toDouble()

                        var hSum = 0.0
                        var vSum = 0.0
                        for (k in 1 until bestN) {
                            val yc = (y0 + k * hStep).roundToInt()
                            var hp = 0.0
                            for (y in max(0, yc - 1)..min(sh - 2, yc + 1)) hp = max(hp, rowEdge[y])
                            hSum += hp

                            val xc = (xl + k * vStep).roundToInt()
                            var vp = 0.0
                            for (x in max(0, xc - 1)..min(sw - 2, xc + 1)) vp = max(vp, colProfile[x])
                            vSum += vp
                        }

                        val meanLines = (hSum + vSum) / (bestN - 1).toDouble()
                        val borderStrength = 0.25 * (rowEdgeHi[y0] + rowEdgeHi[y1])
                        val sc = meanLines + borderStrength
                        if (sc > bestRefScore) {
                            bestRefScore = sc
                            bestRef = intArrayOf(xl, y0, xr, y1)
                        }
                    }
                }
            }
        }

        val x0 = bestRef[0].toFloat() / sw.toFloat()
        val y0 = bestRef[1].toFloat() / sh.toFloat()
        val x1 = bestRef[2].toFloat() / sw.toFloat()
        val y1 = bestRef[3].toFloat() / sh.toFloat()

        val quad = ZipQuad(
            topLeft = NormalizedPoint(x0, y0),
            topRight = NormalizedPoint(x1, y0),
            bottomRight = NormalizedPoint(x1, y1),
            bottomLeft = NormalizedPoint(x0, y1)
        )
        return quad to bestN
    }

    fun estimateBoardSize(bitmap: Bitmap, quad: ZipQuad): Int? {
        val board = ZipImageTools.rectify(bitmap, quad, ANALYSIS_SIDE) ?: return null
        val side = ANALYSIS_SIDE
        val gray = ZipImageTools.grayscale(board, side)
        board.recycle()

        val margin = (side * 0.04).toInt()
        val colProfile = DoubleArray(side - 1)
        val rowProfile = DoubleArray(side - 1)
        val scratch = ArrayList<Double>(side)

        for (x in 0 until side - 1) {
            scratch.clear()
            for (y in margin until side - margin) {
                val rowOff = y * side
                scratch.add(abs(gray[rowOff + x + 1] - gray[rowOff + x]).toDouble())
            }
            scratch.sort()
            colProfile[x] = scratch[((scratch.size - 1) * 0.60).toInt().coerceIn(0, scratch.size - 1)]
        }

        for (y in 0 until side - 1) {
            scratch.clear()
            val rowA = y * side
            val rowB = (y + 1) * side
            for (x in margin until side - margin) {
                scratch.add(abs(gray[rowB + x] - gray[rowA + x]).toDouble())
            }
            scratch.sort()
            rowProfile[y] = scratch[((scratch.size - 1) * 0.60).toInt().coerceIn(0, scratch.size - 1)]
        }

        var bestSize: Int? = null
        var bestScore = 0.05

        for (size in 4..8) {
            val step = side.toDouble() / size.toDouble()
            val vLines = ArrayList<Double>(size)
            val vMids = ArrayList<Double>(size)
            val hLines = ArrayList<Double>(size)
            val hMids = ArrayList<Double>(size)

            for (line in 1 until size) {
                val pos = (line * step).roundToInt()
                var vPeak = 0.0
                var hPeak = 0.0
                for (idx in max(0, pos - 1)..min(side - 2, pos + 1)) {
                    vPeak = max(vPeak, colProfile[idx])
                    hPeak = max(hPeak, rowProfile[idx])
                }
                vLines.add(vPeak)
                hLines.add(hPeak)
            }

            for (idx in 0 until size) {
                val mid = ((idx + 0.5) * step).roundToInt().coerceIn(0, side - 2)
                vMids.add(colProfile[mid])
                hMids.add(rowProfile[mid])
            }

            vLines.sort()
            vMids.sort()
            hLines.sort()
            hMids.sort()

            val vMed = vLines[vLines.size / 2]
            val vMin = vLines[0]
            val vmMed = vMids[vMids.size / 2]

            val hMed = hLines[hLines.size / 2]
            val hMin = hLines[0]
            val hmMed = hMids[hMids.size / 2]

            val vScore = (0.5 * vMed + 0.5 * vMin - vmMed) / (vMed + vmMed + 1.0)
            val hScore = (0.5 * hMed + 0.5 * hMin - hmMed) / (hMed + hmMed + 1.0)
            val totalScore = vScore + hScore

            if (totalScore > bestScore) {
                bestScore = totalScore
                bestSize = size
            }
        }

        return bestSize
    }

    suspend fun recognize(
        bitmap: Bitmap,
        quad: ZipQuad,
        boardSize: Int
    ): RecognizedBoard = withContext(Dispatchers.Default) {
        if (boardSize !in 4..8) {
            throw ZipBoardRecognitionException.UnsupportedBoardSize()
        }

        val board = ZipImageTools.rectify(bitmap, quad, BOARD_SIDE)
            ?: throw ZipBoardRecognitionException.RectificationFailed()

        try {
            val gray = ZipImageTools.grayscale(board, ANALYSIS_SIDE)
            val maxNumber = boardSize * boardSize
            val contrastCells = cellsWithContrast(gray, ANALYSIS_SIDE, boardSize)

            val allCells = ArrayList<GridPoint>(maxNumber)
            for (row in 0 until boardSize) {
                for (col in 0 until boardSize) {
                    allCells.add(GridPoint(row, col))
                }
            }

            val cellCandidates = recognizeCells(
                cells = allCells,
                contrastCells = contrastCells,
                board = board,
                boardSize = boardSize,
                maxNumber = maxNumber
            )

            val (checkpoints, hadConflict) = reconcileCheckpoints(cellCandidates, maxNumber)
            val notes = ArrayList<String>()

            if (hadConflict) {
                notes.add("Resolved overlapping number readings using sequence order.")
            }
            if (checkpoints.isEmpty()) {
                notes.add("No numbers were detected. Tap cells to place checkpoints manually.")
            } else {
                val highest = checkpoints.keys.maxOrNull() ?: 0
                val absent = (1..highest).filter { checkpoints[it] == null }
                if (absent.isNotEmpty()) {
                    notes.add("Missing checkpoint ${absent.joinToString(", ")}. Tap the right cell to add it.")
                }
            }

            var walls = detectWalls(gray, ANALYSIS_SIDE, boardSize)
            if (walls.size > maxNumber / 2) {
                walls = emptySet()
            } else if (walls.isNotEmpty()) {
                val plural = if (walls.size == 1) "" else "s"
                notes.add("Detected ${walls.size} wall$plural. Verify in Walls mode.")
            }

            RecognizedBoard(
                size = boardSize,
                checkpoints = checkpoints,
                walls = walls,
                notes = notes
            )
        } finally {
            board.recycle()
        }
    }

    private suspend fun recognizeCells(
        cells: List<GridPoint>,
        contrastCells: Set<GridPoint>,
        board: Bitmap,
        boardSize: Int,
        maxNumber: Int
    ): Map<GridPoint, List<NumberCandidate>> = coroutineScope {
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        val cellSize = board.width.toFloat() / boardSize.toFloat()

        try {
            val results = cells.chunked(max(1, (cells.size + 3) / 4)).map { chunk ->
                async(Dispatchers.Default) {
                    val out = ArrayList<Pair<GridPoint, List<NumberCandidate>>>()
                    for (cell in chunk) {
                        val left = cell.column * cellSize
                        val top = cell.row * cellSize
                        val isolated = ZipImageTools.isolatedGlyph(board, left, top, cellSize, cellSize)

                        if (isolated == null && !contrastCells.contains(cell)) continue

                        val bestByNumber = HashMap<Int, Float>()

                        fun record(
                            candidates: List<NumberCandidate>,
                            weight: Float,
                            topology: ZipGlyphTopology?
                        ) {
                            val expanded = candidates.toMutableList()
                            val lastHoles = topology?.componentHoles?.lastOrNull()
                            if (lastHoles != null && lastHoles.size == 1) {
                                val hole = lastHoles.first()
                                if (hole.heightRatio < 0.55) {
                                    val isBottomLoop = hole.centerY > 0.55
                                    val isTopLoop = hole.centerY < 0.45
                                    if (isBottomLoop || isTopLoop) {
                                        val expectedLast = if (isBottomLoop) 6 else 9
                                        val oppositeLast = if (isBottomLoop) 9 else 6
                                        for (item in candidates) {
                                            if (item.number in 1..maxNumber && item.number % 10 == oppositeLast) {
                                                val twin = (item.number / 10) * 10 + expectedLast
                                                if (twin in 1..maxNumber) {
                                                    expanded.add(NumberCandidate(twin, item.confidence))
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            for (item in expanded) {
                                if (item.number !in 1..maxNumber) continue
                                val topoBoost = topology?.let { shapeMultiplier(item.number, it) } ?: 1f
                                val score = item.confidence * weight * topoBoost
                                val existing = bestByNumber[item.number]
                                if (existing == null || score > existing) {
                                    bestByNumber[item.number] = score
                                }
                            }
                        }

                        if (isolated != null) {
                            val reads = readSingleCell(recognizer, isolated.bitmap)
                            record(reads, 1.05f, isolated.topology)
                            isolated.bitmap.recycle()
                        }

                        val topConf = bestByNumber.values.maxOrNull() ?: 0f
                        if (topConf < 0.72f) {
                            val inset = cellSize * 0.24f
                            val padded = ZipImageTools.paddedCrop(
                                board,
                                left + inset,
                                top + inset,
                                cellSize - inset * 2f,
                                cellSize - inset * 2f
                            )
                            if (padded != null) {
                                val reads = readSingleCell(recognizer, padded)
                                record(reads, 0.90f, isolated?.topology)
                                if ((bestByNumber.values.maxOrNull() ?: 0f) < 0.65f) {
                                    val boosted = ZipImageTools.enhancedForOCR(padded)
                                    val boostedReads = readSingleCell(recognizer, boosted)
                                    record(boostedReads, 0.86f, isolated?.topology)
                                    boosted.recycle()
                                }
                                padded.recycle()
                            }
                        }

                        if (bestByNumber.isNotEmpty()) {
                            val ranked = bestByNumber.entries
                                .map { NumberCandidate(it.key, it.value) }
                                .sortedByDescending { it.confidence }
                            out.add(cell to ranked)
                        }
                    }
                    out
                }
            }.awaitAll().flatten()

            results.toMap()
        } finally {
            recognizer.close()
        }
    }

    private suspend fun readSingleCell(
        recognizer: com.google.mlkit.vision.text.TextRecognizer,
        bitmap: Bitmap
    ): List<NumberCandidate> = suspendCancellableCoroutine { cont ->
        val input = InputImage.fromBitmap(bitmap, 0)
        recognizer.process(input)
            .addOnSuccessListener { visionText ->
                val list = ArrayList<NumberCandidate>()
                for (block in visionText.textBlocks) {
                    for (line in block.lines) {
                        val number = parseNumber(line.text) ?: continue
                        val conf = line.confidence.takeIf { it > 0f } ?: 0.80f
                        list.add(NumberCandidate(number, conf))
                    }
                }
                if (list.isEmpty()) {
                    parseNumber(visionText.text)?.let { num ->
                        list.add(NumberCandidate(num, 0.75f))
                    }
                }
                if (cont.isActive) cont.resume(list)
            }
            .addOnFailureListener {
                if (cont.isActive) cont.resume(emptyList())
            }
    }

    private fun shapeMultiplier(number: Int, topology: ZipGlyphTopology): Float {
        val digits = number.toString().mapNotNull { it.digitToIntOrNull() }
        if (digits.isEmpty()) return 1.0f

        var mult = 1.0f
        if (digits.size == 2) {
            if (topology.componentCount == 2 && topology.aspectRatio >= 0.95) mult *= 1.22f
            else if (topology.componentCount == 1 && topology.aspectRatio < 0.82) mult *= 0.45f
        } else if (digits.size == 1) {
            if (topology.componentCount == 1 && topology.aspectRatio <= 0.88) mult *= 1.12f
            else if (topology.componentCount == 2 && topology.aspectRatio >= 1.02) mult *= 0.45f
        }

        if (topology.componentCount != digits.size ||
            topology.componentHoles.size != digits.size ||
            topology.componentCenterY.size != digits.size
        ) {
            return mult
        }

        for ((index, digit) in digits.withIndex()) {
            val holes = topology.componentHoles[index]
            val inkCenterY = topology.componentCenterY[index]

            when (digit) {
                8 -> mult *= if (holes.size == 2) 1.25f else 0.55f
                6 -> {
                    val hole = holes.firstOrNull()
                    if (holes.size == 1 && hole != null) {
                        mult *= when {
                            hole.centerY > 0.55 && hole.heightRatio < 0.55 -> 1.38f
                            hole.centerY < 0.45 -> 0.18f
                            else -> 0.25f
                        }
                    } else if (holes.isEmpty()) {
                        if (inkCenterY > 0.505) mult *= 1.12f
                        else if (inkCenterY < 0.490) mult *= 0.50f
                    } else {
                        mult *= 0.55f
                    }
                }
                9 -> {
                    val hole = holes.firstOrNull()
                    if (holes.size == 1 && hole != null) {
                        mult *= when {
                            hole.centerY < 0.45 && hole.heightRatio < 0.55 -> 1.38f
                            hole.centerY > 0.55 -> 0.18f
                            else -> 0.25f
                        }
                    } else if (holes.isEmpty()) {
                        if (inkCenterY < 0.495) mult *= 1.12f
                        else if (inkCenterY > 0.510) mult *= 0.50f
                    } else {
                        mult *= 0.55f
                    }
                }
                0 -> {
                    val hole = holes.firstOrNull()
                    mult *= if (holes.size == 1 && hole != null &&
                        hole.centerY in 0.43..0.57 && hole.heightRatio >= 0.52
                    ) 1.30f else 0.25f
                }
                4 -> mult *= if (holes.size <= 1) 1.10f else 0.55f
                else -> mult *= if (holes.isEmpty()) 1.12f else 0.55f
            }
        }
        return mult
    }

    private fun reconcileCheckpoints(
        cellCandidates: Map<GridPoint, List<NumberCandidate>>,
        maxNumber: Int
    ): Pair<Map<Int, GridPoint>, Boolean> {
        val assignedCellForNumber = HashMap<Int, Pair<GridPoint, Float>>()
        val assignedNumberForCell = HashMap<GridPoint, Int>()
        var hadConflict = false

        val orderedCells = cellCandidates.keys.sortedByDescending {
            cellCandidates[it]?.firstOrNull()?.confidence ?: 0f
        }

        for (cell in orderedCells) {
            val candidates = cellCandidates[cell].orEmpty()
            for ((rank, candidate) in candidates.withIndex()) {
                if (candidate.number !in 1..maxNumber) continue
                if (rank > 0 && candidate.confidence < 0.25f) continue

                val existing = assignedCellForNumber[candidate.number]
                if (existing != null) {
                    hadConflict = true
                    if (candidate.confidence > existing.second) {
                        assignedNumberForCell.remove(existing.first)
                        assignedCellForNumber[candidate.number] = cell to candidate.confidence
                        assignedNumberForCell[cell] = candidate.number
                        break
                    }
                } else {
                    assignedCellForNumber[candidate.number] = cell to candidate.confidence
                    assignedNumberForCell[cell] = candidate.number
                    break
                }
            }
        }

        for (cell in orderedCells) {
            if (assignedNumberForCell.containsKey(cell)) continue
            val candidates = cellCandidates[cell].orEmpty()
            for (candidate in candidates) {
                if (candidate.number in 1..maxNumber &&
                    candidate.confidence >= 0.22f &&
                    !assignedCellForNumber.containsKey(candidate.number)
                ) {
                    assignedCellForNumber[candidate.number] = cell to candidate.confidence
                    assignedNumberForCell[cell] = candidate.number
                    break
                }
            }
        }

        return assignedCellForNumber.mapValues { it.value.first } to hadConflict
    }

    private fun parseNumber(text: String): Int? {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || trimmed.length > 3) return null
        if (trimmed.any { it.isWhitespace() }) return null

        val sb = StringBuilder()
        for (ch in trimmed) {
            when (ch) {
                in '0'..'9' -> sb.append(ch)
                'O', 'o', 'D', 'Q' -> sb.append('0')
                'I', 'l', '|', '!', 'i', '/', '\\' -> sb.append('1')
                'Z', 'z' -> sb.append('2')
                'A' -> sb.append('4')
                'S', 's' -> sb.append('5')
                'G', 'b' -> sb.append('6')
                'T' -> sb.append('7')
                'B' -> sb.append('8')
                'g', 'q' -> sb.append('9')
                else -> return null
            }
        }
        val normalized = sb.toString()
        if (normalized.isEmpty() || normalized.length > 2) return null
        val value = normalized.toIntOrNull() ?: return null
        return if (value >= 1) value else null
    }

    private fun cellsWithContrast(gray: IntArray, side: Int, boardSize: Int): Set<GridPoint> {
        val cell = side.toDouble() / boardSize.toDouble()
        val result = HashSet<GridPoint>()
        for (row in 0 until boardSize) {
            for (col in 0 until boardSize) {
                val x0 = ((col + 0.22) * cell).toInt()
                val x1 = ((col + 0.78) * cell).toInt()
                val y0 = ((row + 0.22) * cell).toInt()
                val y1 = ((row + 0.78) * cell).toInt()

                var sum = 0.0
                var sumSq = 0.0
                var count = 0.0
                for (y in y0 until y1) {
                    for (x in x0 until x1) {
                        val v = gray[y * side + x].toDouble()
                        sum += v
                        sumSq += v * v
                        count += 1.0
                    }
                }
                if (count <= 0) continue
                val mean = sum / count
                val dev = sqrt(max(0.0, sumSq / count - mean * mean))
                if (dev > 20.0) result.add(GridPoint(row, col))
            }
        }
        return result
    }

    private fun detectWalls(gray: IntArray, side: Int, boardSize: Int): Set<ZipWall> {
        val cell = side.toDouble() / boardSize.toDouble()
        val scratch = ArrayList<Double>(side)

        fun percentile(values: MutableList<Double>, q: Double): Double {
            if (values.isEmpty()) return 0.9
            values.sort()
            val idx = ((values.size - 1) * q).roundToInt().coerceIn(0, values.size - 1)
            return values[idx]
        }

        fun patchMedian(x0: Double, y0: Double, x1: Double, y1: Double): Double? {
            val xa = x0.roundToInt().coerceIn(0, side - 1)
            val xb = x1.roundToInt().coerceIn(xa, side)
            val ya = y0.roundToInt().coerceIn(0, side - 1)
            val yb = y1.roundToInt().coerceIn(ya, side)
            if (xb <= xa || yb <= ya) return null
            scratch.clear()
            for (y in ya until yb) {
                val rowOff = y * side
                for (x in xa until xb) scratch.add(gray[rowOff + x] / 255.0)
            }
            return percentile(scratch, 0.50)
        }

        val samples = ArrayList<Pair<ZipWall, Double>>()
        val wRad = max(2, (0.045 * cell).roundToInt())

        for (row in 0 until boardSize) {
            for (col in 0 until boardSize) {
                val point = GridPoint(row, col)

                if (col + 1 < boardSize) {
                    val xCenter = (col + 1) * cell
                    val ya = ((row + 0.18) * cell).roundToInt().coerceIn(0, side - 1)
                    val yb = ((row + 0.82) * cell).roundToInt().coerceIn(ya + 1, side)

                    val yCornerBands = listOf(
                        (row + 0.06) * cell to (row + 0.15) * cell,
                        (row + 0.85) * cell to (row + 0.94) * cell
                    )
                    val leftBGs = ArrayList<Double>(2)
                    val rightBGs = ArrayList<Double>(2)
                    for ((cy0, cy1) in yCornerBands) {
                        patchMedian(xCenter - 0.28 * cell, cy0, xCenter - 0.18 * cell, cy1)?.let { leftBGs.add(it) }
                        patchMedian(xCenter + 0.18 * cell, cy0, xCenter + 0.28 * cell, cy1)?.let { rightBGs.add(it) }
                    }
                    val leftBG = if (leftBGs.isEmpty()) 0.9 else leftBGs.average()
                    val rightBG = if (rightBGs.isEmpty()) 0.9 else rightBGs.average()
                    val minBG = min(leftBG, rightBG)

                    val searchX0 = max(1, (xCenter - 0.10 * cell).roundToInt())
                    val searchX1 = min(side - 2, (xCenter + 0.10 * cell).roundToInt())
                    var bestLineX = searchX0
                    var lowestP75 = Double.MAX_VALUE
                    for (x in searchX0..searchX1) {
                        scratch.clear()
                        for (y in ya until yb) scratch.add(gray[y * side + x] / 255.0)
                        val p75 = percentile(scratch, 0.75)
                        if (p75 < lowestP75) {
                            lowestP75 = p75
                            bestLineX = x
                        }
                    }

                    val wx0 = max(0, bestLineX - wRad)
                    val wx1 = min(side, bestLineX + wRad + 1)
                    var excessSum = 0.0
                    var stripCols = 0.0
                    for (x in wx0 until wx1) {
                        scratch.clear()
                        for (y in ya until yb) scratch.add(gray[y * side + x] / 255.0)
                        val colP75 = percentile(scratch, 0.75)
                        excessSum += max(0.0, minBG - colP75)
                        stripCols += 1.0
                    }

                    samples.add(
                        ZipWall(point, GridPoint(row, col + 1)) to
                            if (stripCols > 0) excessSum / stripCols else 0.0
                    )
                }

                if (row + 1 < boardSize) {
                    val yCenter = (row + 1) * cell
                    val xa = ((col + 0.18) * cell).roundToInt().coerceIn(0, side - 1)
                    val xb = ((col + 0.82) * cell).roundToInt().coerceIn(xa + 1, side)

                    val xCornerBands = listOf(
                        (col + 0.06) * cell to (col + 0.15) * cell,
                        (col + 0.85) * cell to (col + 0.94) * cell
                    )
                    val aboveBGs = ArrayList<Double>(2)
                    val belowBGs = ArrayList<Double>(2)
                    for ((cx0, cx1) in xCornerBands) {
                        patchMedian(cx0, yCenter - 0.28 * cell, cx1, yCenter - 0.18 * cell)?.let { aboveBGs.add(it) }
                        patchMedian(cx0, yCenter + 0.18 * cell, cx1, yCenter + 0.28 * cell)?.let { belowBGs.add(it) }
                    }
                    val aboveBG = if (aboveBGs.isEmpty()) 0.9 else aboveBGs.average()
                    val belowBG = if (belowBGs.isEmpty()) 0.9 else belowBGs.average()
                    val minBG = min(aboveBG, belowBG)

                    val searchY0 = max(1, (yCenter - 0.10 * cell).roundToInt())
                    val searchY1 = min(side - 2, (yCenter + 0.10 * cell).roundToInt())
                    var bestLineY = searchY0
                    var lowestP75 = Double.MAX_VALUE
                    for (y in searchY0..searchY1) {
                        scratch.clear()
                        val rowOff = y * side
                        for (x in xa until xb) scratch.add(gray[rowOff + x] / 255.0)
                        val p75 = percentile(scratch, 0.75)
                        if (p75 < lowestP75) {
                            lowestP75 = p75
                            bestLineY = y
                        }
                    }

                    val wy0 = max(0, bestLineY - wRad)
                    val wy1 = min(side, bestLineY + wRad + 1)
                    var excessSum = 0.0
                    var stripRows = 0.0
                    for (y in wy0 until wy1) {
                        scratch.clear()
                        val rowOff = y * side
                        for (x in xa until xb) scratch.add(gray[rowOff + x] / 255.0)
                        val rowP75 = percentile(scratch, 0.75)
                        excessSum += max(0.0, minBG - rowP75)
                        stripRows += 1.0
                    }

                    samples.add(
                        ZipWall(point, GridPoint(row + 1, col)) to
                            if (stripRows > 0) excessSum / stripRows else 0.0
                    )
                }
            }
        }

        if (samples.isEmpty()) return emptySet()
        val sorted = samples.map { it.second }.sorted()
        val baseline = sorted[sorted.size / 4]
        val threshold = max(0.24, baseline + 0.16)
        return samples.filter { it.second > threshold }.map { it.first }.toSet()
    }
}
