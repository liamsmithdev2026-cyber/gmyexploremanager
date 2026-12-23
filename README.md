# GMY Explore Manager（GMY 文件管理）技术架构与开发者完整文档

> **文档定位**：本文档面向**人类开发者**与**后续接手的 AI 编程助手**，全面拆解本仓库（`gmyexploremanager`）的工程构建方式、第三方依赖矩阵、单 Activity 架构、核心子系统实现原理，并重点提供 **SLRC v1.0 / v1.1 超级互动字幕 JSON 协议、章节跳播循环引擎、词级卡拉 OK 索引规范与二进制媒体内嵌机制** 的零遗漏完整规范。

---

## 目录

1. [项目概览与基本配置](#1-项目概览与基本配置)
2. [工程模块与源码目录全景](#2-工程模块与源码目录全景)
3. [开发环境、依赖与构建指南](#3-开发环境依赖与构建指南)
4. [核心业务架构与四大组件配置](#4-核心业务架构与四大组件配置)
5. [核心功能模块实现拆解](#5-核心功能模块实现拆解)
6. [SLRC v1.0 / v1.1 超级互动字幕 JSON 完整协议规范（AI 开发必读）](#6-slrc-v10--v11-超级互动字幕-json-完整协议规范ai-开发必读)
7. [SLRC 章节跳播循环、防抢词微调与多色进度条核心引擎](#7-slrc-章节跳播循环防抢词微调与多色进度条核心引擎)
8. [SLRC 视图交互、媒体容器内嵌与离线持久化链路](#8-slrc-视图交互媒体容器内嵌与离线持久化链路)
9. [SLRC v1.1 完整合法 JSON 示例模板与校验清单](#9-slrc-v11-完整合法-json-示例模板与校验清单)

---

## 1. 项目概览与基本配置

`GMY Explore Manager` 是一款 **100% 离线单机优先、纯 Jetpack Compose 构建的 Android 全能文件管理器与多媒体学习工作台**。它将全盘存储管理、Root/Shizuku 穿透、免解压虚拟压缩包浏览、LocalSend 局域网/蓝牙/Web 跨设备快传、高强度安全加密库（`.gmyenc`）、离线 PDF/文档/大图查看编辑、以及专为精听和语言学习打造的 **SLRC 超级字幕音视频播放器** 深度集成在单一应用内。

### 核心工程参数

| 配置项                          | 实际值                                                       | 来源文件                                      |
| ------------------------------- | ------------------------------------------------------------ | --------------------------------------------- |
| **Root Project Name**           | `gmyexploremanager`                                          | `settings.gradle.kts`                         |
| **Application ID**              | `com.gmy.exploremanager`                                     | `app/build.gradle.kts`                        |
| **Version**                     | `versionCode = 1`, `versionName = "1.0"`                     | `app/build.gradle.kts`                        |
| **SDK 版本**                    | `minSdk = 26` (Android 8.0), `targetSdk = 35` (Android 15), `compileSdk = 35` | `app/build.gradle.kts`                        |
| **Gradle Wrapper**              | `8.x / 9.8.2` (`gradle-9.8.2-bin.zip`)                       | `gradle/wrapper/gradle-wrapper.properties`    |
| **Android Gradle Plugin (AGP)** | `8.7.2`                                                      | `build.gradle.kts`                            |
| **Kotlin & Compose Compiler**   | `2.0.21` (`org.jetbrains.kotlin.plugin.compose`)             | `build.gradle.kts`                            |
| **Java / JVM 目标版本**         | `JavaVersion.VERSION_17` / `JvmTarget.JVM_17`（开启 `coreLibraryDesugaring:2.1.2`） | `app/build.gradle.kts`                        |
| **FileProvider Authority**      | `com.gmy.exploremanager.fileprovider`                        | `app/build.gradle.kts`, `AndroidManifest.xml` |

---

## 2. 工程模块与源码目录全景

### 2.1 Multi-Module 结构（`settings.gradle.kts`）

整个 Gradle 工程包含 **3 个模块**：

1. **`:app`** — 主应用程序模块（纯 Kotlin + Jetpack Compose）。
2. **`:PdfiumAndroid`**（位于 `third_party/PdfiumAndroid`）— 本地 PDFium JNI C/C++ 与 Java 封装库（`namespace = "com.shockwave.pdfium"`，`minSdkVersion 23`, `targetSdkVersion 35`, 内置 `src/main/libs` 下的 `.so` 动态库）。
3. **`:AndroidPdfViewer:android-pdf-viewer`**（位于 `third_party/AndroidPdfViewer/android-pdf-viewer`）— 增强版离线矢量 PDF 阅读视图引擎（`namespace = "com.github.barteksc.pdfviewer"`，包含页边距裁剪检测 `CropMarginDetector`、文本选区 `TextSelectionManager`、高亮/下划线/笔记图章标注等扩展类）。

### 2.2 `:app` 核心源码目录树（`app/src/main/java/com/gmy/exploremanager/`）

```text
com/gmy/exploremanager/
├── GmyExploreApp.kt                        # 全局 Application 单例入口
├── core/
│   └── model/
│       └── FileModels.kt                   # FileItem, StorageCategory, StorageAnalysisReport 等核心数据模型
├── ui/
│   ├── MainActivity.kt                     # 单 Activity，维护 13 路 GmyRoute 状态栈、权限引导与系统分享入口
│   ├── HomeDashboardScreen.kt              # 首页八宫格分类、快捷访问、SMB/NAS 与 FTP 服务开关、悬浮窗恢复入口
│   ├── RecentTimelineScreen.kt             # “最近”动态时间轴 + 通用 DocumentFormatBadge 格式角标组件
│   ├── CategoryBrowserScreen.kt            # 分类浏览器（图片/视频/文档/音频/安装包/压缩包/标签/截屏，含 6 种排序、4列网格、快滚胶囊）
│   ├── QuickAccessScreen.kt                # 快捷访问目录/应用过滤面板
│   ├── GmyGlobalSearchScreen.kt            # 全局文件搜索与历史记录
│   ├── GmyUnifiedFileMedia.kt              # 统一文件图标/缩略图组件（遵循 fileIconSizeDp 全局设置）
│   ├── SearchEmptyStateAnimation.kt        # 搜索空状态动画
│   ├── SettingsScreen.kt                   # 主题切换（系统/白天/黑夜）、首页图标与文件夹列表图标双滑块独立设置、过滤规则开关
│   └── theme/
│       └── GmyTheme.kt                     # GmyAppSettings 持久化配置（fileIconSizeDp / homeIconSizeDp 等）与动效配色系统
└── feature/
    ├── explorer/                           # 全盘浏览、Shizuku/Root、压缩包虚拟目录树、LAN/FTP
    │   ├── ComposeFileTreeScreen.kt        # 全盘目录树、面包屑导航、复制/移动/压缩操作
    │   ├── NioPrivilegeArchiveProvider.kt  # NIO.2 Posix 权限/软链接、Shizuku/Root /Android/data 穿透、ZIP/TAR/7Z 虚拟目录树
    │   ├── SevenZipArchiveEngine.kt        # 7-Zip-JBinding JNI 原生 20+ 压缩格式解压引擎
    │   ├── ArchiveExtractDialogs.kt        # 压缩包密码弹窗与解压进度交互
    │   ├── NativeDirFdReader.kt            # 底层目录描述符快速枚举
    │   └── LanNasAndFtpService.kt          # 局域网 SMB/NAS 与本机 FTP 服务端管理
    ├── localsend/                          # 跨设备快传（LocalSend v2 协议 + Web 门户 + 蓝牙）
    │   ├── LocalSendProtocolEngine.kt      # 多播 53317 发现、零冲突自愈端口池（53317..53340）、Web 链接门户（53380..53420）与蓝牙传输
    │   ├── LocalSendHttpServer.kt          # NanoHTTPD HTTPS/HTTP 接收服务（支持 chunked 流解析、SHA-256 校验与弹窗挂起确认）
    │   ├── LocalSendTlsIdentity.kt         # BouncyCastle 自签名 X.509 证书与 SHA-256 指纹生成器
    │   ├── LocalSendProtocolModels.kt      # LocalSend v2 设备、会话、传输记录数据结构
    │   ├── LocalSendScreen.kt              # 快传雷达主界面
    │   ├── LocalSendInAppPickers.kt        # 内建多选文件/应用/媒体选择器
    │   ├── GmyQrScannerScreen.kt           # ZXing 扫码配对页面
    │   └── LocalSendTileService.kt         # 系统下拉快捷磁贴服务
    ├── music/                              # 离线音乐引擎 & SLRC 超级字幕系统
    │   ├── SlrcModels.kt                   # SLRC JSON 核心数据模型（SlrcDocument/Meta/Chapter/Segment/WordToken/Vocab/Phrase/Grammar）及 GmySlrcSettings
    │   ├── GmyLyricParser.kt               # 多格式歌词统一加载/解析引擎（SLRC JSON / 增强 LRC / SRT / VTT / TTML / 纯文本）
    │   ├── SlrcChapterEngine.kt            # SLRC v1.1 章节跳播区间计算、防抖评估器、防抢词偏移、多色进度条计算、章节管理 BottomSheet
    │   ├── GmySuperLrcView.kt              # SLRC 播客文稿视图（逐词卡拉OK、vocab 高亮、phrase 下划线、grammar 左侧虚线、未选章节 0.45f 压暗）
    │   ├── GmyMediaLyricEmbedder.kt        # 纯 Kotlin 二进制内嵌读写器（MP3 GEOB/USLT、MP4 ----:com.slrc:data/©lyr、FLAC LYRICS、GMYLRCv1 尾标）
    │   ├── GmyMusicController.kt           # 全局 MediaController 连接器、A-B 复读状态、章节区间同步桥、睡眠定时
    │   ├── GmyMusicPlayerService.kt        # Media3 MediaSessionService 后台服务（AudioSink Tee 频谱采样 + 后台 50ms 章节/AB 跳播）
    │   ├── GmyMusicPlayerScreen.kt         # 4 层酷狗风离线音乐播放器主界面 + 章节进度条渲染
    │   ├── GmyMusicPlayerSheets.kt         # “三个点”设置弹窗（含章节管理入口卡片）、均衡器、倍速、定时关闭、队列弹窗
    │   ├── GmyMusicLibraryScreen.kt        # 本地音乐库浏览
    │   ├── GmyMusicModels.kt               # 歌曲模型、播放统计 GmyPlayStatsStore、音效管理器 GmyAudioEffectsManager
    │   ├── GmyMusicSpectrumAnalyzer.kt     # PCM 音频缓冲区频谱分析器
    │   ├── GmyMiniMusicBar.kt              # 底部/悬浮迷你音乐条与气泡
    │   └── GmyMusicLyricsOverlayManager.kt # 系统级桌面悬浮歌词与状态栏歌词管理器
    ├── organizer/                          # 智能整理与重复项识别
    │   ├── SmartFileOrganizer.kt
    │   └── DuplicateCleanerScreen.kt
    ├── storage/                            # 存储空间分析与垃圾清理引擎
    │   ├── StorageAnalyzerEngine.kt        # 全盘 7 维扫描引擎
    │   ├── StoragePieChartScreen.kt        # 环形饼图展示
    │   ├── FileTreemapScreen.kt            # 矩形树图空间占用可视化
    │   ├── SdMaidCleanerEngine.kt          # 残留与垃圾清理引擎
    │   ├── CleanerRulesStore.kt / CleanerRuleModelsAndLearning.kt / CleanerRuleTaskEditor.kt
    │   ├── AppCacheCleanerScreen.kt / BigFilesCleanerScreen.kt / RealAppCleanerScreen.kt
    ├── vault/                              # AES/ChaCha20 安全加密库
    │   ├── SafeVaultCryptoEngine.kt        # .gmyenc 格式加解密与 Keystore 托管
    │   ├── SafeVaultScreen.kt              # 安全库 UI
    │   └── GmyEncCipherAccessScreen.kt     # 外部或目录点击 .gmyenc 文件的密文解锁/预览入口
    └── viewer/                             # 全格式离线查看器、视频引擎、悬浮小窗与图片编辑器
        ├── UniversalViewerRouter.kt        # 8 路文件类型路由器
        ├── NextPlayerMediaScreen.kt        # Media3 视频播放器 + SLRC 章节同步 + 系统通知栏 MediaStyle + TextureView 桌面圆角悬浮小窗
        ├── GanderDocumentViewerScreen.kt   # PDF (MJ PDF 矢量渲染) / MT 文本与代码编辑器 / 桌面悬浮窗
        ├── OpenDocumentOfficeEngine.kt     # OpenDocument.droid (odr-core-android) 原生 Office / ODF 引擎
        ├── OdrPageWebView.kt               # OpenDocument.droid WebView 渲染与编辑桥接组件
        ├── OpenDocumentOfficeViewerScreen.kt # Office / ODF / CSV 高保真阅读、编辑与 PPT 放映界面
        ├── ZoomImageGalleryScreen.kt       # 超清分块采样看图与滑动切图
        ├── PhotoEditorCanvasScreen.kt      # VIVO 风格构图裁剪、涂鸦（含箭头/马赛克/霓虹）、文字、橡皮擦编辑器
        ├── VideoListeningAbStore.kt / VideoAbListeningSheet.kt # 视频精细片段 AB 复读桥梁与配置存储
        ├── TextEncodingDetector.kt         # 文本自动编码检测（UTF-8 / UTF-16 / GBK）
        └── GmyLittleBallEngine.kt          # 悬浮球辅助交互引擎
```

---

## 3. 开发环境、依赖与构建指南

### 3.1 Maven 仓库与镜像配置（`settings.gradle.kts`）

项目已优先配置阿里云镜像与官方源，国内环境可直接拉取依赖：

- `https://maven.aliyun.com/repository/public/`
- `https://maven.aliyun.com/repository/google/`
- `https://maven.aliyun.com/repository/gradle-plugin/`
- `google()`, `mavenCentral()`, `https://jitpack.io`

### 3.2 关键构建约束（`app/build.gradle.kts`）

1. **BouncyCastle 依赖冲突消除**：

   ```kotlin
   configurations.all {
       exclude(group = "org.bouncycastle", module = "bcprov-jdk15on")
       exclude(group = "org.bouncycastle", module = "bcprov-jdk18on")
       exclude(group = "org.bouncycastle", module = "bcpkix-jdk18on")
   }
   ```

   全局统一锁定使用 `bcprov-jdk15to18:1.78.1` 与 `bcpkix-jdk15to18:1.78.1`，避免 LocalSend TLS 证书生成与压缩库之间类冲突。

2. **JNI `.so` 打包策略**：
   开启 `useLegacyPackaging = true`，并为 `PdfiumAndroid` 与 `7-Zip-JBinding` 显式配置 `pickFirsts`：

   - `**/libc++_shared.so`
   - `**/libjniPdfium.so`
   - `**/libmodft2.so`
   - `**/libmodpdfium.so`
   - `**/libmodpng.so`

3. **签名说明**：
   当前 `release` 构建类型默认未启用混淆（`isMinifyEnabled = false`, `isShrinkResources = false`），`signingConfig = signingConfigs.getByName("debug")`，可直接用于真机安装测试。正式上架前请替换为正式 `keystore`。

4. **Lint 配置**：
   已关闭发布构建强制中断（`checkReleaseBuilds = false`, `abortOnError = false`）。

### 3.3 核心依赖矩阵

| 类别             | 库 / 模块                                                    | 版本                                                         | 用途                                                   |
| ---------------- | ------------------------------------------------------------ | ------------------------------------------------------------ | ------------------------------------------------------ |
| **UI 框架**      | `androidx.compose:compose-bom` + Material3 + Icons Extended  | `2024.10.01`                                                 | 纯 Compose 声明式 UI、动画、动态主题                   |
| **异步与序列化** | `kotlinx-coroutines-android` / `kotlinx-serialization-json`  | `1.9.0` / `1.7.3`                                            | 协程调度、SLRC JSON 解析与配置持久化                   |
| **音视频内核**   | `media3-exoplayer` / `media3-ui` / `media3-session`          | `1.4.1`                                                      | 音视频解码、后台 `MediaSessionService`、系统通知栏控制 |
| **图像与编辑**   | `zoomimage-compose-coil3` / `coil-compose` / `photoeditor` / `palette-ktx` | `1.1.0` / `3.0.0` / `3.0.2` / `1.0.0`                        | 超清看图采样、涂鸦编辑、封面背景取色                   |
| **快传网络栈**   | `okhttp` / `nanohttpd` / `gson` / `bouncycastle` / `zxing`   | `4.12.0` / `2.3.1` / `2.11.0` / `1.78.1` / `3.5.4`           | LocalSend v2 HTTPS/HTTP 收发、TLS 证书、二维码扫描     |
| **存储与提权**   | `7-Zip-JBinding-4Android` AAR / `commons-compress` / `shizuku` / `guava` / `jna` | `16.02-2.03` / `1.27.1` / `13.1.5` / `33.3.1-android` / `5.15.0` | 20+ 格式免解压、`/Android/data` 与 Root 提权访问       |
| **PDF 渲染**     | `:PdfiumAndroid` + `:AndroidPdfViewer:android-pdf-viewer`    | 本地源码子模块 (`third_party/`)                              | 高性能本地矢量 PDF 渲染与批注交互                      |
| **Office / ODF** | `app.opendocument:odr-core-android`                          | `7.16.1`                                                     | OpenDocument.droid 原生 C++ Office/ODF 高保真渲染与编辑 |

### 3.4 本地命令行构建与真机安装

在 Windows PowerShell（位于项目目录 `D:\Explorer\gmyexploremanager`）执行：

```powershell
# 1. 编译 Debug APK
.\gradlew.bat assembleDebug

# 2. 编译 Release APK（输出位于 app\build\outputs\apk\release\app-release.apk）
.\gradlew.bat assembleRelease

# 3. 通过 ADB 覆盖安装到已连接手机
adb install -r .\app\build\outputs\apk\release\app-release.apk
```

---

## 4. 核心业务架构与四大组件配置

### 4.1 路由状态机（`MainActivity.kt`）

应用采用单 Activity 架构（`launchMode="singleTask"`），通过 `GmyRoute` 枚举管理 **13 个核心视图路由** 及回退栈：

- `RECENT_TIMELINE`：最近时间轴
- `HOME_DASHBOARD`：首页八宫格仪表盘
- `CATEGORY_BROWSER`：分类浏览器
- `FILE_TREE_EXPLORER`：全盘树形目录与面包屑视图
- `STORAGE_PIE_CHART`：7 维环形存储分析与清理
- `LOCALSEND_RADAR`：跨设备快传雷达
- `UNIVERSAL_VIEWER`：全格式预览与编辑容器
- `QUICK_ACCESS`：快捷访问
- `SETTINGS`：全局与尺寸/主题设置页
- `MUSIC_LIBRARY` / `MUSIC_PLAYER`：离线音乐库与播放器
- `SAFE_VAULT`：安全加密库
- `GLOBAL_SEARCH`：全局检索页

### 4.2 权限与导出组件（`AndroidManifest.xml`）

- **全盘文件与媒体权限**：`MANAGE_EXTERNAL_STORAGE`（Android 11+ 全盘读写）、兼容 Android 8~12 的 `READ/WRITE_EXTERNAL_STORAGE`、Android 13+ 细粒度 `READ_MEDIA_IMAGES/VIDEO/AUDIO`、`QUERY_ALL_PACKAGES`、`PACKAGE_USAGE_STATS`、`REQUEST_INSTALL_PACKAGES`。
- **提权与悬浮窗**：`moe.shizuku.manager.permission.API_V23`、`SYSTEM_ALERT_WINDOW`（桌面小窗视频与桌面悬浮歌词）。
- **局域网与蓝牙传输**：`INTERNET`、`ACCESS/CHANGE_WIFI_STATE`、`CHANGE_WIFI_MULTICAST_STATE`（UDP 53317 组播发现）、`NEARBY_WIFI_DEVICES`、`BLUETOOTH_SCAN/CONNECT/ADVERTISE`、`POST_NOTIFICATIONS`、`FOREGROUND_SERVICE_DATA_SYNC | MEDIA_PLAYBACK`。
- **三大后台 Service**：
  1. `.feature.localsend.LocalSendTileService`（系统下拉快捷设置磁贴）
  2. `.feature.viewer.GmyDesktopFloatingService`（跨应用桌面悬浮小窗前台保活，支持通知栏暂停/切集 `MediaStyle` 控制）
  3. `.feature.music.GmyMusicPlayerService`（Media3 音乐后台服务与章节跳播守护）
- **外部系统接管**：`MainActivity` 注册了 `ACTION_SEND`、`ACTION_SEND_MULTIPLE`（任意类型分享直达 LocalSend）及 `ACTION_VIEW`（接管 PDF、Office 文档、压缩包、文本、图片、视频、音频）。

---

## 5. 核心功能模块实现拆解

1. **主题与双轨图标尺寸体系（`GmyTheme.kt` & `SettingsScreen.kt`）**
   - `GmyThemeMode` 支持 `SYSTEM` / `LIGHT` / `DARK` 三态切换。
   - **独立双尺寸调节**：`GmyAppSettings.homeIconSizeDp`（默认 `36dp`，范围 `24dp..52dp`）独立控制 `HomeDashboardScreen` 首页八宫格、快捷访问与存储服务图标缩放；`GmyAppSettings.fileIconSizeDp` 独立控制全盘目录树、分类列表、文档角标与视频预览缩略图尺寸，并在设置页提供实时演示预览框。
2. **分类浏览器与视图引擎（`CategoryBrowserScreen.kt`）**
   - **6 项全能排序**：支持 `按名称`、`按类型`、`按大小升序`、`按大小降序`、`按时间升序`、`按时间降序`（时间排序自动按 `今天`/`昨天`/`M月d日` 聚组，其余排序按全局扁平列表呈现）。
   - **列表/网格无缝切换**：`IMAGE`、`VIDEO`、`SCREENSHOTS` 支持 4 列视觉网格（视频格子左下角叠加时长渐变且无居中播放图标遮挡），同时支持矩形滑动框选；文档/APK/压缩包/音频支持 3 列卡片网格切换。
   - **防卡死贴边快滚胶囊**：紧贴右侧边缘（顶起排序栏下 `12dp`、底停安全区内），使用固定键 `pointerInput(Unit)` + `Channel(Channel.CONFLATED)` 与 `try/finally` 状态复位驱动 `LazyColumn`，拖动顺滑且绝不卡死。
3. **NIO.2、Shizuku 与免解压虚拟文件树（`NioPrivilegeArchiveProvider.kt` & `SevenZipArchiveEngine.kt`）**
   - 通过 Java NIO.2 读取 Unix `rwxr-xr-x` / 八进制权限与软链接指向。
   - 自动检测 Shizuku 或 Root 授权并穿透 `/Android/data` 与 `/data/data` 受限目录。
   - 支持 `.zip` / `.rar` / `.7z` / `.tar` / `.jar` 等 20+ 种压缩格式**免解压直接生成虚拟目录树**并支持单文件即时流式预览。
4. **LocalSend 跨设备快传引擎（`LocalSendProtocolEngine.kt` & `LocalSendHttpServer.kt`）**
   - **零端口冲突机制**：默认监听 `53317`，若被其他客户端占用则自动在 `53317..53340` 区间漂移自愈。
   - **分块传输兼容修复**：内置 `ChunkedHttpInputStream` 正确剥离客户端使用 `Transfer-Encoding: chunked` 时的分块长度头与 CRLF，防止电脑向手机传文件触发 `[403] SHA-256 mismatch`。
   - **接收挂起确认与 Web 门户**：收到 `prepare-upload` 时通过 `CompletableDeferred` 挂起响应并弹出黑金确认框；另内置 `WebLinkPortalServer`（端口池 `53380..53420`）供无客户端设备通过浏览器直接上传下载。
5. **高强度安全隐私库 `.gmyenc`（`SafeVaultCryptoEngine.kt`）**
   - 支持 **5 种认证加密套件**：`AES-256-GCM`、`AES-128-GCM`、`AES-256-CTR + HMAC`、`AES-256-CBC + HMAC`、`ChaCha20-Poly1305`。
   - 支持 **2 种 KDF 密钥派生**：`PBKDF2-HMAC-SHA512`（65536 轮）与 `PBKDF2-HMAC-SHA256`（32768 轮），密码或文件变更即时密文销毁明文预览缓存。
6. **全格式内建预览与音视频增强（`UniversalViewerRouter.kt`, `NextPlayerMediaScreen.kt`, `PhotoEditorCanvasScreen.kt`）**
   - 视频桌面悬浮小窗采用纯正 `TextureView` + 18dp 全圆角轮廓 + `2.4dp` Canvas 细进度条；贴边时自动收起为 `42dp` 纯净半遮掩微条（无杂乱按钮遮挡），并配合 `MediaSession` + `Notification.MediaStyle` 在通知栏随时控制暂停/播放/上一集/下一集。
   - 图片涂鸦内置安全箭头长度夹紧函数（`computeSafeArrowHeadLen`），彻底避免短轨迹触发 `IllegalArgumentException`。

---

## 6. SLRC v1.0 / v1.1 超级互动字幕 JSON 完整协议规范（AI 开发必读）

> 本节为重点规范，所有字段名、类型、默认值、序列化规则及行为均严格对应源码 `app/src/main/java/com/gmy/exploremanager/feature/music/SlrcModels.kt`、`GmyLyricParser.kt`、`SlrcChapterEngine.kt` 与 `GmySuperLrcView.kt`。任何外部脚本、大模型或后续 AI 生成/修改 `.slrc.json` 时，必须严格遵守以下规范。

### 6.1 解析器全局配置与命名约定

- **文件扩展名**：外挂文件必须命名为 **`<音视频同名无扩展名>.slrc.json`**，置于与媒体文件相同的目录下（大小写不敏感，如 `Section1.mp3` 对应 `Section1.slrc.json`，`lesson.mp4` 对应 `lesson.slrc.json`）。
- **编码要求**：推荐纯 **UTF-8（无 BOM）**；读取器 `readTextSmart` 可自动剥离 `\uFEFF` UTF-8 BOM 并兼容 UTF-16LE/BE 与 GBK。
- **JSON 反序列化器参数**（`SlrcJsonConfig.json`）：
  - `ignoreUnknownKeys = true`（允许携带额外扩展字段而不崩溃）
  - `isLenient = true`
  - `coerceInputValues = true`（字段为 `null` 或类型不匹配时回落到 Kotlin 默认值）
  - `explicitNulls = false`
- **强校验前置条件**（`GmyLyricParser.parseSlrcJson`）：
  1. 去空白及 BOM 后必须以 `{` 开头。
  2. **`segments` 数组不能为空**（`if (doc.segments.isEmpty()) return null`）——哪怕只有一行也要至少包含 1 个 `Segment` 对象，否则视为无效 SLRC 文件并降级为普通文本。
  3. 解析成功后，播放器会自动对 `chapters` 和 `segments` 按 `start` 升序重排；若任一 `segment.w` 非空，则 `isWordTimed = true`。

### 6.2 顶层对象 `SlrcDocument` 结构

```json
{
  "v": 1,
  "meta": { ... },
  "chapters": [ ... ],
  "segments": [ ... ]
}
```

| 顶层字段   | Kotlin 类型         | 必填                  | 默认值        | 规范说明                                                     |
| ---------- | ------------------- | --------------------- | ------------- | ------------------------------------------------------------ |
| `v`        | `Int`               | 推荐必填              | `1`           | 协议版本号。v1.0 与 v1.1 的 JSON 顶层均保持 `"v": 1`，以是否包含非空 `"chapters"` 数组作为向下兼容标志。 |
| `meta`     | `SlrcMeta`          | 推荐必填              | `SlrcMeta()`  | 音频/视频元信息及响度基准。                                  |
| `chapters` | `List<SlrcChapter>` | **可选（v1.1 新增）** | `emptyList()` | 章节/段落切片列表。**旧文件省略此字段或为空数组时，UI 自动隐藏“章节管理”入口，完全兼容 v1.0**。 |
| `segments` | `List<SlrcSegment>` | **必须非空**          | `emptyList()` | 对话/歌词正文句子列表。必须按时间顺序提供，解析器内部也会执行 `sortedBy { it.start }`。 |

---

### 6.3 元信息对象 `SlrcMeta` 规范

```json
"meta": {
  "title": "IELTS Listening Section 1",
  "lang": "en",
  "trLang": "zh",
  "durationMs": 460000,
  "targetLufs": -16.0
}
```

| 字段名       | 类型     | 默认值 | 说明与生成注意事项                                           |
| ------------ | -------- | ------ | ------------------------------------------------------------ |
| `title`      | `String` | `""`   | 音频/视频标题；为空时客户端自动回退为文件名。                |
| `lang`       | `String` | `"en"` | 原文语种 ISO 代码（如 `"en"`, `"ja"`, `"ko"`）。             |
| `trLang`     | `String` | `"zh"` | 译文语种 ISO 代码（如 `"zh"`）。                             |
| `durationMs` | `Long`   | `0L`   | 媒体总时长（单位：**毫秒 `ms`**）。**强烈建议准确填写**：章节多色胶囊进度条占比计算、以及 `SlrcChapterPrefsStore` 生成 `mediaKey` 均会优先采用 `meta.durationMs`。 |
| `targetLufs` | `Float?` | `null` | 目标整合响度标准（如 `-16.0` LUFS），用于与句级 `segment.lufs` 配合做音频响度参考/均衡标记。 |

---

### 6.4 章节切片对象 `SlrcChapter` 规范（SLRC v1.1 核心）

用于雅思/托福/播客/课程精听场景，将音频切分为“正文 (`content`)”与“片头广告/读题/停顿废话 (`filler`)”，支持自动跳播循环与分色可视化。

```json
{
  "id": 2,
  "title": "Part 1: 核心对话 (Q1-Q5)",
  "type": "content",
  "segRange": [9, 42],
  "start": 28000,
  "end": 195000,
  "defaultPlay": true
}
```

| 字段名        | 类型        | 默认值        | 规范与边界处理（极重要）                                     |
| ------------- | ----------- | ------------- | ------------------------------------------------------------ |
| `id`          | `Int`       | `0`           | **唯一正整数 ID**（建议从 `1` 开始连续递增 `1, 2, 3...`）。`SlrcChapterPrefsStore` 通过 `id` 持久化保存用户勾选状态，同一音视频修改章节内容时请保持稳定 ID；UI 列表会渲染为 `01. xxx`、`02. xxx`。 |
| `title`       | `String`    | `""`          | 章节标题。循环顺序预览 `cleanChapterLoopShortTitle` 会自动截取冒号（`:` / `：`）之前不超过 14 个字符的短名（如 `"Part 1"`），所以建议采用 **`"Part 1: 具体描述"`** 的命名规范。 |
| `type`        | `String`    | `"content"`   | 章节类型枚举字符串：**`"content"`**（正文/核心内容）或 **`"filler"`**（废话/片头/读题/静音停顿）。UI 会分别显示彩色“正文”标签或灰暗“废话”标签；点击“一键去废话”时会保留 `type != "filler" && (defaultPlay || type == "content")` 的章节。 |
| `segRange`    | `List<Int>` | `emptyList()` | 长度需为 2 的闭区间 **`[minSegId, maxSegId]`**，对应 `segments[].id`。播放器通过 `seg.id in ch.segRange[0]..ch.segRange[1]` 或 `seg.start in ch.start until ch.end` 判断句子属于哪一章。若某章未包含任何句子，可置空 `[]`，但只要有句子强烈建议精确填写以保证压暗准确率。 |
| `start`       | `Long`      | `0L`          | 章节开始时间戳（**单位：毫秒 `ms`**），必须满足 `start >= 0`。 |
| `end`         | `Long`      | `0L`          | 章节结束时间戳（**单位：毫秒 `ms`**）。**必须严格满足 `end > start`**，否则会被 `computeEffectiveIntervals` 和 `buildProgressChapterCapsules` 忽略过滤。建议使整段音视频所有章节首尾尽量连贯覆盖 `[0, durationMs]`，以便多色进度条与灰色空槽完整对齐全时长。 |
| `defaultPlay` | `Boolean`   | `true`        | 用户**首次**打开该音视频时的默认勾选状态。一般正文章节设为 `true`，废话/广告/读题空白段设为 `false`。 |

---

### 6.5 语句片段对象 `SlrcSegment` 与逐词/学习标注规范

```json
{
  "id": 1,
  "spk": "Speaker 1",
  "start": 270,
  "end": 1430,
  "lufs": -18.2,
  "isHard": false,
  "text": "Hi, Neil.",
  "tr": "嗨，尼尔。",
  "w": [["Hi,", 270, 990], ["Neil.", 990, 1430]],
  "vocab": [
    {
      "idx": [1, 1],
      "lemma": "Neil",
      "ipa": "/niːl/",
      "pos": "n.",
      "mean": "尼尔（人名）"
    }
  ],
  "phrases": [
    {
      "idx": [0, 1],
      "expr": "Hi, Neil",
      "mean": "嗨，尼尔（熟人打招呼）"
    }
  ],
  "grammar": {
    "summary": "简短口语称呼问候句。",
    "chunks": [
      {
        "idx": [0, 1],
        "role": "Greeting",
        "note": "Hi + 称呼构成非正式口语开场。"
      }
    ]
  }
}
```

#### `SlrcSegment` 字段明细

| 字段名    | 类型                | 默认值        | 说明                                                         |
| --------- | ------------------- | ------------- | ------------------------------------------------------------ |
| `id`      | `Int`               | `0`           | 句子唯一整数编号（从 `1` 递增）。与章节 `segRange` 和偷看模式局部展开集合 `peekExpandedIds` 直接关联，**不可重复**。 |
| `spk`     | `String`            | `""`          | 说话人标签（如 `"Speaker 1"`, `"Speaker 2"`, `"Host"`）。当上一句的 `spk` 与当前句不同或当前为第一句时（`isTurnStart`），界面会在句首显示 `mm:ss • Speaker 1` 轮次头；同一说话人连续多句会自动合并轮次头，保持播客文稿般清爽排版。 |
| `start`   | `Long`              | `0L`          | 句子开始毫秒时间戳（`ms`）。用于二分查找当前播放句 `findActiveSegmentIndex` 与点击句子跳转进度 `onSeekTo(seg.start)`。 |
| `end`     | `Long`              | `0L`          | 句子结束毫秒时间戳（`ms`）。建议 `end >= start` 且通常等于最后一个词 `w.last()[2]`。长按整句启动“单句 A-B 复读”时直接取 `[seg.start, seg.end]`。 |
| `lufs`    | `Float?`            | `null`        | 当前句子片段实测响度值（如 `-18.2`），辅助音视频音量信息记录。 |
| `isHard`  | `Boolean`           | `false`       | 是否为长难句标记。若为 `true` 且 `grammar != null`，右上角精简微章及左侧紫色虚线导轨会被点亮提示精读。 |
| `text`    | `String`            | `""`          | 原文完整句子文本。当 `w` 为空时直接渲染 `text` 并按整句高亮；当 `w` 非空时，`buildSegmentTextAndRanges` 会**以 `w` 的词元按空格拼接渲染正文**，因此务必保持 `w` 拼接后与 `text` 一致！ |
| `tr`      | `String?`           | `null`        | 中文（或目标语）整句翻译。为空或 `null` 时不会渲染译文行。受 `SlrcTranslationMode`（`PURE_EN` 纯英文 / `PEEK` 偷看模式 / `BILINGUAL` 双语翻译）控制。 |
| `w`       | `List<WordToken>`   | `emptyList()` | 词级时间数组。采用自定义序列化器 `WordTokenSerializer`，JSON 格式严格为 **3 元数组 `["词文本", startMs, endMs]`**（亦容错支持纯字符串，但不推荐）。`endMs` 会自动被 `coerceAtLeast(startMs)`。 |
| `vocab`   | `List<VocabItem>`   | `emptyList()` | 重点生词标注数组，渲染为暖金色半透明底色词块，点击弹出单词卡片（音标、词性、词元、释义、单点复读词/句）。 |
| `phrases` | `List<PhraseItem>`  | `emptyList()` | 固定搭配/短语标注数组，在对应词区间下方使用 `Canvas` 精确绘制蓝色下划线（跨行自动分段绘制），点击弹出短语释义卡片。 |
| `grammar` | `GrammarBreakdown?` | `null`        | 语法拆解结构。存在且 `showGrammarPrompt == true` 时，会在句段左侧绘制紫色虚线竖杠，点击竖杠或徽章弹出长难句成分拆解与逐块批注弹窗。 |

---

### 6.6 `w`、`vocab`、`phrases`、`grammar` 的词下标对齐铁律（必看！）

> **这是 AI 生成 SLRC JSON 时最容易出错的环节。请务必 100% 理解客户端渲染逻辑！**

在 `GmySuperLrcView.kt`（`app/src/main/java/com/gmy/exploremanager/feature/music/GmySuperLrcView.kt`）中，`buildSegmentTextAndRanges(seg)` 的源码行为如下：

```kotlin
private fun buildSegmentTextAndRanges(seg: SlrcSegment): BuiltSegmentText {
    if (seg.w.isEmpty()) {
        return BuiltSegmentText(seg.text, emptyList())
    }
    val sb = StringBuilder()
    val ranges = ArrayList<IntRange>(seg.w.size)
    seg.w.forEachIndexed { idx, token ->
        if (idx > 0) sb.append(' ')
        val start = sb.length
        sb.append(token.text)
        val endExclusive = sb.length
        ranges.add(start until endExclusive)
    }
    return BuiltSegmentText(sb.toString(), ranges)
}
```

**据此推导出的 4 条硬性开发规范：**

1. **标点符号请附着在单词尾部，不要拆成独立 token**：
   - 正确：`[["Hi,", 270, 990], ["Neil.", 990, 1430]]` -> 拼接为 `"Hi, Neil."`
   - 错误：`[["Hi", ...], [",", ...]]` -> 拼接会多出空格 `"Hi , Neil ."`！
   - 唯一例外：中文/日文/破折号若确实需要在文本中空格隔开才拆分；英文所有前缀引号（如 `"\"Okay"`）与后缀标点（`,` `.` `?` `!`）都应跟随所属单词一起放入 `token[0]`。
2. **`idx` 是针对 `w` 数组的 `0-based` 闭区间下标 `[startWordIdx, endWordIdx]`**：
   - 假设 `w` 为：`[["I", ...], ["felt", ...], ["really", ...], ["embarrassed?", ...]]`
   - 对应下标：`0="I"`, `1="felt"`, `2="really"`, `3="embarrassed?"`。
   - 单词高亮 `embarrassed?`：`idx: [3, 3]`（单元素 `[3]` 也会被兼容处理为 `e = s = 3`，但推荐统一写成双元素 `[3, 3]`）。
   - 短语标注 `felt really embarrassed`：`idx: [1, 3]`，表示从第 1 个词到第 3 个词连续高亮/下划线。
3. **跨词组索引边界不得越界**：
   - `0 <= idx[0] <= idx[1] < w.size`。越界索引在客户端会被安全忽略导致下划线或高亮失效。
4. **词级时间单调非严格递增**：
   - 建议 `seg.start <= w[0][1]`，`w[i][1] <= w[i][2]`，`w[i][1] <= w[i+1][1]`，因为 `findActiveWordIndex` 使用**二分查找**：若 `w` 的时间出现逆序，卡拉 OK 逐词扫色会出现跳字现象。

---

## 7. SLRC 章节跳播循环、防抢词微调与多色进度条核心引擎

这一部分由 `SlrcChapterEngine.kt`（`app/src/main/java/com/gmy/exploremanager/feature/music/SlrcChapterEngine.kt`）实现，同时被 **音频播放器**（`GmyMusicPlayerScreen.kt` + `GmyMusicPlayerService.kt`）和 **视频播放器**（`NextPlayerMediaScreen.kt`）双向复用。

### 7.1 有效播放区间计算（`computeEffectiveIntervals`）

当开启章节跳播且用户勾选了若干章节后：

1. 筛选 `ch.id in selectedChapterIds && ch.end > ch.start`，并按 `ch.start` 升序排序。
2. 应用防抢词偏移量 `preRollOffsetMs`（默认值 `-300L` ms，合法范围 `-1000L..500L`）：
   $$\text{effectiveStart} = \max(0, \text{chapter.start} + \text{preRollOffsetMs})$$
   $$\text{effectiveEnd} = \max(\text{effectiveStart} + 80, \text{chapter.end})$$
   - 负值（例如 `-300ms`）代表**章节开头提前 0.3 秒开播**，防止打点卡在爆破音或首词边缘导致吞字。
   - 正值（最高 `+500ms`）代表延迟切入。
3. **相邻区间无缝合并**：若下一段有效区间的 `next.startMs <= cur.endMs + 60L`，则直接合并为同一连续区间 `[cur.startMs, max(cur.endMs, next.endMs)]`，消除连续章节间不必要的 `seekTo` 卡顿。

### 7.2 50ms 高精度跳播循环与防抖状态机（`SlrcChapterJumpEvaluator`）

播放器处于章节跳播激活且正在播放时，轮询周期自动从空闲 `180ms` 提升为高频 **`50ms`**：

- **优先级与 AB 复读互斥**：
  若当前启用了手动 A-B 复读（或视频精细片段复读 `ActiveVideoAbPlaybackBridge`），`isManualAbActive == true`，此时**临时挂起章节跳播**，完全交给 A-B 复读控制；一旦关闭 A-B 复读，立即无缝恢复章节跳播。
- **防抖机制**：
  由于 `ExoPlayer.seekTo()` 是异步过程，每次触发跳转后会记录 `lastJumpTargetMs` 与 `lastJumpClockMs`，在 **`220ms` 冷却期**内不重复发出跳转指令，且距离目标点 `< 40ms` 时跳过冗余 `seekTo`。
- **区间判断与闭环规则**：
  1. 若 `currentPosMs` 落在任一有效区间 `[it.startMs, it.endMs - 50L)` 内，说明正在播放有效正文，继续播放不干预。
  2. 一旦播完当前有效章（`currentPosMs >= it.endMs - 50L`），或用户手动拖动进度条落入“未勾选废话区”并开始播放：
     - 查找 `intervals.firstOrNull { it.startMs > currentPosMs }` 跳往下一个最近的有效章节起点；
     - 若后方已无更多有效章节（例如已经播完最后一章），自动回跳 **`intervals.first().startMs`**，构成 **`Part 1 → Part 2 → Part 1`** 的无限精听闭环。

### 7.3 多色分段胶囊进度条与主题色板

- **循环色板 `SlrcChapterPalette`**：
  1. 天蓝 `#4DA3FF`
  2. 青绿 `#2DD4BF`
  3. 浅紫 `#A78BFA`
  4. 暖橙 `#FB923C`
- **着色规则**：按 `start` 升序为已勾选章节依次分配以上主题色（超出 4 章循环取色）；**未勾选章节渲染为半透明暗灰细槽**（`Color.White.copy(alpha = 0.18f)`）。已播过的胶囊区域采用 100% 饱和主题色叠加高光内芯，未播部分保持 `58%` 柔和透明度。
- **歌词区零污染与透明压暗**：不在歌词列表插入任何章节标题行；仅当开启章节跳播时，对落在未勾选章节（通过 `segRange` 或时间戳匹配）内的句子施加 **`alpha = 0.45f`** 视觉弱化，勾选章节保持 `1.0f` 清晰高亮。

---

## 8. SLRC 视图交互、媒体容器内嵌与离线持久化链路

### 8.1 字幕加载四级优先级管道（`GmyLyricParser.loadUnifiedTranscript`）

每次音视频切换时，在 `Dispatchers.IO` 严格按以下顺序检索字幕：

| 优先级             | 来源形式                              | 技术细节与说明                                               |
| ------------------ | ------------------------------------- | ------------------------------------------------------------ |
| **P1（最高）**     | **媒体文件内嵌 SLRC 二进制容器**      | **MP3**：ID3v2 `GEOB` 帧（description 为 `SLRC_V1`，内部 GZIP 压缩 UTF-8 JSON）；<br>**MP4/M4A/MOV/3GP**：ISO-BMFF 自由原子 `moov/udta/meta/ilst/----:com.slrc:data`（同步自动重算 `stco`/`co64` chunk 偏移保持 faststart 完整）；<br>**其余容器**：文件尾无损扩展盒 `GMYLRCv1`。 |
| **P2**             | **同目录外挂 `<stem>.slrc.json`**     | 查找媒体同级目录下与视频/音频同名的 `.slrc.json` 文件（上限 `4MB`）。 |
| **P3**             | **用户手动粘贴或挂载文件**            | 读取 `GmyLyricMountStore`（SharedPreferences `gmy_music_mounted_lyrics`）中记录的手工粘贴 JSON 文本或手动指定的 `.slrc.json` 路径。 |
| **P4（兜底降级）** | **传统字幕自动转译为 `SlrcDocument`** | 自动按同目录同名 `.lrc` → `.ttml` → `.srt` → `.vtt` → 媒体内嵌 `USLT`/`©lyr`/`LYRICS` 解析，支持 `<mm:ss.xx>` 增强逐词 LRC、[offset:] 偏移、同时间戳双语行合并、`v1:`/`Speaker:` 前缀识别，并调用 `convertLyricsToSlrcDocument` 自动转为内存态 `SlrcDocument`。 |

### 8.2 本地持久化存储键表（Persistence）

| 存储对象                 | SharedPreferences 文件名                              | Key 生成规则                                                 | 保存内容                                                     |
| ------------------------ | ----------------------------------------------------- | ------------------------------------------------------------ | ------------------------------------------------------------ |
| **章节跳播与防抢词记忆** | `gmy_slrc_chapter_prefs_v1` (`SlrcChapterPrefsStore`) | `"slrc_chap_${fileName}|${durationMs}".hashCode().toString()`（同时写入 `durationMs = 0L` 备用兜底键） | `isChapterLoopEnabled`、`selectedChapterIds`、`preRollOffsetMs`（首次打开文件时若无记录，默认开启跳播并自动勾选 `defaultPlay == true` 的章节） |
| **SLRC 全局阅读偏好**    | `gmy_slrc_prefs_v1` (`GmySlrcSettings`)               | 固定配置键                                                   | `translationMode`（`PEEK`/`BILINGUAL`/`PURE_EN`）、`lufsLevelingEnabled`、`expand_transcript_panel`、`show_timestamp`、`show_speaker`、`show_vocab_highlight`、`show_phrase_underline`、`show_grammar_prompt` |
| **手动挂载/粘贴记忆**    | `gmy_music_mounted_lyrics` (`GmyLyricMountStore`)     | `"file_${songPath.hashCode()}"` / `"text_${songPath.hashCode()}"` | 手工选定的外挂字幕路径或直接粘贴的 SLRC/LRC 原文             |

### 8.3 界面控制入口与交互细节

- **“三个点”设置弹窗入口（`GmyMusicPlayerSheets.kt`）**：在 `搜同目录 / 粘贴挂载` 下方、字号滑块上方，当 `chapters.isNotEmpty()` 时自动展示通栏 `章节管理` 卡片（副标题实时显示 `已选 X/Y 章 · 自动跳过废话`，自带快捷总开关与 `>` 展开箭头）；若音频没有 `chapters` 字段，该卡片完全隐藏。
- **章节管理二级弹窗（`SlrcChapterManagerBottomSheet`）**：包含总开关、`一键去废话` / `全选` 胶囊、带同色圆点与正文/废话标签的可点击跳转章节卡片（点击文字立即跳转至 `max(0, ch.start + preRollOffsetMs)` 试听，点击圆圈单独勾选/取消）、`-1.0s ~ +0.5s`（`0.1s` 步进 `-` / `+` 按钮 + 滑块）防抢词微调模块、底部实时 `循环顺序：Part 1 → Part 2 → Part 1` 预览文本。
- **手势与学习交互（`GmySuperLrcView.kt`）**：
  - 点击普通单词或句行 → 精准 `seekTo` 到该词（`tappedToken.start`）或该句起点；
  - 点击金色生词或蓝色下划线短语 → 弹出精读单词/短语详情卡片（支持单点复读该词或整条短语）；
  - 点击左侧紫色虚线导轨或 `Grammar` 微章 → 弹出语法总结与成分拆解；
  - 偷看模式 (`PEEK`) 仅点击译文按钮或切换单句才临时展露译文；
  - 手动上下滑动文稿列表时自动挂起跟随滚动 `3000ms`，停止滑动 3 秒后恢复跟随当前句居中高亮；
  - 长按句子进入多选模式，支持复制纯可见文本、一键触发当前单句 A-B 复读。

---

## 9. SLRC v1.1 完整合法 JSON 示例模板与校验清单

下面是一份可直接放入生产环境使用的完整 SLRC v1.1 模板（覆盖双说话人、废话过滤与正文分章、词级时间戳、生词、短语、长难句语法全部字段）：

```json
{
  "v": 1,
  "meta": {
    "title": "IELTS Listening Section 1 - Hotel Reservation",
    "lang": "en",
    "trLang": "zh",
    "durationMs": 460000,
    "targetLufs": -16.0
  },
  "chapters": [
    {
      "id": 1,
      "title": "片头广告与读题引导",
      "type": "filler",
      "segRange": [1, 1],
      "start": 0,
      "end": 28000,
      "defaultPlay": false
    },
    {
      "id": 2,
      "title": "Part 1: 核心对话 (Q1-Q5)",
      "type": "content",
      "segRange": [2, 3],
      "start": 28000,
      "end": 195000,
      "defaultPlay": true
    },
    {
      "id": 3,
      "title": "中场停顿与 Q6-Q10 读题时间",
      "type": "filler",
      "segRange": [],
      "start": 195000,
      "end": 230000,
      "defaultPlay": false
    },
    {
      "id": 4,
      "title": "Part 2: 核心对话 (Q6-Q10)",
      "type": "content",
      "segRange": [4, 4],
      "start": 230000,
      "end": 460000,
      "defaultPlay": true
    }
  ],
  "segments": [
    {
      "id": 1,
      "spk": "Narrator",
      "start": 1200,
      "end": 5400,
      "lufs": -20.5,
      "isHard": false,
      "text": "You will hear a telephone conversation between a receptionist and a guest.",
      "tr": "你将听到一段接待员与客人的电话对话。",
      "w": [
        ["You", 1200, 1450],
        ["will", 1450, 1680],
        ["hear", 1680, 2000],
        ["a", 2000, 2120],
        ["telephone", 2120, 2650],
        ["conversation", 2650, 3400],
        ["between", 3400, 3850],
        ["a", 3850, 3980],
        ["receptionist", 3980, 4700],
        ["and", 4700, 4880],
        ["a", 4880, 4980],
        ["guest.", 4980, 5400]
      ]
    },
    {
      "id": 2,
      "spk": "Speaker 1",
      "start": 28150,
      "end": 30400,
      "lufs": -16.4,
      "isHard": false,
      "text": "Good morning, Grand Harbor Hotel.",
      "tr": "早上好，这里是海港大酒店。",
      "w": [
        ["Good", 28150, 28500],
        ["morning,", 28500, 29050],
        ["Grand", 29050, 29450],
        ["Harbor", 29450, 29900],
        ["Hotel.", 29900, 30400]
      ]
    },
    {
      "id": 3,
      "spk": "Speaker 2",
      "start": 30800,
      "end": 35200,
      "lufs": -15.8,
      "isHard": true,
      "text": "Hi, I'd like to book a double room overlooking the bay.",
      "tr": "你好，我想预订一间可以俯瞰海湾的双人间。",
      "w": [
        ["Hi,", 30800, 31150],
        ["I'd", 31150, 31420],
        ["like", 31420, 31700],
        ["to", 31700, 31880],
        ["book", 31880, 32200],
        ["a", 32200, 32320],
        ["double", 32320, 32750],
        ["room", 32750, 33150],
        ["overlooking", 33150, 34050],
        ["the", 34050, 34300],
        ["bay.", 34300, 35200]
      ],
      "vocab": [
        {
          "idx": [8, 8],
          "lemma": "overlook",
          "ipa": "/ˌəʊvəˈlʊk/",
          "pos": "v.",
          "mean": "俯瞰；眺望；忽略"
        }
      ],
      "phrases": [
        {
          "idx": [1, 4],
          "expr": "would like to book",
          "mean": "想要预订"
        }
      ],
      "grammar": {
        "summary": "现在分词短语 overlooking the bay 作后置定语修饰 a double room。",
        "chunks": [
          {
            "idx": [0, 7],
            "role": "主句请求",
            "note": "I'd like to book a double room 表达礼貌订房诉求"
          },
          {
            "idx": [8, 10],
            "role": "后置定语",
            "note": "overlooking the bay 等价于定语从句 which overlooks the bay"
          }
        ]
      }
    },
    {
      "id": 4,
      "spk": "Speaker 1",
      "start": 230200,
      "end": 233800,
      "lufs": -16.1,
      "isHard": false,
      "text": "Certainly, could you confirm your check-in date?",
      "tr": "好的，能请您确认一下入住日期吗？",
      "w": [
        ["Certainly,", 230200, 230900],
        ["could", 230900, 231220],
        ["you", 231220, 231420],
        ["confirm", 231420, 232050],
        ["your", 232050, 232300],
        ["check-in", 232300, 232950],
        ["date?", 232950, 233800]
      ],
      "vocab": [
        {
          "idx": [3, 3],
          "lemma": "confirm",
          "ipa": "/kənˈfɜːm/",
          "pos": "v.",
          "mean": "确认；证实"
        }
      ]
    }
  ]
}
```

### AI / 后端脚本生成 SLRC JSON 校验清单

在将生成的 `.slrc.json` 写入文件或打包进媒体容器前，请依次验证以下 7 项：

1. `meta.durationMs > 0` 且不小于所有 `chapters[].end` 和 `segments[].end`。
2. 每个 `chapter` 均满足 `start >= 0` 且 `end > start`；`id` 全局唯一；`type` 只能为 `"content"` 或 `"filler"`。
3. 所有 `segments` 非空且按 `start` 递增，`id` 全局唯一。
4. 若存在 `w` 数组，每个元素必须为 3 元 JSON 数组 `[string, long, long]`，标点附着在单词末尾，且将 `w` 用单空格拼接应等同于 `text`。
5. `vocab`、`phrases`、`grammar.chunks` 中的 `idx` 必须是长度为 2 的闭区间 `[s, e]`，满足 `0 <= s <= e < w.size`。
6. 音频和视频支持统一 SLRC：既可存为同目录 `<同名>.slrc.json`，也可调用 `GmyMediaLyricEmbedder.embedLyricsIntoMediaFile` 直接写入媒体内部。
7. 避免任何多余注释或尾随逗号（严格合法 JSON）。

