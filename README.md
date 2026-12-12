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

## 协议破解（真机抓包验证，已完整还原视频流）

在 root 的 Android 手机上用内置 tcpdump 抓取原厂 App（`com.js.jshome`）与设备的通信，
从 45MB pcap 中完整还原了视频流协议，并成功把 2353 帧重组为可正常显示的 JPEG 图片。

### 确认的协议细节

- 设备热点网关：`192.168.0.123`（实测；静态分析推测的 `192.168.10.123` 未出现）
- **视频通道**：UDP 端口 **8031**，设备 → 手机单向推流
  - 每包 = 24 字节头 + JPEG 分片；典型分片 1460 字节
  - 帧头：`66 [type] 01 01 .. .. 80 02 e0 01 [seq_lo][seq_hi] .. .. .. .. .. ..`
    - `byte0` 固定 `0x66`
    - `byte1` 帧类型：`0x01` 帧开始 / `0x03` 帧数据 / `0x02` 帧结束
    - `byte8-9` = `0x0280`（640），`byte10-11` = `0x01e0`（480）：视频分辨率 640×480
    - `byte12-13`：分片序号
  - 从偏移 24 起的 payload 拼接后是一帧完整 JPEG（`FF D8 FF DB ... FF D9`）
  - 实测约 16 fps，每帧 15–18KB
- **心跳**：手机 → 设备 UDP 8031，24 字节 `99 99 01 00` + 20×`00`（魔数 `0x9999`），周期性发送以维持视频流
- **设备发现**：UDP 50000，24/88 字节广播帧，同样以 `99 99 17 10 ...` 开头
- DNS 端口 53 的 `connectivitycheck.gstatic.com` 是 Android 联网检测，与协议无关

### 本工程的实现

`MjpegReceiver.java` 用原生 `DatagramSocket` 接收 UDP 8031 流，按 `0x01/0x03/0x02` 帧类型
重组 JPEG，解析 SOF0 标记取宽高，通过 JS 桥 `window.onDeviceFrame(dataUrl,w,h)` 推给 WebView 显示。
分享同一 socket 周期性发送 `0x9999` 心跳。界面「设备 WiFi」页填入设备 IP（默认 `192.168.0.123`）
点连接即可看实时画面、拍照。

### 静态分析补充线索（对 base.apk）

原生库 `libjescamera.so` 内置 ffmpeg，另有命令常量族 `CMD_SET_LAMP`、`CMD_SET_CAMERA_RESOLUTION`、
`CMD_SET_VIDEO_FORMAT`、`CMD_SET_AP/STA`、`CMD_GET_BATTERY` 等；JNI 入口 `nativeCmdSetToothCleanLed` 等。
摄像头控制命令（灯光/拍照/分辨率）的具体字节尚未在抓包中捕获到（点击按钮时设备未回命令包），
`MjpegReceiver.sendCommand()` 保留了基于 `0x9999` 魔数的通用命令构造，待后续抓包补全。
