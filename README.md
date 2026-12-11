# LosslessCum

[![License](https://img.shields.io/badge/license-MIT%20%2B%20Apache--2.0-blue.svg)](NOTICE)
[![API](https://img.shields.io/badge/API-29%2B-brightgreen.svg)](https://android-arsenal.com/api?level=29)
[![Release](https://img.shields.io/badge/release-v261209--r6-orange.svg)](https://github.com/pandipper/losslesscum-android/releases/latest)

**English** | [简体中文](README.zh-CN.md)

LosslessCum trims and splits video on Android without re-encoding. Retained segments are copied from the source stream and only the container is rewritten, so output quality matches the input.

## ✨ Features

1. 📊 **Session dashboard** — three charts on the home screen summarise recent editing sessions: total duration processed, number of segments written, and time saved against a re-encode.
2. 📱 **Responsive editor layout** — in landscape the tool rail moves to the side and the timeline takes the remaining width; in portrait the timeline spans the full width. The layout follows device rotation and the editing state is preserved.
3. ⚡ **Indexed import** — import builds an index over the container and keyframes instead of decoding frames, so a selected file becomes editable without a loading pass.
4. 🔇 **Muted preview** — playback during editing runs without audio, and the waveform is generated only when requested. Audio/video sync work is therefore absent while scrubbing; exported files keep the original audio track.
5. 💬 **Subtitle tracks** — an external subtitle track can be loaded alongside the video. On export, only cues that fall inside retained segments are written.
6. 🔍 **Frame-level zoom and segment lock** — the timeline supports two-finger pinch down to individual frames. Locked segments keep their in and out points while neighbouring cuts are adjusted.
7. 📦 **Export and source handling** — each export job can keep, archive or delete the source file in the same pass. Outputs are written to `output/`, archived sources to `archive/`.

<p align="center">
  <img src="docs/images/LosslessCum.png" width="200" alt="LosslessCum icon">
</p>

## Screenshots

| Home, settings, portrait editor | Waveform, segment lock, multiple cuts | Pinch to zoom the timeline |
| --- | --- | --- |
| <img src="docs/images/dashboard-settings-portrait.png" width="240" alt="Home screen, settings sheet and portrait editing layout"> | <img src="docs/images/waveform-lock-multi-segment.png" width="240" alt="Waveform display with locked segments and several cuts"> | <img src="docs/images/timeline-pinch-zoom.png" width="240" alt="Timeline zoomed with a two-finger pinch"> |

## Usage

1. **Import** — select a video file. A working folder is authorised once; exports are written to its `output/` and do not enter the system gallery.
2. **Edit** — drag the trim handles, split at any position, rotate when the orientation metadata is wrong, or run smart cut to locate silence.
3. **Export** — merge the segments into one file or write them separately, select the audio track, then keep, archive or delete the source.

Additional tools: keyframe snapping, silence / scene / black-frame / freeze detection before a cut is committed, batch export, multiple audio track selection, and session restore for edits that were interrupted.

## Download

APK from the [latest release](https://github.com/pandipper/losslesscum-android/releases/latest). Android 10 (API 29) or later.

## Build

Requires JDK 17, Android SDK 36 and Gradle 9.2.1.

```bash
git clone https://github.com/pandipper/losslesscum-android.git
cd losslesscum-android
./gradlew assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

## License

MIT and Apache-2.0; see [NOTICE](NOTICE) and [LICENSE](LICENSE).
