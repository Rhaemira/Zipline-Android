package com.example.ui.components

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.RectF
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.media.ImageReader
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.Size
import android.view.Surface
import android.view.TextureView
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.BuildConfig
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

@Composable
fun InAppCameraCapture(
    accent: Color,
    onPhotoCaptured: (Uri) -> Unit,
    onFallbackSystemCamera: () -> Unit,
    onClose: () -> Unit
) {
    BackHandler(onBack = onClose)

    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    var isCameraReady by remember { mutableStateOf(false) }
    var isCapturing by remember { mutableStateOf(false) }
    var torchEnabled by remember { mutableStateOf(false) }
    var hasFlash by remember { mutableStateOf(false) }
    var cameraError by remember { mutableStateOf<String?>(null) }

    val cameraController = remember { Camera2Holder(context.applicationContext, mainHandler) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    cameraError = null
                    cameraController.resumeIfSurfaceReady(
                        onReady = { flashAvailable ->
                            hasFlash = flashAvailable
                            isCameraReady = true
                        },
                        onError = { msg ->
                            isCameraReady = false
                            cameraError = msg
                        }
                    )
                }
                Lifecycle.Event.ON_PAUSE -> {
                    isCameraReady = false
                    torchEnabled = false
                    cameraController.closeCamera()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            cameraController.release()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF090910))
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                TextureView(ctx).apply {
                    surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                        override fun onSurfaceTextureAvailable(
                            surface: SurfaceTexture,
                            width: Int,
                            height: Int
                        ) {
                            cameraController.attachTextureView(
                                view = this@apply,
                                width = width,
                                height = height,
                                onReady = { flashAvailable ->
                                    hasFlash = flashAvailable
                                    isCameraReady = true
                                },
                                onError = { msg ->
                                    isCameraReady = false
                                    cameraError = msg
                                }
                            )
                        }

                        override fun onSurfaceTextureSizeChanged(
                            surface: SurfaceTexture,
                            width: Int,
                            height: Int
                        ) {
                            cameraController.configureTransform(width, height)
                        }

                        override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
                            isCameraReady = false
                            cameraController.closeCamera()
                            return true
                        }

                        override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit
                    }
                }
            }
        )

        // Minimal framing brackets to help align a puzzle board cleanly
        Canvas(modifier = Modifier.fillMaxSize()) {
            val boxSide = min(size.width, size.height) * 0.74f
            val left = (size.width - boxSide) / 2f
            val top = (size.height - boxSide) / 2f
            val right = left + boxSide
            val bottom = top + boxSide
            val arm = boxSide * 0.11f
            val stroke = 3.dp.toPx()

            // Subtle dark vignette around framing square
            val scrim = Color.Black.copy(alpha = 0.28f)
            drawRect(scrim, topLeft = Offset.Zero, size = androidx.compose.ui.geometry.Size(size.width, top))
            drawRect(scrim, topLeft = Offset(0f, bottom), size = androidx.compose.ui.geometry.Size(size.width, size.height - bottom))
            drawRect(scrim, topLeft = Offset(0f, top), size = androidx.compose.ui.geometry.Size(left, boxSide))
            drawRect(scrim, topLeft = Offset(right, top), size = androidx.compose.ui.geometry.Size(size.width - right, boxSide))

            // Top-left bracket
            drawLine(accent, Offset(left, top), Offset(left + arm, top), stroke, StrokeCap.Round)
            drawLine(accent, Offset(left, top), Offset(left, top + arm), stroke, StrokeCap.Round)
            // Top-right bracket
            drawLine(accent, Offset(right, top), Offset(right - arm, top), stroke, StrokeCap.Round)
            drawLine(accent, Offset(right, top), Offset(right, top + arm), stroke, StrokeCap.Round)
            // Bottom-left bracket
            drawLine(accent, Offset(left, bottom), Offset(left + arm, bottom), stroke, StrokeCap.Round)
            drawLine(accent, Offset(left, bottom), Offset(left, bottom - arm), stroke, StrokeCap.Round)
            // Bottom-right bracket
            drawLine(accent, Offset(right, bottom), Offset(right - arm, bottom), stroke, StrokeCap.Round)
            drawLine(accent, Offset(right, bottom), Offset(right, bottom - arm), stroke, StrokeCap.Round)
        }

        // Top controls
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Surface(
                shape = CircleShape,
                color = Color.Black.copy(alpha = 0.45f)
            ) {
                IconButton(
                    onClick = onClose,
                    enabled = !isCapturing,
                    modifier = Modifier.testTag("camera_close_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close camera",
                        tint = Color.White
                    )
                }
            }

            Text(
                text = "Frame the Zip board",
                style = MaterialTheme.typography.titleMedium,
                color = Color.White
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (hasFlash) {
                    Surface(
                        shape = CircleShape,
                        color = if (torchEnabled) accent else Color.Black.copy(alpha = 0.45f)
                    ) {
                        IconButton(
                            onClick = {
                                val next = !torchEnabled
                                torchEnabled = next
                                cameraController.setTorch(next)
                            },
                            enabled = isCameraReady && !isCapturing,
                            modifier = Modifier.testTag("camera_flash_button")
                        ) {
                            Icon(
                                imageVector = if (torchEnabled) Icons.Rounded.FlashOn else Icons.Rounded.FlashOff,
                                contentDescription = if (torchEnabled) "Turn flash off" else "Turn flash on",
                                tint = Color.White
                            )
                        }
                    }
                }
                Surface(
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.45f)
                ) {
                    IconButton(
                        onClick = onFallbackSystemCamera,
                        enabled = !isCapturing,
                        modifier = Modifier.testTag("camera_system_fallback_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                            contentDescription = "Open system camera",
                            tint = Color.White
                        )
                    }
                }
            }
        }

        if (!isCameraReady && cameraError == null) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(color = accent)
            }
        }

        if (cameraError != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = Color(0xFF171724),
                    contentColor = Color.White
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CameraAlt,
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(36.dp)
                        )
                        Text(
                            text = "Camera preview unavailable",
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White
                        )
                        Text(
                            text = cameraError ?: "Could not start in-app camera.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color(0xFFA9A9C2),
                            textAlign = TextAlign.Center
                        )
                        Button(
                            onClick = onFallbackSystemCamera,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Open System Camera")
                        }
                        TextButton(onClick = onClose) {
                            Text("Back", color = Color(0xFFA9A9C2))
                        }
                    }
                }
            }
        }

        // Bottom shutter dock
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(bottom = 28.dp),
            contentAlignment = Alignment.Center
        ) {
            val interactionSource = remember { MutableInteractionSource() }
            val pressed by interactionSource.collectIsPressedAsState()
            val scale by animateFloatAsState(
                targetValue = if (pressed) 0.90f else 1f,
                animationSpec = spring(stiffness = 600f),
                label = "shutterScale"
            )

            Box(
                modifier = Modifier
                    .size(78.dp)
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                    }
                    .clip(CircleShape)
                    .border(4.dp, Color.White, CircleShape)
                    .padding(6.dp)
                    .clip(CircleShape)
                    .background(if (isCapturing || !isCameraReady) Color.White.copy(alpha = 0.45f) else Color.White)
                    .clickable(
                        enabled = isCameraReady && !isCapturing,
                        interactionSource = interactionSource,
                        indication = null
                    ) {
                        isCapturing = true
                        cameraController.takePicture(
                            onSuccess = { uri ->
                                isCapturing = false
                                onPhotoCaptured(uri)
                            },
                            onFailure = { msg ->
                                isCapturing = false
                                cameraError = msg
                            }
                        )
                    }
                    .testTag("camera_shutter_button"),
                contentAlignment = Alignment.Center
            ) {
                if (isCapturing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(28.dp),
                        strokeWidth = 3.dp,
                        color = accent
                    )
                }
            }
        }
    }
}

private class Camera2Holder(
    private val appContext: Context,
    private val mainHandler: Handler
) {
    private var thread: HandlerThread? = null
    private var bgHandler: Handler? = null

    private var textureView: TextureView? = null
    private var viewWidth: Int = 0
    private var viewHeight: Int = 0

    private var cameraId: String? = null
    private var sensorOrientation: Int = 90
    private var hasFlashUnit: Boolean = false
    private var previewSize: Size = Size(1280, 720)
    private var captureSize: Size = Size(1920, 1080)

    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var imageReader: ImageReader? = null
    private var previewSurface: Surface? = null
    private var previewBuilder: CaptureRequest.Builder? = null
    private var torchOn: Boolean = false

    private fun ensureThread(): Handler {
        val current = bgHandler
        if (current != null && thread?.isAlive == true) return current
        val t = HandlerThread("ZiplineCamera").apply { start() }
        val h = Handler(t.looper)
        thread = t
        bgHandler = h
        return h
    }

    fun attachTextureView(
        view: TextureView,
        width: Int,
        height: Int,
        onReady: (Boolean) -> Unit,
        onError: (String) -> Unit
    ) {
        textureView = view
        viewWidth = width
        viewHeight = height
        openCamera(onReady, onError)
    }

    fun resumeIfSurfaceReady(
        onReady: (Boolean) -> Unit,
        onError: (String) -> Unit
    ) {
        val tv = textureView ?: return
        if (tv.isAvailable && cameraDevice == null) {
            viewWidth = tv.width
            viewHeight = tv.height
            openCamera(onReady, onError)
        }
    }

    @SuppressLint("MissingPermission")
    private fun openCamera(
        onReady: (Boolean) -> Unit,
        onError: (String) -> Unit
    ) {
        val tv = textureView ?: return
        if (!tv.isAvailable || viewWidth <= 0 || viewHeight <= 0) return
        if (cameraDevice != null) return

        val handler = ensureThread()
        val manager = appContext.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
        if (manager == null) {
            mainHandler.post { onError("Camera service unavailable.") }
            return
        }

        try {
            val selectedId = selectCameraId(manager)
            if (selectedId == null) {
                mainHandler.post { onError("No camera found on this device.") }
                return
            }
            cameraId = selectedId
            val chars = manager.getCameraCharacteristics(selectedId)
            sensorOrientation = chars.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
            hasFlashUnit = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true

            val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            val jpegSizes = map?.getOutputSizes(ImageFormat.JPEG).orEmpty()
            val previewChoices = map?.getOutputSizes(SurfaceTexture::class.java).orEmpty()

            captureSize = chooseBestCaptureSize(jpegSizes)
            previewSize = chooseBestPreviewSize(previewChoices, viewWidth, viewHeight, sensorOrientation)

            mainHandler.post { configureTransform(viewWidth, viewHeight) }

            manager.openCamera(selectedId, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    cameraDevice = camera
                    createPreviewSession(camera, onReady, onError)
                }

                override fun onDisconnected(camera: CameraDevice) {
                    camera.close()
                    if (cameraDevice === camera) cameraDevice = null
                }

                override fun onError(camera: CameraDevice, error: Int) {
                    camera.close()
                    if (cameraDevice === camera) cameraDevice = null
                    mainHandler.post { onError("Camera error ($error). You can use System Camera instead.") }
                }
            }, handler)
        } catch (e: CameraAccessException) {
            mainHandler.post { onError(e.message ?: "Unable to access camera.") }
        } catch (e: SecurityException) {
            mainHandler.post { onError("Camera permission not granted.") }
        } catch (e: Exception) {
            mainHandler.post { onError(e.message ?: "Unable to start camera.") }
        }
    }

    private fun createPreviewSession(
        camera: CameraDevice,
        onReady: (Boolean) -> Unit,
        onError: (String) -> Unit
    ) {
        val tv = textureView ?: return
        val st = tv.surfaceTexture ?: return
        val handler = bgHandler ?: return

        try {
            st.setDefaultBufferSize(previewSize.width, previewSize.height)
            previewSurface?.release()
            val pSurface = Surface(st)
            previewSurface = pSurface

            imageReader?.close()
            val reader = ImageReader.newInstance(
                captureSize.width,
                captureSize.height,
                ImageFormat.JPEG,
                2
            )
            imageReader = reader

            @Suppress("DEPRECATION")
            camera.createCaptureSession(
                listOf(pSurface, reader.surface),
                object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(session: CameraCaptureSession) {
                        if (cameraDevice == null) return
                        captureSession = session
                        try {
                            val builder = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                                addTarget(pSurface)
                                set(
                                    CaptureRequest.CONTROL_AF_MODE,
                                    CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE
                                )
                                set(
                                    CaptureRequest.CONTROL_AE_MODE,
                                    CaptureRequest.CONTROL_AE_MODE_ON
                                )
                                if (torchOn && hasFlashUnit) {
                                    set(CaptureRequest.FLASH_MODE, CaptureRequest.FLASH_MODE_TORCH)
                                }
                            }
                            previewBuilder = builder
                            session.setRepeatingRequest(builder.build(), null, handler)
                            mainHandler.post { onReady(hasFlashUnit) }
                        } catch (e: Exception) {
                            mainHandler.post { onError(e.message ?: "Preview failed.") }
                        }
                    }

                    override fun onConfigureFailed(session: CameraCaptureSession) {
                        mainHandler.post { onError("Could not configure camera preview.") }
                    }
                },
                handler
            )
        } catch (e: Exception) {
            mainHandler.post { onError(e.message ?: "Could not start preview.") }
        }
    }

    fun setTorch(enabled: Boolean) {
        torchOn = enabled
        val session = captureSession ?: return
        val builder = previewBuilder ?: return
        val handler = bgHandler ?: return
        try {
            builder.set(
                CaptureRequest.FLASH_MODE,
                if (enabled && hasFlashUnit) CaptureRequest.FLASH_MODE_TORCH else CaptureRequest.FLASH_MODE_OFF
            )
            session.setRepeatingRequest(builder.build(), null, handler)
        } catch (_: Exception) {
        }
    }

    fun takePicture(
        onSuccess: (Uri) -> Unit,
        onFailure: (String) -> Unit
    ) {
        val camera = cameraDevice
        val session = captureSession
        val reader = imageReader
        val handler = bgHandler
        if (camera == null || session == null || reader == null || handler == null) {
            onFailure("Camera is not ready yet.")
            return
        }

        reader.setOnImageAvailableListener({ r ->
            val image = r.acquireLatestImage() ?: return@setOnImageAvailableListener
            try {
                val buffer = image.planes[0].buffer
                val bytes = ByteArray(buffer.remaining())
                buffer.get(bytes)

                val capturesDir = File(appContext.cacheDir, "captures").apply { mkdirs() }
                val outFile = File(capturesDir, "zipline_capture_${System.currentTimeMillis()}.jpg")
                FileOutputStream(outFile).use { it.write(bytes) }
                val uri = FileProvider.getUriForFile(
                    appContext,
                    "${BuildConfig.APPLICATION_ID}.fileprovider",
                    outFile
                )
                mainHandler.post { onSuccess(uri) }
            } catch (e: Exception) {
                mainHandler.post { onFailure(e.message ?: "Failed to save capture.") }
            } finally {
                image.close()
            }
        }, handler)

        try {
            val captureBuilder = camera.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                addTarget(reader.surface)
                set(
                    CaptureRequest.CONTROL_AF_MODE,
                    CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE
                )
                set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                set(CaptureRequest.JPEG_QUALITY, 94.toByte())
                set(CaptureRequest.JPEG_ORIENTATION, computeJpegOrientation())
                if (torchOn && hasFlashUnit) {
                    set(CaptureRequest.FLASH_MODE, CaptureRequest.FLASH_MODE_TORCH)
                }
            }
            session.capture(captureBuilder.build(), null, handler)
        } catch (e: Exception) {
            mainHandler.post { onFailure(e.message ?: "Failed to capture photo.") }
        }
    }

    @Suppress("DEPRECATION")
    private fun computeJpegOrientation(): Int {
        val wm = appContext.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        val displayRot = wm?.defaultDisplay?.rotation ?: Surface.ROTATION_0
        val deviceAngle = when (displayRot) {
            Surface.ROTATION_0 -> 0
            Surface.ROTATION_90 -> 90
            Surface.ROTATION_180 -> 180
            Surface.ROTATION_270 -> 270
            else -> 0
        }
        return (sensorOrientation - deviceAngle + 360) % 360
    }

    @Suppress("DEPRECATION")
    fun configureTransform(vw: Int, vh: Int) {
        val tv = textureView ?: return
        if (vw <= 0 || vh <= 0) return
        val wm = appContext.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        val rotation = wm?.defaultDisplay?.rotation ?: Surface.ROTATION_0
        val matrix = Matrix()
        val viewRect = RectF(0f, 0f, vw.toFloat(), vh.toFloat())
        val bufferRect = RectF(0f, 0f, previewSize.height.toFloat(), previewSize.width.toFloat())
        val centerX = viewRect.centerX()
        val centerY = viewRect.centerY()

        if (rotation == Surface.ROTATION_90 || rotation == Surface.ROTATION_270) {
            bufferRect.offset(centerX - bufferRect.centerX(), centerY - bufferRect.centerY())
            matrix.setRectToRect(viewRect, bufferRect, Matrix.ScaleToFit.FILL)
            val scale = max(
                vh.toFloat() / previewSize.height.toFloat(),
                vw.toFloat() / previewSize.width.toFloat()
            )
            matrix.postScale(scale, scale, centerX, centerY)
            matrix.postRotate((90 * (rotation - 2)).toFloat(), centerX, centerY)
        } else {
            val previewVisualW: Float
            val previewVisualH: Float
            if (sensorOrientation == 90 || sensorOrientation == 270) {
                previewVisualW = previewSize.height.toFloat()
                previewVisualH = previewSize.width.toFloat()
            } else {
                previewVisualW = previewSize.width.toFloat()
                previewVisualH = previewSize.height.toFloat()
            }
            val scale = max(vw / previewVisualW, vh / previewVisualH)
            matrix.setScale(
                (previewVisualW * scale) / vw.toFloat(),
                (previewVisualH * scale) / vh.toFloat(),
                centerX,
                centerY
            )
            if (rotation == Surface.ROTATION_180) {
                matrix.postRotate(180f, centerX, centerY)
            }
        }
        tv.setTransform(matrix)
    }

    fun closeCamera() {
        try {
            captureSession?.close()
        } catch (_: Exception) {
        }
        captureSession = null
        try {
            cameraDevice?.close()
        } catch (_: Exception) {
        }
        cameraDevice = null
        try {
            imageReader?.close()
        } catch (_: Exception) {
        }
        imageReader = null
        try {
            previewSurface?.release()
        } catch (_: Exception) {
        }
        previewSurface = null
        previewBuilder = null
        torchOn = false
    }

    fun release() {
        closeCamera()
        textureView = null
        thread?.quitSafely()
        thread = null
        bgHandler = null
    }

    private fun selectCameraId(manager: CameraManager): String? {
        val ids = manager.cameraIdList
        for (id in ids) {
            val chars = manager.getCameraCharacteristics(id)
            if (chars.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK) {
                return id
            }
        }
        return ids.firstOrNull()
    }

    private fun chooseBestCaptureSize(sizes: Array<out Size>): Size {
        val filtered = sizes.filter { max(it.width, it.height) <= 2400 && min(it.width, it.height) >= 720 }
        return (if (filtered.isNotEmpty()) filtered else sizes.toList())
            .maxByOrNull { it.width * it.height }
            ?: Size(1920, 1080)
    }

    private fun chooseBestPreviewSize(
        sizes: Array<out Size>,
        viewW: Int,
        viewH: Int,
        sensorOrient: Int
    ): Size {
        if (sizes.isEmpty()) return Size(1280, 720)
        val swapped = sensorOrient == 90 || sensorOrient == 270
        val targetW = if (swapped) viewH else viewW
        val targetH = if (swapped) viewW else viewH
        val targetRatio = targetW.toFloat() / max(1, targetH).toFloat()

        return sizes
            .filter { max(it.width, it.height) <= 1920 }
            .minByOrNull { size ->
                val ratio = size.width.toFloat() / max(1, size.height).toFloat()
                val ratioDiff = abs(ratio - targetRatio)
                val resPenalty = abs(size.width * size.height - 1280 * 720) / 1_000_000f
                ratioDiff * 10f + resPenalty
            } ?: sizes.first()
    }
}
