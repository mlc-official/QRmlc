package com.qrscaner.qrmlc

// 导入必要的 Android 和第三方库
import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.wifi.WifiManager
import android.net.wifi.WifiNetworkSuggestion
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.widget.Button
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
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale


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
    private val STORAGE_PERMISSION_CODE = 1004  // 存储权限请求码（仅 Android 9 及以下）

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

            val scannedContent = result.contents
            
            // 优先判断是否为光猫串码格式：^[0-9A-F]{6}-[0-9A-F]+$
            if (isStandardOpticalModemSN(scannedContent)) {
                // 是标准光猫串码格式，直接保存
                saveSn(scannedContent)
                binding.scannedTv.text = "检测到光猫串码并已保存：\n$scannedContent"
                Toast.makeText(this, "光猫串码已自动保存", Toast.LENGTH_SHORT).show()
            } else if (isValidSTBMacAddress(scannedContent)) {
                // 是机顶盒 MAC 地址，直接保存
                saveStbMac(scannedContent)
                binding.scannedTv.text = "检测到机顶盒 MAC 地址并已保存：\n$scannedContent"
                Toast.makeText(this, "机顶盒 MAC 地址已自动保存", Toast.LENGTH_SHORT).show()
            } else {
                // 不是特定格式，按普通二维码处理
                binding.scannedTv.text = "扫描结果：$scannedContent"
                // 处理扫描结果，"2w" 参数可能表示二维码类型
                val processedResult = handleScanResult(scannedContent, "2w")
                binding.scannedTv.text = processedResult
                Toast.makeText(this, "扫码成功：$scannedContent", Toast.LENGTH_SHORT).show()
            }
        }
    }

    // 保存串码的文件路径（公共下载目录）
    private val snFile: File by lazy {
        // 获取公共 Downloads 目录
        val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        // 创建应用文件夹
        val appDir = File(downloadsDir, "光猫扫码助手")
        if (!appDir.exists()) {
            appDir.mkdirs()
        }
        // 返回文件路径
        File(appDir, "router_sn.txt")
    }

    /**
     * 活动创建时调用
     */
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // 初始化 ViewBinding
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // 请求存储权限（仅 Android 9 及以下）
        checkStoragePermission()

        // 加载并显示已保存的光猫串码
        loadAndDisplaySavedSn()

        // 设置按钮点击事件
        setupButtonClickListeners()
    }

    /**
     * 检查并请求存储权限（仅 Android 9 及以下需要）
     */
    private fun checkStoragePermission() {
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P) {
            // Android 9 及以下需要请求存储权限
            val permissions = mutableListOf<String>()
            
            if (ContextCompat.checkSelfPermission(this, 
                    android.Manifest.permission.WRITE_EXTERNAL_STORAGE) 
                    != PackageManager.PERMISSION_GRANTED) {
                permissions.add(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
                permissions.add(android.Manifest.permission.READ_EXTERNAL_STORAGE)
            }
            
            if (permissions.isNotEmpty()) {
                ActivityCompat.requestPermissions(this,
                    permissions.toTypedArray(),
                    STORAGE_PERMISSION_CODE)
            }
        }
        // Android 10+ 使用作用域存储，无需请求权限即可访问公共目录
    }

    /**
     * 处理权限请求结果
     */
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        
        when (requestCode) {
            STORAGE_PERMISSION_CODE -> {
                if (grantResults.isNotEmpty() && grantResults.all { it == PackageManager.PERMISSION_GRANTED }) {
                    Toast.makeText(this, "存储权限已授予", Toast.LENGTH_SHORT).show()
                    // 权限授予后，重新加载数据
                    loadAndDisplaySavedSn()
                } else {
                    Toast.makeText(this, "存储权限被拒绝，无法保存和查看历史记录", Toast.LENGTH_LONG).show()
                }
            }
            CAMERA_PERMISSION_CODE -> {
                if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                    // 相机权限已授予，启动扫码
                    launchScanner()
                } else {
                    // 相机权限被拒绝
                    val cameraPermissionDeniedInfo = """
                        ❌ 扫码需要相机权限
                        
                        相机权限被拒绝，无法使用扫码功能。
                        
                        🔧 解决方案：
                        1. 点击"扫描二维码"按钮再次请求权限
                        2. 或在系统设置中手动授权相机权限
                    """.trimIndent()

                    binding.scannedTv.text = cameraPermissionDeniedInfo
                    Toast.makeText(this, "相机权限被拒绝，无法扫码", Toast.LENGTH_LONG).show()
                }
            }
            WIFI_PERMISSION_CODE -> {
                if (grantResults.isNotEmpty() && grantResults.all { it == PackageManager.PERMISSION_GRANTED }) {
                    // 权限已授予，继续连接 WiFi
                    connectToWifi()
                } else {
                    // 权限被拒绝，提供详细指导
                    val permissionDeniedInfo = """
                        ❌ WiFi 连接需要位置权限
                        
                        由于 Android 系统限制，连接 WiFi 需要位置权限来扫描可用网络。
                        
                        🔧 解决方案：
                        1. 点击"连接 WiFi"按钮再次请求权限
                        2. 或在系统设置中手动授权位置权限
                        3. 或手动连接 WiFi：
                           - 网络名称：$ssid1
                           - 密码：$password
                    """.trimIndent()

                    binding.scannedTv.text = permissionDeniedInfo
                    Toast.makeText(this, "位置权限被拒绝，无法自动连接 WiFi", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    /**
     * 加载并显示已保存的光猫串码
     */
    private fun loadAndDisplaySavedSn() {
        val savedSn = loadSavedSn()
        if (savedSn != "未获取") {
            binding.savedSnTextView.text = savedSn
        } else {
            binding.savedSnTextView.text = "暂无保存记录"
        }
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

        // 手动添加按钮
        binding.addSnBtn.setOnClickListener {
            showAddSnDialog()
        }

        // 查看历史列表按钮
        binding.historyListBtn.setOnClickListener {
            val intent = Intent(this@MainActivity, HistoryActivity::class.java)
            startActivity(intent)
        }
    }

    /**
     * 显示手动添加光猫串码对话框
     */
    private fun showAddSnDialog() {
        val dialogView = layoutInflater.inflate(R.layout.dialog_add_sn, null)
        val dialog = android.app.AlertDialog.Builder(this)
            .setView(dialogView)
            .create()

        val snInput = dialogView.findViewById<android.widget.EditText>(R.id.snInput)
        val saveBtn = dialogView.findViewById<Button>(R.id.saveBtn)
        val cancelBtn = dialogView.findViewById<Button>(R.id.cancelBtn)

        saveBtn.setOnClickListener {
            val sn = snInput.text?.toString()?.trim()
            if (sn.isNullOrEmpty()) {
                Toast.makeText(this, "请输入内容", Toast.LENGTH_SHORT).show()
            } else if (isStandardOpticalModemSN(sn)) {
                // 标准光猫串码格式
                saveSn(sn)
                dialog.dismiss()
                Toast.makeText(this, "光猫串码已保存", Toast.LENGTH_SHORT).show()
            } else if (isValidSTBMacAddress(sn)) {
                // 机顶盒 MAC 地址格式
                saveStbMac(sn)
                dialog.dismiss()
                Toast.makeText(this, "机顶盒 MAC 地址已保存", Toast.LENGTH_SHORT).show()
            } else if (isValidOpticalModemSN(sn)) {
                // 其他光猫串码格式
                saveSn(sn)
                dialog.dismiss()
                Toast.makeText(this, "光猫串码已保存", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, "格式不正确，请参考格式说明", Toast.LENGTH_SHORT).show()
            }
        }

        cancelBtn.setOnClickListener {
            dialog.dismiss()
        }

        dialog.show()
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
        // 检查相机权限
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
            != PackageManager.PERMISSION_GRANTED) {

            // 显示权限说明
            Toast.makeText(this, "扫码需要相机权限", Toast.LENGTH_SHORT).show()

            // 请求相机权限
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.CAMERA),
                CAMERA_PERMISSION_CODE
            )
            return
        }

        // 权限已授予，启动扫码
        launchScanner()
    }

    /**
     * 启动扫码器（权限已授予）
     */
    private fun launchScanner() {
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

        // 自动保存光猫串码
        saveSn(sn)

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
     * 保存光猫串码到文本文件
     * @param sn 光猫串码
     */
    private fun saveSn(sn: String) {
        try {
            android.util.Log.d("MainActivity", "尝试保存串码：$sn")
            android.util.Log.d("MainActivity", "文件路径：${snFile.absolutePath}")
            android.util.Log.d("MainActivity", "文件存在：${snFile.exists()}")
            
            val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())
            val content = "[$timestamp] [光猫串码] $sn\n"
            
            // 确保父目录存在
            val parentFile = snFile.parentFile
            if (parentFile != null && !parentFile.exists()) {
                val created = parentFile.mkdirs()
                android.util.Log.d("MainActivity", "创建目录结果：$created")
            }
            
            // 如果文件不存在，尝试创建
            if (!snFile.exists()) {
                val created = snFile.createNewFile()
                android.util.Log.d("MainActivity", "创建文件结果：$created")
            }
            
            // 使用 FileOutputStream 追加写入，减少文件锁定
            val outputStream = java.io.FileOutputStream(snFile, true)
            outputStream.write(content.toByteArray(Charsets.UTF_8))
            outputStream.flush()
            outputStream.close()
            
            android.util.Log.d("MainActivity", "保存成功")
            Toast.makeText(this, "光猫串码已保存到文件", Toast.LENGTH_SHORT).show()
            
            // 更新 UI 显示
            loadAndDisplaySavedSn()
        } catch (e: Exception) {
            android.util.Log.e("MainActivity", "保存失败：${e.message}", e)
            Toast.makeText(this, "保存失败：${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    /**
     * 保存机顶盒 MAC 地址到文本文件
     * @param mac MAC 地址
     */
    private fun saveStbMac(mac: String) {
        try {
            val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())
            val content = "[$timestamp] [机顶盒 MAC] $mac\n"
            
            // 使用 FileOutputStream 追加写入，减少文件锁定
            val outputStream = java.io.FileOutputStream(snFile, true)
            outputStream.write(content.toByteArray(Charsets.UTF_8))
            outputStream.flush()
            outputStream.close()
            
            Toast.makeText(this, "机顶盒 MAC 地址已保存到文件", Toast.LENGTH_SHORT).show()
            
            // 更新 UI 显示
            loadAndDisplaySavedSn()
        } catch (e: Exception) {
            Toast.makeText(this, "保存失败：${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * 验证是否为标准光猫串码格式（优先判断）
     * 格式：^[0-9A-F]{6}-[0-9A-F]+$
     * 例如：18AACA-4485118AACA8C4628
     * @param sn 待验证的字符串
     * @return true 如果是标准光猫串码格式
     */
    private fun isStandardOpticalModemSN(sn: String): Boolean {
        if (sn.isBlank()) return false
        
        // 去除首尾空格
        val cleanedSn = sn.trim()
        
        // 标准光猫串码格式：6 位十六进制 + 连字符 + 多个十六进制字符
        val snPattern = Regex("^[0-9A-F]{6}-[0-9A-F]+$", RegexOption.IGNORE_CASE)
        
        return snPattern.matches(cleanedSn)
    }

    /**
     * 验证是否为光猫串码格式（备用判断）
     * 光猫串码格式：18 位，包含连字符，格式如：18AACA-4485118AACA8C4628
     * 前缀 4-6 位字母数字 + 连字符 + 12-14 位字母数字
     * @param sn 待验证的字符串
     * @return true 如果是有效的光猫串码格式
     */
    private fun isValidOpticalModemSN(sn: String): Boolean {
        if (sn.isBlank()) return false
        
        // 去除首尾空格
        val cleanedSn = sn.trim()
        
        // 光猫串码格式：总长度 18 位，包含一个连字符
        // 格式：XXXXXX-XXXXXXXXXXXXXX (6 位 + 连字符 + 12 位)
        // 或更灵活的格式：4-6 位前缀 + 连字符 + 12-14 位后缀
        val snPattern = Regex("^[0-9A-F]{6}-[0-9A-F]+$", RegexOption.IGNORE_CASE)
        
        // 检查是否符合格式
        if (!snPattern.matches(cleanedSn)) {
            return false
        }
        
        // 确保总长度在合理范围内（17-21 位）
        val length = cleanedSn.replace("-", "").length
        return length in 16..25
    }

    /**
     * 验证是否为机顶盒 MAC 地址格式
     * MAC 地址格式：XX:XX:XX:XX:XX:XX 或 XX-XX-XX-XX-XX-XX（12 个十六进制字符）
     * @param mac 待验证的字符串
     * @return true 如果是有效的 MAC 地址格式
     */
    private fun isValidSTBMacAddress(mac: String): Boolean {
        if (mac.isBlank()) return false
        
        // 去除空格
        val cleanedMac = mac.replace("\\s".toRegex(), "").uppercase()
        
        // MAC 地址格式：12 位十六进制字符，可能用冒号或连字符分隔
        val macPatternColon = Regex("^[0-9A-F]{2}(:[0-9A-F]{2}){5}$")  // XX:XX:XX:XX:XX:XX
        val macPatternDash = Regex("^[0-9A-F]{2}(-[0-9A-F]{2}){5}$")   // XX-XX-XX-XX-XX-XX
        val macPatternPlain = Regex("^[0-9A-F]{12}$")                   // XXXXXXXXXXXX
        
        return macPatternColon.matches(cleanedMac) || 
               macPatternDash.matches(cleanedMac) || 
               macPatternPlain.matches(cleanedMac)
    }

    /**
     * 从文本文件加载最新的光猫串码
     */
    private fun loadSavedSn(): String {
        return try {
            // 详细日志
            android.util.Log.d("MainActivity", "尝试读取文件：${snFile.absolutePath}")
            android.util.Log.d("MainActivity", "文件存在：${snFile.exists()}")
            android.util.Log.d("MainActivity", "文件长度：${snFile.length()}")
            android.util.Log.d("MainActivity", "文件可读：${snFile.canRead()}")
            android.util.Log.d("MainActivity", "父目录存在：${snFile.parentFile?.exists()}")
            
            if (snFile.exists() && snFile.length() > 0) {
                // 尝试多次读取，避免文件被占用时失败
                var lines: List<String>? = null
                var retryCount = 0
                val maxRetries = 3
                
                while (retryCount < maxRetries && lines == null) {
                    try {
                        // 使用 FileInputStream 读取，减少文件锁定
                        val inputStream = java.io.FileInputStream(snFile)
                        val reader = java.io.BufferedReader(java.io.InputStreamReader(inputStream, "UTF-8"))
                        lines = reader.readLines()
                        reader.close()
                        inputStream.close()
                        android.util.Log.d("MainActivity", "成功读取 ${lines.size} 行")
                    } catch (e: java.io.IOException) {
                        android.util.Log.e("MainActivity", "读取失败 (尝试 ${retryCount + 1}/$maxRetries): ${e.message}")
                        retryCount++
                        if (retryCount < maxRetries) {
                            // 等待 100ms 后重试
                            Thread.sleep(100)
                        } else {
                            throw e
                        }
                    }
                }
                
                if (lines != null && lines.isNotEmpty()) {
                    val lastLine = lines.last()
                    // 提取串码部分（去掉时间戳）
                    val sn = lastLine.substringAfter("] ").trim()
                    if (sn.isNotEmpty()) {
                        android.util.Log.d("MainActivity", "读取到串码：$sn")
                        return sn
                    } else {
                        android.util.Log.w("MainActivity", "最后一行为空")
                    }
                } else {
                    android.util.Log.w("MainActivity", "文件为空")
                }
            } else {
                android.util.Log.w("MainActivity", "文件不存在或长度为 0")
            }
            "未获取"
        } catch (e: Exception) {
            // 记录错误但不显示 Toast，避免频繁弹窗
            android.util.Log.e("MainActivity", "读取文件失败：${e.message}", e)
            "未获取"
        }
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