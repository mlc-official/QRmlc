package com.qrscaner.qrmlc

// 导入必要的 Android 和第三方库
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.wifi.WifiManager
import android.net.wifi.WifiNetworkSuggestion
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.MultiFormatWriter
import com.google.zxing.WriterException
import com.google.zxing.common.BitMatrix
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import com.qrscaner.qrmlc.databinding.ActivityMainBinding


/**
 * 主活动类 - 二维码扫描和 WiFi 连接功能
 * 主要功能：
 * 1. 扫描二维码并解析光猫配置信息
 * 2. 连接 WiFi 网络
 * 3. 复制解析结果到剪贴板
 * 4. 生成WiFi二维码
 */
class MainActivity : AppCompatActivity() {
    // ViewBinding 实例，用于访问布局中的视图
    private lateinit var binding: ActivityMainBinding

    // 权限请求码常量
    private val CAMERA_PERMISSION_CODE = 1001  // 相机权限请求码
    private val WIFI_PERMISSION_CODE = 1003   // WiFi 权限请求码

    // WiFi 权限回调函数
    private var wifiPermissionCallback: ((Boolean) -> Unit)? = null

    // 标记回调是否已注册
    private var isCallbackRegistered = false

    // 光猫配置信息变量，初始值为默认提示文本
    private var ssid1 = "未获取"        // WiFi 名称
    private var password = "未获取"      // WiFi 密码
    private var useradminpw = "未获取"   // 管理员配置密码
    private var model = "未获取"         // 光猫型号
    private var sn = "未获取"            // 光猫序列号

    // 注册扫码回调（ZXing 推荐的方式）
    private val barcodeLauncher = registerForActivityResult(ScanContract()) { result ->
        if (result.contents == null) {
            // 用户取消扫码
            Toast.makeText(this, "扫码取消", Toast.LENGTH_SHORT).show()
        } else {
            // 扫码成功，隐藏之前的二维码图片
            binding.qrCodeImageView.visibility = android.view.View.GONE

            // 显示结果
            binding.scannedTv.text = "扫描结果：${result.contents}"
            // 处理扫描结果，"2w" 参数可能表示二维码类型
            val processedResult = handleScanResult(result.contents, "2w")
            binding.scannedTv.text = processedResult
            Toast.makeText(this, "扫码成功：${result.contents}", Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * 活动创建时调用
     */
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // 初始化 ViewBinding
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // 设置按钮点击事件
        setupButtonClickListeners()
    }

    /**
     * 设置按钮点击事件
     */
    private fun setupButtonClickListeners() {
        // 扫描二维码按钮
        binding.scanBtn.setOnClickListener {
            startScan()
        }

        // 生成WiFi二维码按钮
        binding.generateQrBtn.setOnClickListener {
            generateWifiQrCode()
        }

        // 连接WiFi按钮
        binding.connect.setOnClickListener {
            connectToWifi()
        }

        // 复制按钮
        binding.copyAll.setOnClickListener {
            copyAllInfo()
        }
        binding.copySsid1.setOnClickListener {
            copyText(ssid1, "WiFi名称")
        }
        binding.copyUseradminpw.setOnClickListener {
            copyText(useradminpw, "登录密码")
        }
        binding.copyPassword.setOnClickListener {
            copyText(password, "WiFi密码")
        }
        binding.copySn.setOnClickListener {
            copyText(sn, "光猫串码")
        }
        binding.copymodelSn.setOnClickListener {
            copyModelAndSn()
        }
    }

    /**
     * 生成WiFi二维码
     */
    private fun generateWifiQrCode() {
        // 检查是否已获取WiFi信息
        if (ssid1 == "未获取" || password == "未获取") {
            Toast.makeText(this, "请先扫描二维码获取WiFi信息", Toast.LENGTH_SHORT).show()
            return
        }

        try {
            // 生成WiFi连接字符串（标准格式）
            val wifiConfig = "WIFI:S:$ssid1-5G;T:WPA;P:$password;;"

            // 生成二维码图片
            val qrCodeBitmap = generateQRCode(wifiConfig, 400, 400)

            if (qrCodeBitmap != null) {
                // 显示二维码图片
                binding.qrCodeImageView.setImageBitmap(qrCodeBitmap)
                binding.qrCodeImageView.visibility = android.view.View.VISIBLE

                // 显示WiFi信息
                val qrCodeInfo = """
                    📱 WiFi二维码已生成
                    
                    📶 WiFi名称：$ssid1
                    🔑 WiFi密码：$password
                    
                    使用其他设备扫描上方二维码即可连接WiFi
                """.trimIndent()

                binding.scannedTv.text = qrCodeInfo

                Toast.makeText(this, "WiFi二维码生成成功，可被其他设备扫描", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, "二维码生成失败", Toast.LENGTH_SHORT).show()
            }

        } catch (e: Exception) {
            Toast.makeText(this, "二维码生成失败：${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * 生成二维码图片
     * @param content 二维码内容
     * @param width 图片宽度
     * @param height 图片高度
     * @return 二维码Bitmap
     */
    private fun generateQRCode(content: String, width: Int, height: Int): Bitmap? {
        return try {
            val hints = HashMap<EncodeHintType, Any>()
            hints[EncodeHintType.CHARACTER_SET] = "UTF-8"
            hints[EncodeHintType.MARGIN] = 1

            val bitMatrix: BitMatrix = MultiFormatWriter().encode(
                content,
                BarcodeFormat.QR_CODE,
                width,
                height,
                hints
            )

            val pixels = IntArray(width * height)
            for (y in 0 until height) {
                for (x in 0 until width) {
                    pixels[y * width + x] = (if (bitMatrix.get(x, y)) 0xFF000000 else 0xFFFFFFFF).toInt()
                }
            }

            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            bitmap.setPixels(pixels, 0, width, 0, 0, width, height)
            bitmap

        } catch (e: WriterException) {
            null
        }
    }

    /**
     * 开始扫码
     */
    private fun startScan() {
        val options = ScanOptions()

        // 使用自定义扫描Activity（支持相册扫码）
        options.setCaptureActivity(CustomScannerActivity::class.java)

        options.setDesiredBarcodeFormats(
            ScanOptions.QR_CODE +
                    ScanOptions.CODE_128 +
                    ScanOptions.EAN_13
        )

        options.setPrompt("对准扫描框")
        options.setCameraId(0)
        options.setBeepEnabled(true)

        barcodeLauncher.launch(options)
    }

    /**
     * 连接WiFi
     */
    private fun connectToWifi() {
        // 检查WiFi信息是否已获取
        if (ssid1 == "未获取" || password == "未获取") {
            Toast.makeText(this, "请先扫描二维码获取WiFi信息", Toast.LENGTH_SHORT).show()
            return
        }

        // 检查WiFi权限（Android 6.0+需要位置权限连接WiFi）
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
            != PackageManager.PERMISSION_GRANTED) {

            // 显示详细的权限说明
            Toast.makeText(this, "WiFi连接需要位置权限来扫描可用网络", Toast.LENGTH_LONG).show()

            // 请求权限
            ActivityCompat.requestPermissions(
                this,
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                ),
                WIFI_PERMISSION_CODE
            )
            return
        }

        // 连接WiFi逻辑
        try {
            val wifiManager = applicationContext.getSystemService(WIFI_SERVICE) as WifiManager

            // 检查WiFi是否已启用
            if (!wifiManager.isWifiEnabled) {
                Toast.makeText(this, "请先开启WiFi功能", Toast.LENGTH_SHORT).show()
                return
            }

            val suggestion = WifiNetworkSuggestion.Builder()
                .setSsid("$ssid1-5G")
                .setWpa2Passphrase(password)
                .setIsAppInteractionRequired(true) // 需要用户交互
                .build()

            val status = wifiManager.addNetworkSuggestions(listOf(suggestion))

            if (status == WifiManager.STATUS_NETWORK_SUGGESTIONS_SUCCESS) {
                Toast.makeText(this, "WiFi连接请求已发送，请检查通知栏确认连接", Toast.LENGTH_LONG).show()
            } else {
                // 提供手动连接指导
                val manualConnectInfo = """
                    WiFi连接失败，请手动连接：
                    
                    1. 打开手机设置
                    2. 进入WiFi设置
                    3. 选择网络：$ssid1
                    4. 输入密码：$password
                """.trimIndent()

                binding.scannedTv.text = manualConnectInfo
                Toast.makeText(this, "WiFi连接失败，已显示手动连接指导", Toast.LENGTH_LONG).show()
            }

        } catch (e: Exception) {
            Toast.makeText(this, "WiFi连接异常：${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * 处理权限请求结果
     */
    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)

        when (requestCode) {
            WIFI_PERMISSION_CODE -> {
                if (grantResults.isNotEmpty() && grantResults.all { it == PackageManager.PERMISSION_GRANTED }) {
                    // 权限已授予，继续连接WiFi
                    connectToWifi()
                } else {
                    // 权限被拒绝，提供详细指导
                    val permissionDeniedInfo = """
                        ❌ WiFi连接需要位置权限
                        
                        由于Android系统限制，连接WiFi需要位置权限来扫描可用网络。
                        
                        🔧 解决方案：
                        1. 点击"连接WiFi"按钮再次请求权限
                        2. 或在系统设置中手动授权位置权限
                        3. 或手动连接WiFi：
                           - 网络名称：$ssid1
                           - 密码：$password
                    """.trimIndent()

                    binding.scannedTv.text = permissionDeniedInfo
                    Toast.makeText(this, "位置权限被拒绝，无法自动连接WiFi", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    /**
     * 处理扫描结果
     * @param rawText 扫描到的原始文本
     * @param format 条码格式
     * @return 格式化后的结果字符串
     */
    private fun handleScanResult(rawText: String, format: String): String {
        return try {
            // 优先解析光猫配置链接（核心需求）
            if (rawText.contains("download.189cube.com") && rawText.contains("ssid1") && rawText.contains("sn")) {
                parseGponLink(rawText)
            }
            // 其他文本/条码：仅格式化展示，不跳转
            else {
                when (format) {
                    "QR_CODE" -> "二维码文本内容：\n$rawText"
                    "EAN_13", "EAN_8", "UPC_A" -> "商品条码（$format）：\n$rawText"
                    "CODE_128" -> "物流条码（CODE_128）：\n$rawText"
                    else -> "未知条码类型（$format）：\n$rawText"
                }
            }
        } catch (e: Exception) {
            "文本解析失败：${e.message}\n原始内容：$rawText"
        }
    }

    /**
     * 解析光猫配置链接
     * @param link 包含光猫配置信息的 URL 链接
     * @return 格式化后的光猫配置信息字符串
     */
    private fun parseGponLink(link: String): String {
        // 分割 URL，获取参数部分（? 后面的内容）
        val paramPart = link.split("?").getOrElse(1) { "" }

        // 分割参数，获取键值对
        val params = paramPart.split("&")

        // 解析各个参数
        for (param in params) {
            val keyValue = param.split("=")
            if (keyValue.size == 2) {
                when (keyValue[0]) {
                    "ssid1" -> ssid1 = keyValue[1]
                    "password" -> password = keyValue[1]
                    "useradminpw" -> useradminpw = keyValue[1]
                    "model" -> model = keyValue[1]
                    "sn" -> sn = keyValue[1]
                }
            }
        }

        // 返回格式化后的结果
        return """
            📱 光猫配置信息解析成功
            
            📶 WiFi名称：$ssid1
            🔑 WiFi密码：$password
            🔐 登录密码：$useradminpw
            📺 光猫型号：$model
            🔢 光猫串码：$sn
            
            点击下方按钮可连接WiFi或生成二维码
        """.trimIndent()
    }

    /**
     * 复制文本到剪贴板
     * @param text 要复制的文本
     * @param label 文本标签（用于提示）
     */
    private fun copyText(text: String, label: String) {
        ClipboardUtils.copyTextToClipboard(this, text, "扫描结果")
        Toast.makeText(this, "$label: $text", Toast.LENGTH_SHORT).show()
    }

    /**
     * 复制全部光猫信息
     */
    private fun copyAllInfo() {
        val allInfo = """
            WiFi名称：$ssid1
            WiFi密码:   $password
            配置密码:   $useradminpw
            光猫型号:   $model
            光猫串码:   $sn
        """.trimIndent()
        ClipboardUtils.copyTextToClipboard(this, allInfo, "扫描结果")
        Toast.makeText(this, allInfo, Toast.LENGTH_SHORT).show()
    }

    /**
     * 复制光猫型号和序列号
     */
    private fun copyModelAndSn() {
        val modelSn = """
            光猫型号:   $model
            光猫串码:   $sn
        """.trimIndent()
        ClipboardUtils.copyTextToClipboard(this, modelSn, "扫描结果")
        Toast.makeText(this, modelSn, Toast.LENGTH_SHORT).show()
    }
}