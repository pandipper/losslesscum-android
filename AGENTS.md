# 项目约定（给 AI 编码代理）

本文件是本项目对 AI 代理的约束。改动代码前先读完。环境、现状、构建命令、验收标准的权威说明在 [docs/HANDOFF.md](docs/HANDOFF.md)。

## 这是什么

LosslessCum：Android 无损视频剪辑/合并 App。`applicationId` 是 `com.pandipper.losslesscut`，源码 package/namespace 仍是 `com.tazztone.losslesscut`（有意不改）。仓库在 `D:\Android\work\losslesscut-zh`，默认分支 `master`。

## 环境（本机 Windows）

- 工程、JDK、SDK、Gradle 缓存都在 `D:\Android\`，不要往 C: 堆大文件。
- JDK 21：`D:\Android\jdk\jdk-21.0.13.1+2`；JDK 17：`D:\Android\jdk17\jdk-17.0.21.1+2`。
- Android SDK 36：`D:\Android\sdk`；Gradle 缓存：`D:\Android\gradle-home`；产物输出：`D:\Android\out`。
- `JAVA_HOME`、`ANDROID_HOME`、`ANDROID_SDK_ROOT`、`GRADLE_USER_HOME` **没有持久化**。每次新终端先 `. .\scripts\dev-scripts\env.ps1`（UTF-8 BOM + CRLF）。
- 物理内存 8 GB 是硬上限，但可用量会变：跑 Gradle/KSP、打包、批量任务前先实测 `Get-CimInstance Win32_OperatingSystem` 的 `FreePhysicalMemory`。可用内存低于约 1.5 GB 或任务会吃掉大半余量时，先提示用户关闭占内存的进程（Edge、飞书、Node、IDE 等），确认后再启动。常规仍用 `--max-workers=1 --no-daemon`，不要并发编译。
- BIOS 中 VT-x 关闭：没有 WSL2 / Hyper-V / Docker / Android 模拟器。不要推荐这些方案。
- adb/fastboot 在 `D:\Android\sdk\platform-tools\`，不在 PATH；当前 `adb devices` 无设备连接。需要真机验证时先确认 USB 调试和连接，不能假设设备在线。
- `gradle.properties` 已按本机改过：`-Xmx2048m`、`parallel=false`、`caching=false`、`configuration-cache=false`，别改回去。`docs/build-tooling.md` 里的 `true` 是上游默认，不代表本机。
- `settings.gradle.kts` 的阿里云镜像是必需的，别删。
- wrapper 的 `distributionUrl` 指向本地 `file:///D:/Android/dl/gradle-9.2.1-bin.zip`。

## 验证

```powershell
. .\scripts\dev-scripts\env.ps1
Set-Location 'D:\Android\work\losslesscut-zh'

# 编译
.\gradlew.bat --no-daemon --console=plain --max-workers=1 ':app:compileDebugKotlin'

# 全量单测
.\gradlew.bat --no-daemon --console=plain --max-workers=1 `
  ':engine:test' ':core:domain:test' ':core:data:testDebugUnitTest' ':app:testDebugUnitTest'

# 打包（版本号按需改）
.\gradlew.bat --no-daemon --console=plain --max-workers=1 `
  '-PversionName=v261215-r7' '-PversionCode=7' ':app:assembleDebug'
```

- 当前基线：**635 个单测**（engine 92 / core:domain 217 / core:data 43 / app 283，2026-12-19 实测）；三语 **430 条 string + 1 条 plurals**；lint 未在 r9 重跑（r7 最近一次 **0 errors / 240 warnings / 1 hint**）。
- 单测结果看各模块 `build/test-results/**/TEST-*.xml`，不要只看控制台。
- 仓库里的 `scripts/dev-scripts/project-verify.sh` / `gradle-test.sh` 是上游 Bash 脚本，默认 `GRADLE_USER_HOME=/tmp/lossless-cut-gradle`，**不适合本机**。用上面的 `gradlew.bat` 命令；需要跑脚本时显式设 `GRADLE_USER_HOME=D:\Android\gradle-home`。
- 无设备连接时：改完只能编译+单测验证，真机手感必须说明由用户自测。

## 架构与存储

- 用户/共享媒体只走 SAF 或 `ContentResolver`；`java.io.File` 只允许应用私有存储（如缓存）。
- `:engine` 通过 Hilt 和 `:core:domain` 接口暴露（`:app` 用 `runtimeOnly(:engine)`）；`:core:domain` 保持纯 JVM，不 import AndroidX 或 Hilt。
- Compose 只允许在 `:app/ui/compose/**`；自定义 View 和时间轴不用 Compose。
- `:core:domain` 开了 `-Xexplicit-api=strict`，public 类/方法要显式写 `public`。

## 运行时与测试

- `MediaExtractor` / `MediaMuxer` 工作串行在专用单线程 engine dispatcher 上；在泛型 catch 前重抛 `CancellationException`，循环里调 `ensureActive()`。
- 原生引擎的 instrumented 测试放 `:engine/src/androidTest`；SAF / FileProvider URI 的 `IS_PENDING=0` finalize 要捕获 `UnsupportedOperationException`。
- instrumented UI / 截图测试需要真机；当前无设备连接，不要把它们当成本地必跑项。
- `UiAutomation.executeShellCommand()` 直接 `execvp`，没有 shell 解释器；避免 `&&`、`||`、管道，或包一层 `sh -c "..."`。

## 极简实现约束（反过度设计）

- 只解决当前明确复现的需求或 bug；不写为“以后可能用得上”的兜底、兼容层、配置项或抽象。
- 先找仓库里已有的实现，能复用就复用；能改现有函数就不新建包装层、工具类或文件。
- 不为假想异常加防御：不多加 try-catch、重试、状态机或 fallback。
  - 例外：项目规范已点名的真实失败路径（SAF / IO / 权限 / 取消 / 诊断代码不得拖垮主流程）照常处理。
- MVP 不等于跳过验收：测试、三语资源同步、格式与构建校验该做还得做。
- 出现以下任一情况，先说明理由并等确认：
  - 需要新文件、新接口、新抽象或新依赖；
  - 修一个小问题要动超过 2 个源文件或新增超过 30 行逻辑（测试、资源同步、纯格式不计）。
- 项目 AGENTS.md 或模板明确要求的结构，不适用本条。

## 改动规则

- 改代码前先读 [docs/HANDOFF.md](docs/HANDOFF.md) 和本文件；不要凭记忆猜路径、版本或命令。
- 环境、版本、路径、测试数以**当场检测结果**为准；不确定就标注“未验证”，不要猜。
- 改 UI 字符串必须同步 `values` / `values-de` / `values-zh-rCN` 三份；否则 `lintDebug` 会报 `MissingTranslation`。
- 删按钮、改布局要全局搜引用；`layout` 与 `layout-land` 的 view id 集合必须一致。
- 改数据类签名后若出现 synthetic constructor `NoSuchMethodError`，可跑 `./scripts/dev-scripts/project-clean.sh --all`；但该脚本是 Bash，本机先确认能跑。
- 提交前看 `git status`，只暂存本次改动；不要顺手提交 `build/`、`.gradle/`、APK、日志或本机路径。
- 不要整体重写 import 或大段文件；用逐条 `edit`，改完先编译。
- 不 push、不发布 release、不改包名/版本号，除非用户明确要求。

## 协作方式（探索 / 开发）

- 用户说“先探索”“只调研”“比较方案”时：**只读**，不改代码、不改配置、不写项目决策。结论回对话，由用户拍板后再进入开发。
- 开发状态下允许追加要求、纠正方向、调整优先级；一次只做当前确认的范围。
- 大改动先给简短计划（改哪些文件、怎么验证、风险），再动手。
- 报错要讲根因和证据，不只说“已修复”。

## 主 agent + 子 agent

默认由主 agent（`lead`）直接做，不强制委托。只在以下三类使用子 agent：

1. **只读调研**：查库/查资料/读长日志/比较方案。子 agent 必须只读，返回“结论 + 证据路径 + 未验证项”。
2. **独立审查**：一个子 agent 查是否符合项目规范，另一个查是否满足本次需求；主 agent 汇总，不合并两轴结论。
3. **卡壳诊断**：同一问题连续 2 次未解决时，按工作区 `AGENTS.md` 的“卡壳诊断与交接规则”启动只读子代理；返回“根因 + 证据（路径与行号）+ 最小改法 + 验收标准 + 验证命令”，不写文件、不跑构建。

规则：

- 同一仓库的写操作不要并发；需要并行写时先隔离（分支/worktree），否则串行。
- 同一时间只允许一个 Gradle/构建任务；子 agent 不得并发编译。
- 子 agent 任务必须写清输入路径、输出格式、禁止修改的文件；主 agent 负责最终 diff 审查和验证；子 agent 返回后先核对 `git status`，确认没有越权改动。
- 子 agent 同样遵守上面的“极简实现约束”。
- 需要完整对话上下文的连续修改留在主对话；独立问题用 `subagent`，需要继承历史的用 `subagent_fork`。

## 项目 skills

- `.agents/skills/grilling/SKILL.md`：需求/设计追问，先对齐再动手。
- `.agents/skills/diagnosing-bugs/SKILL.md`：疑难 bug 的诊断循环，先建立可复现的反馈回路。
- 两者改编自 [mattpocock/skills](https://github.com/mattpocock/skills)（MIT），已按本机 Windows/无设备环境改写。用之前先读对应的 `SKILL.md`。
