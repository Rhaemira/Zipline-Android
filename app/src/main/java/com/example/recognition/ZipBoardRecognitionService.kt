package com.example.recognition

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import com.example.model.GridPoint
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
import kotlin.math.max
import kotlin.math.roundToInt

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

    suspend fun prepare(context: Context, uri: Uri): ZipPreparedImage = withContext(Dispatchers.Default) {
        val bitmap = ZipImageTools.uprightBitmap(context, uri, maxPixelSize = 2400)
            ?: throw ZipBoardRecognitionException.InvalidImage()

        val (quad, size) = autoAlign(bitmap)
        ZipPreparedImage(
            bitmap = bitmap,
            quad = quad,
            estimatedSize = size
        )
    }

    fun detectQuad(bitmap: Bitmap): ZipQuad? = detectGridQuad(bitmap)?.first

    fun autoAlign(bitmap: Bitmap): Pair<ZipQuad, Int> {
        val gridMatch = detectGridQuad(bitmap)
        return if (gridMatch != null) {
            val refinedSize = estimateBoardSize(bitmap, gridMatch.first) ?: gridMatch.second
            gridMatch.first to refinedSize
        } else {
            val fallbackQuad = ZipQuad.centeredSquare(bitmap.width, bitmap.height)
            val estimated = estimateBoardSize(bitmap, fallbackQuad) ?: 6
            fallbackQuad to estimated
        }
    }

    private fun detectGridQuad(bitmap: Bitmap): Pair<ZipQuad, Int>? {
        val origW = bitmap.width
        val origH = bitmap.height
        if (origW < 64 || origH < 64) return null

        val minDim = kotlin.math.min(origW, origH).toDouble()
        val maxDim = max(origW, origH).toDouble()
        val scale = kotlin.math.min(1.0, kotlin.math.min(288.0 / minDim, 720.0 / maxDim))
        val sw = max(32, (origW * scale).roundToInt())
        val sh = max(32, (origH * scale).roundToInt())
        val gray = ZipImageTools.grayscale(bitmap, sw, sh)
        return ZipVisionCore.detectGridQuadFromGray(
            gray = gray,
            sw = sw,
            sh = sh,
            origW = origW,
            origH = origH
        )
    }

    fun estimateBoardSize(bitmap: Bitmap, quad: ZipQuad): Int? {
        val board = ZipImageTools.rectify(bitmap, quad, ANALYSIS_SIDE) ?: return null
        val gray = ZipImageTools.grayscale(board, ANALYSIS_SIDE)
        board.recycle()
        return ZipVisionCore.estimateBoardSizeFromGray(gray, ANALYSIS_SIDE)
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
            val contrastCells = ZipVisionCore.cellsWithContrastFromGray(gray, ANALYSIS_SIDE, boardSize)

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

            val (checkpoints, hadConflict) = ZipVisionCore.reconcileCheckpoints(cellCandidates, maxNumber)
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

            var walls = ZipVisionCore.detectWallsFromGray(gray, ANALYSIS_SIDE, boardSize)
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
    ): Map<GridPoint, List<ZipNumberCandidate>> = coroutineScope {
        val recognizer = runCatching {
            TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        }.getOrNull()
        val cellSize = board.width.toFloat() / boardSize.toFloat()
        val boardW = board.width
        val boardH = board.height
        val boardPixels = IntArray(boardW * boardH)
        board.getPixels(boardPixels, 0, boardW, 0, 0, boardW, boardH)

        try {
            val results = cells.chunked(max(1, (cells.size + 3) / 4)).map { chunk ->
                async(Dispatchers.Default) {
                    val out = ArrayList<Pair<GridPoint, List<ZipNumberCandidate>>>()
                    for (cell in chunk) {
                        val left = cell.column * cellSize
                        val top = cell.row * cellSize
                        val isolated = ZipImageTools.isolatedGlyphFromPixels(
                            boardPixels = boardPixels,
                            boardW = boardW,
                            boardH = boardH,
                            cellLeft = left,
                            cellTop = top,
                            cellWidth = cellSize,
                            cellHeight = cellSize
                        )

                        if (isolated == null && !contrastCells.contains(cell)) continue

                        val bestByNumber = HashMap<Int, Float>()

                        fun recordOcr(
                            candidates: List<ZipNumberCandidate>,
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
                                                    expanded.add(ZipNumberCandidate(twin, item.confidence))
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            for (item in expanded) {
                                if (item.number !in 1..maxNumber) continue
                                val topoBoost = topology?.let { ZipVisionCore.shapeMultiplier(item.number, it) } ?: 1f
                                val score = item.confidence * weight * topoBoost
                                val existing = bestByNumber[item.number]
                                if (existing == null || score > existing) {
                                    bestByNumber[item.number] = score
                                }
                            }
                        }

                        if (isolated != null) {
                            val offlineCandidates = ZipVisionCore.classifyGlyphOffline(
                                extracted = isolated.extracted,
                                maxNumber = maxNumber
                            )
                            for (candidate in offlineCandidates) {
                                // Offline score already incorporates shapeMultiplier
                                val weighted = candidate.confidence * 0.96f
                                val existing = bestByNumber[candidate.number]
                                if (existing == null || weighted > existing) {
                                    bestByNumber[candidate.number] = weighted
                                }
                            }

                            if (recognizer != null) {
                                val mlReads = readSingleCell(recognizer, isolated.bitmap)
                                recordOcr(mlReads, 1.05f, isolated.topology)
                            }
                            isolated.bitmap.recycle()
                        }

                        val topConf = bestByNumber.values.maxOrNull() ?: 0f
                        if (recognizer != null && topConf < 0.72f) {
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
                                recordOcr(reads, 0.90f, isolated?.topology)
                                if ((bestByNumber.values.maxOrNull() ?: 0f) < 0.65f) {
                                    val boosted = ZipImageTools.enhancedForOCR(padded)
                                    val boostedReads = readSingleCell(recognizer, boosted)
                                    recordOcr(boostedReads, 0.86f, isolated?.topology)
                                    boosted.recycle()
                                }
                                padded.recycle()
                            }
                        }

                        if (bestByNumber.isNotEmpty()) {
                            val ranked = bestByNumber.entries
                                .map { ZipNumberCandidate(it.key, it.value) }
                                .sortedByDescending { it.confidence }
                            out.add(cell to ranked)
                        }
                    }
                    out
                }
            }.awaitAll().flatten()

            results.toMap()
        } finally {
            recognizer?.close()
        }
    }

    private suspend fun readSingleCell(
        recognizer: com.google.mlkit.vision.text.TextRecognizer,
        bitmap: Bitmap
    ): List<ZipNumberCandidate> = suspendCancellableCoroutine { cont ->
        val input = InputImage.fromBitmap(bitmap, 0)
        recognizer.process(input)
            .addOnSuccessListener { visionText ->
                val list = ArrayList<ZipNumberCandidate>()
                for (block in visionText.textBlocks) {
                    for (line in block.lines) {
                        val number = parseNumber(line.text) ?: continue
                        val conf = line.confidence.takeIf { it > 0f } ?: 0.80f
                        list.add(ZipNumberCandidate(number, conf))
                    }
                }
                if (list.isEmpty()) {
                    parseNumber(visionText.text)?.let { num ->
                        list.add(ZipNumberCandidate(num, 0.75f))
                    }
                }
                if (cont.isActive) cont.resume(list)
            }
            .addOnFailureListener {
                if (cont.isActive) cont.resume(emptyList())
            }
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
}
