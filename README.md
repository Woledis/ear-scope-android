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

## 直连设备

如需真正连接 JesHome / MZ Endoscope 类设备，需要私有视频流协议资料（原生库 `libjescamera.so` 内有相关命令实现）。拿到协议后可在 `MainActivity` 中用原生Socket接收并渲染视频流，替换掉当前的演示画面源。
