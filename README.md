<div align="center">
  <img src="./assets/icon.png" alt="Just Manga Icon" width="108" height="108" style="border-radius: 24px;" />
  <h1>Just Manga</h1>
  <p><strong>极致精简、翻页零加载感、纯黑高对比的本地漫画阅读器（Android）</strong></p>
  <p>A minimalist, pure-dark, zero-latency local manga &amp; comic reader for Android, built natively with Kotlin, Jetpack Compose, and NDK libarchive.</p>
  <p>
    <a href="./LICENSE"><img src="https://img.shields.io/badge/License-MIT-blue.svg" alt="License: MIT" /></a>
    <img src="https://img.shields.io/badge/Platform-Android%209%2B%20(arm64--v8a)-3DDC84.svg" alt="Platform: Android 9+" />
    <img src="https://img.shields.io/badge/Versioning-UTC%20CalVer-black.svg" alt="Versioning: UTC CalVer" />
  </p>
</div>

---

## 设计哲学

**只看本地漫画，不加任何多余功能。**

Just Manga 追求极端简洁与极致翻页速度：没有在线图源插件、没有账号登录、没有广告或遥测、没有令人眼花缭乱的几十页设置项。打开即书架，点开即沉浸阅读。

---

## 核心特性

- **专属本地目录，不做全盘扫描**：授权后自动创建专属目录 `/storage/emulated/0/Just Manga`（可在设置页自定义路径），只需把本地漫画放入该目录即可毫秒级识别入库，绝不扫描手机其他隐私文件夹。
- **翻页零加载感（三级原生解码流水线）**：
  - 压缩包只读索引目录，不解压整包（`ZipConcurrentReader` 使用 `FileChannel.pread` 实现无锁多核并发读取）；
  - 原生 3 线程后台自动按屏幕比例预解码 `N-1` 与 `N+1 ~ N+4`，超长条漫自动基于 `BitmapRegionDecoder` 切片；
  - 像素全部留在原生大堆（`largeHeap`）LRU 位图缓存池并直通 `Bitmap.Config.HARDWARE` 渲染，翻页直接命中内存缓存。
- **全主流本地格式支持**：

| 格式类型 | 支持后缀 | 实现方式 |
| --- | --- | --- |
| 散图文件夹 | `JPG / JPEG / PNG / WebP / GIF / BMP / TIFF / AVIF / HEIF` | 原生 `BitmapFactory` + Android `ImageDecoder` 硬件解码 |
| ZIP 漫画包 | `.cbz` / `.zip` | 原生 `ZipFile` 中央目录随机读取，零整包解压 |
| 电子书漫画 | `.epub` | 解析 `container.xml` + `.opf` spine 页序与内嵌元数据 |
| PDF 文档 | `.pdf` | Android 系统原生 `PdfRenderer` 零体积高清光栅化 |
| RAR / 7z / TAR | `.cbr` / `.rar`（含 RAR5）/ `.cb7` / `.7z` / `.cbt` / `.tar` | 原生 NDK `libarchive`（`arm64-v8a`）顺序流式读取缓存 |

- **极简三模式原生阅读器**：
  - 支持 **条漫（无缝竖滚）**、**日漫（从右向左翻页）**、**普通翻页（从左向右）** 三种阅读模式，阅读中随时一键切换并保留当前页位置。
  - 原生双指缩放 / 双击缩放、左右 28% 边缘单击翻页、中央轻点唤出极简浮层、音量键翻页、全面屏手势返回、阅读进度自动持久化。
  - 作品详情页支持自然数字排序选卷，以及**长按章节**设为已读 / 本卷及之前已读 / 取消已读。
- **本地解析 + Bangumi 完整刮削**：
  - 自动读取目录及包内 `ComicInfo.xml`、EPUB 元数据与本地 `cover.*` 封面。
  - 接入 [Bangumi（番组计划）](https://bgm.tv) v0 二段详情接口，支持缺项自动刮削、详情页单本刮削、设置页**一键刮削全部漫画**，完整更新**标题、作者、类型、简介与高清封面**并离线持久化缓存到本地，断网完全不影响扫描与阅读。
- **静默自动 + 手动检查更新**：
  - 启动后静默检查 GitHub Releases 最新版本（优先通过 `/releases/latest` 跳转零限流探测，每 24 小时最多一次，失败零打扰）。
  - 检测到新版时仅在书架「设置」按钮右上角亮一颗极小纯白微点；设置页支持随时点击版本号查看更新说明并一键下载最新安装包。

---

## 目录组织建议

将本地漫画放入专属目录（默认 `内部存储/Just Manga`），支持以下任意结构：

```text
Just Manga/
├── 作品名 A/
│   ├── cover.jpg          # 可选，本地封面（缺省时自动提取首卷首页或由 Bangumi 刮削）
│   ├── ComicInfo.xml      # 可选，本地元数据
│   ├── 第01卷.cbz
│   └── 第02卷.cbz
├── 作品名 B/              # 散图章节子文件夹同样支持
│   ├── 第01话/
│   │   ├── 001.jpg
│   │   └── 002.jpg
│   └── 第02话/
└── 单行本 C.epub          # 单个 CBZ / CBR / CB7 / EPUB / PDF 文件直接放入根目录也可识别
```

---

## 下载与安装

1. 前往 [Releases](https://github.com/DE5DES/just-manga/releases) 页面下载最新的 `JustManga-<version>-arm64-v8a.apk`（适用于绝大多数现代 Android 9+ 手机）。
2. （可选，推荐）校验安装包 SHA-256 哈希：
   ```bash
   shasum -a 256 -c SHA256SUMS.txt
   ```
3. 安装后首次打开，按提示授予「所有文件访问权限」，并将本地漫画放入 `内部存储/Just Manga`（或在设置页修改专属目录路径）即可开始阅读。

### 使用 Obtainium 自动追踪更新

如果你使用 [Obtainium](https://github.com/ImranR98/Obtainium)，可直接添加本仓库地址：
`https://github.com/DE5DES/just-manga`
Obtainium 会自动追踪 GitHub Releases 中的 `arm64-v8a` APK，无需额外权限即可接收更新提醒。

### 官方发布签名证书指纹（SHA-256）

所有官方 Release APK 均使用同一把独立发布证书签名，支持无损覆盖升级：

```text
E5:08:2E:6B:1E:EF:D2:E4:3B:14:B0:6E:3B:12:CB:34:39:7C:41:9D:75:28:CA:5B:06:FB:C7:3C:C7:79:D6:65
```

---

## 权限与隐私说明

- **为什么需要「所有文件访问权限」（`MANAGE_EXTERNAL_STORAGE`）**：Android 11+ 的系统 SAF 接口在逐文件遍历多卷漫画与随机读取大体积压缩包时会引入显著的跨进程延迟。开启此权限仅用于让原生解码引擎直接高速读取你指定的**专属漫画目录**；Just Manga **不会**扫描专属目录之外的任何文件。
- **网络请求透明**：仅在你主动或按需触发「Bangumi 刮削」时向 `api.bgm.tv` / `lain.bgm.tv` 发送漫画名与下载封面，以及按 24 小时节流向 `github.com` / `api.github.com` 检查本仓库最新 Release。
- **零追踪**：无账号体系、无统计 SDK、无广告、不上传任何阅读记录或设备信息。

---

## 技术架构与从源码构建

- **UI 与状态管理**：纯原生 Kotlin + Jetpack Compose（纯 `compose.foundation`，零 Material3，`app/src/main/java/com/de5des/justmanga/ui/`），贯彻极端纯黑白无框极简设计，实现 3 列虚拟化封面墙/列表视图切换、无框筛选、自动隐现快速滑动轴、极简详情页、一屏 6 行设置页、零依赖 LRU 封面加载器、定制手绘线稿图标与 100% 实色纯黑阅读 HUD，R8 签名 `arm64-v8a` APK 仅约 **4.17 MB**。
- **原生阅读与解码引擎**：纯 Kotlin 原生 `MangaReaderView`（`app/src/main/java/com/de5des/justmanga/engine/`，经 Compose `AndroidView` 直接托管）承载全格式并发解码、超长条漫切片、后台预解码 LRU 缓存池、条漫/分页手势缩放与音量键翻页。
- **存储、刮削与更新**：`NativeStateStore` 热/冷/索引三文件原子落盘，零依赖 `HttpURLConnection` 实现 Bangumi 二段刮削与 GitHub 零限流检查更新（`app/src/main/java/com/de5des/justmanga/data/`）。

### 构建环境要求

- OpenJDK 17
- Android SDK（API 36，Build-Tools 36.0.0）

### 本地测试与构建

```bash
./gradlew :app:testDebugUnitTest      # 运行全部 JVM 单元测试
./gradlew :app:assembleRelease        # 编译 R8 压缩优化 Release APK
```

> **可选正式签名**：如需使用自己的发布证书，在仓库根目录 `keystore.properties` 或环境变量 `JUST_MANGA_KEYSTORE_PATH` / `JUST_MANGA_KEYSTORE_PASSWORD` / `JUST_MANGA_KEY_ALIAS` / `JUST_MANGA_KEY_PASSWORD` 中配置即可。

---

## 开源许可与致谢

本项目基于 [MIT License](./LICENSE) 开源。

感谢以下开源项目与公开服务：
- [Kotlin](https://kotlinlang.org/) & [Jetpack Compose](https://developer.android.com/compose)（Apache-2.0）
- [Android libarchive](https://github.com/zhanghai/AndroidLibarchive) / [libarchive](https://github.com/libarchive/libarchive)（BSD-2-Clause）— RAR / RAR5 / 7z / TAR 原生解压支持
- [Bangumi API](https://bangumi.github.io/api/) — 开源漫画元数据与封面资料
