package com.qrscaner.qrmlc

import android.Manifest
import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.AudioManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.Bundle
import android.util.Size
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.widget.Toast
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.LuminanceSource
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.Result
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer
import com.qrscaner.qrmlc.databinding.ActivityCustomScannerBinding
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

class CustomScannerActivity : AppCompatActivity() {
    private lateinit var binding: ActivityCustomScannerBinding
    private lateinit var scaleGestureDetector: ScaleGestureDetector
    private lateinit var gestureDetector: GestureDetector
    private val analysisExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private val imageExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private val scanHandled = AtomicBoolean(false)

    private var cameraProvider: ProcessCameraProvider? = null
    private var camera: Camera? = null
    private var isFrontCamera = false
    private var flashOn = false
    private var linearZoom = 0f

    private val scanHints: Map<DecodeHintType, Any> = mapOf(
        DecodeHintType.TRY_HARDER to true,
        DecodeHintType.CHARACTER_SET to "UTF-8",
        DecodeHintType.POSSIBLE_FORMATS to SUPPORTED_FORMATS
    )
    private val analysisReader = MultiFormatReader().apply { setHints(scanHints) }

    private val cameraPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            startCamera()
        } else {
            Toast.makeText(
                this,
                R.string.scanner_camera_permission_denied,
                Toast.LENGTH_SHORT
            ).show()
            finish()
        }
    }

    private val galleryLauncher = registerForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { selectedImage ->
        if (selectedImage != null) recognizeImage(selectedImage)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SystemBars.enableEdgeToEdge(this, lightSystemBarIcons = false)
        binding = ActivityCustomScannerBinding.inflate(layoutInflater)
        setContentView(binding.root)
        SystemBars.applyInsetsPadding(binding.scannerTopBar, applyTop = true, applyBottom = false)
        SystemBars.applyInsetsPadding(binding.scannerBottomBar, applyTop = false, applyBottom = true)

        scaleGestureDetector = ScaleGestureDetector(
            this,
            object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                override fun onScale(detector: ScaleGestureDetector): Boolean {
                    val target = (linearZoom + (detector.scaleFactor - 1f) * ZOOM_STEP_FACTOR)
                        .coerceIn(0f, 1f)
                    if (target != linearZoom) applyLinearZoom(target)
                    return true
                }
            }
        ).apply { isQuickScaleEnabled = false }
        gestureDetector = GestureDetector(
            this,
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onDoubleTap(e: MotionEvent): Boolean {
                    applyLinearZoom(0f)
                    return true
                }
            }
        )
        binding.previewView.setOnTouchListener { _, event ->
            gestureDetector.onTouchEvent(event)
            scaleGestureDetector.onTouchEvent(event)
            true
        }

        binding.previewView.post {
            val minSide = minOf(binding.previewView.width, binding.previewView.height)
            if (minSide > 0) {
                val density = resources.displayMetrics.density
                val size = (minSide * 0.62f)
                    .coerceIn(200f * density, 340f * density)
                    .toInt()
                val params = binding.scanFrame.layoutParams
                params.width = size
                params.height = size
                binding.scanFrame.layoutParams = params
            }
        }

        binding.btnBack.setOnClickListener { finish() }
        binding.btnSwitchCamera.setOnClickListener { switchCamera() }
        binding.btnFlashlight.setOnClickListener { toggleTorch() }
        binding.btnGallery.setOnClickListener { openGallery() }

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            startCamera()
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    private fun startCamera() {
        val providerFuture = ProcessCameraProvider.getInstance(this)
        providerFuture.addListener({
            if (isFinishing || isDestroyed) return@addListener
            val provider = try {
                providerFuture.get()
            } catch (_: Exception) {
                null
            }
            if (provider == null) {
                showCameraStartFailed()
                return@addListener
            }
            cameraProvider = provider
            if (!bindCamera(provider)) showCameraStartFailed()
        }, ContextCompat.getMainExecutor(this))
    }

    private fun bindCamera(provider: ProcessCameraProvider): Boolean {
        val selector = if (isFrontCamera) {
            CameraSelector.DEFAULT_FRONT_CAMERA
        } else {
            CameraSelector.DEFAULT_BACK_CAMERA
        }
        if (!provider.hasCamera(selector)) return false

        val preview = Preview.Builder().build().also {
            it.setSurfaceProvider(binding.previewView.surfaceProvider)
        }
        val resolutionSelector = ResolutionSelector.Builder()
            .setResolutionStrategy(
                ResolutionStrategy(
                    Size(1280, 720),
                    ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                )
            )
            .build()
        val analysis = ImageAnalysis.Builder()
            .setResolutionSelector(resolutionSelector)
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .build()
            .also { it.setAnalyzer(analysisExecutor, ::analyzeFrame) }

        return try {
            provider.unbindAll()
            camera = provider.bindToLifecycle(this, selector, preview, analysis)
            flashOn = false
            linearZoom = 0f
            updateFlashlightUi()
            updateZoomIndicator()
            true
        } catch (_: Exception) {
            camera = null
            flashOn = false
            linearZoom = 0f
            updateFlashlightUi()
            updateZoomIndicator()
            false
        }
    }

    private fun showCameraStartFailed() {
        Toast.makeText(this, R.string.scanner_camera_start_failed, Toast.LENGTH_SHORT).show()
    }

    private fun applyLinearZoom(target: Float) {
        val cameraControl = camera?.cameraControl ?: return
        linearZoom = target
        val future = cameraControl.setLinearZoom(target)
        future.addListener(
            { if (!isFinishing && !isDestroyed) updateZoomIndicator() },
            ContextCompat.getMainExecutor(this)
        )
    }

    private fun updateZoomIndicator() {
        val ratio = camera?.cameraInfo?.zoomState?.value?.zoomRatio ?: 1f
        if (ratio > 1.01f) {
            binding.zoomIndicator.text = String.format(Locale.US, "%.1f×", ratio)
            binding.zoomIndicator.isVisible = true
        } else {
            binding.zoomIndicator.isVisible = false
        }
    }

    private fun updateFlashlightUi() {
        binding.flashlightLabel.setText(
            if (flashOn) R.string.scanner_flashlight_off else R.string.scanner_flashlight
        )
        binding.btnFlashlight.contentDescription = getString(
            if (flashOn) R.string.scanner_flashlight_off else R.string.scanner_flashlight_description
        )
    }

    private fun toggleTorch() {
        val cameraControl = camera?.cameraControl
        if (cameraControl == null || camera?.cameraInfo?.hasFlashUnit() != true) {
            Toast.makeText(this, R.string.scanner_torch_failed, Toast.LENGTH_SHORT).show()
            return
        }
        val targetState = !flashOn
        val future = cameraControl.enableTorch(targetState)
        future.addListener({
            try {
                future.get()
                flashOn = targetState
                updateFlashlightUi()
            } catch (_: Exception) {
                flashOn = false
                updateFlashlightUi()
                Toast.makeText(this, R.string.scanner_torch_failed, Toast.LENGTH_SHORT).show()
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun switchCamera() {
        val provider = cameraProvider ?: return
        val targetFront = !isFrontCamera
        val selector = if (targetFront) {
            CameraSelector.DEFAULT_FRONT_CAMERA
        } else {
            CameraSelector.DEFAULT_BACK_CAMERA
        }
        if (!provider.hasCamera(selector)) {
            Toast.makeText(
                this,
                if (targetFront) R.string.scanner_no_front_camera else R.string.scanner_no_back_camera,
                Toast.LENGTH_SHORT
            ).show()
            return
        }

        val previousFront = isFrontCamera
        isFrontCamera = targetFront
        if (!bindCamera(provider)) {
            isFrontCamera = previousFront
            bindCamera(provider)
            Toast.makeText(this, R.string.scanner_switch_failed, Toast.LENGTH_SHORT).show()
        }
    }

    private fun openGallery() {
        try {
            galleryLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
            )
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, R.string.scanner_image_read_failed, Toast.LENGTH_SHORT).show()
        }
    }

    private fun analyzeFrame(imageProxy: ImageProxy) {
        if (scanHandled.get()) {
            imageProxy.close()
            return
        }
        try {
            val source = imageProxy.toLuminanceSource()
            if (source != null) {
                val result = decodeWithReader(analysisReader, source)
                if (result != null && scanHandled.compareAndSet(false, true)) {
                    runOnUiThread {
                        if (!isFinishing && !isDestroyed) finishWithResult(result)
                    }
                }
            }
        } catch (_: Exception) {
            // 单帧解析失败不应中断后续预览帧。
        } finally {
            imageProxy.close()
        }
    }

    private fun decodeWithReader(reader: MultiFormatReader, source: LuminanceSource): Result? {
        val hybridBitmap = BinaryBitmap(HybridBinarizer(source))
        try {
            return reader.decodeWithState(hybridBitmap)
        } catch (_: ReaderException) {
            reader.reset()
        }
        val globalBitmap = BinaryBitmap(GlobalHistogramBinarizer(source))
        try {
            return reader.decodeWithState(globalBitmap)
        } catch (_: ReaderException) {
            reader.reset()
        }
        return null
    }

    private fun ImageProxy.toLuminanceSource(): LuminanceSource? {
        val plane = planes.firstOrNull() ?: return null
        val buffer = plane.buffer
        buffer.rewind()
        val sourceWidth = width
        val sourceHeight = height
        if (sourceWidth <= 0 || sourceHeight <= 0) return null

        val rotation = imageInfo.rotationDegrees
        val rotatedWidth = if (rotation == 90 || rotation == 270) sourceHeight else sourceWidth
        val rotatedHeight = if (rotation == 90 || rotation == 270) sourceWidth else sourceHeight
        val output = ByteArray(rotatedWidth * rotatedHeight)
        val rowStride = plane.rowStride
        val pixelStride = plane.pixelStride

        for (sourceY in 0 until sourceHeight) {
            val rowOffset = sourceY * rowStride
            for (sourceX in 0 until sourceWidth) {
                val luminance = buffer.get(rowOffset + sourceX * pixelStride)
                val targetX: Int
                val targetY: Int
                when (rotation) {
                    90 -> {
                        targetX = sourceHeight - 1 - sourceY
                        targetY = sourceX
                    }
                    180 -> {
                        targetX = sourceWidth - 1 - sourceX
                        targetY = sourceHeight - 1 - sourceY
                    }
                    270 -> {
                        targetX = sourceY
                        targetY = sourceWidth - 1 - sourceX
                    }
                    else -> {
                        targetX = sourceX
                        targetY = sourceY
                    }
                }
                output[targetY * rotatedWidth + targetX] = luminance
            }
        }
        return PlanarYUVLuminanceSource(
            output,
            rotatedWidth,
            rotatedHeight,
            0,
            0,
            rotatedWidth,
            rotatedHeight,
            false
        )
    }

    private fun recognizeImage(uri: Uri) {
        Toast.makeText(this, R.string.scanner_reading_image, Toast.LENGTH_SHORT).show()
        imageExecutor.execute {
            val outcome = runCatching { decodeAndScan(uri) }.getOrElse {
                ImageScanOutcome.ReadError
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                when (outcome) {
                    is ImageScanOutcome.Found -> {
                        if (scanHandled.compareAndSet(false, true)) {
                            finishWithResult(outcome.result)
                        }
                    }

                    ImageScanOutcome.NotFound -> Toast.makeText(
                        this,
                        R.string.scanner_not_found,
                        Toast.LENGTH_SHORT
                    ).show()

                    ImageScanOutcome.ReadError -> Toast.makeText(
                        this,
                        R.string.scanner_image_read_failed,
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
    }

    private fun decodeAndScan(uri: Uri): ImageScanOutcome {
        val bitmap = try {
            decodeBitmap(uri)
        } catch (_: Exception) {
            null
        } ?: return ImageScanOutcome.ReadError
        return try {
            val result = scanBitmap(bitmap)
            if (result != null) {
                ImageScanOutcome.Found(result)
            } else {
                ImageScanOutcome.NotFound
            }
        } catch (_: Exception) {
            ImageScanOutcome.NotFound
        } finally {
            bitmap.recycle()
        }
    }

    private fun decodeBitmap(uri: Uri): Bitmap {
        val source = ImageDecoder.createSource(contentResolver, uri)
        return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            val originalWidth = info.size.width
            val originalHeight = info.size.height
            val longestSide = maxOf(originalWidth, originalHeight)
            if (longestSide > MAX_IMAGE_SIDE) {
                val scale = MAX_IMAGE_SIDE.toFloat() / longestSide
                decoder.setTargetSize(
                    (originalWidth * scale).roundToInt().coerceAtLeast(1),
                    (originalHeight * scale).roundToInt().coerceAtLeast(1)
                )
            }
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    }

    private fun scanBitmap(bitmap: Bitmap): Result? {
        for (angle in intArrayOf(0, 90, 180, 270)) {
            val rotated = if (angle == 0) {
                bitmap
            } else {
                Bitmap.createBitmap(
                    bitmap,
                    0,
                    0,
                    bitmap.width,
                    bitmap.height,
                    Matrix().apply { postRotate(angle.toFloat()) },
                    false
                )
            }
            try {
                val width = rotated.width
                val height = rotated.height
                val pixels = IntArray(width * height)
                rotated.getPixels(pixels, 0, width, 0, 0, width, height)
                decodePixels(pixels, width, height)?.let { return it }

                val invertedPixels = IntArray(pixels.size) { index ->
                    pixels[index] xor 0x00FFFFFF
                }
                decodePixels(invertedPixels, width, height)?.let { return it }
            } finally {
                if (rotated !== bitmap) rotated.recycle()
            }
        }
        return null
    }

    private fun decodePixels(pixels: IntArray, width: Int, height: Int): Result? {
        val reader = MultiFormatReader().apply { setHints(scanHints) }
        val source = RGBLuminanceSource(width, height, pixels)
        return decodeWithReader(reader, source)
    }

    private fun finishWithResult(result: Result) {
        playBeep()
        val resultIntent = Intent().apply {
            putExtra(EXTRA_SCAN_RESULT, result.text)
            putExtra(EXTRA_SCAN_RESULT_FORMAT, result.barcodeFormat.name)
        }
        setResult(RESULT_OK, resultIntent)
        finish()
    }

    private fun playBeep() {
        runCatching {
            val toneGenerator = ToneGenerator(AudioManager.STREAM_MUSIC, 80)
            toneGenerator.startTone(ToneGenerator.TONE_PROP_BEEP, 150)
            binding.root.postDelayed({ toneGenerator.release() }, 200L)
        }
    }

    override fun onDestroy() {
        cameraProvider?.unbindAll()
        analysisExecutor.shutdownNow()
        imageExecutor.shutdownNow()
        super.onDestroy()
    }

    private sealed interface ImageScanOutcome {
        data class Found(val result: Result) : ImageScanOutcome
        data object NotFound : ImageScanOutcome
        data object ReadError : ImageScanOutcome
    }

    companion object {
        const val EXTRA_SCAN_RESULT = "SCAN_RESULT"
        const val EXTRA_SCAN_RESULT_FORMAT = "SCAN_RESULT_FORMAT"
        private const val MAX_IMAGE_SIDE = 2048
        private const val ZOOM_STEP_FACTOR = 0.8f

        private val SUPPORTED_FORMATS = listOf(
            BarcodeFormat.QR_CODE,
            BarcodeFormat.DATA_MATRIX,
            BarcodeFormat.AZTEC,
            BarcodeFormat.PDF_417,
            BarcodeFormat.CODE_128,
            BarcodeFormat.CODE_39,
            BarcodeFormat.CODE_93,
            BarcodeFormat.ITF,
            BarcodeFormat.CODABAR,
            BarcodeFormat.EAN_13,
            BarcodeFormat.EAN_8,
            BarcodeFormat.UPC_A,
            BarcodeFormat.UPC_E
        )
    }
}
