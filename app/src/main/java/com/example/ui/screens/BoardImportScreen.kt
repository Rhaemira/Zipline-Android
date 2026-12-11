package com.example.ui.screens

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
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
import androidx.compose.runtime.rememberUpdatedState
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
import androidx.compose.ui.graphics.StrokeCap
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
import com.example.ui.components.InAppCameraCapture
import com.example.ui.theme.JetBrainsMonoFontFamily
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private enum class QuadCorner {
    TOP_LEFT,
    TOP_RIGHT,
    BOTTOM_RIGHT,
    BOTTOM_LEFT
}

private enum class QuadEdge {
    TOP,
    RIGHT,
    BOTTOM,
    LEFT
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
    var showInAppCamera by rememberSaveable { mutableStateOf(false) }
    var pendingCameraPath by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingCameraUriString by rememberSaveable { mutableStateOf<String?>(null) }

    fun loadFromUri(uri: Uri) {
        isProcessing = true
        statusText = "Detecting board…"
        errorMessage = null
        scope.launch {
            try {
                val prepared = ZipBoardRecognitionService.prepare(context, uri)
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

    val systemCameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val uriString = pendingCameraUriString
        val capturedFile = pendingCameraPath?.let { File(it) }
        val fileHasContent = capturedFile != null && capturedFile.exists() && capturedFile.length() > 1024L
        if ((result.resultCode == Activity.RESULT_OK || fileHasContent) && !uriString.isNullOrBlank()) {
            loadFromUri(uriString.toUri())
        } else if (capturedFile != null && capturedFile.exists() && capturedFile.length() == 0L) {
            capturedFile.delete()
        }
    }

    fun launchSystemCameraFallback() {
        try {
            val (captureFile, photoUri) = createTempCameraTarget(context)
            pendingCameraPath = captureFile.absolutePath
            pendingCameraUriString = photoUri.toString()

            val intent = Intent(MediaStore.ACTION_IMAGE_CAPTURE).apply {
                putExtra(MediaStore.EXTRA_OUTPUT, photoUri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            }
            val matches = context.packageManager.queryIntentActivities(
                intent,
                PackageManager.MATCH_DEFAULT_ONLY
            )
            if (matches.isEmpty()) {
                errorMessage = "No system camera app is available on this device."
                return
            }
            for (resolveInfo in matches) {
                val pkg = resolveInfo.activityInfo?.packageName ?: continue
                context.grantUriPermission(
                    pkg,
                    photoUri,
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            showInAppCamera = false
            systemCameraLauncher.launch(intent)
        } catch (e: Exception) {
            showInAppCamera = false
            errorMessage = e.message ?: "Camera is unavailable on this device."
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            showInAppCamera = true
        } else {
            launchSystemCameraFallback()
        }
    }

    fun requestPhotoPick() {
        try {
            photoPickerLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
            )
        } catch (_: ActivityNotFoundException) {
            errorMessage = "No photo picker is available on this device."
        }
    }

    fun requestCamera() {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            showInAppCamera = true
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
                                            ZipBoardRecognitionService.autoAlign(bitmap)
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

    AnimatedVisibility(
        visible = showInAppCamera,
        enter = fadeIn(),
        exit = fadeOut()
    ) {
        InAppCameraCapture(
            accent = accent,
            onPhotoCaptured = { uri ->
                showInAppCamera = false
                loadFromUri(uri)
            },
            onFallbackSystemCamera = {
                launchSystemCameraFallback()
            },
            onClose = {
                showInAppCamera = false
            }
        )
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
internal fun QuadAlignmentCanvas(
    bitmap: Bitmap,
    quad: ZipQuad,
    boardSize: Int,
    accent: Color,
    onQuadChange: (ZipQuad) -> Unit
) {
    val density = LocalDensity.current
    val aspect = bitmap.width.toFloat() / maxOf(1, bitmap.height).toFloat()
    val imageBitmap = remember(bitmap) { bitmap.asImageBitmap() }
    val latestQuad by rememberUpdatedState(quad)
    val latestOnQuadChange by rememberUpdatedState(onQuadChange)
    var activeCorner by remember { mutableStateOf<QuadCorner?>(null) }
    var activeEdge by remember { mutableStateOf<QuadEdge?>(null) }
    val scrimPath = remember { Path() }
    val outlinePath = remember { Path() }

    BoxWithConstraints(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        val handlePadDp = 24.dp
        val handlePadPx = with(density) { handlePadDp.toPx() }
        val availW = max(1f, with(density) { maxWidth.toPx() } - handlePadPx * 2f)
        val availH = max(1f, with(density) { maxHeight.toPx() } - handlePadPx * 2f)

        val displayW: Float
        val displayH: Float
        if (availW / max(1f, availH) > aspect) {
            displayH = availH
            displayW = availH * aspect
        } else {
            displayW = availW
            displayH = availW / aspect
        }
        val widthDp = with(density) { displayW.toDp() }
        val heightDp = with(density) { displayH.toDp() }
        val outerWidthDp = widthDp + handlePadDp * 2
        val outerHeightDp = heightDp + handlePadDp * 2
        val cornerHitRadiusPx = with(density) { 46.dp.toPx() }
        val edgeHitRadiusPx = with(density) { 28.dp.toPx() }

        Box(
            modifier = Modifier
                .size(outerWidthDp, outerHeightDp)
                .pointerInput(displayW, displayH, handlePadPx) {
                    val safeW = max(1f, displayW)
                    val safeH = max(1f, displayH)
                    val minGap = 0.08f

                    fun toPx(p: NormalizedPoint) = Offset(p.x * safeW, p.y * safeH)

                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val downImg = Offset(
                            down.position.x - handlePadPx,
                            down.position.y - handlePadPx
                        )
                        val startQuad = latestQuad
                        val corners = listOf(
                            QuadCorner.TOP_LEFT to toPx(startQuad.topLeft),
                            QuadCorner.TOP_RIGHT to toPx(startQuad.topRight),
                            QuadCorner.BOTTOM_RIGHT to toPx(startQuad.bottomRight),
                            QuadCorner.BOTTOM_LEFT to toPx(startQuad.bottomLeft)
                        )
                        val closestCorner = corners.minBy { (_, pt) ->
                            hypot(downImg.x - pt.x, downImg.y - pt.y)
                        }
                        val cornerDist = hypot(
                            downImg.x - closestCorner.second.x,
                            downImg.y - closestCorner.second.y
                        )

                        var selectedCorner: QuadCorner? = null
                        var selectedEdge: QuadEdge? = null
                        if (cornerDist <= cornerHitRadiusPx) {
                            selectedCorner = closestCorner.first
                        } else {
                            val tl = toPx(startQuad.topLeft)
                            val tr = toPx(startQuad.topRight)
                            val br = toPx(startQuad.bottomRight)
                            val bl = toPx(startQuad.bottomLeft)
                            val edges = listOf(
                                QuadEdge.TOP to distanceToSegment(downImg, tl, tr),
                                QuadEdge.RIGHT to distanceToSegment(downImg, tr, br),
                                QuadEdge.BOTTOM to distanceToSegment(downImg, bl, br),
                                QuadEdge.LEFT to distanceToSegment(downImg, tl, bl)
                            )
                            val closestEdge = edges.minBy { it.second }
                            if (closestEdge.second <= edgeHitRadiusPx) {
                                selectedEdge = closestEdge.first
                            }
                        }

                        if (selectedCorner == null && selectedEdge == null) {
                            return@awaitEachGesture
                        }

                        activeCorner = selectedCorner
                        activeEdge = selectedEdge
                        down.consume()

                        try {
                            drag(down.id) { change ->
                                change.consume()
                                val curImg = Offset(
                                    change.position.x - handlePadPx,
                                    change.position.y - handlePadPx
                                )
                                val dxNorm = (curImg.x - downImg.x) / safeW
                                val dyNorm = (curImg.y - downImg.y) / safeH

                                val updated = when (selectedCorner) {
                                    QuadCorner.TOP_LEFT -> {
                                        val maxX = min(startQuad.topRight.x, startQuad.bottomRight.x) - minGap
                                        val maxY = min(startQuad.bottomLeft.y, startQuad.bottomRight.y) - minGap
                                        startQuad.copy(
                                            topLeft = NormalizedPoint(
                                                (startQuad.topLeft.x + dxNorm).coerceIn(0f, max(0f, maxX)),
                                                (startQuad.topLeft.y + dyNorm).coerceIn(0f, max(0f, maxY))
                                            )
                                        )
                                    }
                                    QuadCorner.TOP_RIGHT -> {
                                        val minX = max(startQuad.topLeft.x, startQuad.bottomLeft.x) + minGap
                                        val maxY = min(startQuad.bottomRight.y, startQuad.bottomLeft.y) - minGap
                                        startQuad.copy(
                                            topRight = NormalizedPoint(
                                                (startQuad.topRight.x + dxNorm).coerceIn(min(1f, minX), 1f),
                                                (startQuad.topRight.y + dyNorm).coerceIn(0f, max(0f, maxY))
                                            )
                                        )
                                    }
                                    QuadCorner.BOTTOM_RIGHT -> {
                                        val minX = max(startQuad.bottomLeft.x, startQuad.topLeft.x) + minGap
                                        val minY = max(startQuad.topRight.y, startQuad.topLeft.y) + minGap
                                        startQuad.copy(
                                            bottomRight = NormalizedPoint(
                                                (startQuad.bottomRight.x + dxNorm).coerceIn(min(1f, minX), 1f),
                                                (startQuad.bottomRight.y + dyNorm).coerceIn(min(1f, minY), 1f)
                                            )
                                        )
                                    }
                                    QuadCorner.BOTTOM_LEFT -> {
                                        val maxX = min(startQuad.bottomRight.x, startQuad.topRight.x) - minGap
                                        val minY = max(startQuad.topLeft.y, startQuad.topRight.y) + minGap
                                        startQuad.copy(
                                            bottomLeft = NormalizedPoint(
                                                (startQuad.bottomLeft.x + dxNorm).coerceIn(0f, max(0f, maxX)),
                                                (startQuad.bottomLeft.y + dyNorm).coerceIn(min(1f, minY), 1f)
                                            )
                                        )
                                    }
                                    null -> when (selectedEdge) {
                                        QuadEdge.TOP -> {
                                            val maxDy = min(
                                                startQuad.bottomLeft.y - startQuad.topLeft.y,
                                                startQuad.bottomRight.y - startQuad.topRight.y
                                            ) - minGap
                                            val minDy = -min(startQuad.topLeft.y, startQuad.topRight.y)
                                            val dy = dyNorm.coerceIn(minDy, max(minDy, maxDy))
                                            startQuad.copy(
                                                topLeft = startQuad.topLeft.copy(y = startQuad.topLeft.y + dy),
                                                topRight = startQuad.topRight.copy(y = startQuad.topRight.y + dy)
                                            )
                                        }
                                        QuadEdge.BOTTOM -> {
                                            val minDy = -(min(
                                                startQuad.bottomLeft.y - startQuad.topLeft.y,
                                                startQuad.bottomRight.y - startQuad.topRight.y
                                            ) - minGap)
                                            val maxDy = 1f - max(startQuad.bottomLeft.y, startQuad.bottomRight.y)
                                            val dy = dyNorm.coerceIn(min(minDy, maxDy), maxDy)
                                            startQuad.copy(
                                                bottomLeft = startQuad.bottomLeft.copy(y = startQuad.bottomLeft.y + dy),
                                                bottomRight = startQuad.bottomRight.copy(y = startQuad.bottomRight.y + dy)
                                            )
                                        }
                                        QuadEdge.LEFT -> {
                                            val maxDx = min(
                                                startQuad.topRight.x - startQuad.topLeft.x,
                                                startQuad.bottomRight.x - startQuad.bottomLeft.x
                                            ) - minGap
                                            val minDx = -min(startQuad.topLeft.x, startQuad.bottomLeft.x)
                                            val dx = dxNorm.coerceIn(minDx, max(minDx, maxDx))
                                            startQuad.copy(
                                                topLeft = startQuad.topLeft.copy(x = startQuad.topLeft.x + dx),
                                                bottomLeft = startQuad.bottomLeft.copy(x = startQuad.bottomLeft.x + dx)
                                            )
                                        }
                                        QuadEdge.RIGHT -> {
                                            val minDx = -(min(
                                                startQuad.topRight.x - startQuad.topLeft.x,
                                                startQuad.bottomRight.x - startQuad.bottomLeft.x
                                            ) - minGap)
                                            val maxDx = 1f - max(startQuad.topRight.x, startQuad.bottomRight.x)
                                            val dx = dxNorm.coerceIn(min(minDx, maxDx), maxDx)
                                            startQuad.copy(
                                                topRight = startQuad.topRight.copy(x = startQuad.topRight.x + dx),
                                                bottomRight = startQuad.bottomRight.copy(x = startQuad.bottomRight.x + dx)
                                            )
                                        }
                                        null -> startQuad
                                    }
                                }
                                latestOnQuadChange(updated)
                            }
                        } finally {
                            activeCorner = null
                            activeEdge = null
                        }
                    }
                }
        ) {
            Box(
                modifier = Modifier
                    .padding(handlePadDp)
                    .size(widthDp, heightDp)
                    .clip(RoundedCornerShape(12.dp))
            ) {
                Image(
                    bitmap = imageBitmap,
                    contentDescription = "Puzzle screenshot",
                    contentScale = ContentScale.FillBounds,
                    modifier = Modifier.fillMaxSize()
                )
            }

            Canvas(
                modifier = Modifier
                    .padding(handlePadDp)
                    .size(widthDp, heightDp)
            ) {
                val w = size.width
                val h = size.height

                fun toOffset(p: NormalizedPoint) = Offset(p.x * w, p.y * h)

                val tl = toOffset(quad.topLeft)
                val tr = toOffset(quad.topRight)
                val br = toOffset(quad.bottomRight)
                val bl = toOffset(quad.bottomLeft)

                // Dim outside the quad
                scrimPath.rewind()
                scrimPath.fillType = PathFillType.EvenOdd
                scrimPath.moveTo(0f, 0f)
                scrimPath.lineTo(w, 0f)
                scrimPath.lineTo(w, h)
                scrimPath.lineTo(0f, h)
                scrimPath.close()
                scrimPath.moveTo(tl.x, tl.y)
                scrimPath.lineTo(tr.x, tr.y)
                scrimPath.lineTo(br.x, br.y)
                scrimPath.lineTo(bl.x, bl.y)
                scrimPath.close()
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
                outlinePath.rewind()
                outlinePath.moveTo(tl.x, tl.y)
                outlinePath.lineTo(tr.x, tr.y)
                outlinePath.lineTo(br.x, br.y)
                outlinePath.lineTo(bl.x, bl.y)
                outlinePath.close()
                drawPath(
                    path = outlinePath,
                    color = accent,
                    style = Stroke(width = 2.8f * density.density)
                )

                // Subtle midpoint pill bars so users see edges can also be dragged
                val pillHalf = 10f * density.density
                val pillStroke = 4.2f * density.density
                fun drawEdgeGrab(a: Offset, b: Offset, edge: QuadEdge) {
                    val mid = Offset((a.x + b.x) * 0.5f, (a.y + b.y) * 0.5f)
                    val dx = b.x - a.x
                    val dy = b.y - a.y
                    val len = max(1f, hypot(dx, dy))
                    val ux = (dx / len) * pillHalf
                    val uy = (dy / len) * pillHalf
                    drawLine(
                        color = if (activeEdge == edge) Color.White else Color.White.copy(alpha = 0.85f),
                        start = Offset(mid.x - ux, mid.y - uy),
                        end = Offset(mid.x + ux, mid.y + uy),
                        strokeWidth = if (activeEdge == edge) pillStroke * 1.3f else pillStroke,
                        cap = StrokeCap.Round
                    )
                }
                drawEdgeGrab(tl, tr, QuadEdge.TOP)
                drawEdgeGrab(tr, br, QuadEdge.RIGHT)
                drawEdgeGrab(bl, br, QuadEdge.BOTTOM)
                drawEdgeGrab(tl, bl, QuadEdge.LEFT)
            }

            CornerHandle(
                point = quad.topLeft,
                originOffsetPx = handlePadPx,
                containerWidthPx = displayW,
                containerHeightPx = displayH,
                accent = accent,
                isActive = activeCorner == QuadCorner.TOP_LEFT,
                description = "Top left corner handle"
            )
            CornerHandle(
                point = quad.topRight,
                originOffsetPx = handlePadPx,
                containerWidthPx = displayW,
                containerHeightPx = displayH,
                accent = accent,
                isActive = activeCorner == QuadCorner.TOP_RIGHT,
                description = "Top right corner handle"
            )
            CornerHandle(
                point = quad.bottomRight,
                originOffsetPx = handlePadPx,
                containerWidthPx = displayW,
                containerHeightPx = displayH,
                accent = accent,
                isActive = activeCorner == QuadCorner.BOTTOM_RIGHT,
                description = "Bottom right corner handle"
            )
            CornerHandle(
                point = quad.bottomLeft,
                originOffsetPx = handlePadPx,
                containerWidthPx = displayW,
                containerHeightPx = displayH,
                accent = accent,
                isActive = activeCorner == QuadCorner.BOTTOM_LEFT,
                description = "Bottom left corner handle"
            )
        }
    }
}

private fun distanceToSegment(p: Offset, a: Offset, b: Offset): Float {
    val abx = b.x - a.x
    val aby = b.y - a.y
    val lenSq = abx * abx + aby * aby
    if (lenSq <= 1e-4f) return hypot(p.x - a.x, p.y - a.y)
    val t = (((p.x - a.x) * abx + (p.y - a.y) * aby) / lenSq).coerceIn(0f, 1f)
    val projX = a.x + t * abx
    val projY = a.y + t * aby
    return hypot(p.x - projX, p.y - projY)
}

@Composable
private fun CornerHandle(
    point: NormalizedPoint,
    originOffsetPx: Float,
    containerWidthPx: Float,
    containerHeightPx: Float,
    accent: Color,
    isActive: Boolean,
    description: String
) {
    val density = LocalDensity.current
    val touchSizePx = with(density) { 48.dp.toPx() }
    val xPx = (originOffsetPx + point.x * containerWidthPx - touchSizePx / 2f).roundToInt()
    val yPx = (originOffsetPx + point.y * containerHeightPx - touchSizePx / 2f).roundToInt()
    val dotSize = if (isActive) 26.dp else 22.dp

    Box(
        modifier = Modifier
            .offset { IntOffset(xPx, yPx) }
            .size(48.dp)
            .testTag(description.lowercase().replace(' ', '_')),
        contentAlignment = Alignment.Center
    ) {
        if (isActive) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(accent.copy(alpha = 0.25f))
            )
        }
        Box(
            modifier = Modifier
                .size(dotSize)
                .clip(CircleShape)
                .background(Color.White)
                .border(3.dp, accent, CircleShape)
        )
    }
}

private fun createTempCameraTarget(context: Context): Pair<File, Uri> {
    val capturesDir = File(context.cacheDir, "captures").apply { mkdirs() }
    val file = File(capturesDir, "zipline_capture_${System.currentTimeMillis()}.jpg")
    val uri = FileProvider.getUriForFile(
        context,
        "${BuildConfig.APPLICATION_ID}.fileprovider",
        file
    )
    return file to uri
}
