# AGENTS.md — VibeReading (Android)

VibeReading 是双语 TXT/EPUB 阅读器：导入书籍后逐章调用 LLM（DeepSeek / OpenAI 兼容 chat completions，SSE 流式）生成译文（中文书译英、英文书译中，方向由书籍原文语言决定，ADR-003），在「中文/英文」模式下阅读。领域术语与用户可见边界见 **`CONTEXT.md`**；历史决策见 **`docs/ADR-*.md`**。

## 全局硬约束（每轮适用，共 15 条）

1. **环境**：Windows 下使用 `./gradlew.bat`（`gradlew` 供 Unix/CI 使用）；`JAVA_HOME` 必须指向 JDK 17（例如 `C:\Program Files\Microsoft\jdk-17.0.20.8-hotspot`），不能用 Android Studio 自带 JBR/JDK 25。
2. **改动闭环**：每次代码改动后必须构建 debug APK → 按 `app/build/outputs/apk/debug/output-metadata.json` 选择设备 ABI → 安装 → 启动；涉及 UI 改动必须安装到模拟器逐页截图验收（浅色 / 深色 × 一级 / 二级页面）。步骤见 `skills/android-verify/SKILL.md`。
3. **提交前验证**：新增 `catch` / `runCatching` 跑 `python tools/check_log_convention.py`；改 App 侧 UI 跑 `python tools/check_ui_convention.py`；改 `ui/theme/` 配色跑 `python tools/check_theme_contrast.py`；改代码跑 `./gradlew.bat :app:testDebugUnitTest`。三项检查与检查器单测是 CI 门禁（`.github/workflows/ci.yml`）；可用 `python tools/ci_local.py` 一键复刻 CI（检查器 + Debug 构建 + 单测），发 Release tag 前必须跑 `python tools/ci_local.py --release` 覆盖 Release 专属路径。豁免注释必须写理由，禁止整文件忽略。
4. **只读参考**：`reference_code/`（含 `legado-E/`）只作对照，禁止修改。
5. **进度模型**：阅读位置唯一事实源是 `ReadingPosition(chapterId, offset)`（原文 UTF-16 半开区间）；运行时页码只可派生，禁止把 page index 写回 `BookEntity` / DAO / Room（进度 SQL 只更新章节 ID、原文 offset、时间）。窗口重建、样式 / 模式切换、译文更新必须按 `chapterId + offset` 恢复。
6. **内容与排版单一源**：`ReadingContentParser` / `ReadingContent.fromChapter()` 是段落、标题、卷名、译文与原文范围的唯一来源；不得用 `split("\n\n")` 另建索引。五种翻页只负责移动方式，分页 / 滚动 / 渲染 / 位图共用 `PageStyle`、`ReaderMetrics`、`ReadingContentRenderer`、`BilingualParagraph`、`PageLayoutPlanner`、`CjkJustifier`。
7. **双语标记契约**：译文必须保留 `[1] [2] ...` 且与原文段落一一对应；无效标记不得静默绑定到其他段落；offset 始终指向原始章节字符串；改 prompt / 解析器必须更新 offset 对齐测试。
8. **翻译流与终态**：SSE 必须拼接全部 `content` chunk 直到 `[DONE]`；`finish_reason="length"`、网络 / 解析异常、取消绝不能保存为成功译文；流式状态栏正文不得固定 `maxLines` 或省略号。终态写库只能走 `ChapterRepository.start/complete/fail/cancelTranslation`（按章节匹配 `translationRunId`）；删书、修正原文语言等破坏性操作必须先 `cancelBook(bookId)` 并等待该书任务释放。
9. **翻译任务归属**：章节翻译任务集中在进程级 `TranslationCoordinator`；同章 `start` 互斥幂等，异章可并行；切换章节或退出阅读器不得取消合法后台任务；`cancel` / `retry` 必须定向到指定章节。
10. **错误日志**：所有 `catch` / `Result.exceptionOrNull()` 路径除写 UI 状态外必须调用 `AppLog.put(msg, throwable)` 或 rethrow；不得散落 `android.util.Log` 或 `printStackTrace()`（由 `tools/check_log_convention.py` 启发式守卫，合法例外写 `// log-check: ignore 原因`）。
11. **App 侧 UI**：只能组合 `ui/components` 设计系统组件与 `MaterialTheme.colorScheme.*`；禁止直接写 `Color(0x...)`、`TopAppBar` 及变体、非 reader `OutlinedButton`、原始 `DropdownMenu`、App 侧 `ModalBottomSheet`、`SettingsDetailScaffold` / `DetailPageHeader` 的 `subtitle`（由 `tools/check_ui_convention.py` 守卫）；改动前必读 `app/src/main/java/com/vibereading/app/ui/AGENTS.md`。
12. **主题与颜色**：正文对比度 ≥4.5:1，描边 / 状态图形 ≥3:1，功能色只作非文字图形；不达标改颜色，禁止降低门槛（由 `tools/check_theme_contrast.py` 守卫）。全局强调色用 `MaterialTheme.colorScheme.primary`，主题深浅用 `LocalIsDarkTheme`，不按 `AppAccent` 手工重算、不在别处调用 `isSystemInDarkTheme()`。
13. **共享定义**：跨组件概念先查 `docs/AGENTS-reuse.md` 的单一数据源；不要复制常量、重新解析章节文本或另写排版 / 对齐 / 定位算法。
14. **语言与术语**：注释与 UI 字符串以中文为主；术语、文案和用户可见行为与 `CONTEXT.md` 一致，新增概念先更新术语表。
15. **Git**：直接在当前分支提交，不主动新建分支；只有用户明确要求时才先建分支。

## 常用命令

- 构建 debug APK：`./gradlew.bat :app:assembleDebug`
- 单元测试：`./gradlew.bat :app:testDebugUnitTest`
- 静态检查：`python tools/check_ui_convention.py` / `python tools/check_log_convention.py` / `python tools/check_theme_contrast.py`
- 检查器回归：`python -B -m unittest discover -s tools -p 'test_check_*.py'`

## 按需加载（按任务读取对应文档）

| 任务 / 领域 | 必读文档 |
|---|---|
| 构建环境、检查器细则、CI、词典资产、ProGuard、设备验收 | `docs/AGENTS-build.md`；设备 / 截图流程 `skills/android-verify/SKILL.md` |
| 任何 App 侧 UI / 导航 / 主题 / 阅读器视觉改动 | `app/src/main/java/com/vibereading/app/ui/AGENTS.md` |
| 架构分层、翻译任务、Web 伴读、日志架构 | `docs/AGENTS-architecture.md` |
| 阅读内容、分页窗口、五种翻页、排版、选词、搜索、阅读时长 | `docs/AGENTS-reader.md` |
| 领域规则与 gotchas（替换净化、语言判定、EPUB、插图、封面、词典、书架分组、设置模型） | `docs/AGENTS-domain.md` |
| 单元测试、夹具、几何一致性测试 | `docs/AGENTS-testing.md` |
| 共享概念与单一数据源索引 | `docs/AGENTS-reuse.md` |
| 领域术语与用户可见行为 | `CONTEXT.md` |
| 历史架构决策 | `docs/ADR-*.md` |

修改阅读逻辑前必须同时阅读 `CONTEXT.md` 与 `docs/ADR-001-window-layout-model.md`。若本文档与主题文档冲突，以更具体且更严格的主题文档为准，并同步修正文档。
