<p align="center">
  <img src="docs/readme-assets/banner.svg" width="1000" alt="LosslessCum: lossless video trimming and merging for Android">
</p>

[![License](https://img.shields.io/badge/license-MIT%20%2B%20Apache--2.0-blue.svg)](NOTICE)
[![API](https://img.shields.io/badge/API-29%2B-brightgreen.svg)](https://android-arsenal.com/api?level=29)
[![Release](https://img.shields.io/badge/release-v261209--r6-orange.svg)](https://github.com/pandipper/losslesscum-android/releases/latest)

**English** | [简体中文](README.zh-CN.md)

LosslessCum trims, splits and merges video on Android without re-encoding. Retained ranges are copied from the source stream and only the container is rewritten, so the output is bit-for-bit the same video, cut shorter.

## Why it is different

Most Android editors decode every frame, re-encode the result, and hand you a smaller, softer file. Cuts here are snapped to keyframes and the samples are copied through, so an export of an 86-minute 4K source finishes in seconds and the picture never changes quality.

| | Re-encoding editor | LosslessCum |
| --- | --- | --- |
| Export time | Real time or slower | Seconds |
| Output quality | Reduced | Identical to source |
| Export size | Re-written | Only the kept ranges |
| Battery / heat | Sustained load | Brief |

## Features

1. **Merge as a segment property** — put the editor in merge mode, tap the ranges that belong together, and they leave as one file. Merging does not export anything; it only changes how the next export is written. Groups are counted per clip, so one session can still produce several files.
2. **One subtitle file per output** — with an external subtitle loaded, each exported clip gets its own sidecar `.srt`, cut to exactly the ranges in that file and named to match it, so players pair them up by name.
3. **Lifetime totals on the dashboard** — alongside the per-edit averages, the home screen keeps a running total of time removed by cutting and storage not written. Long-press the circular-arrow icon to clear the history.
4. **Session-scoped source handling** — keep, archive or delete the original in the same pass as the export. Outputs go to `output/`, archived sources to `archive/`. Once the export is done the editor closes to the home screen: the source is gone and there is nothing left to edit.
5. **Indexed import and muted preview** — import indexes the container and keyframes instead of decoding frames, and editing playback is silent with the waveform generated on request. Audio/video sync work disappears while scrubbing; exports keep the original audio track.
6. **Frame-level timeline** — two-finger pinch down to individual frames, keyframe snapping on every cut, and locked segments that hold their in and out points while neighbouring cuts are adjusted.
7. **Adaptive layout** — in landscape the tool rail moves to the side and the timeline takes the remaining width; portrait spans the full width. Rotation preserves the editing state.

<p align="center">
  <img src="docs/images/dashboard-settings-portrait.png" width="220" alt="Home screen with statistics, settings sheet and portrait editing layout">
  <img src="docs/images/waveform-lock-multi-segment.png" width="220" alt="Waveform display with locked segments and several cuts">
  <img src="docs/images/timeline-pinch-zoom.png" width="220" alt="Timeline zoomed in with a two-finger pinch">
</p>

## Usage

1. **Import** — pick a video. The working folder is authorised once; exports are written to its `output/` and never enter the system gallery.
2. **Edit** — drag the trim handles, split anywhere, rotate when the orientation metadata is wrong, or run smart cut to locate silence, scene changes, black frames or frozen passages before committing a cut.
3. **Merge** (optional) — tap the merge icon, select the segments that belong together, tap it again to finish. The selected ranges show a numbered band on the timeline.
4. **Export** — choose combined, per-group or per-segment output, pick the audio tracks, then keep, archive or delete the source. A single "Export complete" notice confirms it and the editor returns to the home screen.

Additional tools: batch export across a playlist, multiple audio track selection, session restore for interrupted edits, and an analysis cache that keeps waveform and visual scan results between visits.

## Build

Requires JDK 17, Android SDK 36 and Gradle 9.2.1.

```bash
git clone https://github.com/pandipper/losslesscum-android.git
cd losslesscum-android
./gradlew assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/app-debug.apk`. Verification runs through `./scripts/dev-scripts/project-verify.sh` (Detekt, unit tests, Android Lint, coverage gate).

## Project layout

| Path | Contents |
| --- | --- |
| `:app` | UI, Compose screens, ViewModels |
| `:core:domain` | Pure JVM models and use cases |
| `:core:data` | Repositories, SAF storage, preferences |
| `:engine` | `MediaExtractor` / `MediaMuxer` pipeline |

`:core:domain` has no Android dependencies, `:app` reaches `:engine` only through domain interfaces, and shared media is read and written exclusively through SAF or `ContentResolver`.

## Download

APK from the [latest release](https://github.com/pandipper/losslesscum-android/releases/latest). Android 10 (API 29) or later.

## License

MIT and Apache-2.0; see [NOTICE](NOTICE) and [LICENSE](LICENSE). Built on [losslesscut-android](https://github.com/tazztone/losslesscut-android) by tazztone, which derives from [LosslessCut](https://github.com/mifi/lossless-cut) by Mikael Finstad.
