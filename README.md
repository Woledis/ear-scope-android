# 耳镜助手 · 简洁版（Android）

一个简洁的可视耳镜 / 掏耳勺配套 App 源码。原分析对象 `base.apk` 是 JesHome Smart Ear Scope，其画面通过设备 WiFi 热点 + 私有协议传输，网页无法直接解码。本工程保留「看画面 / 拍照 / 录像 / 相册回看」的核心体验，画面来源支持演示画面、本机摄像头、本地视频三种，并保留设备 WiFi 的连接界面。

## 功能

- **画面来源**：演示画面（程序生成模拟内窥视图）、本机摄像头、本地视频文件、设备 WiFi（界面预留）
- **画面调节**：亮度、缩放、镜像、旋转、补光开关
- **拍摄**：拍照（保存到系统相册 `Pictures/EarScope`）、录像（保存到本次会话相册，可下载）
- **相册**：缩略图回看、暂停播放、下载、删除

## 目录结构

```
app/src/main/
├── assets/index.html                  # 界面与交互逻辑（HTML/CSS/JS）
├── java/com/example/earscope/MainActivity.java   # 原生壳：WebView、权限、文件选择、相册保存
├── res/                               # 主题与字符串
└── AndroidManifest.xml
```

## 编译

用 Android Studio 打开本目录，等待 Gradle 同步完成后：

- 菜单 `Build > Build Bundle(s) / APK(s) > Build APK(s)` 生成调试版 APK
- 产物在 `app/build/outputs/apk/debug/app-debug.apk`

命令行（需本机已配置 Android SDK）：

```bash
./gradlew assembleDebug
```

要求：JDK 17、Android SDK Platform 34、Gradle 8.5+（Android Studio 会自动处理 SDK 与 Gradle）。

## 说明

- 无第三方依赖，仅使用系统 WebView，体积小。
- 摄像头权限在首次使用时申请；拒绝后仍可使用演示画面与本地视频。
- 本工具仅用于个人日常观察，不作医疗诊断用途；单次使用建议不超过 30 分钟，避免深入耳道或触碰鼓膜。

## 自动编译

仓库带 GitHub Actions 工作流（`.github/workflows/build.yml`）：每次 push 到 main，或手动触发 Actions，都会在云端编译出 APK 并作为 Artifact 提供下载。在 Actions 页面下载 `earscope-debug-apk` 即可安装。

## 协议逆向进展（对 base.apk 的静态分析）

对原厂 JesHome APK 做了静态分析，得到以下确定线索：

- 设备热点默认网关：`192.168.10.123`（备选 `192.168.0.123`）
- 原生库 `libjescamera.so` / `libmlcamera-2.5.so` 内置 ffmpeg，支持 **RTSP / H.264 / MJPEG / YUYV** 视频格式
- 固件内置示例拉流地址：`rtsp://10.10.10.254:554/live`
- 命令魔数 `0x9999`，命令常量族：
  `CMD_SET_LAMP`（灯光）、`CMD_SET_CAMERA_RESOLUTION`（分辨率）、`CMD_SET_VIDEO_FORMAT`（视频格式）、`CMD_SET_AP` / `CMD_SET_STA`（WiFi 模式）、`CMD_SET_WIFI_NAME` / `CMD_SET_WIFI_PASSWORD`（改 WiFi 名/密码）、`CMD_SET_REBOOT` / `CMD_SET_SHUTDOWN`（重启/关机）、`CMD_GET_BATTERY`（电量）、`CMD_GET_MAC` 等
- JNI 命令入口：`nativeCmdSetToothCleanLed`（灯光）、`nativeCmdSetLevel`、`nativeCmdSetChannel`、`nativeCmdSetPassword` 等 40 余个
- 命令调用中出现数值 `50000`（超时或端口）和 `154`

本工程据此实现了 `DeviceProbe`：连接设备热点后自动探测常见网关、端口（80/8080/554/8888/50000）和 MJPEG 路径。若设备使用标准 MJPEG 流，可直接接入播放。`buildCommand()` 给出了基于 `0x9999` 魔数的私有命令帧雏形。

**边界说明**：私有视频流的具体字节格式编码在原生库内部，静态分析无法得到完整帧结构。要真正对接私有协议，需要在手机上抓包（连接热点后用抓包工具记录 App 与设备间的 UDP/TCP 数据），据此还原帧头、校验和字段名。这一步需要一台真实设备和抓包数据。
