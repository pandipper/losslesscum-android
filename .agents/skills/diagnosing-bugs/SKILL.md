---
name: diagnosing-bugs
description: 疑难 bug / 性能回退的诊断循环。先建立能复现、能变红的反馈回路，再最小化、提可证伪假设、定点插桩、修复并补回归测试。用于闪退、导出失败、SAF 目录、播放器/时间轴异常等。
---

# 疑难 bug 诊断

改编自 [mattpocock/skills](https://github.com/mattpocock/skills) 的 `diagnosing-bugs`（MIT，基于 main 665a2d0），按本项目 Windows / 无设备环境改写。

## 硬规则

1. **先有能变红的反馈，再谈假设。** 没有复现手段时，先说明缺什么，不要凭读代码猜。
2. **一次只改一个变量。** 诊断日志用唯一前缀（如 `[DEBUG-a4f2]`），收尾时删干净。
3. **诊断代码不能让被诊断的流程失败。** 读属性、打日志用 `runCatching` 兜底（本项目踩过 mock 未声明属性导致测试挂）。
4. **不把秘密写进日志或对话**：路径可以，token/密钥不可以。
5. 修完必须跑原始场景 + 回归测试。

## 本项目可用的反馈手段（按优先级）

1. **单元测试 / Robolectric**：`:core:domain:test`、`:core:data:testDebugUnitTest`、`:app:testDebugUnitTest`、`:engine:test`。多数导出/规划/字幕逻辑可以在 JVM 上测。
2. **源码级断言**：UI 帧循环、Vico、手势时序这类 Robolectric 跑不出来的，可以写源码结构断言（项目已有先例：`DashboardChartsProducerTest`）。
3. **编译 + 定向测试**：先 `:app:compileDebugKotlin`，再跑相关模块。
4. **真机**：当前 `adb devices` 为空。需要真机时先确认 USB 调试和连接，不能假设设备在线；没有设备时，明确告诉用户哪部分只能自测。
5. **日志**：真机日志由用户提供，或 `adb logcat`（设备在线时）。不要用“我觉得应该是”代替日志证据。

## 环境

```powershell
. .\scripts\dev-scripts\env.ps1
Set-Location 'D:\Android\work\losslesscut-zh'
```

- 8 GB 内存：Gradle 必须 `--max-workers=1 --no-daemon`，不要并发编译。
- 当前无虚拟化，Android 模拟器不可用。
- 仓库的 `project-verify.sh` / `gradle-test.sh` 是上游 Bash 脚本，默认 `GRADLE_USER_HOME=/tmp/lossless-cut-gradle`，本机不适用；直接用 `gradlew.bat`。

## 阶段

### 1. 建反馈回路

优先写一个能复现用户症状的最小测试或命令，并先运行一次，确认它在当前代码上失败（或稳定复现）。

- 能写单测就写单测；不能就写最小脚本/测试入口。
- 必须断言**用户描述的症状**，不是“不报错”。
- 跑一次，把命令和输出（脱敏）贴出来。
- 没有反馈回路时，停下来，列出已尝试的方法，向用户要：可复现的设备/输入、日志、录屏或时间戳。

### 2. 复现并最小化

- 确认复现的是同一个问题。
- 逐步删输入、调用方、配置、步骤，只保留让问题继续存在的部分。
- 记录最小复现。

### 3. 提假设

- 列 3–5 个可证伪假设，按可能性排序。
- 每个假设写清预测：“如果是 X，那么改 Y 会让问题消失 / 改 Z 会让它更严重。”
- 把排序给用户看；用户可能有领域信息。

### 4. 定点插桩

- 每个探针只验证一个假设。
- 优先调试器/单测断言，其次边界日志；不要“全量打日志再 grep”。
- 日志加唯一前缀，便于收尾清理。

### 5. 修复 + 回归测试

- 有合适接缝时，先把最小复现变成失败测试，再修。
- 没有合适接缝时，说明原因，不要用假测试制造信心。
- 修完重跑原始场景和回归测试。

### 6. 收尾

- 原始问题不再复现。
- 回归测试通过，或说明为什么没有。
- 所有 `[DEBUG-...]` 日志已删。
- 临时脚本已删或移到明确的临时目录。
- 在提交信息/回复里写清根因和修复方式。

## 本项目常见陷阱

- `layout` 与 `layout-land` 的 view id 必须一致。
- 删按钮/改布局要全局搜引用。
- undo/redo 会整体覆盖 clips，不进历史栈的属性（`isLocked`、`mergeGroupId`）要按 id 回填。
- 字符串改动三语同步，否则 `MissingTranslation`。
- Windows 下流未关闭时 `file.delete()` 会静默失败。
- 不要整体重写 import，脚本异常会留下 0 import 的文件。
- 批量改动后先编译，再跑测试。
