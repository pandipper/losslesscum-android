# LosslessCum 交接文档

> 给下一个对话窗口的 AI 代理。先读本文件，再按需查 [AGENTS.md](../AGENTS.md)、[docs/build-tooling.md](build-tooling.md)。
> 最后更新：2026-12-15（对应 commit `1170024`，r7）。

---

## 0. 一句话现状

现名 **LosslessCum**，applicationId `com.pandipper.losslesscut`，源码 namespace `com.tazztone.losslesscut`。仓库当前分支 `master`，HEAD `1170024`（2026-12-12，r7：merge groups / per-file subtitles / lifetime statistics / splash animation），基线工作区干净。

- r6.1 记录的 595 个单测是 engine 92 / core:domain 180 / core:data 39 / app 284。r7 提交前的本地单测 XML 为 **600 个全绿**（engine 92 / core:domain 187 / core:data 39 / app 282）：domain 增加 7 个 `ExportPlanTest`，app 少了 2 个，减少原因未核实。XML 生成于 2026-12-12 09:45，早于 r7 commit 09:50，属于 r7 提交前的验证结果。
- lint 最近一次结果：**0 errors, 240 warnings, 1 hint**（`app/build/reports/lint-results-debug.txt`，2026-12-12 09:47）；`MissingTranslation` / `IconLauncherShape` / `IconDuplicates` 均为 0。
- 三语字符串各 **398 条 string + 1 条 plurals**，缺/多均为 0。
- **r7 还没有对应的 release / APK**。`D:\Android\out\` 最新是 `LosslessCum-v261209-r6.apk`；GitHub 最新 release 仍是 `v261209-r6`（2026-12-09）。仓库内 `app/build/outputs/apk/debug/app-debug.apk` 是 r7 提交前构建的 22.5 MB 包，versionName 为默认 `debug-dev`，不要当作 r7 发布包。
- README 顶部 release 徽章仍写 `v261209--r6`，与 r7 状态不一致，下次发版时一并更新。
- 旧的 2026-12-09 交接文档已归档到 [docs/history/HANDOFF-2026-12-09.md](history/HANDOFF-2026-12-09.md)；当前文件是权威版本。

> 注意：r6.1 起 applicationId 已从 `com.tazztone.losslesscut` 改为 `com.pandipper.losslesscut`。Android 视为全新 App，旧版会话/偏好/目录授权不会迁移，必须卸旧装新。

---

## 1. 环境（全部在 D 盘，勿动 C 盘）

| 项 | 路径 |
|---|---|
| 工作工程 | `D:\Android\work\losslesscut-zh` |
| 原始快照（只读参考，勿改） | `C:\clip\losslesscut-android-main` |
| fork 参考（横屏方案不可用，见 §6） | `C:\clip\losslesscut-android-llc-main` |
| 手势/交互参考项目 | `C:\clip\xiaomiao-player-main` |
| JDK 21 | `D:\Android\jdk\jdk-21.0.13.1+2` |
| JDK 17（`jvmToolchain(17)` 需要） | `D:\Android\jdk17\jdk-17.0.21.1+2` |
| Android SDK 36 | `D:\Android\sdk` |
| Gradle 缓存 | `D:\Android\gradle-home` |
| 产物输出 | `D:\Android\out` |
| 字体源文件 | `C:\clip\OPPO Sans UI.ttf` |
| adb / fastboot | `D:\Android\sdk\platform-tools\adb.exe`、`fastboot.exe`（不在 PATH） |

### 构建命令（必须带这些环境变量）

最省事的方式是先加载环境脚本（UTF-8 BOM + CRLF）：

```powershell
. .\scripts\dev-scripts\env.ps1
```

等价的手动设置：

```powershell
$env:JAVA_HOME='D:\Android\jdk\jdk-21.0.13.1+2'
$env:ANDROID_HOME='D:\Android\sdk'
$env:ANDROID_SDK_ROOT='D:\Android\sdk'
$env:GRADLE_USER_HOME='D:\Android\gradle-home'
$env:PATH="$env:JAVA_HOME\bin;D:\Android\sdk\platform-tools;$env:PATH"
Set-Location 'D:\Android\work\losslesscut-zh'

# 编译（约 30-45 秒）
.\gradlew.bat --no-daemon --console=plain --max-workers=1 ':app:compileDebugKotlin'

# 全量测试
.\gradlew.bat --no-daemon --console=plain --max-workers=1 `
  ':engine:test' ':core:domain:test' ':core:data:testDebugUnitTest' ':app:testDebugUnitTest'

# 打包（版本号按需改）
.\gradlew.bat --no-daemon --console=plain --max-workers=1 `
  '-PversionName=v261215-r7' '-PversionCode=7' ':app:assembleDebug'
```

产物落到 `app\build\outputs\apk\debug\app-debug.apk`，复制到 `D:\Android\out\` 并 `present` 给用户。

### 本机硬约束

- **物理内存 8 GB 是硬上限，可用量会变**：跑 Gradle/KSP 前先实测 `Get-CimInstance Win32_OperatingSystem` 的 `FreePhysicalMemory`；低于约 1.5 GB 或任务会吃掉大半余量时，先提示用户关闭占内存的进程（Edge、飞书、Node、IDE 等），确认后再启动。`--max-workers=1` 仍必须保留，否则 KSP 可能 OOM/挂起。
- **`gradle.properties` 已被改过**：`-Xmx2048m`、`parallel=false`、`caching=false`、`configuration-cache=false`。别改回去。`docs/build-tooling.md` 里写的 `true` 是上游默认，已被本机覆盖。
- `settings.gradle.kts` 已加**阿里云镜像**。**这是必需的**：`dl.google.com/dl/android/maven2` 在本机不可用，KSP 会假死。别删镜像。
- `gradle/wrapper/gradle-wrapper.properties` 的 `distributionUrl` 指向本地 `file:///D:/Android/dl/gradle-9.2.1-bin.zip`（官方源 24 KB/s，腾讯镜像 7 MB/s，SHA256 已核对一致）。
- `JAVA_HOME`、`ANDROID_HOME`、`ANDROID_SDK_ROOT`、`GRADLE_USER_HOME` **没有持久化**到用户或系统环境变量，每次新终端都要设置或 dot-source `scripts/dev-scripts/env.ps1`。
- adb 可用但**当前无设备连接**（`adb devices` 为空）。改完通常只能编译+单测验证，真机手感靠用户自测；需要真机调试时先确认 USB 调试已开。
- 仓库里的 `scripts/dev-scripts/project-verify.sh` / `gradle-test.sh` 是 Bash 脚本，默认 `GRADLE_USER_HOME=/tmp/lossless-cut-gradle`，**不适合本机**；本机直接跑上面的 `gradlew.bat` 命令。若要用这些脚本，先设 `GRADLE_USER_HOME=D:\Android\gradle-home`，并注意 Git Bash 的路径和权限差异。

---

## 2. r7 之前已完成的工作（简表）

历史细节在 [docs/history/HANDOFF-2026-12-09.md](history/HANDOFF-2026-12-09.md) 和 git log。当前仍成立的关键点：

- 中文汉化、硬编码抽取、OPPO Sans UI 字体、语言切换。
- 横屏修复、时间轴刻度、长按步进、快速扫描、锁定切片、外挂 SRT、SAF 工作目录、Archive 归档、首页统计。
- r5 的导出选项、首页图表、缩略图、自适应图标骨架、R8 体积优化。
- r6 的开屏图标、浅色图标背景、导出失败原因链、设置页归档开关、导出对话框顺序、双击播放/暂停、授权目录自动建 `output/` 与 `archive/`。
- r6.1 的导出后返回闪退、默认导出目录修复、诊断报告写到授权目录、包名改 `com.pandipper.losslesscut`。

---

## 3. r7（commit `1170024`，2026-12-12）

### 3.1 合并组

- 合并现在是**片段属性**，不是一次导出动作。导航栏的快照按钮变成合并开关：点一次进入收集模式，时间轴上点片段加入/移出组，再点一次关闭模式；此时不导出。
- `ExportPlanner` 在导出时把组转成输出文件：同组片段合成一个文件，未分组片段各自成文件。
- 导出对话框的文件数走同一个 planner；“separate files” 的说明写明同组范围会一起写出。
- 相关代码：`core/domain/.../model/ExportPlan.kt`（新增，`ExportGroup` / `ExportPlanner`）、`EditingSession.toggleSegmentMergeGroup()` / `clearMergeGroups()` / `mergeGroupMembers()`、`VideoEditingViewModel.toggleMergeMode()` / `toggleSegmentMergeGroup()`。

### 3.2 每文件一个字幕

- 外挂字幕现在**每个导出文件各写一份 sidecar**，按该文件自己的 ranges 切，文件名与该文件匹配。
- 之前只写一个 `<clip>_sub.srt`，多文件导出时只有其中一个有字幕，且时间轴描述的是合并后的整体。
- 相关代码：`ExportUseCase.ExportedFile(uri, fileName, ranges, durationMs)`、`VideoEditingViewModel.writeSubtitleSidecars()`。

### 3.3 首页累计统计

- 新增两个累计值：**累计剪掉时长**、**累计未写出的存储量**（`EditStats.totalTrimmedMs` / `totalBytesSaved`）。
- 字节节省通过读回源文件与输出文件大小计算；任一大小读不到时该次记录不计入，不编造数字。
- 首页长按圆形箭头清空历史。

### 3.4 导出成功后行为

- 导出成功只显示 “Export complete”，然后返回首页。
- 之前的成功 sheet（分享 / 打开 / 继续编辑）已移除：源文件已经保留、归档或删除，留在编辑器里没有可做的事。

### 3.5 开屏动画

- 冷启动新增纯代码动画：青色光晕、图标弹簧落位、品牌名下的细线填充、淡出到首页。没有新增美术资源，没有新增 Activity。相关：`ui/compose/splash/SplashOverlay.kt`。

### 3.6 图标缩放

- launcher 与 splash 美术围绕中心缩到 86%，避免图标顶到 launcher 网格的安全区边缘。

### 3.7 文档

- README / README.zh-CN 按 banner、对比表、当前导出行为重写；`docs/privacy.html` 与 `CONTRIBUTING.md` 去掉上游品牌。
- README 顶部 release 徽章仍是 r6，发版时更新。

### 3.8 r7 验证

- 本地单测 XML：**600 个全绿**（engine 92 / core:domain 187 / core:data 39 / app 282），生成于 2026-12-12 09:45。
- r7 新增 `ExportPlanTest` 7 个用例（未分组各成一文件、同组合成一个、两个组分开、combined 模式忽略组、discarded 不进入 plan、文件数匹配、空列表不产生文件）。
- lint：0 errors / 240 warnings / 1 hint。
- 三语 398 条 string + 1 条 plurals 对齐。
- **没有为 r7 重新打包 APK**；`D:\Android\out\` 最新仍是 r6。下次发版时用上面的打包命令，并把版本号改成 r7 对应值。

---

## 4. 架构约定（改代码前必读）

上游有严格分层，改错会被 Konsist 测试拦住：

- `:core:domain` 是**纯 JVM**，不能 `import android.*` / `androidx.*` / Hilt。
- `:app` 通过 `runtimeOnly(:engine)` 引入引擎，**不能直接 import engine 类**，只能走 `:core:domain` 的接口。
- Compose 只允许出现在 `:app/ui/compose/**`；时间轴等自定义 View 不能写 Compose。
- 共享媒体只能走 SAF / `ContentResolver`；`java.io.File` 仅限应用私有目录。
- `:core:domain` 开了 `-Xexplicit-api=strict`，**所有 public 类/方法要显式写 `public`**（测试里也是）。

---

## 5. 已知陷阱（都是踩过的）

1. **`layout` 与 `layout-land` 的 view id 必须完全一致**。改布局时先跑 id 对比。
2. **删按钮要全局搜引用**。引用点可能分布在 `EditorFragment` 的点击绑定和 `updateControlsAndBadgesUI` 的 `isEnabled` 两处。
3. **测试会因签名变更失败**。`exportSidecarWriter`、`editStatsStore` 这类注入点改动时同步 `app/src/test/**`。
4. **一个类只能有一个 `companion object`**。
5. **undo/redo 是整份 clips 覆盖**。不进历史栈的 segment 属性（如 `isLocked`、`mergeGroupId`）要在恢复时按 id 回填，否则撤销即丢失。
6. **字符串改动必须三语同步**（`values` / `values-de` / `values-zh-rCN`），否则 `lintDebug` 会报 `MissingTranslation`。当前 398 条 string + 1 条 plurals 对齐。
7. **`OPPO Sans UI` 的 GB2312 子集缺德语变音字母**，德语由系统字体回退渲染；用户明确不处理。
8. **不要用 macOS/Linux 的思维写文件删除**。本机 Windows，`file.delete()` 在流未关闭时会静默失败。
9. **诊断代码绝不能让被诊断的流程失败**。读属性、打日志都要 `runCatching` 兜底。
10. **不要整体重写 import**。用逐条 `edit`，否则脚本异常会留下 0 import 的文件。
11. **批量改动后先编译再跑测试**。历史上出现过文件语法损坏、100+ Unresolved reference 的情况。

---

## 6. 参考项目 how-to

| 项目 | 能用 | 不能用 |
|---|---|---|
| `C:\clip\losslesscut-android-llc-main` | 语法参考 | **横屏方案不可用**：它 `screenOrientation="portrait"` 锁死了，`layout-land/` 永远走不到 |
| `C:\clip\xiaomiao-player-main` | 长按滑动的档位映射算法（`lib/utils/player_gestures.dart` 的 `dynamicSpeedIndex`）、手势层设计（`lib/pages/player/views/player_gesture_layer.dart`） | 药丸选择器不必做（用户认为 HUD 丑、已有 1s 按钮，已删） |

---

## 7. 验收标准

每轮改完必须：

1. `:app:compileDebugKotlin` 通过。
2. 全量单测通过（**当前 600 个**：engine / core:domain / core:data / app 全绿）。
3. 资源三语对齐（**398 条 string + 1 条 plurals**，硬编码 0）；`lintDebug` 无 `MissingTranslation`。
4. `layout` 与 `layout-land` 的 view id 集合一致（§5.1）。
5. 需要交付时打包 `assembleDebug`，复制到 `D:\Android\out\`，用 `present` 呈现给用户。
6. 在回复里说明：**哪些能自测、哪些必须用户真机验证**（无设备连接时）。

---

## 8. 用户偏好（重要）

- 中文母语，简体，路径命令保持英文。
- 说话直接，不要客套和铺垫，先给结论再给依据。
- **不需要完美的翻译**，按钮词从简，长句压缩成短句。
- 报错或踩坑要讲清根因，不要只说「已修复」。
- 空文件夹/新目录用英文名；存量中文目录保留不改。
- 每一步的取舍要给出**推荐方案 + 理由**，让用户拍板。

---

## 9. 下一步建议

- 为 r7 打一个正式 APK 并更新 `D:\Android\out\`，同时把 README release 徽章从 r6 更新到 r7。
- 真机验收 r7 的合并组、每文件字幕、累计统计、导出成功返回首页、开屏动画。
- 若继续开发，先把新需求写成 `docs/HANDOFF.md` 的“未完成”小节或任务记录，再动代码；探索性讨论不直接改代码。
