<div align="center">

<img src="docs/readme-assets/banner-en.png" alt="LosslessCum: lossless video trimming and merging for Android" width="100%" />

<br/>

<p><strong>Lossless video trimming and merging on Android. Cuts snap to keyframes, the kept ranges are copied straight from the source, and only the container is rewritten.</strong></p>

<p>Download: <a href="https://github.com/pandipper/losslesscum-android/releases/latest">GitHub Releases</a> · <a href="README.md">简体中文</a></p>

<p>
<img src="https://img.shields.io/badge/version-v1.0-0284c7?style=flat-square" alt="v1.0" />
<img src="https://img.shields.io/badge/Android-10%2B-38bdf8?style=flat-square" alt="Android 10+" />
<img src="https://img.shields.io/badge/UI-English%20%2F%20%E4%B8%AD%E6%96%87-7dd3fc?style=flat-square" alt="English / 中文" />
<img src="https://img.shields.io/badge/license-MIT%20%2B%20Apache--2.0-0ea5e9?style=flat-square" alt="MIT + Apache-2.0" />
</p>

</div>

<p align="center">
  <img src="docs/images/dashboard-settings-portrait.png" alt="Home screen, settings sheet and portrait editor" width="960" />
</p>

## Why it is different

Most Android editors decode every frame, re-encode the result, and hand you a smaller, softer file. Cuts here are snapped to keyframes and the samples are copied through, so an export of an 86-minute 4K source finishes in seconds and the picture never changes quality.

| | Re-encoding editor | LosslessCum |
| --- | --- | --- |
| Export time | Real time or slower | Seconds |
| Output quality | Reduced | Identical to source |
| Export size | Re-written | Only the kept ranges |
| Battery / heat | Sustained load | Brief |

<div align="center"><img src="docs/readme-assets/divider.svg" alt="" width="100%" /></div>

## Features

| Item | Description |
| :--- | :--- |
| Lossless cutting and merging | Cuts snap to keyframes and audio/video samples are copied, never re-encoded. Merge mode combines the selected segments into one file; merging only changes how the next export is written and does not start an export. |
| Batch subtitle matching | "Match subtitles" on the home screen scans the working folder, pairs videos with external `.srt` files by file name, and writes the subtitle slices that match each clip's time range beside the video. Videos move to `output/with_subtitle/` and share the subtitle name; when a move fails the video stays where it was, the subtitle is written next to it, and the count is reported. |
| Subtitle preview and style | The monitor shows the active subtitle at the top 5% of the actual video picture in white OPPO Sans UI. Default 22sp, adjustable 10–40sp, bold, show/hide, and shadow 0–100% (5% steps; 100% is deep gray). Settings survive restarts. |
| Subtitle picker and style sheet | The subtitle list and the size, bold, show and shadow controls share one row. The sheet is bottom-anchored and does not dim the editor; the top-right "Done" closes it, so style changes stay visible on the monitor. |
| Subtitle download | "Download subtitles" on the home screen fetches Simplified Chinese subtitles from SubtitleCat by title number. |
| Organize names | "Organize names" on the home screen previews and renames videos in bulk by rule, avoiding duplicate names. |
| Standardized export names | On by default in Settings. When a file renaming rule matches, the exported clip is named after the result plus its timecode; when nothing matches, the original base name is kept, and the timecode is always kept. Name collisions get `_1`, `_2` before the extension. |
| Export folders and archiving | Exports with a subtitle go to `output/with_subtitle/`, everything else to `output/`. After export the source can be kept, archived or deleted; archiving verifies the copied byte count before deleting the original and keeps the source if anything fails. |
| Frame-level timeline and smart cut | Pinch down to single frames, snap cuts to keyframes, lock segments, and detect silence, scene changes, black frames or frozen passages before committing a cut. |
| Adaptive layout | In landscape the tool rail moves to the side and the timeline takes the remaining width; portrait spans the full width. Rotation preserves the editing state. |

<table align="center">
<tr>
<td align="center" valign="top"><img src="docs/images/waveform-lock-multi-segment.png" alt="Waveform, locked segments and several cuts" width="100%" /><br/><sub>Waveform, locked segments and several cuts</sub></td>
<td align="center" valign="top"><img src="docs/images/timeline-pinch-zoom.png" alt="Timeline zoomed in with a two-finger pinch" width="100%" /><br/><sub>Timeline zoomed in with a two-finger pinch</sub></td>
</tr>
</table>

<div align="center"><img src="docs/readme-assets/divider.svg" alt="" width="100%" /></div>

## Usage

1. **Import** — pick a video. The working folder is authorised once; exports are written to its `output/` and never enter the system gallery.
2. **Edit** — drag the trim handles, split anywhere, rotate when the orientation metadata is wrong, or run smart cut to locate silence, scene changes, black frames or frozen passages before committing a cut.
3. **Merge** (optional) — tap the merge icon, select the segments that belong together, tap it again to finish. The selected ranges show a numbered band on the timeline.
4. **Export** — choose combined, per-group or per-segment output, pick the audio tracks, then keep, archive or delete the source. A single "Export complete" notice confirms it and the editor returns to the home screen.
5. **Match subtitles** (optional) — tap "Match subtitles" on the home screen, tick the pairs to write, then tap "Write subtitles".

Additional tools: batch export across a playlist, multiple audio track selection, session restore for interrupted edits, and an analysis cache that keeps waveform and visual scan results between visits.

<div align="center"><img src="docs/readme-assets/divider.svg" alt="" width="100%" /></div>

## File renaming rules

The file renaming rules in Settings control how exports and subtitle matching name files. Rules can be added, edited and removed, and support regular expressions. They are evaluated in order; when nothing matches, the original file name is kept.

<div align="center"><img src="docs/readme-assets/divider.svg" alt="" width="100%" /></div>

## Download

APK from the [latest release](https://github.com/pandipper/losslesscum-android/releases/latest). Android 10 (API 29) or later.

<div align="center"><img src="docs/readme-assets/divider.svg" alt="" width="100%" /></div>

## Build

Requires JDK 17, Android SDK 36 and Gradle 9.2.1.

```bash
git clone https://github.com/pandipper/losslesscum-android.git
cd losslesscum-android
./gradlew assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/app-debug.apk`. Verification runs through `./scripts/dev-scripts/project-verify.sh` (Detekt, unit tests, Android Lint, coverage gate).

<div align="center"><img src="docs/readme-assets/divider.svg" alt="" width="100%" /></div>

## Project layout

| Path | Contents |
| --- | --- |
| `:app` | UI, Compose screens, ViewModels |
| `:core:domain` | Pure JVM models and use cases |
| `:core:data` | Repositories, SAF storage, preferences |
| `:engine` | `MediaExtractor` / `MediaMuxer` pipeline |
| `docs/readme-assets` | README banner and divider |
| `docs/images` | UI screenshots |

`:core:domain` has no Android dependencies, `:app` reaches `:engine` only through domain interfaces, and shared media is read and written exclusively through SAF or `ContentResolver`.

<div align="center"><img src="docs/readme-assets/divider.svg" alt="" width="100%" /></div>

## License

MIT and Apache-2.0; see [NOTICE](NOTICE) and [LICENSE](LICENSE). Built on [losslesscut-android](https://github.com/tazztone/losslesscut-android) by tazztone, which derives from [LosslessCut](https://github.com/mifi/lossless-cut) by Mikael Finstad.

<div align="center">

<img src="docs/readme-assets/divider.svg" alt="" width="100%" />

<sub>Lossless cuts, all on device.</sub>

</div>
