# LosslessCum

[![License](https://img.shields.io/badge/license-MIT%20%2B%20Apache--2.0-blue.svg)](NOTICE)
[![API](https://img.shields.io/badge/API-29%2B-brightgreen.svg)](https://android-arsenal.com/api?level=29)
[![Release](https://img.shields.io/badge/release-v261209--r6-orange.svg)](https://github.com/pandipper/losslesscum-android/releases/latest)

[English](README.md) | **简体中文**

LosslessCum 在 Android 上完成视频裁剪与切分，不做重新编码。保留的片段直接从源码流拷贝，只重写容器，导出质量与原文件一致。

## ✨ 功能特性

1. 📊 **会话统计面板** — 首页以三张图表汇总最近的剪辑会话：处理总时长、写出片段数量、相较重新编码节省的时间。
2. 📱 **自适应编辑布局** — 横屏时工具栏移至侧边，时间轴占用剩余宽度；竖屏时时间轴占满整宽。布局随设备旋转切换，编辑状态保留。
3. ⚡ **索引式导入** — 导入阶段对容器与关键帧建立索引，不做逐帧解码，选中文件后即可进入编辑，无需等待加载。
4. 🔇 **静音预览** — 编辑期间的播放不输出音频，波形按需生成。拖动定位时不涉及音画同步，导出的文件仍保留原始音轨。
5. 💬 **字幕轨道** — 可随视频载入外挂字幕轨道。导出时仅写入落在保留片段区间内的字幕条目。
6. 🔍 **帧级缩放与片段锁定** — 时间轴支持双指缩放至单帧。锁定后的片段保持进出点不变，可对其相邻片段继续调整。
7. 📦 **导出与原片处理** — 每次导出可在同一流程内保留、归档或删除原文件。成片写入 `output/`，归档的源文件写入 `archive/`。

<p align="center">
  <img src="docs/images/LosslessCum.png" width="200" alt="LosslessCum 图标">
</p>

## 界面截图

| 首页、设置、竖屏剪辑 | 波形、锁片段、多个切片 | 双指缩放时间轴 |
| --- | --- | --- |
| <img src="docs/images/dashboard-settings-portrait.png" width="240" alt="首页、设置面板与竖屏剪辑界面"> | <img src="docs/images/waveform-lock-multi-segment.png" width="240" alt="波形显示、已锁定的片段与多个切片"> | <img src="docs/images/timeline-pinch-zoom.png" width="240" alt="双指缩放后的时间轴"> |

## 使用步骤

1. **导入** — 选择视频文件。工作目录只需授权一次，成片写入其 `output/`，不进入系统相册。
2. **编辑** — 拖动两端裁剪手柄，在任意位置切分，方向信息有误时旋转，或使用智能切割定位静音区间。
3. **导出** — 将片段合并为单个文件或分别输出，选择音轨，随后保留、归档或删除原片。

其他工具：关键帧吸附；切点确认前的静音、场景、黑帧、冻结检测；批量导出；多音轨选择；编辑中断后恢复会话。

## 下载

APK 见 [最新发布](https://github.com/pandipper/losslesscum-android/releases/latest)。要求 Android 10（API 29）及以上。

## 编译

需要 JDK 17、Android SDK 36、Gradle 9.2.1。

```bash
git clone https://github.com/pandipper/losslesscum-android.git
cd losslesscum-android
./gradlew assembleDebug
```

APK 输出至 `app/build/outputs/apk/debug/app-debug.apk`。

## 许可证

MIT 与 Apache-2.0，见 [NOTICE](NOTICE) 与 [LICENSE](LICENSE)。
