<div align="center">

<img src="docs/readme-assets/banner.png" alt="LosslessCum：Android 上的无损视频裁剪与合并" width="100%" />

<br/>

<p><strong>Android 上的无损视频裁剪与合并工具。剪切点吸附关键帧，保留的区间直接复制，只重写容器，不重新编码。</strong></p>

<p>下载：<a href="https://github.com/pandipper/losslesscum-android/releases/latest">GitHub Releases</a> · <a href="README.en.md">English</a></p>

<p>
<img src="https://img.shields.io/badge/%E7%89%88%E6%9C%AC-v1.0-0284c7?style=flat-square" alt="版本 v1.0" />
<img src="https://img.shields.io/badge/Android-10%2B-38bdf8?style=flat-square" alt="Android 10+" />
<img src="https://img.shields.io/badge/%E7%95%8C%E9%9D%A2-%E4%B8%AD%E6%96%87%20%2F%20EN-7dd3fc?style=flat-square" alt="中文 / EN" />
<img src="https://img.shields.io/badge/%E8%AE%B8%E5%8F%AF-MIT%20%2B%20Apache--2.0-0ea5e9?style=flat-square" alt="MIT + Apache-2.0" />
</p>

</div>

<p align="center">
  <img src="docs/images/dashboard-settings-portrait.png" alt="首页统计、设置面板与竖屏剪辑界面" width="960" />
</p>

## 与其他剪辑应用的区别

多数 Android 剪辑应用逐帧解码、重新编码，交给你一个更小、更糊的文件。这里的剪切点吸附到关键帧，样本原样拷贝，因此 86 分钟的 4K 素材几秒就能导出，画质没有损失。

| | 重新编码类剪辑应用 | LosslessCum |
| --- | --- | --- |
| 导出耗时 | 等于或长于片长 | 数秒 |
| 输出画质 | 有损失 | 与原文件一致 |
| 导出体积 | 重新生成 | 仅保留区间 |
| 功耗与发热 | 持续满载 | 短暂 |

<div align="center"><img src="docs/readme-assets/divider.svg" alt="" width="100%" /></div>

## 功能特性

| 项 | 说明 |
| :--- | :--- |
| 无损裁剪与合并 | 剪切点吸附关键帧，音视频直接复制，不重新编码。合并模式把选中的片段合成一个文件；合并只改变下一次导出的写法，不触发导出。 |
| 批量匹配字幕 | 首页「匹配字幕」扫描工作目录，按文件名把成片与外挂 `.srt` 配对，再按片段的起止时间切分字幕并写入视频旁边。成片会移动到 `output/with_subtitle/` 并与字幕同名；移动失败时保持原位，字幕写在旁边并提示数量。 |
| 字幕预览与样式 | 监视器按视频实际画面顶部 5% 显示当前字幕，白色 OPPO Sans UI，默认 22sp，可调 10–40sp、加粗、显示/隐藏；阴影 0–100%（每次 5%，100% 为深灰），设置跨重启保留。 |
| 字幕选择与设置弹窗 | 字幕列表与字号、加粗、显示、阴影控件收在同一行；弹窗贴底且背景不压暗，右上角「完成」关闭，调整样式时能直接看到监视器顶部效果。 |
| 下载字幕 | 首页「下载字幕」按番号从 SubtitleCat 获取简体中文字幕。 |
| 整理名称 | 首页「整理名称」按规则批量预览并重命名视频，避免重复名称。 |
| 标准化导出文件名 | 设置里默认开启。命中文件重命名规则后，导出片段按识别结果加时间码命名；未命中时保留原基名，时间码始终保留。重名时在扩展名前追加 `_1`、`_2`。 |
| 导出分类与归档 | 带字幕的导出写入 `output/with_subtitle/`，其余写入 `output/`。导出后可保留、归档或删除原片；归档先校验字节数一致再删除原文件，失败时保留原文件。 |
| 帧级时间轴与智能剪切 | 双指缩放至单帧，剪切点吸附关键帧；支持锁定片段、静音检测与画面检测（场景切换、黑帧、定格），检测结果可先在时间轴上预览。 |
| 自适应布局 | 横屏时工具栏移到侧边，时间轴占用剩余宽度；竖屏占满整宽。旋转后编辑状态保留。 |

<table align="center">
<tr>
<td align="center" valign="top"><img src="docs/images/waveform-lock-multi-segment.png" alt="波形、锁定片段与多个切片" width="100%" /><br/><sub>波形、锁定片段与多个切片</sub></td>
<td align="center" valign="top"><img src="docs/images/timeline-pinch-zoom.png" alt="双指缩放时间轴" width="100%" /><br/><sub>双指缩放时间轴</sub></td>
</tr>
</table>

<div align="center"><img src="docs/readme-assets/divider.svg" alt="" width="100%" /></div>

## 使用步骤

1. **导入** — 选择视频文件。工作目录只需授权一次，成片写入其 `output/`，不进入系统相册。
2. **编辑** — 拖动两端裁剪手柄，在任意位置切分；方向信息有误时旋转，或用智能剪切定位静音、场景变化、黑帧、冻结画面后再确认切点。
3. **合并**（可选）— 点合并图标进入合并模式，选中要放在一起的片段，再点一次结束。被选中的片段会在时间轴上显示带编号的色带。
4. **导出** — 选择合并为单文件、按分组输出或逐段输出，挑选音轨，随后保留、归档或删除原片。完成后提示「导出完成」，编辑器随即返回主页。
5. **匹配字幕**（可选）— 首页点「匹配字幕」，勾选要写入的配对，点「写入字幕」。

其他工具：播放列表批量导出、多音轨选择、编辑中断后恢复会话，以及缓存波形与视觉扫描结果的解析缓存。

<div align="center"><img src="docs/readme-assets/divider.svg" alt="" width="100%" /></div>

## 文件重命名规则

设置里的「文件重命名规则」用于控制导出与字幕匹配时的文件命名。规则可在设置里增删改，支持正则表达式；按顺序匹配，未命中时保留原来的文件名。

<div align="center"><img src="docs/readme-assets/divider.svg" alt="" width="100%" /></div>

## 下载

APK 见 [最新发布](https://github.com/pandipper/losslesscum-android/releases/latest)。要求 Android 10（API 29）及以上。

<div align="center"><img src="docs/readme-assets/divider.svg" alt="" width="100%" /></div>

## 编译

需要 JDK 17、Android SDK 36、Gradle 9.2.1。

```bash
git clone https://github.com/pandipper/losslesscum-android.git
cd losslesscum-android
./gradlew assembleDebug
```

APK 输出至 `app/build/outputs/apk/debug/app-debug.apk`。完整校验走 `./scripts/dev-scripts/project-verify.sh`（Detekt、单元测试、Android Lint、覆盖率门槛）。

<div align="center"><img src="docs/readme-assets/divider.svg" alt="" width="100%" /></div>

## 项目结构

| 路径 | 内容 |
| --- | --- |
| `:app` | 界面、Compose 页面、ViewModel |
| `:core:domain` | 纯 JVM 模型与用例 |
| `:core:data` | 仓库实现、SAF 存储、偏好设置 |
| `:engine` | `MediaExtractor` / `MediaMuxer` 处理管线 |
| `docs/readme-assets` | README 横幅与分隔线 |
| `docs/images` | 界面截图 |

`:core:domain` 不含 Android 依赖，`:app` 只通过领域接口访问 `:engine`，共享媒体一律经 SAF 或 `ContentResolver` 读写。

<div align="center"><img src="docs/readme-assets/divider.svg" alt="" width="100%" /></div>

## 许可证

MIT 与 Apache-2.0，见 [NOTICE](NOTICE) 与 [LICENSE](LICENSE)。基于 tazztone 的 [losslesscut-android](https://github.com/tazztone/losslesscut-android) 修改，后者源自 Mikael Finstad 的 [LosslessCut](https://github.com/mifi/lossless-cut)。

<div align="center">

<img src="docs/readme-assets/divider.svg" alt="" width="100%" />

<sub>无损剪辑，本机完成。</sub>

</div>
