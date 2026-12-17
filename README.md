# GalleryDemo

GalleryDemo 是一个用 Java 编写的 Android 本地相册原型，重点是让用户在大量照片和视频中按时间快速定位、连续缩放网格，并在查看大图后回到原来的浏览位置。交互设计参考 ColorOS 相册。

**当前进度：版本 M · 双规格 JPEG 缩略图缓存。** Debug APK 已构建，本地逻辑与缓存冒烟测试已通过。版本 M 在真机上的闪烁改善、内存占用和冷启动速度仍待验证。

## 已实现的功能

| 场景 | 操作与效果 |
| --- | --- |
| 时间轴 | 从系统媒体库读取授权范围内的照片和视频。旧照片在上，新照片在下，首次打开定位到最新一行。顶部显示可见日期范围，底部显示照片和视频数量。 |
| 网格缩放 | 双指捏合，在 **3、5、15、31 列**之间连续缩放。以双指焦点附近的照片为锚点，松手吸附到相邻档位。点击左下角按钮也可切换列数。 |
| 快速定位 | 滚动时右侧出现双箭头滑块。按住拖动可查看日期气泡并快速跳转；松手后恢复上下工具栏。 |
| 边界与界面 | 滑至顶部可让首行停在日期栏下方；底部可拉出统计区。越过端点后弹性回位。顶栏和悬浮按钮使用局部背景模糊。 |
| 大图浏览 | 点击照片打开大图，左右滑动翻页，单击显隐工具栏，双击在完整显示和铺满屏幕之间切换。支持双指缩放、放大后平移、底部缩略条选图及下拉退出。 |
| 视频 | 3 列和 5 列网格显示时长。打开视频后点击播放，格式支持取决于设备的系统解码器。 |

**功能边界：** 当前以浏览为主。搜索、筛选、图集切换以及大图页的分享、收藏、编辑、删除、详情等入口尚未接入完整业务功能。地点信息仅尝试读取本地可用的 EXIF 数据，不联网查询地名。

## 开发里程碑

| 阶段 | 主要变化 |
| --- | --- |
| A–D | 探索时间轴布局和多档缩放，建立自定义 Canvas 网格。 |
| E | 引入 `ZoomGrid`，用相对锚点计算相邻档位的图片位置，减少缩放过程中的横向跳动。 |
| F–J | 实现沉浸式顶栏、悬浮导航和局部模糊，调整按钮材质、图标、字号和照片间距。Android 12 及以上在硬件加速时使用 GPU 顶栏模糊。 |
| K | 加入右侧快速滑块、日期气泡及拖动时工具栏渐隐。 |
| L | 接入照片与视频混排、首尾停留区、媒体统计、大图查看器和视频播放。 |
| **M** | 分离当前可见位图和历史缓存，加入两档持久化 JPEG 预览，针对静止时照片反复变成占位色块的问题重构加载流程。 |

上述字母是开发阶段标记，不是 Android 发布版本号。Git 仓库以版本 M 为初始基线。

## 缩略图与原图

网格优先复用当前可见位图和内存缓存，未命中时读取应用私有目录中的 JPEG；磁盘也未命中时，再由系统缩略图、原图或视频帧生成预览。新规格未就绪时，已有图片继续显示。

| 规格 | 用途 | JPEG 质量 |
| --- | --- | ---: |
| 64 × 64 | 15 / 31 列网格、大图页缩略条 | 82 |
| 384 × 384 | 3 / 5 列网格 | 90 |

- **内存：** 网格使用 RGB_565。历史 LRU 上限为 6 MiB，可见位图与历史缓存合计目标为 32 MiB。可见图片优先保留，这不是应用总内存的硬上限。
- **磁盘：** `cache/thumbnails/jpeg-sdr-v1/`，超过 512 MiB 时清理至 400 MiB。缓存键包含媒体 URI、修改时间、文件大小及可用的媒体修改版本。缓存被清理后可按需重建。
- **Ultra HDR：** 两档 JPEG 都是 SDR 预览，不覆盖原文件。大图独立读取原始媒体 URI；尚未实现和验证完整的 HDR Gain Map 显示链路。

## 构建与运行

最低支持 Android 8.0（API 26）。项目使用 Java 17 语言级别、Android SDK 34、Android Gradle Plugin 8.5.2。已验证的构建环境为 JDK 21 + Gradle 8.9。

仓库暂未包含 Gradle Wrapper。请安装 Gradle 8.9，并通过 `ANDROID_HOME` 或本机 `local.properties` 中的 `sdk.dir` 指定 Android SDK 路径。首次构建需要下载依赖。

```sh
git clone https://github.com/CoderCore/GalleryDemo.git
cd GalleryDemo
gradle assembleDebug
```

APK 输出：`app/build/outputs/apk/debug/app-debug.apk`。安装调试版后，按系统提示选择允许访问的照片和视频。Android 14 及以上支持仅授权部分媒体，时间轴和统计数量均以可访问的内容为准。

## 验证进度

在仓库根目录执行以下命令，可在 macOS / Linux 上运行不依赖 Android 设备的检查。冷写和热读使用同一个临时目录、两个独立的 JVM 进程。

```sh
out=$(mktemp -d)
src=app/src/main/java/com/demo/gallery
javac -d "$out" "$src/ZoomGrid.java" "$src/ViewerMath.java"   "$src/ThumbDisk.java" "$src/VisibleThumbs.java"   checks/VersionLCheck.java checks/VersionMSmoke.java
java -cp "$out" com.demo.gallery.VersionLCheck
java -Djava.awt.headless=true -cp "$out" com.demo.gallery.VersionMSmoke "$out" cold
java -Djava.awt.headless=true -cp "$out" com.demo.gallery.VersionMSmoke "$out" warm
```

- **已通过：** 71,449 项网格和大图几何逻辑断言；合成 JPEG 跨进程读写、缓存键失效、写入失败清理、容量淘汰与可见位图保护测试。
- **模拟结果：** 1216 × 2640 网格模型中，帧结束时统计的位图缓存峰值为 22.88 MiB。该数值不包含解码临时对象、GPU 纹理或大图，也不是手机实测结果。
- **下一步：** 真机复测 3 / 5 列静止闪烁及反复缩放，检查 15 / 31 列快速滚动、进程重启后的磁盘命中与内存占用，再评估 Ultra HDR 显示和预览画质。
