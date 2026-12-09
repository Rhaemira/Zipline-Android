package com.example.ui.screens

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.CenterFocusWeak
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import com.example.BuildConfig
import com.example.data.ZipSettingsState
import com.example.model.NormalizedPoint
import com.example.model.RecognizedBoard
import com.example.model.ZipQuad
import com.example.recognition.ZipBoardRecognitionService
import com.example.ui.theme.JetBrainsMonoFontFamily
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

private enum class QuadCorner {
    TOP_LEFT,
    TOP_RIGHT,
    BOTTOM_RIGHT,
    BOTTOM_LEFT
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BoardImportScreen(
    settings: ZipSettingsState,
    onBoardRecognized: (RecognizedBoard) -> Unit,
    onEnterManually: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val accent = settings.accent.color
    val accentLight = settings.accent.lightColor

    var loadedBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var quad by remember {
        mutableStateOf(
            ZipQuad(
                topLeft = NormalizedPoint(0.1f, 0.1f),
                topRight = NormalizedPoint(0.9f, 0.1f),
                bottomRight = NormalizedPoint(0.9f, 0.9f),
                bottomLeft = NormalizedPoint(0.1f, 0.9f)
            )
        )
    }
    var boardSize by remember { mutableIntStateOf(6) }
    var isProcessing by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf<String?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var pendingCameraUriString by rememberSaveable { mutableStateOf<String?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            loadedBitmap?.recycle()
        }
    }

    fun loadFromUri(uri: Uri) {
        isProcessing = true
        statusText = "Detecting board…"
        errorMessage = null
        scope.launch {
            try {
                val prepared = ZipBoardRecognitionService.prepare(context, uri)
                loadedBitmap?.recycle()
                loadedBitmap = prepared.bitmap
                quad = prepared.quad
                boardSize = prepared.estimatedSize
                isProcessing = false
                statusText = null
            } catch (e: Exception) {
                isProcessing = false
                statusText = null
                errorMessage = e.message ?: "Could not open the selected image."
            }
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            loadFromUri(uri)
        }
    }

    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        val uriString = pendingCameraUriString
        if (success && !uriString.isNullOrBlank()) {
            loadFromUri(uriString.toUri())
        }
    }

    fun launchCameraCapture() {
        try {
            val photoUri = createTempCameraUri(context)
            pendingCameraUriString = photoUri.toString()
            cameraLauncher.launch(photoUri)
        } catch (e: Exception) {
            errorMessage = e.message ?: "Camera is unavailable on this device."
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            launchCameraCapture()
        } else {
            errorMessage = "Camera permission is required to photograph a puzzle board."
        }
    }

    fun requestPhotoPick() {
        photoPickerLauncher.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
        )
    }

    fun requestCamera() {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            launchCameraCapture()
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = { Text(if (loadedBitmap == null) "Scan a puzzle" else "Align the board") },
                navigationIcon = {
                    IconButton(onClick = onBack, enabled = !isProcessing) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back"
                        )
                    }
                },
                actions = {
                    if (loadedBitmap != null) {
                        TextButton(
                            onClick = { requestPhotoPick() },
                            enabled = !isProcessing,
                            modifier = Modifier.testTag("change_photo_button")
                        ) {
                            Text("Replace")
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            val bitmap = loadedBitmap
            if (bitmap == null) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 520.dp)
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(84.dp)
                            .clip(RoundedCornerShape(24.dp))
                            .background(Brush.linearGradient(listOf(accentLight, accent))),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CenterFocusWeak,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(42.dp)
                        )
                    }

                    Spacer(modifier = Modifier.height(20.dp))

                    Text(
                        text = "Scan a Zip board",
                        style = MaterialTheme.typography.headlineMedium,
                        textAlign = TextAlign.Center
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    Text(
                        text = "Import a screenshot from LinkedIn Daily Zip or take a photo of a puzzle. Numbers and walls are detected automatically so you can review and solve.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )

                    Spacer(modifier = Modifier.height(28.dp))

                    Button(
                        onClick = { requestPhotoPick() },
                        enabled = !isProcessing,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .testTag("pick_photo_button")
                    ) {
                        Icon(Icons.Rounded.PhotoLibrary, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Choose from photos", style = MaterialTheme.typography.titleMedium)
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    OutlinedButton(
                        onClick = { requestCamera() },
                        enabled = !isProcessing,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("take_photo_button")
                    ) {
                        Icon(Icons.Rounded.CameraAlt, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Take a picture", style = MaterialTheme.typography.titleMedium)
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    TextButton(
                        onClick = onEnterManually,
                        enabled = !isProcessing,
                        modifier = Modifier.testTag("fallback_manual_entry_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.GridOn,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Enter numbers manually")
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 620.dp)
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Drag the four corner handles so the grid lines match the puzzle edges.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        QuadAlignmentCanvas(
                            bitmap = bitmap,
                            quad = quad,
                            boardSize = boardSize,
                            accent = accent,
                            onQuadChange = { quad = it }
                        )
                    }

                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 1.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "Grid size",
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = { if (boardSize > 4) boardSize-- },
                                enabled = boardSize > 4 && !isProcessing,
                                modifier = Modifier.testTag("import_size_minus")
                            ) {
                                Icon(Icons.Rounded.Remove, contentDescription = "Decrease grid size")
                            }
                            Text(
                                text = "${boardSize}×${boardSize}",
                                fontFamily = JetBrainsMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.titleMedium
                            )
                            IconButton(
                                onClick = { if (boardSize < 8) boardSize++ },
                                enabled = boardSize < 8 && !isProcessing,
                                modifier = Modifier.testTag("import_size_plus")
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = "Increase grid size")
                            }
                            OutlinedButton(
                                onClick = {
                                    isProcessing = true
                                    statusText = "Re-detecting grid…"
                                    scope.launch {
                                        val (newQuad, newSize) = withContext(Dispatchers.Default) {
                                            val detected = ZipBoardRecognitionService.detectQuad(bitmap)
                                                ?: ZipQuad.centeredSquare(bitmap.width, bitmap.height)
                                            val estimated = ZipBoardRecognitionService.estimateBoardSize(bitmap, detected)
                                                ?: boardSize
                                            detected to estimated
                                        }
                                        quad = newQuad
                                        boardSize = newSize
                                        isProcessing = false
                                        statusText = null
                                    }
                                },
                                enabled = !isProcessing,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                modifier = Modifier.testTag("import_auto_align_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AutoFixHigh,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Auto")
                            }
                        }
                    }

                    Button(
                        onClick = {
                            isProcessing = true
                            statusText = "Reading numbers and walls…"
                            errorMessage = null
                            val snapQuad = quad
                            val snapSize = boardSize
                            scope.launch {
                                try {
                                    val recognized = ZipBoardRecognitionService.recognize(
                                        bitmap = bitmap,
                                        quad = snapQuad,
                                        boardSize = snapSize
                                    )
                                    isProcessing = false
                                    statusText = null
                                    onBoardRecognized(recognized)
                                } catch (e: Exception) {
                                    isProcessing = false
                                    statusText = null
                                    errorMessage = e.message ?: "Could not recognize the board."
                                }
                            }
                        },
                        enabled = !isProcessing,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .testTag("scan_board_button")
                    ) {
                        Icon(Icons.Rounded.CenterFocusWeak, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Scan Board", style = MaterialTheme.typography.titleMedium)
                    }
                }
            }

            if (isProcessing) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.28f)),
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        tonalElevation = 8.dp
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            CircularProgressIndicator()
                            Text(
                                text = statusText ?: "Processing…",
                                style = MaterialTheme.typography.titleMedium
                            )
                        }
                    }
                }
            }
        }
    }

    if (errorMessage != null) {
        AlertDialog(
            onDismissRequest = { errorMessage = null },
            title = { Text("Import error") },
            text = { Text(errorMessage ?: "") },
            confirmButton = {
                TextButton(onClick = { errorMessage = null }) { Text("OK") }
            }
        )
    }
}

@Composable
private fun QuadAlignmentCanvas(
    bitmap: Bitmap,
    quad: ZipQuad,
    boardSize: Int,
    accent: Color,
    onQuadChange: (ZipQuad) -> Unit
) {
    val density = LocalDensity.current
    val aspect = bitmap.width.toFloat() / maxOf(1, bitmap.height).toFloat()
    val imageBitmap = remember(bitmap) { bitmap.asImageBitmap() }

    BoxWithConstraints(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        val boxW = with(density) { maxWidth.toPx() }
        val boxH = with(density) { maxHeight.toPx() }
        val displayW: Float
        val displayH: Float
        if (boxW / maxOf(1f, boxH) > aspect) {
            displayH = boxH
            displayW = boxH * aspect
        } else {
            displayW = boxW
            displayH = boxW / aspect
        }
        val widthDp = with(density) { displayW.toDp() }
        val heightDp = with(density) { displayH.toDp() }

        Box(
            modifier = Modifier
                .size(widthDp, heightDp)
                .clip(RoundedCornerShape(14.dp))
        ) {
            Image(
                bitmap = imageBitmap,
                contentDescription = "Puzzle screenshot",
                contentScale = ContentScale.FillBounds,
                modifier = Modifier.fillMaxSize()
            )

            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height

                fun toOffset(p: NormalizedPoint) = Offset(p.x * w, p.y * h)

                val tl = toOffset(quad.topLeft)
                val tr = toOffset(quad.topRight)
                val br = toOffset(quad.bottomRight)
                val bl = toOffset(quad.bottomLeft)

                // Dim outside the quad
                val scrimPath = Path().apply {
                    fillType = PathFillType.EvenOdd
                    moveTo(0f, 0f)
                    lineTo(w, 0f)
                    lineTo(w, h)
                    lineTo(0f, h)
                    close()

                    moveTo(tl.x, tl.y)
                    lineTo(tr.x, tr.y)
                    lineTo(br.x, br.y)
                    lineTo(bl.x, bl.y)
                    close()
                }
                drawPath(path = scrimPath, color = Color.Black.copy(alpha = 0.45f))

                // Grid lines warped by homography
                for (i in 1 until boardSize) {
                    val t = i.toFloat() / boardSize.toFloat()
                    val vStart = toOffset(quad.point(t, 0f))
                    val vEnd = toOffset(quad.point(t, 1f))
                    drawLine(
                        color = Color.White.copy(alpha = 0.72f),
                        start = vStart,
                        end = vEnd,
                        strokeWidth = 1.5f * density.density
                    )
                    val hStart = toOffset(quad.point(0f, t))
                    val hEnd = toOffset(quad.point(1f, t))
                    drawLine(
                        color = Color.White.copy(alpha = 0.72f),
                        start = hStart,
                        end = hEnd,
                        strokeWidth = 1.5f * density.density
                    )
                }

                // Quad outline
                val outline = Path().apply {
                    moveTo(tl.x, tl.y)
                    lineTo(tr.x, tr.y)
                    lineTo(br.x, br.y)
                    lineTo(bl.x, bl.y)
                    close()
                }
                drawPath(
                    path = outline,
                    color = accent,
                    style = Stroke(width = 2.8f * density.density)
                )
            }

            CornerHandle(
                point = quad.topLeft,
                containerWidthPx = displayW,
                containerHeightPx = displayH,
                accent = accent,
                description = "Top left corner handle",
                onDrag = { delta ->
                    onQuadChange(
                        quad.copy(
                            topLeft = NormalizedPoint(
                                (quad.topLeft.x + delta.x).coerceIn(0f, 1f),
                                (quad.topLeft.y + delta.y).coerceIn(0f, 1f)
                            )
                        )
                    )
                }
            )
            CornerHandle(
                point = quad.topRight,
                containerWidthPx = displayW,
                containerHeightPx = displayH,
                accent = accent,
                description = "Top right corner handle",
                onDrag = { delta ->
                    onQuadChange(
                        quad.copy(
                            topRight = NormalizedPoint(
                                (quad.topRight.x + delta.x).coerceIn(0f, 1f),
                                (quad.topRight.y + delta.y).coerceIn(0f, 1f)
                            )
                        )
                    )
                }
            )
            CornerHandle(
                point = quad.bottomRight,
                containerWidthPx = displayW,
                containerHeightPx = displayH,
                accent = accent,
                description = "Bottom right corner handle",
                onDrag = { delta ->
                    onQuadChange(
                        quad.copy(
                            bottomRight = NormalizedPoint(
                                (quad.bottomRight.x + delta.x).coerceIn(0f, 1f),
                                (quad.bottomRight.y + delta.y).coerceIn(0f, 1f)
                            )
                        )
                    )
                }
            )
            CornerHandle(
                point = quad.bottomLeft,
                containerWidthPx = displayW,
                containerHeightPx = displayH,
                accent = accent,
                description = "Bottom left corner handle",
                onDrag = { delta ->
                    onQuadChange(
                        quad.copy(
                            bottomLeft = NormalizedPoint(
                                (quad.bottomLeft.x + delta.x).coerceIn(0f, 1f),
                                (quad.bottomLeft.y + delta.y).coerceIn(0f, 1f)
                            )
                        )
                    )
                }
            )
        }
    }
}

@Composable
private fun CornerHandle(
    point: NormalizedPoint,
    containerWidthPx: Float,
    containerHeightPx: Float,
    accent: Color,
    description: String,
    onDrag: (NormalizedPoint) -> Unit
) {
    val density = LocalDensity.current
    val touchSizePx = with(density) { 48.dp.toPx() }
    val xPx = (point.x * containerWidthPx - touchSizePx / 2f).roundToInt()
    val yPx = (point.y * containerHeightPx - touchSizePx / 2f).roundToInt()

    Box(
        modifier = Modifier
            .offset { IntOffset(xPx, yPx) }
            .size(48.dp)
            .pointerInput(containerWidthPx, containerHeightPx) {
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    onDrag(
                        NormalizedPoint(
                            x = dragAmount.x / maxOf(1f, containerWidthPx),
                            y = dragAmount.y / maxOf(1f, containerHeightPx)
                        )
                    )
                }
            }
            .testTag(description.lowercase().replace(' ', '_')),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(22.dp)
                .clip(CircleShape)
                .background(Color.White)
                .border(3.dp, accent, CircleShape)
        )
    }
}

private fun createTempCameraUri(context: Context): Uri {
    val capturesDir = File(context.cacheDir, "captures").apply { mkdirs() }
    val file = File(capturesDir, "zipline_capture_${System.currentTimeMillis()}.jpg")
    return FileProvider.getUriForFile(
        context,
        "${BuildConfig.APPLICATION_ID}.fileprovider",
        file
    )
}
