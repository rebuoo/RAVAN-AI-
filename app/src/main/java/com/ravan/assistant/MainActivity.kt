package com.ravan.assistant

import android.Manifest
import android.content.ContentValues
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.view.View
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.camera2.interop.Camera2Interop
import android.hardware.camera2.CaptureRequest
import android.util.Xml
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.extensions.ExtensionMode
import androidx.camera.extensions.ExtensionsManager
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

private data class PhotoLook(
    val name: String,
    val saturation: Float,
    val contrast: Float,
    val red: Float = 0f,
    val green: Float = 0f,
    val blue: Float = 0f
)

private val looks = listOf(
    PhotoLook("Natural", 1.0f, 1.0f, 0f, 0f, 0f),
    PhotoLook("iPhone", 1.10f, 1.045f, 1f, 1.5f, 2.5f),
    PhotoLook("Portrait Glow", 1.06f, 1.035f, 2.5f, 1.5f, 0f),
    PhotoLook("Cinema", 1.12f, 1.10f, 1.5f, 0f, 3f),
    PhotoLook("Teal Film", 1.08f, 1.08f, -1f, 2f, 4f),
    PhotoLook("Golden Hour", 1.12f, 1.06f, 4f, 2f, -2f),
    PhotoLook("Night Clean", 1.08f, 1.08f, 2f, 2f, 4f),
    PhotoLook("Emerald Auto", 1.14f, 1.08f, -1f, 3f, 1f),
    PhotoLook("Moody", 1.02f, 1.13f, 0f, 0f, 2f),
    PhotoLook("Vivid", 1.20f, 1.07f, 1f, 1f, 0f)
)

class MainActivity : ComponentActivity() {
    private val cameraExecutor: ExecutorService = Executors.newSingleThreadExecutor()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { RavanCameraApp(cameraExecutor) }
    }

    override fun onDestroy() {
        cameraExecutor.shutdown()
        super.onDestroy()
    }
}

@Composable
private fun RavanCameraApp(cameraExecutor: ExecutorService) {
    val context = LocalContext.current
    val looks = remember { loadLooks(context) }
    val lifecycleOwner = LocalLifecycleOwner.current
    var hasPermission by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        hasPermission = it
    }
    var lens by remember { mutableIntStateOf(CameraSelector.LENS_FACING_BACK) }
    var mode by remember { mutableStateOf("PHOTO") }
    var selectedLook by remember { mutableIntStateOf(0) }
    var capture by remember { mutableStateOf<ImageCapture?>(null) }
    var cameraInstance by remember { mutableStateOf<Camera?>(null) }
    var torchOn by remember { mutableStateOf(false) }
    var exposureValue by remember { mutableFloatStateOf(0f) }
    var previewView by remember { mutableStateOf<PreviewView?>(null) }
    var message by remember { mutableStateOf("Ready • Original resolution preserved") }
    var lastPhoto by remember { mutableStateOf<Uri?>(null) }
    var lastThumbnail by remember { mutableStateOf<ImageBitmap?>(null) }
    var isProcessing by remember { mutableStateOf(false) }
    var zoomValue by remember { mutableFloatStateOf(1f) }
    var showLooks by remember { mutableStateOf(false) }
    var showExposure by remember { mutableStateOf(false) }

    DisposableEffect(hasPermission, previewView, lens, mode, lifecycleOwner) {
        var active = true
        var boundProvider: ProcessCameraProvider? = null
        val view = previewView
        if (hasPermission && view != null) {
            val future = ProcessCameraProvider.getInstance(context)
            future.addListener({
                if (!active) return@addListener
                try {
                    val provider = future.get()
                    val baseSelector = CameraSelector.Builder().requireLensFacing(lens).build()
                    val extensionFuture = ExtensionsManager.getInstanceAsync(context, provider)
                    extensionFuture.addListener({
                        if (!active) return@addListener
                        try {
                            val extensions = extensionFuture.get()
                            val extensionMode = when (mode) {
                                "PORTRAIT" -> ExtensionMode.BOKEH
                                "NIGHT SIGHT" -> ExtensionMode.NIGHT
                                else -> null
                            }
                            val extensionAvailable = extensionMode != null && extensions.isExtensionAvailable(baseSelector, extensionMode)
                            val chosenSelector = if (extensionAvailable && extensionMode != null) extensions.getExtensionEnabledCameraSelector(baseSelector, extensionMode) else baseSelector
                            val preview = Preview.Builder().build().also { it.setSurfaceProvider(view.surfaceProvider) }
                            val photoBuilder = ImageCapture.Builder()
                                .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                                .setJpegQuality(100)
                                .setResolutionSelector(
                                    ResolutionSelector.Builder()
                                        .setResolutionStrategy(ResolutionStrategy.HIGHEST_AVAILABLE_STRATEGY)
                                        .build()
                                )
                            // Ask the phone's Camera2 ISP for its highest-quality still processing.
                            // Unsupported vendor requests are safely ignored by CameraX/device HAL.
                            Camera2Interop.Extender(photoBuilder)
                                .setCaptureRequestOption(CaptureRequest.NOISE_REDUCTION_MODE, CaptureRequest.NOISE_REDUCTION_MODE_HIGH_QUALITY)
                                .setCaptureRequestOption(CaptureRequest.EDGE_MODE, CaptureRequest.EDGE_MODE_HIGH_QUALITY)
                                .setCaptureRequestOption(CaptureRequest.HOT_PIXEL_MODE, CaptureRequest.HOT_PIXEL_MODE_HIGH_QUALITY)
                                .setCaptureRequestOption(CaptureRequest.SHADING_MODE, CaptureRequest.SHADING_MODE_HIGH_QUALITY)
                                .setCaptureRequestOption(CaptureRequest.COLOR_CORRECTION_ABERRATION_MODE, CaptureRequest.COLOR_CORRECTION_ABERRATION_MODE_HIGH_QUALITY)
                            val photo = photoBuilder.build()
                            provider.unbindAll()
                            val boundCamera = provider.bindToLifecycle(lifecycleOwner, chosenSelector, preview, photo)
                            boundProvider = provider
                            cameraInstance = boundCamera
                            capture = photo
                            torchOn = false
                            exposureValue = 0f
                            message = when {
                                extensionAvailable && mode == "PORTRAIT" -> "Portrait bokeh ready"
                                extensionAvailable && mode == "NIGHT SIGHT" -> "Night mode active • hold steady"
                                mode == "PORTRAIT" -> "Portrait blur unsupported; normal camera active"
                                mode == "NIGHT SIGHT" -> "Night extension unavailable; quality capture active"
                                else -> "Camera ready • maximum quality mode"
                            }
                        } catch (e: Exception) {
                            capture = null
                            message = "Camera error: " + (e.localizedMessage ?: "Please restart app")
                        }
                    }, ContextCompat.getMainExecutor(context))
                } catch (e: Exception) {
                    capture = null
                    message = "Camera error: " + (e.localizedMessage ?: "Please restart app")
                }
            }, ContextCompat.getMainExecutor(context))
        } else { capture = null; cameraInstance = null }
        onDispose { active = false; capture = null; cameraInstance = null; boundProvider?.unbindAll() }
    }
    MaterialTheme(colorScheme = darkColorScheme(
        primary = Color(0xFFC9CBEF),
        background = Color.Black,
        surface = Color(0xFF1D1D1F)
    )) {
        Column(
            Modifier.fillMaxSize().background(Color.Black).padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Top camera controls
            Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("❀", color = Color.White, fontSize = 24.sp, modifier = Modifier.clickable { showLooks = !showLooks }.padding(horizontal = 10.dp))
                Text("12MP", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clip(RoundedCornerShape(5.dp)).background(Color(0xFF202024)).clickable { showExposure = !showExposure }.padding(horizontal = 8.dp, vertical = 5.dp))
                Spacer(Modifier.weight(1f))
                Text(if (torchOn) "⚡ ON" else "⚡", color = Color.White, fontSize = 19.sp,
                    modifier = Modifier.clickable {
                        val next = !torchOn
                        cameraInstance?.cameraControl?.enableTorch(next)
                        torchOn = next
                    }.padding(horizontal = 12.dp))
                Text("⋮", color = Color.White, fontSize = 24.sp, modifier = Modifier.clickable { showExposure = !showExposure }.padding(horizontal = 8.dp))
            }

            // Full-height live viewfinder with camera grid
            Box(Modifier.weight(1f).fillMaxWidth().background(Color(0xFF050507))) {
                if (hasPermission) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            PreviewView(ctx).apply {
                                scaleType = PreviewView.ScaleType.FILL_CENTER
                                implementationMode = PreviewView.ImplementationMode.PERFORMANCE
                            }.also { previewView = it }
                        },
                        update = { view ->
                            if (previewView !== view) previewView = view
                            view.setLayerType(View.LAYER_TYPE_NONE, null)
                        }
                    )
                } else {
                    Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Camera permission required", color = Color.White)
                        Button(onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) }) { Text("Allow Camera") }
                    }
                }
                Canvas(Modifier.fillMaxSize()) {
                    val thirdW = size.width / 3f
                    val thirdH = size.height / 3f
                    val lineColor = Color.White.copy(alpha = 0.38f)
                    drawLine(lineColor, Offset(thirdW, 0f), Offset(thirdW, size.height), 1.dp.toPx())
                    drawLine(lineColor, Offset(thirdW * 2f, 0f), Offset(thirdW * 2f, size.height), 1.dp.toPx())
                    drawLine(lineColor, Offset(0f, thirdH), Offset(size.width, thirdH), 1.dp.toPx())
                    drawLine(lineColor, Offset(0f, thirdH * 2f), Offset(size.width, thirdH * 2f), 1.dp.toPx())
                }
                Column(Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(String.format(Locale.US, "%.1fx", zoomValue), color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Slider(
                        value = zoomValue,
                        onValueChange = { value ->
                            zoomValue = value
                            cameraInstance?.cameraInfo?.zoomState?.value?.let { state ->
                                cameraInstance?.cameraControl?.setZoomRatio(value.coerceIn(state.minZoomRatio, state.maxZoomRatio))
                            }
                        },
                        valueRange = 1f..5f,
                        modifier = Modifier.fillMaxWidth(0.86f),
                        colors = SliderDefaults.colors(thumbColor = Color(0xFFC9CBEF), activeTrackColor = Color(0xFFC9CBEF), inactiveTrackColor = Color.White.copy(alpha = 0.35f))
                    )
                }
                if (isProcessing) {
                    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.56f)), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(color = Color(0xFFC9CBEF), strokeWidth = 4.dp)
                            Spacer(Modifier.height(12.dp))
                            Text("Processing photo…", color = Color.White, fontSize = 14.sp)
                        }
                    }
                }
            }

            // Exposure control appears only when requested from the top bar
            if (showExposure) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("EV", color = Color.White, fontSize = 12.sp)
                    Slider(value = exposureValue, onValueChange = { value ->
                        exposureValue = value
                        val state = cameraInstance?.cameraInfo?.exposureState
                        if (state != null) {
                            val step = state.exposureCompensationStep.toFloat()
                            val index = if (step > 0f) (value / step).toInt() else 0
                            cameraInstance?.cameraControl?.setExposureCompensationIndex(index.coerceIn(state.exposureCompensationRange.lower, state.exposureCompensationRange.upper))
                        }
                    }, valueRange = -2f..2f, modifier = Modifier.weight(1f))
                    Text(String.format(Locale.US, "%.1f", exposureValue), color = Color.White, fontSize = 12.sp)
                }
            }
            if (showLooks) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    looks.forEachIndexed { index, look ->
                        Text(look.name, color = if (selectedLook == index) Color.Black else Color.White, fontSize = 11.sp,
                            modifier = Modifier.clip(RoundedCornerShape(18.dp)).background(if (selectedLook == index) Color(0xFFC9CBEF) else Color(0xFF242428))
                                .clickable { selectedLook = index }.padding(horizontal = 13.dp, vertical = 9.dp))
                    }
                }
            }

            // Shutter and gallery strip
            Row(Modifier.fillMaxWidth().height(104.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceEvenly) {
                Box(Modifier.size(66.dp).clip(CircleShape).border(2.dp, Color.White, CircleShape).clickable {
                    lastPhoto?.let { uri ->
                        val intent = android.content.Intent(android.content.Intent.ACTION_VIEW).apply {
                            setDataAndType(uri, "image/*")
                            addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        context.startActivity(intent)
                    } ?: run { message = "Take a photo first." }
                }, contentAlignment = Alignment.Center) {
                    if (lastThumbnail != null) Image(lastThumbnail!!, contentDescription = "Last photo", modifier = Modifier.fillMaxSize().clip(CircleShape), contentScale = ContentScale.Crop)
                    else Text("▧", color = Color.White, fontSize = 25.sp)
                }
                Box(
                    Modifier.size(82.dp).border(4.dp, Color.White, CircleShape).padding(7.dp)
                        .clip(CircleShape).background(Color.White).clickable(enabled = !isProcessing) {
                            val camera = capture
                            if (!hasPermission) permissionLauncher.launch(Manifest.permission.CAMERA)
                            else if (camera == null) message = "Camera is starting. Please wait."
                            else {
                                message = "Capturing full-resolution photo…"
                                isProcessing = true
                                val temp = File(context.cacheDir, "ravan_${System.currentTimeMillis()}.jpg")
                                val options = ImageCapture.OutputFileOptions.Builder(temp).build()
                                val chosenLook = looks[selectedLook]
                                camera.takePicture(options, cameraExecutor, object : ImageCapture.OnImageSavedCallback {
                                    override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                                        try {
                                            val source = if (selectedLook == 0) null else BitmapFactory.decodeFile(temp.absolutePath)
                                            val graded = if (source == null) null else applyLook(source, chosenLook)
                                            val values = ContentValues().apply {
                                                put(MediaStore.Images.Media.DISPLAY_NAME, "RAVAN_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())}.jpg")
                                                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                                                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/RAVAN AI")
                                            }
                                            val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                                                ?: throw IllegalStateException("Gallery save failed")
                                            context.contentResolver.openOutputStream(uri)?.use { stream ->
                                                if (graded == null) temp.inputStream().use { it.copyTo(stream) }
                                                else graded.compress(Bitmap.CompressFormat.JPEG, 98, stream)
                                            } ?: throw IllegalStateException("Photo write failed")
                                            source?.recycle()
                                            graded?.recycle()
                                            // Make the gallery preview from the processed output before deleting temp.
                                            val thumbBitmap = if (graded != null) {
                                                Bitmap.createScaledBitmap(graded, 160, 160, true)
                                            } else {
                                                val thumbOptions = BitmapFactory.Options().apply { inSampleSize = 8 }
                                                BitmapFactory.decodeFile(temp.absolutePath, thumbOptions)
                                            }
                                            val thumb = thumbBitmap?.asImageBitmap()
                                            temp.delete()
                                            android.os.Handler(android.os.Looper.getMainLooper()).post {
                                                lastPhoto = uri
                                                lastThumbnail = thumb
                                                isProcessing = false
                                                message = "Saved • Pictures/RAVAN AI"
                                            }
                                        } catch (e: Exception) {
                                            android.os.Handler(android.os.Looper.getMainLooper()).post {
                                                isProcessing = false
                                                message = "Save failed: ${e.localizedMessage ?: "unknown"}"
                                            }
                                        }
                                    }
                                    override fun onError(exception: ImageCaptureException) {
                                        android.os.Handler(android.os.Looper.getMainLooper()).post {
                                            isProcessing = false
                                            message = "Capture failed: ${exception.message}"
                                        }
                                    }
                                })
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Box(Modifier.fillMaxSize().border(2.dp, Color.Black, CircleShape).padding(2.dp).background(Color.White, CircleShape))
                }
                Box(Modifier.size(66.dp).clip(CircleShape).border(2.dp, Color.White, CircleShape).clickable {
                    lens = if (lens == CameraSelector.LENS_FACING_BACK) CameraSelector.LENS_FACING_FRONT else CameraSelector.LENS_FACING_BACK
                    zoomValue = 1f
                }, contentAlignment = Alignment.Center) {
                    Text("⟳", color = Color.White, fontSize = 34.sp)
                }
            }

            // Camera modes like the reference screenshot
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).height(54.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                listOf("EXPOSURE", "PORTRAIT", "PHOTO", "NIGHT SIGHT").forEach { item ->
                    Text(item, color = if (mode == item) Color(0xFF11111A) else Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 8.dp).clip(RoundedCornerShape(30.dp))
                            .background(if (mode == item) Color(0xFFC9CBEF) else Color.Transparent)
                            .clickable { mode = item; if (item == "EXPOSURE") showExposure = true }.padding(horizontal = 15.dp, vertical = 9.dp))
                }
            }

            Row(Modifier.fillMaxWidth().height(54.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text("⚙", color = Color.White, fontSize = 26.sp, modifier = Modifier.clip(CircleShape).background(Color(0xFF202024)).clickable { showExposure = !showExposure }.padding(12.dp))
                Row(Modifier.clip(RoundedCornerShape(30.dp)).background(Color(0xFF202024)).padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("📷", color = Color(0xFF11111A), fontSize = 19.sp, modifier = Modifier.clip(CircleShape).background(Color(0xFFC9CBEF)).padding(horizontal = 16.dp, vertical = 10.dp))
                    Text("▣", color = Color.White, fontSize = 19.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp).clickable { message = "Video mode is not enabled in this build." })
                }
                Text("☷", color = Color.White, fontSize = 25.sp, modifier = Modifier.clip(CircleShape).background(Color(0xFF202024)).clickable { showLooks = !showLooks }.padding(12.dp))
            }
            Text(message, color = Color(0xFF9B9BA5), fontSize = 10.sp, maxLines = 1, modifier = Modifier.padding(top = 3.dp))
        }
    }
}

private fun loadLooks(context: android.content.Context): List<PhotoLook> {
    val result = mutableListOf<PhotoLook>()
    context.resources.getXml(R.xml.color_grades).use { parser ->
        var event = parser.eventType
        while (event != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
            if (event == org.xmlpull.v1.XmlPullParser.START_TAG && parser.name == "look") {
                result.add(
                    PhotoLook(
                        name = parser.getAttributeValue(null, "name") ?: "Natural",
                        saturation = parser.getAttributeValue(null, "saturation")?.toFloatOrNull() ?: 1f,
                        contrast = parser.getAttributeValue(null, "contrast")?.toFloatOrNull() ?: 1f,
                        red = parser.getAttributeValue(null, "red")?.toFloatOrNull() ?: 0f,
                        green = parser.getAttributeValue(null, "green")?.toFloatOrNull() ?: 0f,
                        blue = parser.getAttributeValue(null, "blue")?.toFloatOrNull() ?: 0f
                    )
                )
            }
            event = parser.next()
        }
    }
    return result.ifEmpty { listOf(PhotoLook("Natural", 1f, 1f)) }
}

private fun applyLook(source: Bitmap, look: PhotoLook): Bitmap {
    val output = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
    val matrix = makeLookMatrix(look)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        colorFilter = ColorMatrixColorFilter(matrix)
    }
    Canvas(output).drawBitmap(source, 0f, 0f, paint)
    return output
}

private fun makeLookMatrix(look: PhotoLook): ColorMatrix {
    val saturation = ColorMatrix().apply { setSaturation(look.saturation) }
    val tone = ColorMatrix(floatArrayOf(
        look.contrast, 0f, 0f, 0f, look.red,
        0f, look.contrast, 0f, 0f, look.green,
        0f, 0f, look.contrast, 0f, look.blue,
        0f, 0f, 0f, 1f, 0f
    ))
    saturation.postConcat(tone)
    return saturation
}
