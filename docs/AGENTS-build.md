# AGENTS-build.md — 构建、验证与工具链

> 根约束与文档索引见 `AGENTS.md`；每次改动后的设备验收步骤见 `skills/android-verify/SKILL.md`；单测约定见 `docs/AGENTS-testing.md`。

## 环境与构建

- 环境为 Windows，使用 `gradlew.bat`（仓库同时有供 Unix/CI 使用的 `gradlew`，本地 Windows 不要用 shell 脚本）。
- **JAVA_HOME 必须指向 JDK 17**，例如 `C:\Program Files\Microsoft\jdk-17.0.20.8-hotspot`；Android Studio 自带 JBR/JDK 25 不适配当前 Kotlin/Gradle 配置。
- 构建 debug APK：`./gradlew.bat :app:assembleDebug`。
- 单元测试：`./gradlew.bat :app:testDebugUnitTest`。
- 项目为单模块 `:app`，包名 `com.vibereading.app`，minSdk 26，target/compileSdk 35，Kotlin 2.1.0，Compose BOM 2026.06.01（compose 1.11.4 + material3 1.4.0；再往上的 BOM 映射 compose 1.12.x 需 compileSdk 37 + AGP 9.1，暂不跟），Gradle 8.11.1。
- Release 构建与签名（密钥、`local.properties`、git tag 推导版本号）见 `README.md`。
- 本地一键复刻 CI 门禁：`python tools/ci_local.py`（三项检查 + 检查器单测 + Debug 构建 + 全量单测）；发版前加 `--release` 额外跑 `:app:assembleRelease`。修改 CI 步骤时同步更新该脚本，保持顺序一致。

## 本地与 CI 一致性（Windows 本地 vs GitHub Actions）

本地通过不代表 CI 一定通过；差异来自真实环境不同，而不是「CI 玄学」：

- **OS 差异**：CI 是 Linux（大小写敏感路径、LF、无盘符），本地 Windows 路径大小写不敏感；不要依赖 Windows 隐式大小写/分隔符，脚本与资源引用保持大小写精确，避免提交 CRLF 的 shell 脚本。
- **Locale / 时区**：CI 默认 `en_US` / UTC，本地常见 `zh_CN` / Asia/Shanghai；测试与代码不得依赖默认 Locale/时区/系统当前日期，需要时显式传入 `Locale`、`ZoneId` 或注入时钟。
- **冷缓存与网络依赖**：CI 每次冷启动；Robolectric `android-all` 已改由 `copyRobolectricDeps` 离线供给，`org.robolectric` 走 Google Maven 镜像避免 Maven Central 429（见 `settings.gradle.kts` 与 `app/build.gradle.kts`）；新增依赖时不要退回运行时在线拉取。
- **Release 专属路径**：Debug 构建不经过 R8/ProGuard、lintVital、Release 签名和 tag 推导版本号；本地只跑 Debug 就推 tag 会漏掉整类失败。发 Release tag 前必须本地跑 `python tools/ci_local.py --release`，并确认 `git describe --tags --abbrev=0` 是目标版本、tag 落在 `main` 最新提交。
- **时序与并发**：CI 负载下更容易暴露测试竞态（协程收尾、跨午夜日期快照、全局状态残留、Compose 冷启动 harness 等）；测试必须满足 `docs/AGENTS-testing.md` 的确定性约定。
- **日志可见性与瞬时故障**：公开仓库 Actions 日志需要登录；workflow 在失败时已把失败单测（check-run 注解 + job summary）和 Release 构建日志尾部输出为注解，CI 支持 `workflow_dispatch` 手动重跑。**同一 SHA 先失败、重跑后通过且本地/ Linux 复跑通过 → 判为 flaky 或 CI 瞬时因素，不要改业务代码碰运气**；同一 SHA 稳定复现才按真实缺陷修。

### CI 失败排查顺序

1. 读 check-run annotations / job summary 定位失败测试或 Release 构建日志尾部；必要时拉取 `unit-test-reports` artifact。
2. 同一 SHA 重跑一次（`workflow_dispatch` 或 Re-run jobs）：先排除测试 flaky 与 GitHub 网络/缓存瞬时故障；对照 `docs/AGENTS-testing.md` 找到竞态根因再修测试或实现，禁止用 retry 掩盖。
3. 仍复现时再按顺序排查：本地 `python tools/ci_local.py --release` 是否通过（Release 专属问题）→ tag/全历史 checkout 是否正确（`fetch-depth: 0`）→ 路径大小写/CRLF/Locale/TZ → 依赖与 Robolectric 离线供给 → 最后才怀疑业务改动。

## 静态检查器

- 日志约定检查（找出「catch/runCatching 吞异常且没落日志」的疑似点，须人工甄别合法回退用法；含复杂块 `runCatching { ... }.getOrNull()`，单表达式可空探测保留；并禁止业务代码散落 `android.util.Log`/`Log.x(...)` 与无参 `printStackTrace()`，日志基础设施 `log/` 包除外）：`python tools/check_log_convention.py`。改动新增 catch 分支后跑一次，确认没有遗漏 AppLog 落日志。正常兼容回退或日志设施自身失败可在对应块/行内写 `// log-check: ignore 原因`，必须说明理由，不得整文件忽略；检查器回归：`python -B -m unittest discover -s tools -p test_check_log_convention.py`。
- UI 约定检查（扫描整个 App 源码，先清洗注释/字符串再匹配：禁止直接写 `Color(0x...)`、禁止 `TopAppBar`/`CenterAlignedTopAppBar`/`MediumTopAppBar`/`LargeTopAppBar`、`SettingsDetailScaffold`/`DetailPageHeader` 调用不得带 `subtitle`、App 侧 `ModalBottomSheet` 必须走 `AppBottomSheet`、非 reader 禁止 `OutlinedButton`、原始 `DropdownMenu` 仅允许 `AppContextMenu.kt` 的 `AppDropdownMenu` 定义内与 reader、`isSystemInDarkTheme()` 仅允许 `ui/theme/Theme.kt`）：`python tools/check_ui_convention.py`。改动 App 侧 UI（`ui/` 下非 `reader` 代码）后跑一次；确属例外在行尾写 `// ui-check: ignore 原因`，必须说明理由；检查器回归：`python -B -m unittest discover -s tools -p test_check_ui_convention.py`。
- 主题色板检查（对比度是否达标 + 10 套 colorScheme 的 M3 角色是否漏填 + 5 套 accent 的亮/暗 primary 各自互不相同 + `FunctionalColors` 非文字图形在 5 套浅/深卡片表面 ≥3:1）：`python tools/check_theme_contrast.py`。**改 `ui/theme/` 下任一配色文件后必须跑**（`Color.kt`、`Theme.kt`、`PaletteSchemes.kt`），它会按「正文 ≥4.5:1、描边与状态图形 ≥3:1」逐对复核，并检查章节状态色的亮/暗两套在阅读器 5 档背景上都能看、Theme.kt 的 5 个 accent 分支接线。漏填角色会静默落回 Material 基线的淡紫调（弹窗、抽屉、下拉菜单首当其冲）。`PaletteSchemes.kt` 里由 `lightPaletteScheme(...)`/`darkPaletteScheme(...)` 构造的方案靠「构造器体内的角色表达式 + 调用点具名参数代入」解析；若改动让脚本解析不出来它会直接报错，**不会**静默跳过。
- CI 门禁：`.github/workflows/ci.yml` 在构建与单测前运行上述三个检查器，并执行 `python -B -m unittest discover -s tools -p 'test_check_*.py'`。

## 每次改动后的设备验证

- 每次代码改动后都必须完成：构建 APK → 按 `app/build/outputs/apk/debug/output-metadata.json` 选择设备 ABI → 安装 → 启动。x86_64 模拟器通常使用 `app-x86_64-debug.apk`，没有匹配设备时使用 `app-universal-debug.apk`。
- Android 验证优先使用 android-emulator MCP：`android_preflight` → `android_discover_project` → `android_build_and_run` 或 `build_app` + `install_app` + `launch_app`。涉及 UI 改动后必须安装到模拟器逐页截图验收（含浅色 / 深色与一级 / 二级页面），不要只看构建与单测。完整步骤见 `skills/android-verify/SKILL.md`。

## 词典资产

- 词典资产已入库（`app/src/main/assets/dict/ecdict.dict`），日常构建无需重建；如需重建：`python tools/build_dict_db.py`（从 ECDICT 基础版 CSV 裁剪约 50 万词条 → 四列 SQLite → gzip 预压缩，约 18.7MB；`--keep-all` 保留全量 76 万）。asset 扩展名 `.dict` 是刻意的：AGP 会把 `.gz` 资产自动解压，`.dict` + `noCompress` 才能原样打包。

## ProGuard / R8

- `app/proguard-rules.pro` 是 release `minifyEnabled` 的保留规则；当前 keep：Gson 模型 `data.remote.**`、`WordExplanation`、替换净化规则 `ReplaceRule` 及 `TextRulePrefsStore` 内部 DTO、Room 实体 `data.local.entity.**`、伴读 DTO `web.**`；`dontwarn OkHttp/okio`。新增 Gson 反序列化的数据类必须在此加 keep 规则。

## 其它

- `reference_code/`（含 `legado-E/`）只作对照，禁止修改。
- 词典库构建脚本：`tools/build_dict_db.py`（CSV → 四列 SQLite → gzip 资产，详见上文「词典资产」）。
