package com.example

import com.example.model.GridPoint
import com.example.model.ZipQuad
import com.example.model.ZipSolver
import com.example.model.ZipWall
import com.example.recognition.ZipNumberCandidate
import com.example.recognition.ZipVisionCore
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.max
import kotlin.math.roundToInt

class ZiplineRecognitionTest {

    private fun resolveAsset(relativePath: String): File {
        val candidates = listOf(
            File(relativePath),
            File("../$relativePath"),
            File("../../$relativePath")
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("Could not find test asset at $relativePath from cwd=${File(".").absolutePath}")
    }

    private fun scaleImage(src: BufferedImage, w: Int, h: Int): BufferedImage {
        val dst = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
        val g: Graphics2D = dst.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
        g.drawImage(src, 0, 0, w, h, null)
        g.dispose()
        return dst
    }

    private fun cropQuad(src: BufferedImage, quad: ZipQuad, side: Int): BufferedImage {
        val sx0 = (quad.topLeft.x * src.width).roundToInt().coerceIn(0, src.width - 2)
        val sy0 = (quad.topLeft.y * src.height).roundToInt().coerceIn(0, src.height - 2)
        val sx1 = (quad.bottomRight.x * src.width).roundToInt().coerceIn(sx0 + 1, src.width)
        val sy1 = (quad.bottomRight.y * src.height).roundToInt().coerceIn(sy0 + 1, src.height)
        val sub = src.getSubimage(sx0, sy0, sx1 - sx0, sy1 - sy0)
        return scaleImage(sub, side, side)
    }

    private fun bufferedToPixels(img: BufferedImage): IntArray {
        val w = img.width
        val h = img.height
        val pixels = IntArray(w * h)
        img.getRGB(0, 0, w, h, pixels, 0, w)
        return pixels
    }

    private fun runOfflinePipeline(fileName: String): Triple<Int, Map<Int, GridPoint>, Set<ZipWall>> {
        val file = resolveAsset("public/assets/aistudio/$fileName")
        val raw = ImageIO.read(file)
        assertNotNull("Failed to decode $fileName", raw)

        val minDim = kotlin.math.min(raw.width, raw.height).toDouble()
        val maxDim = max(raw.width, raw.height).toDouble()
        val scale = kotlin.math.min(1.0, kotlin.math.min(288.0 / minDim, 720.0 / maxDim))
        val sw = max(32, (raw.width * scale).roundToInt())
        val sh = max(32, (raw.height * scale).roundToInt())
        val small = scaleImage(raw, sw, sh)
        val smallGray = ZipVisionCore.rgbToGrayscale(bufferedToPixels(small))

        val detected = ZipVisionCore.detectGridQuadFromGray(smallGray, sw, sh, raw.width, raw.height)
        assertNotNull("Grid quad was not detected for $fileName", detected)
        val (quad, initialSize) = detected!!

        val analysisImg = cropQuad(raw, quad, 480)
        val analysisGray = ZipVisionCore.rgbToGrayscale(bufferedToPixels(analysisImg))
        val boardSize = ZipVisionCore.estimateBoardSizeFromGray(analysisGray, 480) ?: initialSize

        val boardImg = cropQuad(raw, quad, 1200)
        val boardPixels = bufferedToPixels(boardImg)
        val cellSize = 1200f / boardSize.toFloat()
        val maxNumber = boardSize * boardSize

        val contrastCells = ZipVisionCore.cellsWithContrastFromGray(analysisGray, 480, boardSize)
        val candidateMap = HashMap<GridPoint, List<ZipNumberCandidate>>()

        for (r in 0 until boardSize) {
            for (c in 0 until boardSize) {
                val cell = GridPoint(r, c)
                val extracted = ZipVisionCore.extractCellForeground(
                    boardPixels = boardPixels,
                    boardW = 1200,
                    boardH = 1200,
                    cellLeft = c * cellSize,
                    cellTop = r * cellSize,
                    cellWidth = cellSize,
                    cellHeight = cellSize
                )
                if (extracted == null && !contrastCells.contains(cell)) continue
                if (extracted != null) {
                    val cands = ZipVisionCore.classifyGlyphOffline(extracted, maxNumber)
                    if (cands.isNotEmpty()) {
                        candidateMap[cell] = cands
                    }
                }
            }
        }

        val (checkpoints, _) = ZipVisionCore.reconcileCheckpoints(candidateMap, maxNumber)
        val walls = ZipVisionCore.detectWallsFromGray(analysisGray, 480, boardSize)
        return Triple(boardSize, checkpoints, walls)
    }

    @Test
    fun recognizesLightModePhoneScreenshotWithWalls() = runBlocking {
        val (size, checkpoints, walls) = runOfflinePipeline("images-2_4aada793.png")
        assertEquals(6, size)

        val expectedCheckpoints = mapOf(
            1 to GridPoint(2, 2),
            2 to GridPoint(1, 1),
            3 to GridPoint(0, 0),
            4 to GridPoint(4, 1),
            5 to GridPoint(5, 2),
            6 to GridPoint(4, 4),
            7 to GridPoint(5, 3),
            8 to GridPoint(2, 3),
            9 to GridPoint(0, 5),
            10 to GridPoint(1, 4)
        )
        assertEquals("Light screenshot checkpoints mismatch", expectedCheckpoints, checkpoints)

        val expectedWalls = setOf(
            ZipWall(GridPoint(0, 2), GridPoint(0, 3)),
            ZipWall(GridPoint(1, 2), GridPoint(1, 3)),
            ZipWall(GridPoint(2, 2), GridPoint(2, 3)),
            ZipWall(GridPoint(4, 2), GridPoint(4, 3)),
            ZipWall(GridPoint(5, 2), GridPoint(5, 3))
        )
        assertEquals("Light screenshot walls mismatch", expectedWalls, walls)

        val (solution, _) = ZipSolver.solveParallel(size, checkpoints, walls)
        assertEquals(36, solution.size)
    }

    @Test
    fun recognizesDarkModeTightCropBoard() = runBlocking {
        val (size, checkpoints, walls) = runOfflinePipeline("images_11501769.png")
        assertEquals(6, size)

        val expectedCheckpoints = mapOf(
            1 to GridPoint(5, 5),
            2 to GridPoint(4, 4),
            3 to GridPoint(2, 5),
            4 to GridPoint(0, 3),
            5 to GridPoint(0, 1),
            6 to GridPoint(1, 0),
            7 to GridPoint(3, 0),
            8 to GridPoint(3, 1),
            9 to GridPoint(5, 1),
            10 to GridPoint(4, 3),
            11 to GridPoint(5, 4)
        )
        assertEquals("Dark crop checkpoints mismatch", expectedCheckpoints, checkpoints)
        assertTrue("Expected no walls on dark crop, got $walls", walls.isEmpty())

        val (solution, _) = ZipSolver.solveParallel(size, checkpoints, walls)
        assertEquals(36, solution.size)
    }

    @Test
    fun recognizesDarkModeFullZiplineScreenshotWithWalls() = runBlocking {
        val (size, checkpoints, walls) = runOfflinePipeline("Screenshot_2026-12-09-22-25-52-536_com.aistudio.zipline.rhaemx_1c1c2d0f.jpg")
        assertEquals(6, size)

        val expectedCheckpoints = mapOf(
            1 to GridPoint(1, 3),
            2 to GridPoint(5, 3),
            3 to GridPoint(5, 2),
            4 to GridPoint(3, 0),
            5 to GridPoint(0, 3),
            6 to GridPoint(5, 4),
            7 to GridPoint(3, 4)
        )
        assertEquals("Zipline dark screenshot checkpoints mismatch", expectedCheckpoints, checkpoints)

        val expectedWalls = setOf(
            ZipWall(GridPoint(0, 1), GridPoint(1, 1)),
            ZipWall(GridPoint(1, 2), GridPoint(1, 3)),
            ZipWall(GridPoint(1, 4), GridPoint(1, 5)),
            ZipWall(GridPoint(2, 1), GridPoint(3, 1)),
            ZipWall(GridPoint(3, 0), GridPoint(3, 1)),
            ZipWall(GridPoint(4, 0), GridPoint(4, 1)),
            ZipWall(GridPoint(4, 1), GridPoint(4, 2)),
            ZipWall(GridPoint(4, 2), GridPoint(4, 3))
        )
        assertEquals("Zipline dark screenshot walls mismatch", expectedWalls, walls)

        val (solution, _) = ZipSolver.solveParallel(size, checkpoints, walls)
        assertEquals(36, solution.size)
    }

    @Test
    fun recognizesLinkedInChrome7x7Screenshot() = runBlocking {
        val (size, checkpoints, walls) = runOfflinePipeline("Screenshot_2026-12-10-18-45-25-716_com.android.chrome_8434dca1.jpg")
        assertEquals(7, size)

        val expectedCheckpoints = mapOf(
            1 to GridPoint(3, 3),
            2 to GridPoint(1, 1),
            3 to GridPoint(5, 5),
            4 to GridPoint(6, 0),
            5 to GridPoint(6, 6),
            6 to GridPoint(0, 6),
            7 to GridPoint(0, 0),
            8 to GridPoint(4, 4),
            9 to GridPoint(2, 2)
        )
        assertEquals("LinkedIn Chrome 7x7 checkpoints mismatch", expectedCheckpoints, checkpoints)
        assertTrue("Expected no walls on LinkedIn 7x7, got $walls", walls.isEmpty())

        val (solution, _) = ZipSolver.solveParallel(size, checkpoints, walls)
        assertEquals(49, solution.size)
    }
}
