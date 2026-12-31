# QRmlc（光猫扫码助手）

一个面向光猫/机顶盒装维场景的 Android 工具：

- 扫描光猫配置二维码，解析 WiFi 名称、密码、登录密码、光猫型号和串码
- 自动识别光猫配置、光猫串码与机顶盒 MAC，保存到应用私有历史记录；光猫配置会完整保留 WiFi 名称、密码、登录密码、型号和串码
- 复制字段、复制全部配置，生成标准 WiFi 二维码
- 扫描到光猫串码或机顶盒 MAC 后自动转换为 CODE 128 条形码展示，也支持手动输入串码或 MAC 生成
- 通过系统 `WifiNetworkSuggestion` 提交 WPA2 WiFi 连接建议
- 扫码页基于 CameraX + ZXing，支持 QR、Data Matrix、Aztec、PDF417、CODE 128/39/93、ITF、Codabar、EAN-13/8、UPC-A/E，并支持双指捏合缩放预览
- 相册选图识别（系统 Photo Picker，后台解码，自动旋转/反色与降采样）
- 简洁工具风界面，支持浅色 / 深色主题
- 历史记录支持搜索、按类型筛选、复制、删除（可撤销）、清空，同一记录重复保存会更新时间并置顶；光猫配置按完整配置内容去重，可在历史中回看并复制

## 环境与构建

项目使用 Gradle Wrapper 9.2.1、Android Gradle Plugin 9.0.0、Kotlin（AGP 内置）与 Material 3。
`compileSdk` 为 API 36.1，`minSdk` 为 33，`targetSdk` 为 36。

```powershell
.\gradlew.bat :app:assembleDebug
.\gradlew.bat :app:testDebugUnitTest
.\gradlew.bat :app:lintDebug
.\gradlew.bat :app:assembleRelease
.\gradlew.bat :app:bundleRelease
```

Debug APK 输出在 `app/build/outputs/apk/debug/app-debug.apk`。

## Release 签名

Release 构建会读取项目根目录的 `keystore.properties`（本机文件，已从 Git 忽略）。首次配置时复制 `keystore.properties.example`，填写密钥路径、别名和密码，并把签名密钥放在已忽略的 `signing/` 目录中。

```properties
storeFile=signing/qrmlc-release.jks
storePassword=你的密钥库密码
keyAlias=qrmlc-release
keyPassword=你的密钥密码
```

配置完成后：

- `.\gradlew.bat :app:assembleRelease` 生成已签名 APK：`app/build/outputs/apk/release/app-release.apk`
- `.\gradlew.bat :app:bundleRelease` 生成已签名 AAB：`app/build/outputs/bundle/release/app-release.aab`

`signing/`、`keystore.properties`、APK 和 AAB 均不会提交到 Git。签名密钥与密码必须离线备份；密钥丢失后将无法用同一签名发布应用更新。

## 代码结构

| 路径 | 职责 |
| --- | --- |
| `app/src/main/java/com/qrscaner/qrmlc/MainActivity.kt` | 首页交互、相机权限、扫码入口、复制与手动添加 |
| `app/src/main/java/com/qrscaner/qrmlc/CustomScannerActivity.kt` | CameraX 扫码页、手电筒、摄像头切换、相册识别 |
| `app/src/main/java/com/qrscaner/qrmlc/HistoryActivity.kt` | 历史记录列表 |
| `app/src/main/java/com/qrscaner/qrmlc/ui/MainViewModel.kt` | 首页状态、WiFi 二维码、串码条形码、连接建议与保存协调 |
| `app/src/main/java/com/qrscaner/qrmlc/data/` | DataStore 历史仓库与记录模型 |
| `app/src/main/java/com/qrscaner/qrmlc/domain/ScanInputParser.kt` | 纯 Kotlin 的光猫链接/串码/MAC 解析规则 |
| `app/src/main/java/com/qrscaner/qrmlc/domain/WifiQrPayloadBuilder.kt` | 纯 Kotlin 的 WiFi 二维码文本生成与 WPA2 口令校验 |
| `app/src/main/java/com/qrscaner/qrmlc/domain/Code128BarcodeEncoder.kt` | 纯 Kotlin/ZXing 的 CODE 128 条形码编码 |

## 关键约定

- 光猫配置链接仅接受 `http/https` 且主机名为 `download.189cube.com` 的地址；参数名大小写不敏感并兼容常见别名（`ssid1`/`ssid`、`password`/`passwd`/`wifi_password`/`wifipassword`、`useradminpw`/`adminpw`/`admin_password`/`adminpassword`、`model`/`device_model`/`devicemodel`、`sn`/`serial_number`/`serialnumber`）。参数值按 UTF-8 容错解码：`+` 按字面字符处理，合法的 `%XX` 正常解码，非法或不完整的 `%` 转义按字面保留；未编码的空格、`&`、`#` 保留在参数值中。光猫串码按与手动输入相同的规则校验格式并统一转为大写。
- 光猫串码规则为 6 位十六进制前缀 + `-` + 至少 1 位十六进制字符，保存时统一转为大写。
- 首页“串码 / MAC 条形码”卡片会自动展示当前扫描到的光猫串码或机顶盒 MAC；也可点击“手动输入”输入任意受支持格式的串码或 MAC 后生成。手动输入只影响条形码展示，不修改当前扫码信息或历史记录。重新扫码、清空内容或进入普通二维码场景时会移除旧条形码。
- MAC 地址支持冒号、短横线、空格分隔及 12 位纯十六进制，统一规范化为大写冒号形式。
- WiFi 二维码使用传入的 SSID，不追加 `-5G` 等后缀。WPA2 连接建议要求 8~63 位可打印 ASCII 密码；开放网络会生成无密码二维码并显示手动连接指引。
- 历史记录与备份：DataStore 位于应用私有目录，应用禁用云备份与设备间迁移。

## 隐私与权限

应用只声明以下权限：

- `CAMERA`：首次扫码时按需申请
- `ACCESS_WIFI_STATE`、`CHANGE_WIFI_STATE`：查询 WiFi 状态及提交网络建议

不再申请定位、附近 WiFi 设备、媒体读取、存储或修改系统设置权限。复制的密码和串码会标记为敏感剪贴板内容。

## 已知限制

- 自动 WiFi 连接使用系统网络建议 API，最终是否连接由系统决定；提交失败或开放网络会回退到手动连接指引。
- 相机预览页面为了保持取景框方向固定为竖屏；Android 16 大屏设备可能忽略方向限制。
- 发布前仍应使用真实设备回归测试相机扫码、相册识别和 WiFi 连接建议。
