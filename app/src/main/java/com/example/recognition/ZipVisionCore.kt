package com.example.recognition

import com.example.model.GridPoint
import com.example.model.NormalizedPoint
import com.example.model.ZipQuad
import com.example.model.ZipWall
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class ZipHoleInfo(
    val centerY: Double,
    val heightRatio: Double
)

data class ZipGlyphTopology(
    val componentCount: Int,
    val componentHoles: List<List<ZipHoleInfo>>,
    val componentCenterY: List<Double>,
    val aspectRatio: Double
)

data class ZipExtractedGlyph(
    val fg: BooleanArray,
    val width: Int,
    val height: Int,
    val fgCount: Int,
    val minX: Int,
    val minY: Int,
    val maxX: Int,
    val maxY: Int,
    val topology: ZipGlyphTopology,
    val components: List<ZipGlyphComponent>
)

data class ZipGlyphComponent(
    val minX: Int,
    val minY: Int,
    val maxX: Int,
    val maxY: Int,
    val xs: IntArray,
    val ys: IntArray,
    val count: Int
)

data class ZipNumberCandidate(
    val number: Int,
    val confidence: Float
)

object ZipVisionCore {

    fun rgbToGrayscale(pixels: IntArray): IntArray {
        val gray = IntArray(pixels.size)
        for (i in pixels.indices) {
            val c = pixels[i]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            gray[i] = ((299 * r + 587 * g + 114 * b) / 1000).coerceIn(0, 255)
        }
        return gray
    }

    fun detectGridQuadFromGray(
        gray: IntArray,
        sw: Int,
        sh: Int,
        origW: Int,
        origH: Int
    ): Pair<ZipQuad, Int>? {
        if (sw < 32 || sh < 32 || gray.size < sw * sh) return null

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

        val isNearlySquare = abs(origW - origH) <= max(origW, origH) * 0.06
        val yScan0 = if (isNearlySquare) (sh * 0.05).toInt() else (sh * 0.08).toInt()
        val yScan1 = if (isNearlySquare) (sh * 0.95).toInt() else (sh * 0.86).toInt()
        if (yScan1 <= yScan0 + 8) return null

        val colProfile = DoubleArray(sw - 1)
        val colProfileHi = DoubleArray(sw - 1)
        val scratch = ArrayList<Double>(max(sw, sh))

        for (x in 0 until sw - 1) {
            scratch.clear()
            for (y in yScan0 until yScan1) {
                scratch.add(gx[y * (sw - 1) + x])
            }
            scratch.sort()
            val cnt = scratch.size
            colProfile[x] = scratch[((cnt - 1) * 0.60).toInt().coerceIn(0, cnt - 1)]
            colProfileHi[x] = scratch[((cnt - 1) * 0.85).toInt().coerceIn(0, cnt - 1)]
        }

        val leftLim = max(8, (sw * 0.16).toInt())
        val rightLim = min(sw - 9, (sw * 0.84).toInt())
        if (rightLim <= leftLim) return null

        val xlSet = HashSet<Int>()
        (0 until leftLim).sortedByDescending { colProfileHi[it] }.take(5).forEach { xlSet.add(it) }
        for (x in 0 until leftLim) {
            if (colProfileHi[x] > 4.0) {
                xlSet.add(x)
                break
            }
        }
        if (isNearlySquare) {
            xlSet.add(0)
            xlSet.add(1)
            xlSet.add(2)
        }

        val xrSet = HashSet<Int>()
        (rightLim until sw - 1).sortedByDescending { colProfileHi[it] }.take(5).forEach { xrSet.add(it + 1) }
        for (x in (sw - 2) downTo rightLim) {
            if (colProfileHi[x] > 4.0) {
                xrSet.add(x + 1)
                break
            }
        }
        if (isNearlySquare) {
            xrSet.add(sw)
            xrSet.add(sw - 1)
            xrSet.add(sw - 2)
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

            for (x in max(0, xl) until min(xr, sw - 1)) {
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
                for (x in max(0, center - 2)..min(sw - 2, center + 2)) {
                    tPeak = max(tPeak, colTop[x])
                    bPeak = max(bPeak, colBot[x])
                }
                topVLines.add(tPeak)
                botVLines.add(bPeak)
            }
            topVLines.sort()
            botVLines.sort()
            return topVLines[topVLines.size / 2] >= 2.0 && botVLines[botVLines.size / 2] >= 2.0
        }

        for (xl in xlCands) {
            for (xr in xrCands) {
                val bw = xr - xl
                if (bw < sw * 0.70 || bw > sw) continue
                val centerErr = abs((xl + xr) * 0.5 - sw * 0.5) / sw.toDouble()
                if (centerErr > 0.08) continue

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
                    val bh = (bw * bhScale).roundToInt().coerceAtMost(sh)
                    if (bh < sw * 0.68) continue
                    val yStart = 0
                    val yEnd = sh - bh
                    if (yEnd < yStart) continue

                    var y0 = yStart
                    while (y0 <= yEnd) {
                        val y1 = y0 + bh
                        val isBorderFullFrame = y0 <= 3 && y1 >= sh - 3 && isNearlySquare
                        var topE = 0.0
                        for (y in max(0, y0 - 1)..min(sh - 2, y0 + 2)) topE = max(topE, rowEdgeHi[y])
                        var botE = 0.0
                        for (y in max(0, y1 - 2)..min(sh - 2, y1 + 1)) botE = max(botE, rowEdgeHi[y])

                        if (!isBorderFullFrame && (topE < 2.5 || botE < 2.5)) {
                            y0 += 2
                            continue
                        }

                        for (n in 4..8) {
                            val hStep = bh.toDouble() / n.toDouble()
                            val vStep = bw.toDouble() / n.toDouble()

                            val hLines = ArrayList<Double>(n)
                            val hMids = ArrayList<Double>(n)
                            for (k in 1 until n) {
                                val center = (y0 + k * hStep).roundToInt()
                                var peak = 0.0
                                for (y in max(0, center - 2)..min(sh - 2, center + 2)) {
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
                            if (medHLine <= medHMid + 1.0 || minHLine <= medHMid + 0.4) continue

                            val vLines = ArrayList<Double>(n)
                            val vMids = ArrayList<Double>(n)
                            for (k in 1 until n) {
                                val center = (xl + k * vStep).roundToInt()
                                var peak = 0.0
                                for (x in max(0, center - 2)..min(sw - 2, center + 2)) {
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
                            if (medVLine <= medVMid + 0.9 || minVLine <= medVMid + 0.35) continue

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
                        y0 += 2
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
                if (xl < 0 || xr > sw || bw < sw * 0.70) continue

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
                        if (y0 < 0 || y1 > sh || abs(bh - bw) > bw * 0.04) continue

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
                        val borderY0 = y0.coerceIn(0, sh - 2)
                        val borderY1 = min(sh - 2, max(0, y1 - 1))
                        val borderStrength = 0.25 * (rowEdgeHi[borderY0] + rowEdgeHi[borderY1])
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

    fun estimateBoardSizeFromGray(gray: IntArray, side: Int): Int? {
        if (side < 16 || gray.size < side * side) return null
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
        var bestScore = 0.03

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
                for (idx in max(0, pos - 2)..min(side - 2, pos + 2)) {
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

    fun extractCellForeground(
        boardPixels: IntArray,
        boardW: Int,
        boardH: Int,
        cellLeft: Float,
        cellTop: Float,
        cellWidth: Float,
        cellHeight: Float
    ): ZipExtractedGlyph? {
        val insetX = cellWidth * 0.14f
        val insetY = cellHeight * 0.14f
        val x0 = (cellLeft + insetX).roundToInt().coerceIn(0, boardW - 1)
        val y0 = (cellTop + insetY).roundToInt().coerceIn(0, boardH - 1)
        val x1 = (cellLeft + cellWidth - insetX).roundToInt().coerceIn(x0, boardW)
        val y1 = (cellTop + cellHeight - insetY).roundToInt().coerceIn(y0, boardH)

        val cw = x1 - x0
        val ch = y1 - y0
        if (cw < 16 || ch < 16) return null

        val count = cw * ch
        val gray = IntArray(count)
        for (y in 0 until ch) {
            val srcOff = (y0 + y) * boardW + x0
            val dstOff = y * cw
            for (x in 0 until cw) {
                val c = boardPixels[srcOff + x]
                val r = (c shr 16) and 0xFF
                val g = (c shr 8) and 0xFF
                val b = c and 0xFF
                gray[dstOff + x] = ((299 * r + 587 * g + 114 * b) / 1000).coerceIn(0, 255)
            }
        }

        val cx = (cw - 1) * 0.5
        val cy = (ch - 1) * 0.5
        val invWidth = 1.0 / cw.toDouble()

        val outerVals = ArrayList<Double>(count / 3)
        val badgeVertVals = ArrayList<Double>(count / 4)
        val badgeAllVals = ArrayList<Double>(count / 3)
        val coreVals = ArrayList<Double>(count / 3)

        for (y in 0 until ch) {
            val dy = y.toDouble() - cy
            for (x in 0 until cw) {
                val dx = x.toDouble() - cx
                val r = sqrt(dx * dx + dy * dy) * invWidth
                val valGray = gray[y * cw + x].toDouble()
                when {
                    r in 0.42..0.52 -> outerVals.add(valGray)
                    r in 0.28..0.37 -> {
                        badgeAllVals.add(valGray)
                        // Top/bottom wedges avoid horizontal 2-digit characters ("10", "11", etc.)
                        if (abs(dy) >= abs(dx) * 1.1) {
                            badgeVertVals.add(valGray)
                        }
                    }
                    r <= 0.25 -> coreVals.add(valGray)
                }
            }
        }

        if (outerVals.size < 8 || badgeAllVals.size < 8 || coreVals.size < 8) return null

        outerVals.sort()
        badgeAllVals.sort()
        if (badgeVertVals.size >= 8) badgeVertVals.sort()
        coreVals.sort()

        val outerMed = outerVals[outerVals.size / 2]
        val badgeMed = if (badgeVertVals.size >= 8) {
            badgeVertVals[badgeVertVals.size / 2]
        } else {
            badgeAllVals[badgeAllVals.size / 2]
        }
        val coreMean = coreVals.sum() / coreVals.size
        val coreVar = coreVals.sumOf { v -> val d = v - coreMean; d * d } / coreVals.size
        val coreStd = sqrt(max(0.0, coreVar))

        if (abs(badgeMed - outerMed) < 12.0 && coreStd < 11.0) return null

        // Use ~2nd and ~98th percentiles so slim single digits like '1' aren't skipped!
        val pLowIdx = max(1, (coreVals.size * 0.02).roundToInt()).coerceIn(0, coreVals.size - 1)
        val pHighIdx = min(coreVals.size - 2, (coreVals.size * 0.98).roundToInt()).coerceIn(0, coreVals.size - 1)
        val coreLow = coreVals[pLowIdx]
        val coreHigh = coreVals[pHighIdx]

        val brightDelta = coreHigh - badgeMed
        val darkDelta = badgeMed - coreLow

        val fg = BooleanArray(count)
        when {
            brightDelta >= darkDelta && brightDelta > 18.0 -> {
                val threshold = badgeMed + 0.44 * brightDelta
                for (i in 0 until count) fg[i] = gray[i] > threshold
            }
            darkDelta > 18.0 -> {
                val threshold = badgeMed - 0.44 * darkDelta
                for (i in 0 until count) fg[i] = gray[i] < threshold
            }
            else -> return null
        }

        // Remove border-connected background artifacts (walls, outer dark/light cell bg outside circle)
        val visited = BooleanArray(count)
        val queue = IntArray(count)
        var qTail = 0
        fun seed(x: Int, y: Int) {
            val idx = y * cw + x
            if (fg[idx] && !visited[idx]) {
                visited[idx] = true
                queue[qTail++] = idx
            }
        }

        for (x in 0 until cw) {
            seed(x, 0)
            seed(x, ch - 1)
        }
        for (y in 0 until ch) {
            seed(0, y)
            seed(cw - 1, y)
        }

        var qHead = 0
        while (qHead < qTail) {
            val idx = queue[qHead++]
            val x = idx % cw
            val y = idx / cw
            if (x > 0) seed(x - 1, y)
            if (x + 1 < cw) seed(x + 1, y)
            if (y > 0) seed(x, y - 1)
            if (y + 1 < ch) seed(x, y + 1)
        }

        var fgCount = 0
        var minX = cw
        var maxX = -1
        var minY = ch
        var maxY = -1

        for (y in 0 until ch) {
            for (x in 0 until cw) {
                val idx = y * cw + x
                if (fg[idx] && !visited[idx]) {
                    fgCount++
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                } else {
                    fg[idx] = false
                }
            }
        }

        if (fgCount == 0 || maxX < minX || maxY < minY) return null

        val boxW = maxX - minX + 1
        val boxH = maxY - minY + 1
        val fgRatio = fgCount.toDouble() / count.toDouble()
        val boxWidthRatio = boxW.toDouble() / cw.toDouble()
        val boxHeightRatio = boxH.toDouble() / ch.toDouble()

        if (fgRatio !in 0.004..0.42 ||
            boxHeightRatio !in 0.14..0.80 ||
            boxWidthRatio > 0.86
        ) {
            return null
        }

        val (topology, components) = analyzeTopologyWithComponents(
            fg = fg,
            width = cw,
            height = ch,
            totalForeground = fgCount,
            aspectRatio = boxW.toDouble() / max(1, boxH).toDouble()
        )
        if (components.isEmpty()) return null

        return ZipExtractedGlyph(
            fg = fg,
            width = cw,
            height = ch,
            fgCount = fgCount,
            minX = minX,
            minY = minY,
            maxX = maxX,
            maxY = maxY,
            topology = topology,
            components = components
        )
    }

    private fun analyzeTopologyWithComponents(
        fg: BooleanArray,
        width: Int,
        height: Int,
        totalForeground: Int,
        aspectRatio: Double
    ): Pair<ZipGlyphTopology, List<ZipGlyphComponent>> {
        val vis = BooleanArray(width * height)
        val components = ArrayList<ZipGlyphComponent>()
        val minComponentPixels = max(4, (totalForeground * 0.07).roundToInt())
        val qx = IntArray(width * height)
        val qy = IntArray(width * height)

        for (y in 0 until height) {
            for (x in 0 until width) {
                val startIdx = y * width + x
                if (!fg[startIdx] || vis[startIdx]) continue

                vis[startIdx] = true
                var head = 0
                var tail = 0
                qx[tail] = x
                qy[tail] = y
                tail++
                var minX = x
                var maxX = x
                var minY = y
                var maxY = y

                while (head < tail) {
                    val px = qx[head]
                    val py = qy[head]
                    head++
                    if (px < minX) minX = px
                    if (px > maxX) maxX = px
                    if (py < minY) minY = py
                    if (py > maxY) maxY = py

                    for (dy in -1..1) {
                        val ny = py + dy
                        if (ny !in 0 until height) continue
                        for (dx in -1..1) {
                            val nx = px + dx
                            if (nx !in 0 until width) continue
                            val nIdx = ny * width + nx
                            if (fg[nIdx] && !vis[nIdx]) {
                                vis[nIdx] = true
                                qx[tail] = nx
                                qy[tail] = ny
                                tail++
                            }
                        }
                    }
                }

                if (tail >= minComponentPixels) {
                    components.add(
                        ZipGlyphComponent(minX, minY, maxX, maxY, qx.copyOf(tail), qy.copyOf(tail), tail)
                    )
                }
            }
        }

        components.sortBy { it.minX }

        val allHoles = ArrayList<List<ZipHoleInfo>>(components.size)
        val centerYs = ArrayList<Double>(components.size)

        for (comp in components) {
            val compW = max(1, comp.maxX - comp.minX + 1)
            val compH = max(1, comp.maxY - comp.minY + 1)
            val denomY = max(1, compH - 1).toDouble()

            var sumY = 0.0
            for (i in 0 until comp.count) {
                sumY += (comp.ys[i] - comp.minY) / denomY
            }
            centerYs.add(sumY / max(1, comp.count))

            val subW = compW + 2
            val subH = compH + 2
            val subCount = subW * subH
            val mask = BooleanArray(subCount)
            for (i in 0 until comp.count) {
                val sx = comp.xs[i] - comp.minX + 1
                val sy = comp.ys[i] - comp.minY + 1
                mask[sy * subW + sx] = true
            }

            val bgVis = BooleanArray(subCount)
            val bq = IntArray(subCount)
            bgVis[0] = true
            bq[0] = 0
            var bHead = 0
            var bTail = 1

            while (bHead < bTail) {
                val idx = bq[bHead++]
                val sx = idx % subW
                val sy = idx / subW
                if (sx > 0) {
                    val n = idx - 1
                    if (!mask[n] && !bgVis[n]) { bgVis[n] = true; bq[bTail++] = n }
                }
                if (sx + 1 < subW) {
                    val n = idx + 1
                    if (!mask[n] && !bgVis[n]) { bgVis[n] = true; bq[bTail++] = n }
                }
                if (sy > 0) {
                    val n = idx - subW
                    if (!mask[n] && !bgVis[n]) { bgVis[n] = true; bq[bTail++] = n }
                }
                if (sy + 1 < subH) {
                    val n = idx + subW
                    if (!mask[n] && !bgVis[n]) { bgVis[n] = true; bq[bTail++] = n }
                }
            }

            val compHoleInfos = ArrayList<ZipHoleInfo>()
            val hq = IntArray(subCount)
            for (sy in 0 until subH) {
                for (sx in 0 until subW) {
                    val idx = sy * subW + sx
                    if (mask[idx] || bgVis[idx]) continue

                    bgVis[idx] = true
                    hq[0] = idx
                    var hHead = 0
                    var hTail = 1
                    var minHY = Int.MAX_VALUE
                    var maxHY = Int.MIN_VALUE
                    var sumHY = 0.0

                    while (hHead < hTail) {
                        val cIdx = hq[hHead++]
                        val hx = cIdx % subW
                        val hy = cIdx / subW
                        val relY = hy - 1
                        if (relY < minHY) minHY = relY
                        if (relY > maxHY) maxHY = relY
                        sumHY += relY.toDouble()

                        if (hx > 0) {
                            val n = cIdx - 1
                            if (!mask[n] && !bgVis[n]) { bgVis[n] = true; hq[hTail++] = n }
                        }
                        if (hx + 1 < subW) {
                            val n = cIdx + 1
                            if (!mask[n] && !bgVis[n]) { bgVis[n] = true; hq[hTail++] = n }
                        }
                        if (hy > 0) {
                            val n = cIdx - subW
                            if (!mask[n] && !bgVis[n]) { bgVis[n] = true; hq[hTail++] = n }
                        }
                        if (hy + 1 < subH) {
                            val n = cIdx + subW
                            if (!mask[n] && !bgVis[n]) { bgVis[n] = true; hq[hTail++] = n }
                        }
                    }

                    if (hTail >= 2 && maxHY >= minHY) {
                        val holeCenterY = (sumHY / hTail.toDouble()) / denomY
                        val holeHeightRatio = (maxHY - minHY + 1).toDouble() / compH.toDouble()
                        compHoleInfos.add(ZipHoleInfo(holeCenterY, holeHeightRatio))
                    }
                }
            }

            compHoleInfos.sortBy { it.centerY }
            allHoles.add(compHoleInfos)
        }

        val topo = ZipGlyphTopology(
            componentCount = components.size,
            componentHoles = allHoles,
            componentCenterY = centerYs,
            aspectRatio = aspectRatio
        )
        return topo to components
    }

    fun shapeMultiplier(number: Int, topology: ZipGlyphTopology): Float {
        val digits = number.toString().mapNotNull { it.digitToIntOrNull() }
        if (digits.isEmpty()) return 1.0f

        var mult = 1.0f
        if (digits.size == 2) {
            if (topology.componentCount == 2 && topology.aspectRatio >= 0.90) mult *= 1.24f
            else if (topology.componentCount == 1 && topology.aspectRatio < 0.80) mult *= 0.45f
        } else if (digits.size == 1) {
            if (topology.componentCount == 1 && topology.aspectRatio <= 0.90) mult *= 1.14f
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
                8 -> mult *= if (holes.size == 2) 1.28f else 0.50f
                6 -> {
                    val hole = holes.firstOrNull()
                    if (holes.size == 1 && hole != null) {
                        mult *= when {
                            hole.centerY > 0.55 && hole.heightRatio < 0.55 -> 1.40f
                            hole.centerY < 0.45 -> 0.16f
                            else -> 0.25f
                        }
                    } else if (holes.isEmpty()) {
                        if (inkCenterY > 0.505) mult *= 1.12f
                        else if (inkCenterY < 0.490) mult *= 0.48f
                    } else {
                        mult *= 0.52f
                    }
                }
                9 -> {
                    val hole = holes.firstOrNull()
                    if (holes.size == 1 && hole != null) {
                        mult *= when {
                            hole.centerY < 0.45 && hole.heightRatio < 0.55 -> 1.40f
                            hole.centerY > 0.55 -> 0.16f
                            else -> 0.25f
                        }
                    } else if (holes.isEmpty()) {
                        if (inkCenterY < 0.495) mult *= 1.12f
                        else if (inkCenterY > 0.510) mult *= 0.48f
                    } else {
                        mult *= 0.52f
                    }
                }
                0 -> {
                    val hole = holes.firstOrNull()
                    mult *= if (holes.size == 1 && hole != null &&
                        hole.centerY in 0.40..0.60 && hole.heightRatio >= 0.48
                    ) 1.32f else 0.25f
                }
                4 -> mult *= if (holes.size <= 1) 1.10f else 0.55f
                else -> mult *= if (holes.isEmpty()) 1.12f else 0.52f
            }
        }
        return mult
    }

    fun classifyGlyphOffline(
        extracted: ZipExtractedGlyph,
        maxNumber: Int
    ): List<ZipNumberCandidate> {
        val comps = extracted.components
        if (comps.isEmpty() || comps.size > 2) return emptyList()

        val perCompScores = comps.mapIndexed { idx, comp ->
            val holes = extracted.topology.componentHoles.getOrElse(idx) { emptyList() }
            val centerY = extracted.topology.componentCenterY.getOrElse(idx) { 0.5 }
            classifySingleComponent(comp, holes, centerY)
        }

        val candidates = ArrayList<ZipNumberCandidate>()
        if (comps.size == 1) {
            for ((digit, score) in perCompScores[0]) {
                if (digit in 1..maxNumber && score >= 0.35f) {
                    val boosted = score * shapeMultiplier(digit, extracted.topology)
                    candidates.add(ZipNumberCandidate(digit, boosted))
                }
            }
        } else if (comps.size == 2) {
            // Check height consistency to ensure the two components belong to a 2-digit number
            val h1 = comps[0].maxY - comps[0].minY + 1
            val h2 = comps[1].maxY - comps[1].minY + 1
            if (min(h1, h2).toDouble() / max(1, max(h1, h2)).toDouble() >= 0.55) {
                for ((d1, s1) in perCompScores[0].take(3)) {
                    if (d1 !in 1..6) continue
                    for ((d2, s2) in perCompScores[1].take(3)) {
                        val combined = d1 * 10 + d2
                        if (combined in 10..maxNumber) {
                            val avg = sqrt(s1 * s2) * shapeMultiplier(combined, extracted.topology)
                            if (avg >= 0.35f) {
                                candidates.add(ZipNumberCandidate(combined, avg))
                            }
                        }
                    }
                }
            }
        }

        return candidates.sortedByDescending { it.confidence }
    }

    private fun classifySingleComponent(
        comp: ZipGlyphComponent,
        holes: List<ZipHoleInfo>,
        centerY: Double
    ): List<Pair<Int, Float>> {
        val compW = max(1, comp.maxX - comp.minX + 1)
        val compH = max(1, comp.maxY - comp.minY + 1)
        val aspect = compW.toDouble() / compH.toDouble()

        // Normalize into a 12x16 grid preserving shape in bounding box
        val gw = 12
        val gh = 16
        val grid = FloatArray(gw * gh)

        for (i in 0 until comp.count) {
            val nx = ((comp.xs[i] - comp.minX).toFloat() + 0.5f) / compW.toFloat() * gw.toFloat()
            val ny = ((comp.ys[i] - comp.minY).toFloat() + 0.5f) / compH.toFloat() * gh.toFloat()
            val gx0 = nx.toInt().coerceIn(0, gw - 1)
            val gy0 = ny.toInt().coerceIn(0, gh - 1)
            grid[gy0 * gw + gx0] = 1f
        }

        // Fill empty cells if sparse (upsampling small components)
        if (compW < gw || compH < gh) {
            val compMask = BooleanArray(compW * compH)
            for (i in 0 until comp.count) {
                compMask[(comp.ys[i] - comp.minY) * compW + (comp.xs[i] - comp.minX)] = true
            }
            for (gy in 0 until gh) {
                val sy = (((gy + 0.5f) / gh.toFloat()) * compH.toFloat()).toInt().coerceIn(0, compH - 1)
                for (gx in 0 until gw) {
                    val sx = (((gx + 0.5f) / gw.toFloat()) * compW.toFloat()).toInt().coerceIn(0, compW - 1)
                    if (compMask[sy * compW + sx]) {
                        grid[gy * gw + gx] = 1f
                    }
                }
            }
        }

        // Soft blur 3x3 for stroke-width shift tolerance
        val soft = FloatArray(gw * gh)
        for (y in 0 until gh) {
            for (x in 0 until gw) {
                var best = grid[y * gw + x]
                for (dy in -1..1) {
                    val ny = y + dy
                    if (ny !in 0 until gh) continue
                    for (dx in -1..1) {
                        val nx = x + dx
                        if (nx !in 0 until gw) continue
                        val neighbor = grid[ny * gw + nx] * if (dx == 0 && dy == 0) 1f else 0.45f
                        if (neighbor > best) best = neighbor
                    }
                }
                soft[y * gw + x] = best
            }
        }

        val scores = ArrayList<Pair<Int, Float>>(10)
        for (digit in 0..9) {
            val templates = DIGIT_TEMPLATES_12X16[digit] ?: continue
            var bestCos = 0f
            for (tmpl in templates) {
                val cos = cosineSimilarity(soft, tmpl)
                if (cos > bestCos) bestCos = cos
            }

            // Structural adjustments
            var structural = 1.0f
            when (digit) {
                1 -> {
                    structural *= when {
                        aspect < 0.48 && holes.isEmpty() -> 1.18f
                        aspect < 0.62 && holes.isEmpty() -> 1.08f
                        aspect > 0.72 -> 0.55f
                        else -> 0.90f
                    }
                }
                0 -> {
                    structural *= if (holes.size == 1 && holes[0].centerY in 0.38..0.62 && holes[0].heightRatio >= 0.45) 1.18f else 0.45f
                }
                6 -> {
                    structural *= when {
                        holes.size == 1 && holes[0].centerY > 0.54 -> 1.22f
                        holes.size == 1 && holes[0].centerY < 0.45 -> 0.25f
                        holes.isEmpty() && centerY > 0.505 -> 1.05f
                        else -> 0.70f
                    }
                }
                9 -> {
                    structural *= when {
                        holes.size == 1 && holes[0].centerY < 0.46 -> 1.22f
                        holes.size == 1 && holes[0].centerY > 0.55 -> 0.25f
                        holes.isEmpty() && centerY < 0.495 -> 1.05f
                        else -> 0.70f
                    }
                }
                8 -> {
                    structural *= if (holes.size == 2) 1.24f else 0.58f
                }
                4 -> {
                    structural *= if (holes.size <= 1 && aspect >= 0.48) 1.04f else 0.60f
                }
                else -> {
                    structural *= if (holes.isEmpty() && aspect >= 0.42) 1.05f else 0.68f
                }
            }

            val finalScore = (bestCos * structural).coerceIn(0f, 1.35f)
            scores.add(digit to finalScore)
        }

        return scores.sortedByDescending { it.second }
    }

    private fun cosineSimilarity(a: FloatArray, b: FloatArray): Float {
        var dot = 0f
        var na = 0f
        var nb = 0f
        for (i in a.indices) {
            dot += a[i] * b[i]
            na += a[i] * a[i]
            nb += b[i] * b[i]
        }
        val denom = sqrt(na) * sqrt(nb)
        return if (denom > 1e-6f) dot / denom else 0f
    }

    fun detectWallsFromGray(gray: IntArray, side: Int, boardSize: Int): Set<ZipWall> {
        if (side < 16 || gray.size < side * side) return emptySet()
        val cell = side.toDouble() / boardSize.toDouble()
        val scratch = ArrayList<Double>(side)

        fun percentile(values: MutableList<Double>, q: Double): Double {
            if (values.isEmpty()) return 0.9
            values.sort()
            val idx = ((values.size - 1) * q).roundToInt().coerceIn(0, values.size - 1)
            return values[idx]
        }

        // Determine if board background is mostly dark or light by sampling cell corners
        val bgSamples = ArrayList<Double>(boardSize * boardSize)
        for (r in 0 until boardSize) {
            for (c in 0 until boardSize) {
                val gx = ((c + 0.14) * cell).roundToInt().coerceIn(0, side - 1)
                val gy = ((r + 0.14) * cell).roundToInt().coerceIn(0, side - 1)
                bgSamples.add(gray[gy * side + gx] / 255.0)
            }
        }
        val isDarkMode = percentile(bgSamples, 0.50) < 0.42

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
        val wRad = max(3, (0.048 * cell).roundToInt())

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
                    val leftBG = if (leftBGs.isEmpty()) (if (isDarkMode) 0.1 else 0.9) else leftBGs.average()
                    val rightBG = if (rightBGs.isEmpty()) (if (isDarkMode) 0.1 else 0.9) else rightBGs.average()

                    val searchX0 = max(1, (xCenter - 0.10 * cell).roundToInt())
                    val searchX1 = min(side - 2, (xCenter + 0.10 * cell).roundToInt())

                    var bestLineX = searchX0
                    var extremum = if (isDarkMode) -Double.MAX_VALUE else Double.MAX_VALUE
                    for (x in searchX0..searchX1) {
                        scratch.clear()
                        for (y in ya until yb) scratch.add(gray[y * side + x] / 255.0)
                        val stat = if (isDarkMode) percentile(scratch, 0.25) else percentile(scratch, 0.75)
                        if ((!isDarkMode && stat < extremum) || (isDarkMode && stat > extremum)) {
                            extremum = stat
                            bestLineX = x
                        }
                    }

                    val wx0 = max(0, bestLineX - wRad)
                    val wx1 = min(side, bestLineX + wRad + 1)
                    var excessSum = 0.0
                    var stripCols = 0.0
                    val minBG = min(leftBG, rightBG)
                    val maxBG = max(leftBG, rightBG)
                    for (x in wx0 until wx1) {
                        scratch.clear()
                        for (y in ya until yb) scratch.add(gray[y * side + x] / 255.0)
                        if (isDarkMode) {
                            val colP25 = percentile(scratch, 0.25)
                            excessSum += max(0.0, colP25 - maxBG)
                        } else {
                            val colP75 = percentile(scratch, 0.75)
                            excessSum += max(0.0, minBG - colP75)
                        }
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
                    val aboveBG = if (aboveBGs.isEmpty()) (if (isDarkMode) 0.1 else 0.9) else aboveBGs.average()
                    val belowBG = if (belowBGs.isEmpty()) (if (isDarkMode) 0.1 else 0.9) else belowBGs.average()

                    val searchY0 = max(1, (yCenter - 0.10 * cell).roundToInt())
                    val searchY1 = min(side - 2, (yCenter + 0.10 * cell).roundToInt())
                    var bestLineY = searchY0
                    var extremum = if (isDarkMode) -Double.MAX_VALUE else Double.MAX_VALUE
                    for (y in searchY0..searchY1) {
                        scratch.clear()
                        val rowOff = y * side
                        for (x in xa until xb) scratch.add(gray[rowOff + x] / 255.0)
                        val stat = if (isDarkMode) percentile(scratch, 0.25) else percentile(scratch, 0.75)
                        if ((!isDarkMode && stat < extremum) || (isDarkMode && stat > extremum)) {
                            extremum = stat
                            bestLineY = y
                        }
                    }

                    val wy0 = max(0, bestLineY - wRad)
                    val wy1 = min(side, bestLineY + wRad + 1)
                    var excessSum = 0.0
                    var stripRows = 0.0
                    val minBG = min(aboveBG, belowBG)
                    val maxBG = max(aboveBG, belowBG)
                    for (y in wy0 until wy1) {
                        scratch.clear()
                        val rowOff = y * side
                        for (x in xa until xb) scratch.add(gray[rowOff + x] / 255.0)
                        if (isDarkMode) {
                            val rowP25 = percentile(scratch, 0.25)
                            excessSum += max(0.0, rowP25 - maxBG)
                        } else {
                            val rowP75 = percentile(scratch, 0.75)
                            excessSum += max(0.0, minBG - rowP75)
                        }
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

    fun cellsWithContrastFromGray(gray: IntArray, side: Int, boardSize: Int): Set<GridPoint> {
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
                if (dev > 18.0) result.add(GridPoint(row, col))
            }
        }
        return result
    }

    fun reconcileCheckpoints(
        cellCandidates: Map<GridPoint, List<ZipNumberCandidate>>,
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

    // 12x16 geometric sans-serif digit templates (two thickness/style variants per digit)
    private val DIGIT_TEMPLATES_12X16: Map<Int, List<FloatArray>> by lazy {
        mapOf(
            0 to listOf(
                parseTemplate(
                    "...######...",
                    "..########..",
                    ".###....###.",
                    "###......###",
                    "##........##",
                    "##........##",
                    "##........##",
                    "##........##",
                    "##........##",
                    "##........##",
                    "##........##",
                    "##........##",
                    "###......###",
                    ".###....###.",
                    "..########..",
                    "...######..."
                ),
                parseTemplate(
                    "....####....",
                    "..########..",
                    ".##......##.",
                    "##........##",
                    "##........##",
                    "##........##",
                    "##........##",
                    "##........##",
                    "##........##",
                    "##........##",
                    "##........##",
                    "##........##",
                    "##........##",
                    ".##......##.",
                    "..########..",
                    "....####...."
                )
            ),
            1 to listOf(
                parseTemplate(
                    ".....#####..",
                    "...#######..",
                    "..########..",
                    ".####..###..",
                    ".......###..",
                    ".......###..",
                    ".......###..",
                    ".......###..",
                    ".......###..",
                    ".......###..",
                    ".......###..",
                    ".......###..",
                    ".......###..",
                    "...########.",
                    "...########.",
                    "............"
                ),
                parseTemplate(
                    "....#####...",
                    "..#######...",
                    "#########...",
                    ".....####...",
                    ".....####...",
                    ".....####...",
                    ".....####...",
                    ".....####...",
                    ".....####...",
                    ".....####...",
                    ".....####...",
                    ".....####...",
                    ".....####...",
                    ".....####...",
                    ".....####...",
                    ".....####..."
                )
            ),
            2 to listOf(
                parseTemplate(
                    "..#######...",
                    ".#########..",
                    "###.....###.",
                    "##.......##.",
                    ".........##.",
                    "........###.",
                    ".......###..",
                    "......###...",
                    ".....###....",
                    "....###.....",
                    "...###......",
                    "..###.......",
                    ".###........",
                    "###########.",
                    "###########.",
                    "............"
                ),
                parseTemplate(
                    "...######...",
                    ".#########..",
                    "##.......##.",
                    ".........##.",
                    ".........##.",
                    "........##..",
                    ".......###..",
                    ".....####...",
                    "....###.....",
                    "...###......",
                    "..###.......",
                    ".###........",
                    "##..........",
                    "###########.",
                    "###########.",
                    "............"
                )
            ),
            3 to listOf(
                parseTemplate(
                    "..#######...",
                    ".#########..",
                    "##......###.",
                    ".........##.",
                    "........###.",
                    ".....#####..",
                    ".....######.",
                    "........###.",
                    ".........##.",
                    ".........##.",
                    ".........##.",
                    "##.......##.",
                    "###.....###.",
                    ".#########..",
                    "..#######...",
                    "............"
                ),
                parseTemplate(
                    ".#########..",
                    ".#########..",
                    ".......###..",
                    "......###...",
                    ".....###....",
                    "....#####...",
                    ".....#####..",
                    "........###.",
                    ".........##.",
                    ".........##.",
                    ".........##.",
                    "##.......##.",
                    "###.....###.",
                    ".#########..",
                    "..#######...",
                    "............"
                )
            ),
            4 to listOf(
                parseTemplate(
                    "......####..",
                    ".....#####..",
                    "....######..",
                    "...###.###..",
                    "..###..###..",
                    ".###...###..",
                    "###....###..",
                    "##.....###..",
                    "###########.",
                    "###########.",
                    ".......###..",
                    ".......###..",
                    ".......###..",
                    ".......###..",
                    ".......###..",
                    "............"
                ),
                parseTemplate(
                    ".......###..",
                    "......####..",
                    ".....#####..",
                    "....######..",
                    "...###.###..",
                    "..###..###..",
                    ".###...###..",
                    "###....###..",
                    "###########.",
                    "###########.",
                    ".......###..",
                    ".......###..",
                    ".......###..",
                    ".......###..",
                    ".......###..",
                    "............"
                )
            ),
            5 to listOf(
                parseTemplate(
                    ".#########..",
                    ".#########..",
                    ".##.........",
                    ".##.........",
                    ".##.........",
                    ".#######....",
                    ".#########..",
                    "........###.",
                    ".........##.",
                    ".........##.",
                    ".........##.",
                    "##.......##.",
                    "###.....###.",
                    ".#########..",
                    "..#######...",
                    "............"
                ),
                parseTemplate(
                    ".########...",
                    ".########...",
                    ".##.........",
                    ".##.........",
                    ".######.....",
                    ".########...",
                    ".......###..",
                    "........##..",
                    "........##..",
                    "........##..",
                    "........##..",
                    "##......##..",
                    "###....###..",
                    ".########...",
                    "..######....",
                    "............"
                )
            ),
            6 to listOf(
                parseTemplate(
                    "...######...",
                    "..########..",
                    ".###....###.",
                    "###.........",
                    "##..........",
                    "##..#####...",
                    "##########..",
                    "###.....###.",
                    "##.......##.",
                    "##.......##.",
                    "##.......##.",
                    "##.......##.",
                    "###.....###.",
                    ".#########..",
                    "..#######...",
                    "............"
                ),
                parseTemplate(
                    "....#####...",
                    "..#######...",
                    ".###........",
                    "##..........",
                    "##.######...",
                    "#########...",
                    "###....###..",
                    "##......##..",
                    "##......##..",
                    "##......##..",
                    "##......##..",
                    "###....###..",
                    ".########...",
                    "..######....",
                    "............",
                    "............"
                )
            ),
            7 to listOf(
                parseTemplate(
                    "###########.",
                    "###########.",
                    "........###.",
                    ".......###..",
                    "......###...",
                    ".....###....",
                    ".....##.....",
                    "....###.....",
                    "...###......",
                    "...###......",
                    "..###.......",
                    "..##........",
                    ".###........",
                    ".###........",
                    ".##.........",
                    "............"
                ),
                parseTemplate(
                    "###########.",
                    "###########.",
                    "........##..",
                    ".......###..",
                    ".......##...",
                    "......###...",
                    "......##....",
                    ".....###....",
                    ".....##.....",
                    "....###.....",
                    "....##......",
                    "...###......",
                    "...##.......",
                    "...##.......",
                    "...##.......",
                    "............"
                )
            ),
            8 to listOf(
                parseTemplate(
                    "..#######...",
                    ".#########..",
                    "##.......##.",
                    "##.......##.",
                    "##.......##.",
                    ".###...###..",
                    "..#######...",
                    "..#######...",
                    ".###...###..",
                    "##.......##.",
                    "##.......##.",
                    "##.......##.",
                    "##.......##.",
                    ".#########..",
                    "..#######...",
                    "............"
                ),
                parseTemplate(
                    "...#####....",
                    ".#########..",
                    "##.......##.",
                    "##.......##.",
                    ".##.....##..",
                    "..#######...",
                    "..#######...",
                    ".##.....##..",
                    "##.......##.",
                    "##.......##.",
                    "##.......##.",
                    "##.......##.",
                    ".#########..",
                    "...######...",
                    "............",
                    "............"
                )
            ),
            9 to listOf(
                parseTemplate(
                    "..#######...",
                    ".#########..",
                    "###.....###.",
                    "##.......##.",
                    "##.......##.",
                    "##.......##.",
                    "###.....###.",
                    ".##########.",
                    "..#####..##.",
                    ".........##.",
                    "........###.",
                    "##......###.",
                    "###....###..",
                    ".########...",
                    "..######....",
                    "............"
                ),
                parseTemplate(
                    "..######....",
                    ".########...",
                    "###....###..",
                    "##......##..",
                    "##......##..",
                    "##......##..",
                    "###....###..",
                    ".#########..",
                    "..######.##.",
                    "........##..",
                    ".......###..",
                    "......###...",
                    ".######.....",
                    "..####......",
                    "............",
                    "............"
                )
            )
        )
    }

    private fun parseTemplate(vararg rows: String): FloatArray {
        val w = 12
        val h = 16
        val out = FloatArray(w * h)
        for (y in 0 until min(h, rows.size)) {
            val row = rows[y]
            for (x in 0 until min(w, row.length)) {
                out[y * w + x] = if (row[x] == '#') 1f else 0f
            }
        }
        return out
    }
}
