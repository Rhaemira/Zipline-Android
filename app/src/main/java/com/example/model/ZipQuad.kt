package com.example.model

import kotlin.math.abs
import kotlin.math.min

data class NormalizedPoint(
    val x: Float,
    val y: Float
)

data class ZipQuad(
    val topLeft: NormalizedPoint,
    val topRight: NormalizedPoint,
    val bottomRight: NormalizedPoint,
    val bottomLeft: NormalizedPoint
) {
    fun point(u: Float, v: Float): NormalizedPoint {
        val x0 = topLeft.x.toDouble()
        val y0 = topLeft.y.toDouble()
        val x1 = topRight.x.toDouble()
        val y1 = topRight.y.toDouble()
        val x2 = bottomRight.x.toDouble()
        val y2 = bottomRight.y.toDouble()
        val x3 = bottomLeft.x.toDouble()
        val y3 = bottomLeft.y.toDouble()

        val sumX = x0 - x1 + x2 - x3
        val sumY = y0 - y1 + y2 - y3

        var g = 0.0
        var h = 0.0

        if (abs(sumX) > 1e-9 || abs(sumY) > 1e-9) {
            val dx1 = x1 - x2
            val dx2 = x3 - x2
            val dy1 = y1 - y2
            val dy2 = y3 - y2
            val denominator = dx1 * dy2 - dx2 * dy1

            if (abs(denominator) > 1e-12) {
                g = (sumX * dy2 - dx2 * sumY) / denominator
                h = (dx1 * sumY - sumX * dy1) / denominator
            }
        }

        val a = x1 - x0 + g * x1
        val b = x3 - x0 + h * x3
        val d = y1 - y0 + g * y1
        val e = y3 - y0 + h * y3

        val ud = u.toDouble()
        val vd = v.toDouble()
        val w = g * ud + h * vd + 1.0

        if (abs(w) <= 1e-9) return topLeft

        return NormalizedPoint(
            x = ((a * ud + b * vd + x0) / w).toFloat(),
            y = ((d * ud + e * vd + y0) / w).toFloat()
        )
    }

    companion object {
        fun centeredSquare(
            imageWidth: Int,
            imageHeight: Int,
            inset: Float = 0.08f
        ): ZipQuad {
            val w = maxOf(imageWidth, 1).toFloat()
            val h = maxOf(imageHeight, 1).toFloat()
            val side = min(w, h) * (1f - inset * 2f)
            val halfWidth = side / (2f * w)
            val halfHeight = side / (2f * h)

            return ZipQuad(
                topLeft = NormalizedPoint(0.5f - halfWidth, 0.5f - halfHeight),
                topRight = NormalizedPoint(0.5f + halfWidth, 0.5f - halfHeight),
                bottomRight = NormalizedPoint(0.5f + halfWidth, 0.5f + halfHeight),
                bottomLeft = NormalizedPoint(0.5f - halfWidth, 0.5f + halfHeight)
            )
        }
    }
}
