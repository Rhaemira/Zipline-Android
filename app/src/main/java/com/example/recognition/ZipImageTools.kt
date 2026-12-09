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
import kotlin.math.max
import kotlin.math.roundToInt

data class ZipIsolatedGlyph(
    val bitmap: Bitmap,
    val extracted: ZipExtractedGlyph
) {
    val topology: ZipGlyphTopology
        get() = extracted.topology
}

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
        return ZipVisionCore.rgbToGrayscale(pixels)
    }

    fun grayscale(bitmap: Bitmap, side: Int): IntArray = grayscale(bitmap, side, side)

    fun isolatedGlyph(
        board: Bitmap,
        cellLeft: Float,
        cellTop: Float,
        cellWidth: Float,
        cellHeight: Float
    ): ZipIsolatedGlyph? {
        val pixels = IntArray(board.width * board.height)
        board.getPixels(pixels, 0, board.width, 0, 0, board.width, board.height)
        return isolatedGlyphFromPixels(
            boardPixels = pixels,
            boardW = board.width,
            boardH = board.height,
            cellLeft = cellLeft,
            cellTop = cellTop,
            cellWidth = cellWidth,
            cellHeight = cellHeight
        )
    }

    fun isolatedGlyphFromPixels(
        boardPixels: IntArray,
        boardW: Int,
        boardH: Int,
        cellLeft: Float,
        cellTop: Float,
        cellWidth: Float,
        cellHeight: Float
    ): ZipIsolatedGlyph? {
        val extracted = ZipVisionCore.extractCellForeground(
            boardPixels = boardPixels,
            boardW = boardW,
            boardH = boardH,
            cellLeft = cellLeft,
            cellTop = cellTop,
            cellWidth = cellWidth,
            cellHeight = cellHeight
        ) ?: return null

        val cw = extracted.width
        val ch = extracted.height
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
                if (!extracted.fg[y * cw + x]) continue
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
        return ZipIsolatedGlyph(outBitmap, extracted)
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
