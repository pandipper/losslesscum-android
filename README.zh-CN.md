# LosslessCum

[![License](https://img.shields.io/badge/license-MIT%20%2B%20Apache--2.0-blue.svg)](NOTICE)
[![API](https://img.shields.io/badge/API-29%2B-brightgreen.svg)](https://android-arsenal.com/api?level=29)
[![Release](https://img.shields.io/badge/release-v261209--r6-orange.svg)](https://github.com/pandipper/losslesscum-android/releases/latest)

[English](README.md) | **简体中文**

在手机上剪辑视频，一个像素都不动。选好文件，拖动两端，导出——留下的是原本就存在的画面。

## ✨ 快在哪

- 📊 **首页会说话** — 三张图表把最近的剪辑摊在首页，这周剪了多少一眼就知道。
- 📱 **横屏竖屏都是同一个编辑器** — 横过来是侧栏，竖起来是全宽时间轴，转个身接着剪。
- ⚡ **打开就是秒进** — 导入只建索引不去解码，点中文件编辑器已经就绪。
- 🎚 **预览静音，导出有声** — 剪辑时播放不带声音，波形想用才加载，省掉音画同步的负担。导出的文件照旧带着音频。
- 💬 **字幕跟着片段走** — 载入字幕轨道，导出后留下的只是你保留那几段里的字幕。
- 🔍 **放大到帧，锁定到片段** — 双指把时间轴捏到帧级，加锁的片段在你剪旁边时纹丝不动。
- 📦 **导出顺手收尾** — 同一个动作里保留、归档或删除原片，`output/` 和 `archive/` 已经给你建好。

<p align="center">
  <img src="docs/images/LosslessCum.png" width="200" alt="LosslessCum 图标">
</p>

## 📷 界面截图

| 首页、设置、竖屏剪辑 | 波形、锁片段、多个切片 | 双指缩放时间轴 |
| --- | --- | --- |
| <img src="docs/images/dashboard-settings-portrait.png" width="240" alt="首页、设置面板与竖屏剪辑界面"> | <img src="docs/images/waveform-lock-multi-segment.png" width="240" alt="波形显示、已锁定的片段与多个切片"> | <img src="docs/images/timeline-pinch-zoom.png" width="240" alt="双指缩放后的时间轴"> |

## 🎬 三步就剪完

1. **加载素材** — 选中文件。工作目录授权一次，导出进它的 `output/`，不落到相册里。
2. **剪** — 拖两端、想切就切、方向不对就旋转，或者让智能切割去找静音。
3. **导出** — 拼成一个文件或分开输出，挑好轨道，顺手归档或删除原片。

还带这些：关键帧吸附，切点落在关键帧上所以才快；静音、场景、黑帧、冻结检测，切之前能预览；批量导出；多轨道选择；中途退出再回来，会话还在。

## ⬇️ 下载

APK 在 [最新发布](https://github.com/pandipper/losslesscum-android/releases/latest)，要求 Android 10 及以上。

## 🛠 自己编译

需要 JDK 17、Android SDK 36、Gradle 9.2.1。

```bash
git clone https://github.com/pandipper/losslesscum-android.git
cd losslesscum-android
./gradlew assembleDebug
```

APK 在 `app/build/outputs/apk/debug/app-debug.apk`。

## 许可证

MIT 与 Apache-2.0，见 [NOTICE](NOTICE) 和 [LICENSE](LICENSE)。
