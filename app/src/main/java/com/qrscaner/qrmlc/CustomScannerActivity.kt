package com.qrscaner.qrmlc

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.provider.MediaStore
import android.widget.LinearLayout
import android.widget.Toast
import com.google.zxing.BinaryBitmap
import com.google.zxing.MultiFormatReader
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.journeyapps.barcodescanner.CaptureActivity
import com.journeyapps.barcodescanner.DecoratedBarcodeView

class CustomScannerActivity : CaptureActivity() {
    // 按钮
    private lateinit var btnFlashlight: LinearLayout
    private lateinit var btn_switch: LinearLayout
    private lateinit var btn_back: LinearLayout

    private lateinit var btn_gallery: LinearLayout
    var isFrontCamera = false
    // 手电筒管理器
    // 权限请求码
    private var flash_state = 0
    // 相册请求码
    private val GALLERY_REQUEST = 1001
    override fun initializeContent(): DecoratedBarcodeView {
        // 设置自定义布局

        setContentView(R.layout.activity_custom_scanner)
        btnFlashlight = findViewById(R.id.btn_flashlight)
        btn_back = findViewById(R.id.btn_back)
        btn_switch = findViewById(R.id.btn_switch_camera)
        btn_gallery = findViewById(R.id.btn_gallery)
        val barcodeView: DecoratedBarcodeView = findViewById(R.id.zxing_barcode_scanner)
        btnFlashlight.setOnClickListener {
            if (flash_state == 0){
                barcodeView.barcodeView.setTorch(true)
                flash_state = 1
            }
            else
            {
                barcodeView.barcodeView.setTorch(false)
                flash_state = 0
            }
        }
//        返回按钮
        btn_back.setOnClickListener {
            finish()
        }
//        切换摄像头按钮
        btn_switch.setOnClickListener {
            val cameraSettings = barcodeView.barcodeView.cameraSettings
            if (isFrontCamera == false){
                cameraSettings.requestedCameraId = 1
                isFrontCamera = true
            }
            else
            {
                cameraSettings.requestedCameraId = 0
                isFrontCamera = false
            }
            barcodeView.pause()
            barcodeView.barcodeView.cameraSettings = cameraSettings
            barcodeView.resume()


        }
//        相册按钮
        btn_gallery.setOnClickListener {
            openGallery()

        }


        return barcodeView

    }

    //    打开相册
    private fun openGallery() {
        val intent = Intent(Intent.ACTION_PICK, MediaStore.Images.Media.EXTERNAL_CONTENT_URI)
        intent.type = "image/*"
        startActivityForResult(intent, GALLERY_REQUEST)
    }

    //    处理相册选择结果
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)

        if (requestCode == GALLERY_REQUEST && resultCode == RESULT_OK && data != null) {
            val selectedImageUri: Uri? = data.data

            if (selectedImageUri != null) {
                try {
                    val bitmap = MediaStore.Images.Media.getBitmap(contentResolver, selectedImageUri)
                    val qrResult = scanQRFromBitmap(bitmap)

                    if (qrResult.isNotEmpty()) {
                        val resultIntent = Intent()
                        resultIntent.putExtra("SCAN_RESULT", qrResult)
                        setResult(RESULT_OK, resultIntent)
                        finish()
                    }
                    else
                    {
                        Toast.makeText(this, "未检测到二维码", Toast.LENGTH_SHORT).show()
                    }

                }
                catch (e: Exception)
                {
                    Toast.makeText(this, "图片读取失败", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    //    从图片中扫描二维码
    private fun scanQRFromBitmap(bitmap: Bitmap): String {
        return try {
            val width = bitmap.width
            val height = bitmap.height
            val pixels = IntArray(width * height)
            bitmap.getPixels(pixels, 0, width, 0, 0, width, height)

            val source = RGBLuminanceSource(width, height, pixels)
            val binaryBitmap = BinaryBitmap(HybridBinarizer(source))

            val reader = MultiFormatReader()
            val result = reader.decode(binaryBitmap)

            result.text
        }
        catch (e: Exception)
        {
            ""
        }
    }

}