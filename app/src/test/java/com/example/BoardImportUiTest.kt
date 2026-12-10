package com.example

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.example.model.NormalizedPoint
import com.example.model.ZipQuad
import com.example.recognition.ZipBoardRecognitionService
import com.example.ui.screens.QuadAlignmentCanvas
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BoardImportUiTest {

    @get:Rule
    val composeTestRule = createEmptyComposeRule()

    private fun resolveAsset(relativePath: String): File {
        val candidates = listOf(
            File(relativePath),
            File("../$relativePath"),
            File("../../$relativePath")
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("Could not find test asset at $relativePath from cwd=${File(".").absolutePath}")
    }

    @Test
    fun draggingCornerHandlesUpdatesQuadSmoothlyWithoutSnappingBack() {
        val bitmap = Bitmap.createBitmap(400, 800, Bitmap.Config.ARGB_8888)
        lateinit var latestQuad: ZipQuad

        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller.get().setContent {
            var quad by remember {
                mutableStateOf(
                    ZipQuad(
                        topLeft = NormalizedPoint(0.20f, 0.25f),
                        topRight = NormalizedPoint(0.80f, 0.25f),
                        bottomRight = NormalizedPoint(0.80f, 0.75f),
                        bottomLeft = NormalizedPoint(0.20f, 0.75f)
                    )
                )
            }
            latestQuad = quad
            Box(modifier = Modifier.size(360.dp, 640.dp)) {
                QuadAlignmentCanvas(
                    bitmap = bitmap,
                    quad = quad,
                    boardSize = 6,
                    accent = Color(0xFF7C3AED),
                    onQuadChange = { quad = it }
                )
            }
        }
        composeTestRule.waitForIdle()

        // Drag top-left corner down-right cleanly in multi-step gesture
        composeTestRule.onNodeWithTag("top_left_corner_handle").performTouchInput {
            down(center)
            moveBy(Offset(35f, 45f))
            moveBy(Offset(25f, 35f))
            up()
        }
        composeTestRule.waitForIdle()
        val afterFirstDrag = latestQuad.topLeft
        assertTrue(
            "Expected topLeft to move right & down, was $afterFirstDrag",
            afterFirstDrag.x > 0.28f && afterFirstDrag.y > 0.30f
        )

        // Sequential second drag must accumulate from the updated position, NOT snap back!
        composeTestRule.onNodeWithTag("top_left_corner_handle").performTouchInput {
            down(center)
            moveBy(Offset(25f, 35f))
            up()
        }
        composeTestRule.waitForIdle()
        val afterSecondDrag = latestQuad.topLeft
        assertTrue(
            "Expected second drag to accumulate beyond $afterFirstDrag, got $afterSecondDrag",
            afterSecondDrag.x > afterFirstDrag.x + 0.03f &&
                afterSecondDrag.y > afterFirstDrag.y + 0.02f
        )

        // Drag bottom-right corner down-right as well
        val initialBr = latestQuad.bottomRight
        composeTestRule.onNodeWithTag("bottom_right_corner_handle").performTouchInput {
            down(center)
            moveBy(Offset(30f, 60f))
            up()
        }
        composeTestRule.waitForIdle()
        assertTrue(
            "Expected bottomRight to move right & down, was ${latestQuad.bottomRight}",
            latestQuad.bottomRight.x > initialBr.x + 0.03f &&
                latestQuad.bottomRight.y > initialBr.y + 0.03f
        )

        controller.pause().stop().destroy()
        bitmap.recycle()
    }

    @Test
    fun androidBitmapAutoAlignDetectsAllSampleScreenshotsAccurately() {
        val cases = listOf(
            "Screenshot_2026-12-09-22-25-52-536_com.aistudio.zipline.rhaemx_1c1c2d0f.jpg" to 6,
            "Screenshot_2026-12-10-18-45-25-716_com.android.chrome_8434dca1.jpg" to 7,
            "images-2_4aada793.png" to 6,
            "images_11501769.png" to 6
        )

        for ((fileName, expectedSize) in cases) {
            val file = resolveAsset("public/assets/aistudio/$fileName")
            val bmp = BitmapFactory.decodeFile(file.absolutePath)
            assertNotNull("Failed to decode $fileName", bmp)
            try {
                val (quad, detectedSize) = ZipBoardRecognitionService.autoAlign(bmp)
                assertEquals("Grid size mismatch for $fileName", expectedSize, detectedSize)
                assertTrue(
                    "Quad width suspiciously small for $fileName: $quad",
                    quad.topRight.x - quad.topLeft.x > 0.75f
                )
                assertTrue(
                    "Quad should cover true board Y bounds for $fileName: $quad",
                    when (fileName) {
                        "Screenshot_2026-12-09-22-25-52-536_com.aistudio.zipline.rhaemx_1c1c2d0f.jpg" ->
                            quad.topLeft.y in 0.34f..0.38f && quad.bottomLeft.y in 0.75f..0.79f
                        "Screenshot_2026-12-10-18-45-25-716_com.android.chrome_8434dca1.jpg" ->
                            quad.topLeft.y in 0.34f..0.38f && quad.bottomLeft.y in 0.76f..0.80f
                        else -> true
                    }
                )
            } finally {
                bmp.recycle()
            }
        }
    }
}
