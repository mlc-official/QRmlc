@file:Suppress("DEPRECATION")

package com.qrscaner.qrmlc

import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.hardware.Camera
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.widget.Toast
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.Result
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer
import com.journeyapps.barcodescanner.CaptureActivity
import com.journeyapps.barcodescanner.DecoratedBarcodeView
import com.qrscaner.qrmlc.databinding.ActivityCustomScannerBinding
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.roundToInt

class CustomScannerActivity : CaptureActivity() {
    private lateinit var binding: ActivityCustomScannerBinding
    private lateinit var barcodeView: DecoratedBarcodeView
    private var isFrontCamera = false
    private var flashOn = false
    private val imageExecutor: ExecutorService = Executors.newSingleThreadExecutor()

    private val scanHints: Map<DecodeHintType, Any> = mapOf(
        DecodeHintType.TRY_HARDER to true,
        DecodeHintType.CHARACTER_SET to "UTF-8",
        DecodeHintType.POSSIBLE_FORMATS to listOf(
            BarcodeFormat.QR_CODE,
            BarcodeFormat.CODE_128,
            BarcodeFormat.EAN_13
        )
    )

    override fun initializeContent(): DecoratedBarcodeView {
        binding = ActivityCustomScannerBinding.inflate(layoutInflater)
        setContentView(binding.root)
        SystemBars.enableEdgeToEdge(this, lightSystemBarIcons = false)
        SystemBars.applyInsetsPadding(binding.scannerTopBar, applyTop = true, applyBottom = false)
        SystemBars.applyInsetsPadding(binding.scannerBottomBar, applyTop = false, applyBottom = true)

        barcodeView = binding.zxingBarcodeScanner
        binding.btnBack.setOnClickListener { finish() }
        binding.btnSwitchCamera.setOnClickListener { switchCamera() }
        binding.btnFlashlight.setOnClickListener { toggleTorch() }
        binding.btnGallery.setOnClickListener { openGallery() }

        return barcodeView
    }

    private fun toggleTorch() {
        try {
            if (flashOn) {
                barcodeView.setTorchOff()
                flashOn = false
            } else {
                barcodeView.setTorchOn()
                flashOn = true
            }
        } catch (_: Exception) {
            flashOn = false
            Toast.makeText(this, R.string.scanner_torch_failed, Toast.LENGTH_SHORT).show()
        }
    }

    private fun switchCamera() {
        val targetFacing = if (isFrontCamera) {
            Camera.CameraInfo.CAMERA_FACING_BACK
        } else {
            Camera.CameraInfo.CAMERA_FACING_FRONT
        }
        val targetCameraId = findCameraId(targetFacing)
        if (targetCameraId == null) {
            val messageRes = if (isFrontCamera) {
                R.string.scanner_no_back_camera
            } else {
                R.string.scanner_no_front_camera
            }
            Toast.makeText(this, messageRes, Toast.LENGTH_SHORT).show()
            return
        }

        try {
            if (flashOn) {
                runCatching { barcodeView.setTorchOff() }
                flashOn = false
            }
            barcodeView.pause()
            val cameraSettings = barcodeView.cameraSettings
            cameraSettings.requestedCameraId = targetCameraId
            barcodeView.cameraSettings = cameraSettings
            barcodeView.resume()
            isFrontCamera = !isFrontCamera
        } catch (_: Exception) {
            runCatching { barcodeView.resume() }
            Toast.makeText(this, R.string.scanner_switch_failed, Toast.LENGTH_SHORT).show()
        }
    }

    @Suppress("DEPRECATION")
    private fun findCameraId(facing: Int): Int? {
        return try {
            val count = Camera.getNumberOfCameras()
            for (cameraId in 0 until count) {
                val info = Camera.CameraInfo()
                Camera.getCameraInfo(cameraId, info)
                if (info.facing == facing) return cameraId
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun openGallery() {
        try {
            @Suppress("DEPRECATION")
            val pickImageIntent = Intent(MediaStore.ACTION_PICK_IMAGES).apply {
                type = "image/*"
            }
            startActivityForResult(pickImageIntent, GALLERY_REQUEST)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, R.string.scanner_image_read_failed, Toast.LENGTH_SHORT).show()
        }
    }

    @Deprecated("CaptureActivity 继承自 android.app.Activity，使用系统图片选择器返回 URI")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != GALLERY_REQUEST || resultCode != RESULT_OK) return
        val selectedImage = data?.data
        if (selectedImage == null) {
            Toast.makeText(this, R.string.scanner_image_read_failed, Toast.LENGTH_SHORT).show()
            return
        }
        recognizeImage(selectedImage)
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
                    is ImageScanOutcome.Found -> finishWithResult(outcome.result)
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
        for (pass in 0..1) {
            val source = RGBLuminanceSource(width, height, pixels)
            val binarizer = if (pass == 0) {
                HybridBinarizer(source)
            } else {
                GlobalHistogramBinarizer(source)
            }
            try {
                return reader.decodeWithState(BinaryBitmap(binarizer))
            } catch (_: ReaderException) {
                reader.reset()
            }
        }
        return null
    }

    private fun finishWithResult(result: Result) {
        val resultIntent = Intent().apply {
            putExtra(SCAN_RESULT, result.text)
            putExtra(SCAN_RESULT_FORMAT, result.barcodeFormat.name)
        }
        setResult(RESULT_OK, resultIntent)
        finish()
    }

    override fun onDestroy() {
        imageExecutor.shutdownNow()
        super.onDestroy()
    }

    private sealed interface ImageScanOutcome {
        data class Found(val result: Result) : ImageScanOutcome
        data object NotFound : ImageScanOutcome
        data object ReadError : ImageScanOutcome
    }

    private companion object {
        const val GALLERY_REQUEST = 1001
        const val MAX_IMAGE_SIDE = 2048
        const val SCAN_RESULT = "SCAN_RESULT"
        const val SCAN_RESULT_FORMAT = "SCAN_RESULT_FORMAT"
    }
}
