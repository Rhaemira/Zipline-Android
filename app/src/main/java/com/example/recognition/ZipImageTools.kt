package com.example.recognition

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.media.ExifInterface
import android.net.Uri
import com.example.model.ZipQuad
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

data class ZipIsolatedGlyph(
    val bitmap: Bitmap,
    val topology: ZipGlyphTopology
)

object ZipImageTools {

    fun uprightBitmap(
        context: Context,
        uri: Uri,
        maxPixelSize: Int = 2400
    ): Bitmap? {
        val resolver = context.contentResolver

        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, boundsOpts)
        } ?: return null

        val rawW = boundsOpts.outWidth
        val rawH = boundsOpts.outHeight
        if (rawW <= 0 || rawH <= 0) return null

        var sampleSize = 1
        while (max(rawW / sampleSize, rawH / sampleSize) > maxPixelSize * 2) {
            sampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        var bitmap = resolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOpts)
        } ?: return null

        val orientation = resolver.openInputStream(uri)?.use { stream ->
            ExifInterface(stream).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        } ?: ExifInterface.ORIENTATION_NORMAL

        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }
        }

        val maxDim = max(bitmap.width, bitmap.height)
        if (maxDim > maxPixelSize) {
            val scale = maxPixelSize.toFloat() / maxDim.toFloat()
            matrix.postScale(scale, scale)
        }

        if (!matrix.isIdentity) {
            val transformed = Bitmap.createBitmap(
                bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true
            )
            if (transformed != bitmap) {
                bitmap.recycle()
                bitmap = transformed
            }
        }

        return bitmap
    }

    fun rectify(
        bitmap: Bitmap,
        quad: ZipQuad,
        side: Int
    ): Bitmap? {
        if (side <= 1 || bitmap.width <= 1 || bitmap.height <= 1) return null
        val w = bitmap.width.toFloat()
        val h = bitmap.height.toFloat()
        val s = side.toFloat()

        val src = floatArrayOf(
            quad.topLeft.x * w, quad.topLeft.y * h,
            quad.topRight.x * w, quad.topRight.y * h,
            quad.bottomRight.x * w, quad.bottomRight.y * h,
            quad.bottomLeft.x * w, quad.bottomLeft.y * h
        )
        val dst = floatArrayOf(
            0f, 0f,
            s, 0f,
            s, s,
            0f, s
        )

        val matrix = Matrix()
        if (!matrix.setPolyToPoly(src, 0, dst, 0, 4)) return null

        val out = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(bitmap, matrix, paint)
        return out
    }

    fun enhancedForOCR(bitmap: Bitmap): Bitmap {
        val out = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val contrast = 1.75f
        val translate = (-0.5f * contrast + 0.5f + 0.02f) * 255f
        val saturationMatrix = ColorMatrix().apply { setSaturation(0f) }
        val contrastMatrix = ColorMatrix(
            floatArrayOf(
                contrast, 0f, 0f, 0f, translate,
                0f, contrast, 0f, 0f, translate,
                0f, 0f, contrast, 0f, translate,
                0f, 0f, 0f, 1f, 0f
            )
        )
        saturationMatrix.postConcat(contrastMatrix)
        val paint = Paint().apply {
            colorFilter = ColorMatrixColorFilter(saturationMatrix)
        }
        canvas.drawBitmap(bitmap, 0f, 0f, paint)
        return out
    }

    fun grayscale(bitmap: Bitmap, width: Int, height: Int): IntArray {
        val scaled = if (bitmap.width == width && bitmap.height == height) {
            bitmap
        } else {
            Bitmap.createScaledBitmap(bitmap, width, height, true)
        }
        val pixels = IntArray(width * height)
        scaled.getPixels(pixels, 0, width, 0, 0, width, height)
        if (scaled != bitmap) scaled.recycle()

        val gray = IntArray(width * height)
        for (i in pixels.indices) {
            val c = pixels[i]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            gray[i] = ((299 * r + 587 * g + 114 * b) / 1000).coerceIn(0, 255)
        }
        return gray
    }

    fun grayscale(bitmap: Bitmap, side: Int): IntArray = grayscale(bitmap, side, side)

    fun isolatedGlyph(
        board: Bitmap,
        cellLeft: Float,
        cellTop: Float,
        cellWidth: Float,
        cellHeight: Float
    ): ZipIsolatedGlyph? {
        val insetX = cellWidth * 0.16f
        val insetY = cellHeight * 0.16f
        val x0 = (cellLeft + insetX).roundToInt().coerceIn(0, board.width - 1)
        val y0 = (cellTop + insetY).roundToInt().coerceIn(0, board.height - 1)
        val x1 = (cellLeft + cellWidth - insetX).roundToInt().coerceIn(x0, board.width)
        val y1 = (cellTop + cellHeight - insetY).roundToInt().coerceIn(y0, board.height)

        val cw = x1 - x0
        val ch = y1 - y0
        if (cw < 16 || ch < 16) return null

        val count = cw * ch
        val rawPixels = IntArray(count)
        board.getPixels(rawPixels, 0, cw, x0, y0, cw, ch)

        val gray = IntArray(count)
        for (i in 0 until count) {
            val c = rawPixels[i]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            gray[i] = ((299 * r + 587 * g + 114 * b) / 1000).coerceIn(0, 255)
        }

        val cx = (cw - 1) * 0.5
        val cy = (ch - 1) * 0.5
        val invWidth = 1.0 / cw.toDouble()

        val outerVals = ArrayList<Double>(count / 3)
        val badgeVals = ArrayList<Double>(count / 3)
        val coreVals = ArrayList<Double>(count / 3)

        for (y in 0 until ch) {
            val dy = y.toDouble() - cy
            for (x in 0 until cw) {
                val dx = x.toDouble() - cx
                val r = sqrt(dx * dx + dy * dy) * invWidth
                val valGray = gray[y * cw + x].toDouble()
                when {
                    r in 0.41..0.50 -> outerVals.add(valGray)
                    r in 0.27..0.35 -> badgeVals.add(valGray)
                    r <= 0.22 -> coreVals.add(valGray)
                }
            }
        }

        if (outerVals.size < 8 || badgeVals.size < 8 || coreVals.size < 8) return null

        outerVals.sort()
        badgeVals.sort()
        coreVals.sort()

        val outerMed = outerVals[outerVals.size / 2]
        val badgeMed = badgeVals[badgeVals.size / 2]
        val coreMean = coreVals.sum() / coreVals.size
        val coreVar = coreVals.sumOf { v -> val d = v - coreMean; d * d } / coreVals.size
        val coreStd = sqrt(max(0.0, coreVar))

        if (abs(badgeMed - outerMed) < 14.0 && coreStd < 13.0) return null

        val coreP08 = coreVals[((coreVals.size - 1) * 0.08).toInt().coerceIn(0, coreVals.size - 1)]
        val coreP92 = coreVals[((coreVals.size - 1) * 0.92).toInt().coerceIn(0, coreVals.size - 1)]

        val brightDelta = coreP92 - badgeMed
        val darkDelta = badgeMed - coreP08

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

        if (fgRatio !in 0.005..0.40 ||
            boxHeightRatio !in 0.15..0.78 ||
            boxWidthRatio > 0.82
        ) {
            return null
        }

        val topology = analyzeTopology(
            fg = fg,
            width = cw,
            height = ch,
            totalForeground = fgCount,
            aspectRatio = boxW.toDouble() / max(1, boxH).toDouble()
        )

        val scale = 2
        val scaledW = cw * scale
        val scaledH = ch * scale
        val margin = max(scaledW, scaledH)
        val outW = scaledW + margin * 2
        val outH = scaledH + margin * 2
        val outPixels = IntArray(outW * outH) { Color.WHITE }

        for (y in 0 until ch) {
            val baseY = margin + y * scale
            for (x in 0 until cw) {
                if (!fg[y * cw + x]) continue
                val baseX = margin + x * scale
                for (dy in 0 until scale) {
                    val rowOff = (baseY + dy) * outW + baseX
                    for (dx in 0 until scale) {
                        outPixels[rowOff + dx] = Color.BLACK
                    }
                }
            }
        }

        val outBitmap = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        outBitmap.setPixels(outPixels, 0, outW, 0, 0, outW, outH)
        return ZipIsolatedGlyph(outBitmap, topology)
    }

    private fun analyzeTopology(
        fg: BooleanArray,
        width: Int,
        height: Int,
        totalForeground: Int,
        aspectRatio: Double
    ): ZipGlyphTopology {
        data class Component(
            val minX: Int,
            val minY: Int,
            val maxX: Int,
            val maxY: Int,
            val xs: IntArray,
            val ys: IntArray,
            val count: Int
        )

        val vis = BooleanArray(width * height)
        val components = ArrayList<Component>()
        val minComponentPixels = max(4, (totalForeground * 0.08).roundToInt())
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
                        Component(minX, minY, maxX, maxY, qx.copyOf(tail), qy.copyOf(tail), tail)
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

        return ZipGlyphTopology(
            componentCount = components.size,
            componentHoles = allHoles,
            componentCenterY = centerYs,
            aspectRatio = aspectRatio
        )
    }

    fun paddedCrop(
        image: Bitmap,
        left: Float,
        top: Float,
        width: Float,
        height: Float
    ): Bitmap? {
        val x0 = left.roundToInt().coerceIn(0, image.width - 1)
        val y0 = top.roundToInt().coerceIn(0, image.height - 1)
        val x1 = (left + width).roundToInt().coerceIn(x0, image.width)
        val y1 = (top + height).roundToInt().coerceIn(y0, image.height)
        val cw = x1 - x0
        val ch = y1 - y0
        if (cw < 4 || ch < 4) return null

        val crop = Bitmap.createBitmap(image, x0, y0, cw, ch)
        val margin = max(cw, ch)
        val outW = cw + margin * 2
        val outH = ch + margin * 2

        val onePx = Bitmap.createScaledBitmap(crop, 1, 1, true)
        val avgColor = onePx.getPixel(0, 0)
        onePx.recycle()

        val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(avgColor)
        canvas.drawBitmap(
            crop,
            Rect(0, 0, cw, ch),
            Rect(margin, margin, margin + cw, margin + ch),
            null
        )
        crop.recycle()
        return out
    }
}
