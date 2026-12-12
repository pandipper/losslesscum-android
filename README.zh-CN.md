<p align="center">
  <img src="docs/readme-assets/banner.svg" width="1000" alt="LosslessCum：Android 上的无损视频裁剪与合并">
</p>

[![License](https://img.shields.io/badge/license-MIT%20%2B%20Apache--2.0-blue.svg)](NOTICE)
[![API](https://img.shields.io/badge/API-29%2B-brightgreen.svg)](https://android-arsenal.com/api?level=29)
[![Release](https://img.shields.io/badge/release-v261209--r6-orange.svg)](https://github.com/pandipper/losslesscum-android/releases/latest)

[English](README.md) | **简体中文**

LosslessCum 在 Android 上完成视频裁剪、切分与合并，不做重新编码。保留的区间直接从源码流拷贝，只重写容器，导出的画面与原文件完全一致，只是变短了。

## 与其他剪辑应用的区别

多数 Android 剪辑应用逐帧解码、重新编码，交给你一个更小、更糊的文件。这里的剪切点吸附到关键帧，样本原样拷贝，因此 86 分钟的 4K 素材几秒就能导出，画质没有任何损失。

| | 重新编码类剪辑应用 | LosslessCum |
| --- | --- | --- |
| 导出耗时 | 等于或长于片长 | 数秒 |
| 输出画质 | 有损失 | 与原文件一致 |
| 导出体积 | 重新生成 | 仅保留区间 |
| 功耗与发热 | 持续满载 | 短暂 |

## 功能特性

1. **合并是片段的属性** — 进入合并模式，点选需要放在一起的片段，它们就会输出为同一个文件。合并本身不触发导出，只改变下一次导出的写法。分组按片段所在文件独立计算，一次会话可以产生多个成片。
2. **每个成片配一条字幕** — 载入外挂字幕后，每个导出的片段都会得到同名的 `.srt`，内容按该文件包含的区间裁剪，名字与成片一一对应，播放器可自动配对。
3. **首页累计统计** — 除每次剪辑的平均值外，首页还记录剪辑累计省下的时长与未写入的存储。长按统计区的循环箭头图标可清空历史。
4. **原片处理与导出同步完成** — 导出时可在同一流程内保留、归档或删除原文件。成片写入 `output/`，归档的源文件写入 `archive/`。导出结束后编辑器直接回到主页：原片已经处理完，留在剪辑区无事可做。
5. **索引式导入与静音预览** — 导入阶段对容器与关键帧建立索引，不做逐帧解码；编辑期间的播放不输出音频，波形按需生成。拖动定位时不涉及音画同步，导出的文件仍保留原始音轨。
6. **帧级时间轴** — 支持双指缩放至单帧，剪切点吸附关键帧；锁定后的片段保持进出点不变，可继续调整相邻切片。
7. **自适应布局** — 横屏时工具栏移至侧边，时间轴占用剩余宽度；竖屏时占满整宽。旋转后编辑状态保留。

<p align="center">
  <img src="docs/images/dashboard-settings-portrait.png" width="220" alt="首页统计、设置面板与竖屏剪辑界面">
  <img src="docs/images/waveform-lock-multi-segment.png" width="220" alt="波形显示、已锁定的片段与多个切片">
  <img src="docs/images/timeline-pinch-zoom.png" width="220" alt="双指缩放后的时间轴">
</p>

## 使用步骤

1. **导入** — 选择视频文件。工作目录只需授权一次，成片写入其 `output/`，不进入系统相册。
2. **编辑** — 拖动两端裁剪手柄，在任意位置切分；方向信息有误时旋转，或用智能切割定位静音、场景变化、黑帧、冻结画面后再确认切点。
3. **合并**（可选）— 点合并图标进入合并模式，选中要放在一起的片段，再点一次结束。被选中的片段会在时间轴上显示带编号的色带。
4. **导出** — 选择合并为单文件、按分组输出或逐段输出，挑选音轨，随后保留、归档或删除原片。完成后只提示一次「导出完成」，编辑器随即返回主页。

其他工具：播放列表批量导出、多音轨选择、编辑中断后恢复会话，以及缓存波形与视觉扫描结果的解析缓存。

## 编译

需要 JDK 17、Android SDK 36、Gradle 9.2.1。

```bash
git clone https://github.com/pandipper/losslesscum-android.git
cd losslesscum-android
./gradlew assembleDebug
```

APK 输出至 `app/build/outputs/apk/debug/app-debug.apk`。完整校验走 `./scripts/dev-scripts/project-verify.sh`（Detekt、单元测试、Android Lint、覆盖率门槛）。

## 项目结构

| 路径 | 内容 |
| --- | --- |
| `:app` | 界面、Compose 页面、ViewModel |
| `:core:domain` | 纯 JVM 模型与用例 |
| `:core:data` | 仓库实现、SAF 存储、偏好设置 |
| `:engine` | `MediaExtractor` / `MediaMuxer` 处理管线 |

`:core:domain` 不含 Android 依赖，`:app` 只通过领域接口访问 `:engine`，共享媒体一律经 SAF 或 `ContentResolver` 读写。

## 下载

APK 见 [最新发布](https://github.com/pandipper/losslesscum-android/releases/latest)。要求 Android 10（API 29）及以上。

## 许可证

MIT 与 Apache-2.0，见 [NOTICE](NOTICE) 与 [LICENSE](LICENSE)。基于 tazztone 的 [losslesscut-android](https://github.com/tazztone/losslesscut-android) 修改，后者源自 Mikael Finstad 的 [LosslessCut](https://github.com/mifi/lossless-cut)。
