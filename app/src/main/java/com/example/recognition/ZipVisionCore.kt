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

        val isNearlySquare = abs(origW - origH) <= max(origW, origH) * 0.08

        // 1) Soft-saturated directional edge maps in [0.0 .. 1.0].
        //    Saturates subtle dark-mode cell gutters (~12-18 diff -> 0.6-0.75) without
        //    letting high-contrast digit circles or walls (~200 diff -> 0.99) overpower lines.
        val gxRaw = DoubleArray(sw * sh)
        val gyRaw = DoubleArray(sw * sh)
        for (y in 0 until sh) {
            val rowOff = y * sw
            for (x in 0 until sw) {
                val left = if (x > 0) abs(gray[rowOff + x] - gray[rowOff + x - 1]) else 0
                val right = if (x + 1 < sw) abs(gray[rowOff + x + 1] - gray[rowOff + x]) else 0
                val g = max(left, right).toDouble()
                val g2 = g * g
                gxRaw[rowOff + x] = g2 / (g2 + 100.0)
            }
        }
        for (y in 0 until sh) {
            val rowOff = y * sw
            for (x in 0 until sw) {
                val up = if (y > 0) abs(gray[rowOff + x] - gray[(y - 1) * sw + x]) else 0
                val down = if (y + 1 < sh) abs(gray[(y + 1) * sw + x] - gray[rowOff + x]) else 0
                val g = max(up, down).toDouble()
                val g2 = g * g
                gyRaw[rowOff + x] = g2 / (g2 + 100.0)
            }
        }

        // Preserve thin 1px subpixel-aligned lines by taking max within +-1px perpendicular
        val vx3 = DoubleArray(sw * sh)
        val hy3 = DoubleArray(sw * sh)
        for (y in 0 until sh) {
            val rowOff = y * sw
            val yPrev = max(0, y - 1) * sw
            val yNext = min(sh - 1, y + 1) * sw
            for (x in 0 until sw) {
                val xl = max(0, x - 1)
                val xr = min(sw - 1, x + 1)
                vx3[rowOff + x] = max(gxRaw[rowOff + xl], max(gxRaw[rowOff + x], gxRaw[rowOff + xr]))
                hy3[rowOff + x] = max(gyRaw[yPrev + x], max(gyRaw[rowOff + x], gyRaw[yNext + x]))
            }
        }

        // 2) 2D prefix sums for O(1) rectangular strip queries
        val pW = sw + 1
        val prefV = DoubleArray(pW * (sh + 1))
        val prefH = DoubleArray(pW * (sh + 1))
        for (y in 0 until sh) {
            var rowSumV = 0.0
            var rowSumH = 0.0
            val srcOff = y * sw
            val curRow = (y + 1) * pW
            val prevRow = y * pW
            for (x in 0 until sw) {
                rowSumV += vx3[srcOff + x]
                rowSumH += hy3[srcOff + x]
                prefV[curRow + x + 1] = prefV[prevRow + x + 1] + rowSumV
                prefH[curRow + x + 1] = prefH[prevRow + x + 1] + rowSumH
            }
        }

        fun meanV(x0: Int, y0: Int, x1: Int, y1: Int): Double {
            val xa = x0.coerceIn(0, sw - 1)
            val xb = x1.coerceIn(xa + 1, sw)
            val ya = y0.coerceIn(0, sh - 1)
            val yb = y1.coerceIn(ya + 1, sh)
            val area = ((xb - xa) * (yb - ya)).toDouble()
            val sum = prefV[yb * pW + xb] - prefV[ya * pW + xb] - prefV[yb * pW + xa] + prefV[ya * pW + xa]
            return sum / area
        }

        fun meanH(x0: Int, y0: Int, x1: Int, y1: Int): Double {
            val xa = x0.coerceIn(0, sw - 1)
            val xb = x1.coerceIn(xa + 1, sw)
            val ya = y0.coerceIn(0, sh - 1)
            val yb = y1.coerceIn(ya + 1, sh)
            val area = ((xb - xa) * (yb - ya)).toDouble()
            val sum = prefH[yb * pW + xb] - prefH[ya * pW + xb] - prefH[yb * pW + xa] + prefH[ya * pW + xa]
            return sum / area
        }

        // 3) Collect left and right candidate edges from overlapping vertical bands
        //    so tall phone screenshots don't dilute board edges with empty header/footer space.
        val xlRaw = HashSet<Int>()
        val xrRaw = HashSet<Int>()
        val leftLim = (sw * 0.34).toInt().coerceIn(8, sw / 2)
        val rightLim = (sw * 0.66).toInt().coerceIn(sw / 2, sw - 8)
        val bandH = min(sh, max(24, (sw * 0.55).roundToInt()))
        val bandStep = max(8, (sw * 0.16).roundToInt())

        val bandStarts = ArrayList<Int>()
        var bs = 0
        while (bs + bandH <= sh) {
            bandStarts.add(bs)
            bs += bandStep
        }
        if (bandStarts.isEmpty() || bandStarts.last() < sh - bandH) {
            bandStarts.add(max(0, sh - bandH))
        }

        val colBand = DoubleArray(sw)
        for (by0 in bandStarts) {
            val by1 = min(sh, by0 + bandH)
            for (x in 0 until sw) {
                colBand[x] = meanV(x, by0, x + 1, by1)
            }
            // Local edge peaks near left & right
            (0 until leftLim)
                .filter { x -> colBand[x] > 0.22 }
                .sortedByDescending { colBand[it] }
                .take(4)
                .forEach { xlRaw.add(it) }
            for (x in 0 until leftLim) {
                if (colBand[x] > 0.28) {
                    xlRaw.add(x)
                    break
                }
            }
            (rightLim until sw)
                .filter { x -> colBand[x] > 0.22 }
                .sortedByDescending { colBand[it] }
                .take(4)
                .forEach { xrRaw.add(it + 1) }
            for (x in (sw - 1) downTo rightLim) {
                if (colBand[x] > 0.28) {
                    xrRaw.add(x + 1)
                    break
                }
            }
        }
        if (isNearlySquare) {
            xlRaw.add(0)
            xlRaw.add(1)
            xlRaw.add(2)
            xrRaw.add(sw)
            xrRaw.add(sw - 1)
            xrRaw.add(sw - 2)
        }

        fun dedupeNearby(sorted: List<Int>): List<Int> {
            val out = ArrayList<Int>(sorted.size)
            for (v in sorted) {
                if (out.isEmpty() || v - out.last() >= 2) out.add(v)
            }
            return out
        }

        val xlCands = dedupeNearby(xlRaw.sorted())
        val xrCands = dedupeNearby(xrRaw.sorted())
        if (xlCands.isEmpty() || xrCands.isEmpty()) return null

        val segArr = DoubleArray(8)
        val lineArr = DoubleArray(8)
        val midArr = DoubleArray(8)

        fun medianOf(arr: DoubleArray, count: Int): Double {
            arr.sort(0, count)
            return arr[count / 2]
        }

        fun scoreCandidate(
            xl: Int,
            y0: Int,
            xr: Int,
            y1: Int,
            n: Int
        ): Double {
            val bw = xr - xl
            val bh = y1 - y0
            val vStep = bw.toDouble() / n.toDouble()
            val hStep = bh.toDouble() / n.toDouble()

            val yIn0 = y0 + max(2, (bh * 0.03).toInt())
            val yIn1 = y1 - max(2, (bh * 0.03).toInt())
            val xIn0 = xl + max(2, (bw * 0.03).toInt())
            val xIn1 = xr - max(2, (bw * 0.03).toInt())
            if (yIn1 <= yIn0 + 8 || xIn1 <= xIn0 + 8) return -1e9

            // A) Internal vertical dividers (overall + per-row floor so outer rows must contain grid lines)
            var minRowV = Double.MAX_VALUE
            for (r in 0 until n) {
                val ry0 = (y0 + (r + 0.18) * hStep).roundToInt().coerceIn(0, sh - 1)
                val ry1 = (y0 + (r + 0.82) * hStep).roundToInt().coerceIn(ry0 + 1, sh)
                for (k in 1 until n) {
                    val xc = (xl + k * vStep).roundToInt().coerceIn(0, sw - 1)
                    segArr[k - 1] = meanV(xc, ry0, xc + 1, ry1)
                }
                val rowMed = medianOf(segArr, n - 1)
                if (rowMed < minRowV) minRowV = rowMed
            }
            if (minRowV < 0.14) return -1e9

            var minVLine = Double.MAX_VALUE
            for (k in 1 until n) {
                val xc = (xl + k * vStep).roundToInt().coerceIn(0, sw - 1)
                val s = meanV(xc, yIn0, xc + 1, yIn1)
                lineArr[k - 1] = s
                if (s < minVLine) minVLine = s
            }
            val medVLine = medianOf(lineArr, n - 1)

            for (c in 0 until n) {
                val xm = (xl + (c + 0.5) * vStep).roundToInt().coerceIn(0, sw - 1)
                midArr[c] = meanV(xm, yIn0, xm + 1, yIn1)
            }
            val medVMid = medianOf(midArr, n)
            if (medVLine <= medVMid + 0.12 || minVLine <= medVMid + 0.06) return -1e9

            // B) Internal horizontal dividers (overall + per-column floor)
            var minColH = Double.MAX_VALUE
            for (c in 0 until n) {
                val cx0 = (xl + (c + 0.18) * vStep).roundToInt().coerceIn(0, sw - 1)
                val cx1 = (xl + (c + 0.82) * vStep).roundToInt().coerceIn(cx0 + 1, sw)
                for (k in 1 until n) {
                    val yc = (y0 + k * hStep).roundToInt().coerceIn(0, sh - 1)
                    segArr[k - 1] = meanH(cx0, yc, cx1, yc + 1)
                }
                val colMed = medianOf(segArr, n - 1)
                if (colMed < minColH) minColH = colMed
            }
            if (minColH < 0.14) return -1e9

            var minHLine = Double.MAX_VALUE
            for (k in 1 until n) {
                val yc = (y0 + k * hStep).roundToInt().coerceIn(0, sh - 1)
                val s = meanH(xIn0, yc, xIn1, yc + 1)
                lineArr[k - 1] = s
                if (s < minHLine) minHLine = s
            }
            val medHLine = medianOf(lineArr, n - 1)

            for (r in 0 until n) {
                val ym = (y0 + (r + 0.5) * hStep).roundToInt().coerceIn(0, sh - 1)
                midArr[r] = meanH(xIn0, ym, xIn1, ym + 1)
            }
            val medHMid = medianOf(midArr, n)
            if (medHLine <= medHMid + 0.12 || minHLine <= medHMid + 0.06) return -1e9

            // C) Outside continuation penalty: if vertical grid lines continue immediately above y0 or below y1,
            //    or horizontal grid lines continue immediately left of xl or right of xr, the box clipped rows/cols!
            var outsidePenalty = 0.0
            if (y0 >= hStep * 0.75) {
                val oy0 = (y0 - 0.80 * hStep).roundToInt().coerceIn(0, sh - 1)
                val oy1 = (y0 - 0.20 * hStep).roundToInt().coerceIn(oy0 + 1, sh)
                for (k in 1 until n) {
                    val xc = (xl + k * vStep).roundToInt().coerceIn(0, sw - 1)
                    segArr[k - 1] = meanV(xc, oy0, xc + 1, oy1)
                }
                val extTopV = medianOf(segArr, n - 1)
                if (extTopV > max(0.26, minRowV * 0.55)) outsidePenalty += 0.90 * extTopV
            }
            if (y1 + hStep * 0.75 <= sh) {
                val oy0 = (y1 + 0.20 * hStep).roundToInt().coerceIn(0, sh - 1)
                val oy1 = (y1 + 0.80 * hStep).roundToInt().coerceIn(oy0 + 1, sh)
                for (k in 1 until n) {
                    val xc = (xl + k * vStep).roundToInt().coerceIn(0, sw - 1)
                    segArr[k - 1] = meanV(xc, oy0, xc + 1, oy1)
                }
                val extBotV = medianOf(segArr, n - 1)
                if (extBotV > max(0.26, minRowV * 0.55)) outsidePenalty += 0.90 * extBotV
            }
            if (xl >= vStep * 0.75) {
                val ox0 = (xl - 0.80 * vStep).roundToInt().coerceIn(0, sw - 1)
                val ox1 = (xl - 0.20 * vStep).roundToInt().coerceIn(ox0 + 1, sw)
                for (k in 1 until n) {
                    val yc = (y0 + k * hStep).roundToInt().coerceIn(0, sh - 1)
                    segArr[k - 1] = meanH(ox0, yc, ox1, yc + 1)
                }
                val extLeftH = medianOf(segArr, n - 1)
                if (extLeftH > max(0.26, minColH * 0.55)) outsidePenalty += 0.90 * extLeftH
            }
            if (xr + vStep * 0.75 <= sw) {
                val ox0 = (xr + 0.20 * vStep).roundToInt().coerceIn(0, sw - 1)
                val ox1 = (xr + 0.80 * vStep).roundToInt().coerceIn(ox0 + 1, sw)
                for (k in 1 until n) {
                    val yc = (y0 + k * hStep).roundToInt().coerceIn(0, sh - 1)
                    segArr[k - 1] = meanH(ox0, yc, ox1, yc + 1)
                }
                val extRightH = medianOf(segArr, n - 1)
                if (extRightH > max(0.26, minColH * 0.55)) outsidePenalty += 0.90 * extRightH
            }

            // D) Outer border edges (exempt tightly cropped edges near image boundaries)
            val topBorder = if (y0 <= 2 && isNearlySquare) 0.5 else meanH(xIn0, max(0, y0 - 1), xIn1, min(sh, y0 + 2))
            val botBorder = if (y1 >= sh - 2 && isNearlySquare) 0.5 else meanH(xIn0, max(0, y1 - 2), xIn1, min(sh, y1 + 1))
            val leftBorder = if (xl <= 2 && isNearlySquare) 0.5 else meanV(max(0, xl - 1), yIn0, min(sw, xl + 2), yIn1)
            val rightBorder = if (xr >= sw - 2 && isNearlySquare) 0.5 else meanV(max(0, xr - 2), yIn0, min(sw, xr + 1), yIn1)
            val borderBonus = 0.22 * (topBorder + botBorder + leftBorder + rightBorder)

            val hContrast = (0.55 * medHLine + 0.45 * minHLine - medHMid)
            val vContrast = (0.55 * medVLine + 0.45 * minVLine - medVMid)
            val floorBonus = 0.35 * (minRowV + minColH)
            val areaBonus = (bw.toDouble() / sw.toDouble()) * 0.16
            val centerErr = abs((xl + xr) * 0.5 - sw * 0.5) / sw.toDouble()
            val aspectErr = abs(bh.toDouble() / bw.toDouble() - 1.0)
            val shapeBonus = -aspectErr * 0.8 - centerErr * 0.25

            return hContrast + vContrast + floorBonus + borderBonus + areaBonus + shapeBonus - outsidePenalty
        }

        // 4) Pass 1: Coarse candidate scan
        var bestScore = -1e9
        var bestBox: IntArray? = null
        var bestN = 6
        val yStep = if (sh > 400) 2 else 1

        for (xl in xlCands) {
            for (xr in xrCands) {
                val bw = xr - xl
                if (bw < sw * 0.50 || bw > sw) continue
                val centerErr = abs((xl + xr) * 0.5 - sw * 0.5) / sw.toDouble()
                if (centerErr > 0.14) continue

                val xIn0 = xl + max(3, (bw * 0.04).toInt())
                val xIn1 = xr - max(3, (bw * 0.04).toInt())
                if (xIn1 <= xIn0 + 8) continue

                for (bhScale in doubleArrayOf(0.97, 0.985, 1.0, 1.015, 1.03)) {
                    val bh = (bw * bhScale).roundToInt().coerceAtMost(sh)
                    if (bh < sw * 0.48) continue
                    val yEnd = sh - bh
                    if (yEnd < 0) continue

                    var y0 = 0
                    while (y0 <= yEnd) {
                        val y1 = y0 + bh
                        val isFullCrop = isNearlySquare && y0 <= 3 && y1 >= sh - 3
                        if (!isFullCrop) {
                            val topB = meanH(xIn0, max(0, y0 - 1), xIn1, min(sh, y0 + 2))
                            val botB = meanH(xIn0, max(0, y1 - 2), xIn1, min(sh, y1 + 1))
                            if (topB < 0.12 || botB < 0.12) {
                                y0 += yStep
                                continue
                            }
                        }

                        for (n in 4..8) {
                            val sc = scoreCandidate(xl, y0, xr, y1, n)
                            if (sc > bestScore) {
                                bestScore = sc
                                bestBox = intArrayOf(xl, y0, xr, y1)
                                bestN = n
                            }
                        }
                        y0 += yStep
                    }
                }
            }
        }

        val coarseBox = bestBox ?: return null

        // 5) Pass 2: Local coordinate refinement around bestBox & neighboring grid sizes
        var refScore = -1e9
        var bestRef = coarseBox
        var refinedN = bestN

        val xSearchRad = 5
        val ySearchRad = 5
        for (candN in max(4, bestN - 1)..min(8, bestN + 1)) {
            for (dxl in -xSearchRad..xSearchRad step 2) {
                for (dxr in -xSearchRad..xSearchRad step 2) {
                    val xl = coarseBox[0] + dxl
                    val xr = coarseBox[2] + dxr
                    val bw = xr - xl
                    if (xl < 0 || xr > sw || bw < sw * 0.50) continue
                    for (dy0 in -ySearchRad..ySearchRad step 2) {
                        for (dy1 in -ySearchRad..ySearchRad step 2) {
                            val y0 = coarseBox[1] + dy0
                            val y1 = coarseBox[3] + dy1
                            val bh = y1 - y0
                            if (y0 < 0 || y1 > sh || abs(bh - bw) > bw * 0.06) continue
                            val sc = scoreCandidate(xl, y0, xr, y1, candN)
                            if (sc > refScore) {
                                refScore = sc
                                bestRef = intArrayOf(xl, y0, xr, y1)
                                refinedN = candN
                            }
                        }
                    }
                }
            }
        }

        // Single-pixel fine polish with fixed refinedN
        var fineBest = bestRef
        var fineScore = refScore
        for (dxl in -2..2) {
            for (dxr in -2..2) {
                val xl = bestRef[0] + dxl
                val xr = bestRef[2] + dxr
                val bw = xr - xl
                if (xl < 0 || xr > sw || bw < sw * 0.50) continue
                for (dy0 in -2..2) {
                    for (dy1 in -2..2) {
                        val y0 = bestRef[1] + dy0
                        val y1 = bestRef[3] + dy1
                        val bh = y1 - y0
                        if (y0 < 0 || y1 > sh || abs(bh - bw) > bw * 0.06) continue
                        val sc = scoreCandidate(xl, y0, xr, y1, refinedN)
                        if (sc > fineScore) {
                            fineScore = sc
                            fineBest = intArrayOf(xl, y0, xr, y1)
                        }
                    }
                }
            }
        }

        val x0 = fineBest[0].toFloat() / sw.toFloat()
        val y0 = fineBest[1].toFloat() / sh.toFloat()
        val x1 = fineBest[2].toFloat() / sw.toFloat()
        val y1 = fineBest[3].toFloat() / sh.toFloat()

        val quad = ZipQuad(
            topLeft = NormalizedPoint(x0, y0),
            topRight = NormalizedPoint(x1, y0),
            bottomRight = NormalizedPoint(x1, y1),
            bottomLeft = NormalizedPoint(x0, y1)
        )
        return quad to refinedN
    }

    fun estimateBoardSizeFromGray(gray: IntArray, side: Int): Int? {
        if (side < 16 || gray.size < side * side) return null
        val margin = max(2, (side * 0.04).toInt())

        val gxRaw = DoubleArray(side * side)
        val gyRaw = DoubleArray(side * side)
        for (y in 0 until side) {
            val rowOff = y * side
            for (x in 0 until side) {
                val l = if (x > 0) abs(gray[rowOff + x] - gray[rowOff + x - 1]) else 0
                val r = if (x + 1 < side) abs(gray[rowOff + x + 1] - gray[rowOff + x]) else 0
                val g = max(l, r).toDouble()
                val g2 = g * g
                gxRaw[rowOff + x] = g2 / (g2 + 100.0)
            }
        }
        for (y in 0 until side) {
            val rowOff = y * side
            for (x in 0 until side) {
                val u = if (y > 0) abs(gray[rowOff + x] - gray[(y - 1) * side + x]) else 0
                val d = if (y + 1 < side) abs(gray[(y + 1) * side + x] - gray[rowOff + x]) else 0
                val g = max(u, d).toDouble()
                val g2 = g * g
                gyRaw[rowOff + x] = g2 / (g2 + 100.0)
            }
        }

        val vx3 = DoubleArray(side * side)
        val hy3 = DoubleArray(side * side)
        for (y in 0 until side) {
            val rowOff = y * side
            val yPrev = max(0, y - 1) * side
            val yNext = min(side - 1, y + 1) * side
            for (x in 0 until side) {
                val xl = max(0, x - 1)
                val xr = min(side - 1, x + 1)
                vx3[rowOff + x] = max(gxRaw[rowOff + xl], max(gxRaw[rowOff + x], gxRaw[rowOff + xr]))
                hy3[rowOff + x] = max(gyRaw[yPrev + x], max(gyRaw[rowOff + x], gyRaw[yNext + x]))
            }
        }

        val colProfile = DoubleArray(side)
        val rowProfile = DoubleArray(side)
        val len = (side - margin * 2).coerceAtLeast(1)
        for (x in 0 until side) {
            var sum = 0.0
            for (y in margin until side - margin) sum += vx3[y * side + x]
            colProfile[x] = sum / len
        }
        for (y in 0 until side) {
            var sum = 0.0
            val rowOff = y * side
            for (x in margin until side - margin) sum += hy3[rowOff + x]
            rowProfile[y] = sum / len
        }

        var bestSize: Int? = null
        var bestScore = 0.08
        val searchRad = max(2, (side * 0.008).roundToInt())

        for (size in 4..8) {
            val step = side.toDouble() / size.toDouble()
            val vLines = DoubleArray(size - 1)
            val vMids = DoubleArray(size)
            val hLines = DoubleArray(size - 1)
            val hMids = DoubleArray(size)

            for (line in 1 until size) {
                val pos = (line * step).roundToInt()
                var vPeak = 0.0
                var hPeak = 0.0
                for (idx in max(0, pos - searchRad)..min(side - 1, pos + searchRad)) {
                    vPeak = max(vPeak, colProfile[idx])
                    hPeak = max(hPeak, rowProfile[idx])
                }
                vLines[line - 1] = vPeak
                hLines[line - 1] = hPeak
            }

            for (idx in 0 until size) {
                val mid = ((idx + 0.5) * step).roundToInt().coerceIn(0, side - 1)
                vMids[idx] = colProfile[mid]
                hMids[idx] = rowProfile[mid]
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

            val vScore = 0.55 * vMed + 0.45 * vMin - vmMed
            val hScore = 0.55 * hMed + 0.45 * hMin - hmMed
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
