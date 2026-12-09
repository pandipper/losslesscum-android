# LosslessCum

[![License](https://img.shields.io/badge/license-MIT%20%2B%20Apache--2.0-blue.svg)](NOTICE)
[![API](https://img.shields.io/badge/API-29%2B-brightgreen.svg?style=flat)](https://android-arsenal.com/api?level=29)
[![Release](https://img.shields.io/badge/release-v261209--r6-orange.svg)](https://github.com/pandipper/losslesscum-android/releases/latest)

**LosslessCum** is a Chinese-localized, feature-extended fork of
[tazztone/losslesscut-android](https://github.com/tazztone/losslesscut-android), itself based on
[Mikael Finstad's LosslessCut](https://github.com/mifi/lossless-cut). It is a high-performance
Android app for **instant, lossless media trimming and merging**: by manipulating compatible
codecs (**H.264, H.265, AAC**) at the container level, it keeps original quality and exports at
maximum speed without re-encoding.

<p align="center">
  <img src="docs/images/ic_banner.webp" width="400" alt="LosslessCum Banner">
</p>

> **Installing over an older build?** Since r6 the application id is `com.pandipper.losslesscut`
> (formerly `com.tazztone.losslesscut`). Android treats these as different apps, so uninstall the
> old version first. Saved sessions, preferences and folder grants do not carry over.

## ✨ What this fork adds

On top of upstream LosslessCut's lossless engine, this build adds:

- **Simplified Chinese localization** across the whole app, with German kept in sync (three
  languages, 380 aligned strings).
- **New branding** — redrawn launcher icon and splash artwork, light adaptive-icon background.
- **Hold-to-step gestures** — hold the left/right half of the picture while paused to step 1s / 5s /
  10s; double-tap toggles playback, single tap stays silent so it never fights the hold gesture.
- **Segment locking** that survives undo/redo.
- **Working-directory import** — grant one SAF folder once; `output/` and `archive/` sub-folders
  are created and adopted automatically, so no repeated permission prompts.
- **Privacy by design** — exports written through SAF never enter MediaStore or the gallery; the
  app has no network permission and collects no data.
- **Archive-then-delete** — optionally copy originals to the archive folder before deleting them.
- **Export diagnostics** — on failure, a plain-text report (full cause chain, device and clip
  details) is written to `<working folder>/diagnostics/`, no adb required.
- **Edit statistics dashboard** with three charts over recent sessions.
- **Export progress overlay** with localized errors, and a fix for a post-export dashboard crash.

## ✨ Core features (from upstream)

### ⚡ Zero-Loss Direct Bitstream Engine
- 🚀 **Direct Muxing**: trims and merges video (`.mp4`) and audio (`.m4a`) with native
  `MediaExtractor` / `MediaMuxer`, zero transcoding.
- 📦 **Batch Export & Merge**: export kept ranges individually or merge them into one seamless file.
- 🎼 **Smart Audio Extraction**: audio-only exports go to lossless `.m4a`.
- 🔄 **Rotation Metadata**: apply orientation fixes without re-encoding.

### 🧰 Unified Editor Workflow
- 📥 **One Entry Point**: load from the dashboard into a single editor for trimming, splitting,
  rotation and export.
- 🕘 **Recent Sessions**: resume dirty sessions from the dashboard.
- 🎛️ **Export Surface**: combined or separate output, rotation, track selection, archive/delete
  choices in one modal.

### 🎞️ Timeline & Ergonomics
- 🔍 **Precision Timeline**: keyframe snapping, zoom, haptic feedback, frame-accurate transport.
- 🎵 **Waveform Display**: inspect audio streams and toggle waveforms on/off.
- 🤖 **Smart Cut**: silence detection and experimental visual detection (scene / black / freeze /
  blur) with interactive preview.
- 📱 **Adaptive Layout**: responsive landscape sidebar and portrait editor.

## 🛠️ How it works

Unlike editors that decode and re-encode every frame, LosslessCum works at the **container level**:

1. **Probe** — read stream metadata, tracks and sync keyframes.
2. **Visualize** — draw a zoomable timeline where keyframes are mandatory snapping boundaries.
3. **Mux** — copy original encoded sample buffers straight into the output container.

## 🚀 Getting started

### Using the app
1. Tap **Load media** and grant a working folder (optional but recommended — exports then land in
   its `output/` sub-folder and stay out of the gallery).
2. Select a video or audio file, then trim, split, rotate, or run Smart Cut on the timeline.
3. Tap **Export** to choose combined/separate output, rotation, tracks, archive and delete options.
4. On failure, check `<working folder>/diagnostics/` for the full error report.

### Building
Prerequisites: **JDK 17 or 21**, **Android SDK 36** (target) / **29** (min), **AGP 9+ / Gradle 9.2+**.

```bash
git clone https://github.com/pandipper/losslesscum-android.git
cd losslesscum-android
./gradlew assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk
```

### Downloads
Prebuilt APKs are published on [GitHub Releases](https://github.com/pandipper/losslesscum-android/releases/latest).

## 🤝 Contributing

The project follows **MVVM + Clean Architecture** with strict module boundaries:

- Core logic belongs in `:core:domain`, `:core:data` or `:engine`.
- Business logic lives in Use Cases inside `:core:domain`.
- Run `./scripts/dev-scripts/project-verify.sh` before submitting a PR (it also checks the 80%
  minimum domain coverage threshold).

## 🛡️ Security policy

Report vulnerabilities privately via
[GitHub Security Advisories](https://github.com/pandipper/losslesscum-android/security/advisories/new)
rather than a public issue. See [SECURITY.md](SECURITY.md).

## 📚 Documentation

- 🏗️ [Architecture & Technical Reference](docs/architecture.md)
- 📖 [Domain Model & Glossary](GLOSSARY.md)
- 🛠️ [Contributing Guide](CONTRIBUTING.md)
- ⚙️ [Build Tooling Matrix](docs/build-tooling.md)
- 🔒 [Privacy Policy](docs/privacy.html)

## 📄 License

This project is distributed under the terms described in [NOTICE](NOTICE):

- **MIT License** — see [LICENSE](LICENSE).
- **Apache License 2.0** — work derived from
  [tazztone/losslesscut-android](https://github.com/tazztone/losslesscut-android); the full text is
  in [LICENSE](LICENSE).

Both `LICENSE` and `NOTICE` must be kept with any distribution.
