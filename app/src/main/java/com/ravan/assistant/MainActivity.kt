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
    val lifecycleOwner = LocalLifecycleOwner.current
    var hasPermission by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        hasPermission = it
    }
    var lens by remember { mutableIntStateOf(CameraSelector.LENS_FACING_BACK) }
    var mode by remember { mutableStateOf("CAMERA") }
    var selectedLook by remember { mutableIntStateOf(0) }
    var capture by remember { mutableStateOf<ImageCapture?>(null) }
    var cameraInstance by remember { mutableStateOf<Camera?>(null) }
    var torchOn by remember { mutableStateOf(false) }
    var exposureValue by remember { mutableFloatStateOf(0f) }
    var previewView by remember { mutableStateOf<PreviewView?>(null) }
    var message by remember { mutableStateOf("Ready • Original resolution preserved") }
    var lastPhoto by remember { mutableStateOf<Uri?>(null) }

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
                                "NIGHT" -> ExtensionMode.NIGHT
                                else -> null
                            }
                            val extensionAvailable = extensionMode != null && extensions.isExtensionAvailable(baseSelector, extensionMode)
                            val chosenSelector = if (extensionAvailable && extensionMode != null) extensions.getExtensionEnabledCameraSelector(baseSelector, extensionMode) else baseSelector
                            val preview = Preview.Builder().build().also { it.setSurfaceProvider(view.surfaceProvider) }
                            val photo = ImageCapture.Builder()
                                .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                                .setJpegQuality(100)
                                .setResolutionSelector(
                                    ResolutionSelector.Builder()
                                        .setResolutionStrategy(ResolutionStrategy.HIGHEST_AVAILABLE_STRATEGY)
                                        .build()
                                )
                                .build()
                            provider.unbindAll()
                            val boundCamera = provider.bindToLifecycle(lifecycleOwner, chosenSelector, preview, photo)
                            boundProvider = provider
                            cameraInstance = boundCamera
                            capture = photo
                            torchOn = false
                            exposureValue = 0f
                            message = when {
                                extensionAvailable && mode == "PORTRAIT" -> "Portrait bokeh ready"
                                extensionAvailable && mode == "NIGHT" -> "Night mode active • hold steady"
                                mode == "PORTRAIT" -> "Portrait blur unsupported; normal camera active"
                                mode == "NIGHT" -> "Night extension unavailable; quality capture active"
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
        primary = Color(0xFFE6B85C),
        background = Color(0xFF080A0E),
        surface = Color(0xFF151922)
    )) {
        Column(
            Modifier.fillMaxSize().background(Color(0xFF080A0E)).padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("RAVAN AI", color = Color(0xFFE6B85C), fontSize = 25.sp, fontWeight = FontWeight.Black)
                    Text("NATURAL PRO CAMERA", color = Color.LightGray, fontSize = 10.sp, letterSpacing = 2.sp)
                }
                Text("●  MAX QUALITY", color = Color(0xFFB8D8C0), fontSize = 10.sp, fontWeight = FontWeight.Bold)
            }

            Spacer(Modifier.height(12.dp))
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Color(0xFF1B202A)).padding(4.dp)
            ) {
                listOf("CAMERA", "PORTRAIT", "NIGHT").forEach { item ->
                    Box(
                        Modifier.weight(1f).clip(RoundedCornerShape(20.dp))
                            .background(if (mode == item) Color(0xFFE6B85C) else Color.Transparent)
                            .clickable { mode = item }.padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(item, color = if (mode == item) Color.Black else Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            Box(
                Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(24.dp))
                    .background(Color(0xFF171C25))
            ) {
                if (hasPermission) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            PreviewView(ctx).apply {
                                scaleType = PreviewView.ScaleType.FILL_CENTER
                                implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                            }.also { previewView = it }
                        },
                        update = { view ->
                            if (previewView !== view) previewView = view
                            val matrix = makeLookMatrix(looks[selectedLook])
                            view.setLayerType(View.LAYER_TYPE_HARDWARE, Paint().apply {
                                colorFilter = ColorMatrixColorFilter(matrix)
                            })
                        }
                    )
                } else {
                    Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Camera permission required", color = Color.White)
                        Button(onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) }) { Text("Allow Camera") }
                    }
                }
                Text(
                    when (mode) { "PORTRAIT" -> "PORTRAIT • device-supported background blur"; "NIGHT" -> "NIGHT • keep phone steady"; else -> "LIVE CAMERA PREVIEW" },
                    Modifier.align(Alignment.BottomCenter).padding(12.dp)
                        .clip(RoundedCornerShape(30.dp)).background(Color(0x99000000)).padding(horizontal = 14.dp, vertical = 7.dp),
                    color = Color.White, fontSize = 10.sp, letterSpacing = 1.sp
                )
            }

            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("PRO FILTERS", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp, modifier = Modifier.weight(1f))
                Text("10 LOOKS", color = Color(0xFFE6B85C), fontSize = 10.sp)
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                looks.forEachIndexed { index, look ->
                    Column(
                        Modifier.clip(RoundedCornerShape(13.dp))
                            .background(if (selectedLook == index) Color(0xFF4A3B20) else Color(0xFF1A202B))
                            .border(if (selectedLook == index) 1.dp else 0.dp, Color(0xFFE6B85C), RoundedCornerShape(13.dp))
                            .clickable { selectedLook = index }.padding(horizontal = 13.dp, vertical = 9.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(look.name, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            Text("Selected look: " + looks[selectedLook].name + " • applied to saved photo", color = Color(0xFFE6B85C), fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("PHOTO BRIGHTNESS", color = Color.LightGray, fontSize = 10.sp)
                Spacer(Modifier.width(10.dp))
                Slider(value = exposureValue, onValueChange = { value ->
                    exposureValue = value
                    val state = cameraInstance?.cameraInfo?.exposureState
                    if (state != null) {
                        val index = value.toInt().coerceIn(state.exposureCompensationRange.lower, state.exposureCompensationRange.upper)
                        cameraInstance?.cameraControl?.setExposureCompensationIndex(index)
                    }
                }, valueRange = -2f..2f, modifier = Modifier.weight(1f))
                Text(String.format(Locale.US, "%.0f", exposureValue), color = Color(0xFFE6B85C), fontSize = 11.sp)
            }
            Spacer(Modifier.height(6.dp))
            Text(message, color = Color(0xFFB9C1CF), fontSize = 10.sp, maxLines = 1)
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                OutlinedButton(
                    onClick = {
                        val next = !torchOn
                        cameraInstance?.cameraControl?.enableTorch(next)
                        torchOn = next
                    },
                    shape = CircleShape
                ) { Text(if (torchOn) "⚡ ON" else "⚡", fontSize = 14.sp) }

                OutlinedButton(
                    onClick = { lens = if (lens == CameraSelector.LENS_FACING_BACK) CameraSelector.LENS_FACING_FRONT else CameraSelector.LENS_FACING_BACK },
                    shape = CircleShape
                ) { Text("↻", fontSize = 20.sp) }

                Button(
                    onClick = {
                        val camera = capture
                        if (!hasPermission) {
                            permissionLauncher.launch(Manifest.permission.CAMERA)
                        } else if (camera == null) {
                            message = "Camera is preparing. Wait until preview is ready."
                        } else {
                            message = "Capturing full-resolution photo…"
                            val temp = File(context.cacheDir, "ravan_${System.currentTimeMillis()}.jpg")
                            val options = ImageCapture.OutputFileOptions.Builder(temp).build()
                            val chosenLook = looks[selectedLook]
                            camera.takePicture(options, cameraExecutor, object : ImageCapture.OnImageSavedCallback {
                                override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                                    try {
                                        val original = if (selectedLook == 0) null else BitmapFactory.decodeFile(temp.absolutePath)
                                            ?: if (selectedLook == 0) null else throw IllegalStateException("Photo decode failed")
                                        val result = if (selectedLook == 0) null else applyLook(original!!, chosenLook)
                                        val values = ContentValues().apply {
                                            put(MediaStore.Images.Media.DISPLAY_NAME, "RAVAN_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())}.jpg")
                                            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                                            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/RAVAN AI")
                                        }
                                        val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                                            ?: throw IllegalStateException("Gallery save failed")
                                        context.contentResolver.openOutputStream(uri)?.use { stream ->
                                            if (result == null) {
                                                temp.inputStream().use { input -> input.copyTo(stream) }
                                            } else {
                                                result.compress(Bitmap.CompressFormat.JPEG, 100, stream)
                                            }
                                        } ?: throw IllegalStateException("Could not write photo")
                                        original?.recycle()
                                        result?.recycle()
                                        temp.delete()
                                        android.os.Handler(android.os.Looper.getMainLooper()).post {
                                            lastPhoto = uri
                                            message = "Saved in Gallery • Pictures/RAVAN AI"
                                        }
                                    } catch (e: Exception) {
                                        android.os.Handler(android.os.Looper.getMainLooper()).post {
                                            message = "Photo save error: ${e.localizedMessage ?: "unknown"}"
                                        }
                                    }
                                }
                                override fun onError(exception: ImageCaptureException) {
                                    android.os.Handler(android.os.Looper.getMainLooper()).post {
                                        message = "Capture failed: ${exception.message}"
                                    }
                                }
                            })
                        }
                    },
                    modifier = Modifier.size(74.dp),
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE6B85C))
                ) {
                    Box(Modifier.size(52.dp).border(3.dp, Color.Black, CircleShape).padding(4.dp).background(Color.White, CircleShape))
                }

                OutlinedButton(
                    onClick = {
                        lastPhoto?.let { uri ->
                            val intent = android.content.Intent(android.content.Intent.ACTION_VIEW).apply {
                                setDataAndType(uri, "image/*")
                                addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(intent)
                        } ?: run { message = "Pehle ek photo click karo." }
                    },
                    shape = CircleShape
                ) { Text("▣", fontSize = 19.sp) }
            }
            Spacer(Modifier.height(4.dp))
            Text("Natural enhancement • Full-size JPEG • No fake detail generation", color = Color(0xFF737D8E), fontSize = 9.sp)
        }
    }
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
