<p align="center">
  <img src="docs/readme-assets/banner-en.png" width="1000" alt="LosslessCum: lossless video trimming and merging for Android">
</p>

[![License](https://img.shields.io/badge/license-MIT%20%2B%20Apache--2.0-blue.svg)](NOTICE)
[![API](https://img.shields.io/badge/API-29%2B-brightgreen.svg)](https://android-arsenal.com/api?level=29)
[![Release](https://img.shields.io/badge/release-v261218--r9-orange.svg)](https://github.com/pandipper/losslesscum-android/releases/latest)

[简体中文](README.md) | **English**

LosslessCum trims, splits and merges video on Android without re-encoding. Retained ranges are copied from the source stream and only the container is rewritten, so the output is bit-for-bit the same video, cut shorter.

## Why it is different

Most Android editors decode every frame, re-encode the result, and hand you a smaller, softer file. Cuts here are snapped to keyframes and the samples are copied through, so an export of an 86-minute 4K source finishes in seconds and the picture never changes quality.

| | Re-encoding editor | LosslessCum |
| --- | --- | --- |
| Export time | Real time or slower | Seconds |
| Output quality | Reduced | Identical to source |
| Export size | Re-written | Only the kept ranges |
| Battery / heat | Sustained load | Brief |

<p align="center">
  <img src="docs/images/screenshot_portrait.webp" width="230" alt="Portrait editor with trim handles, segments and waveform timeline">
  <img src="docs/images/screenshot_smart_cut_silence.webp" width="230" alt="Smart cut: silence detection settings and preview">
  <img src="docs/images/screenshot_landscape.webp" width="420" alt="Landscape editor with side toolbar and timeline">
</p>

## Features

1. **Lossless cutting and merging** — cuts snap to keyframes and audio/video samples are copied, never re-encoded. Merge mode combines the selected segments into one file; merging only changes how the next export is written and does not start an export.
2. **Match subtitles by number** — "Match subtitles" on the home screen scans the working folder, pairs videos with external `.srt` files by their detected number, and writes the subtitle slices that match each clip's time range beside the video. Videos move to `output/with_subtitle/` and share the subtitle name; when a move fails the video stays where it was, the subtitle is written next to it, and the count is reported.
3. **Standardized export names** — on by default in Settings. A detected number turns the export into `{number}_{timecode}.{ext}`; without a number the original base name is kept, and the timecode is always kept. Name collisions get `_1`, `_2` before the extension.
4. **Export folders and archiving** — exports with a subtitle go to `output/with_subtitle/`, everything else to `output/`. After export the source can be kept, archived or deleted; archiving verifies the copied byte count before deleting the original and keeps the source if anything fails.
5. **Frame-level timeline and smart cut** — pinch down to single frames, snap cuts to keyframes, lock segments, and detect silence, scene changes, black frames or frozen passages before committing a cut.
6. **Adaptive layout** — in landscape the tool rail moves to the side and the timeline takes the remaining width; portrait spans the full width. Rotation preserves the editing state.

## Usage

1. **Import** — pick a video. The working folder is authorised once; exports are written to its `output/` and never enter the system gallery.
2. **Edit** — drag the trim handles, split anywhere, rotate when the orientation metadata is wrong, or run smart cut to locate silence, scene changes, black frames or frozen passages before committing a cut.
3. **Merge** (optional) — tap the merge icon, select the segments that belong together, tap it again to finish. The selected ranges show a numbered band on the timeline.
4. **Export** — choose combined, per-group or per-segment output, pick the audio tracks, then keep, archive or delete the source. A single "Export complete" notice confirms it and the editor returns to the home screen.
5. **Match subtitles** (optional) — tap "Match subtitles" on the home screen, tick the pairs to write, then tap "Write subtitles".

Additional tools: batch export across a playlist, multiple audio track selection, session restore for interrupted edits, and an analysis cache that keeps waveform and visual scan results between visits.

## Subtitle number rules

The "Number rules" list in Settings is evaluated in order and stops at the first match. Default order:

1. FC2 PPV: `fc2 ppv 123456` → `FC2-PPV-123456`
2. 5 letters + 3 digits: `HUNTB-123` → `HUNTB-123`
3. 2–6 letters + 3–5 digits (fallback): `ab-123` → `AB-123`
4. FC2 without PPV (lowest-priority fallback)

Rules can be added, edited and removed in Settings; they are regular expressions.

## Download

APK from the [latest release](https://github.com/pandipper/losslesscum-android/releases/latest). Android 10 (API 29) or later.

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

## License

MIT and Apache-2.0; see [NOTICE](NOTICE) and [LICENSE](LICENSE). Built on [losslesscut-android](https://github.com/tazztone/losslesscut-android) by tazztone, which derives from [LosslessCut](https://github.com/mifi/lossless-cut) by Mikael Finstad.
