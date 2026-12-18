# AGENTS-build.md — 构建、验证与工具链

> 根约束与文档索引见 `AGENTS.md`；每次改动后的设备验收步骤见 `skills/android-verify/SKILL.md`；单测约定见 `docs/AGENTS-testing.md`。

## 环境与构建

- 环境为 Windows，使用 `gradlew.bat`（仓库同时有供 Unix/CI 使用的 `gradlew`，本地 Windows 不要用 shell 脚本）。
- **JAVA_HOME 必须指向 JDK 17**，例如 `C:\Program Files\Microsoft\jdk-17.0.20.8-hotspot`；Android Studio 自带 JBR/JDK 25 不适配当前 Kotlin/Gradle 配置。
- 构建 debug APK：`./gradlew.bat :app:assembleDebug`。
- 单元测试：`./gradlew.bat :app:testDebugUnitTest`。
- 项目为单模块 `:app`，包名 `com.vibereading.app`，minSdk 26，target/compileSdk 35，Kotlin 2.1.0，Compose BOM 2026.06.01（compose 1.11.4 + material3 1.4.0；再往上的 BOM 映射 compose 1.12.x 需 compileSdk 37 + AGP 9.1，暂不跟），Gradle 8.11.1。
- Release 构建与签名（密钥、`local.properties`、git tag 推导版本号）见 `README.md`。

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
