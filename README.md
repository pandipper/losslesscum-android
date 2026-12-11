# LosslessCum

[![License](https://img.shields.io/badge/license-MIT%20%2B%20Apache--2.0-blue.svg)](NOTICE)
[![API](https://img.shields.io/badge/API-29%2B-brightgreen.svg)](https://android-arsenal.com/api?level=29)
[![Release](https://img.shields.io/badge/release-v261209--r6-orange.svg)](https://github.com/pandipper/losslesscum-android/releases/latest)

**English** | [简体中文](README.zh-CN.md)

Cut video on your phone without touching a single pixel. Load a file, drag the handles, export — what you keep is exactly what was already there.

## ✨ What makes it quick

- 📊 **A home screen that reports back** — three charts summarise your recent sessions, so you see how the week went at a glance.
- 📱 **Portrait or landscape, same editor** — side rail when the phone is sideways, full-width timeline when it is upright. Turn the device and carry on.
- ⚡ **Loads in a blink** — importing builds an index instead of decoding the file, so the editor is ready the moment you pick a clip.
- 🎚 **Quiet preview, real audio out** — playback runs muted and the waveform only loads if you ask for it, so there is no audio sync to fight. The export still carries the sound.
- 💬 **Subtitles ride along** — load a subtitle track and the export keeps only the lines that fall inside the pieces you kept.
- 🔍 **Zoom in, lock in** — pinch the timeline down to the frame, lock a segment so it holds still while you carve around it.
- 📦 **Export that cleans up** — keep, archive or delete the source in the same pass; `output/` and `archive/` are ready for you.

<p align="center">
  <img src="docs/images/LosslessCum.png" width="200" alt="LosslessCum icon">
</p>

## 📷 Screenshots

| Home, settings, portrait editor | Waveform, segment lock, multiple cuts | Pinch to zoom the timeline |
| --- | --- | --- |
| <img src="docs/images/dashboard-settings-portrait.png" width="240" alt="Home screen, settings sheet and portrait editing layout"> | <img src="docs/images/waveform-lock-multi-segment.png" width="240" alt="Waveform display with locked segments and several cuts"> | <img src="docs/images/timeline-pinch-zoom.png" width="240" alt="Timeline zoomed with a two-finger pinch"> |

## 🎬 Three steps

1. **Load media** — pick your file. Grant a working folder once and exports land in its `output/`, out of your gallery.
2. **Cut** — drag the handles, split where you like, rotate if the phone got it wrong, or let smart cut find the silence.
3. **Export** — merge the pieces or write them separately, choose the track, then archive or delete the original.

Around that: keyframe snapping so cuts stay instant, silence and scene/black/freeze detection before you commit, batch export, multi-track selection, and sessions that come back if you leave mid-edit.

## ⬇️ Download

Grab the APK from the [latest release](https://github.com/pandipper/losslesscum-android/releases/latest). Android 10 or newer.

## 🛠 Build it yourself

Needs JDK 17, Android SDK 36 and Gradle 9.2.1.

```bash
git clone https://github.com/pandipper/losslesscum-android.git
cd losslesscum-android
./gradlew assembleDebug
```

The APK lands in `app/build/outputs/apk/debug/app-debug.apk`.

## License

MIT and Apache-2.0; see [NOTICE](NOTICE) and [LICENSE](LICENSE).
