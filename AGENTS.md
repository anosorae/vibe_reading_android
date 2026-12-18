# AGENTS.md — VibeReading (Android)

VibeReading 是一个双语 TXT/EPUB 阅读器：导入书籍后，逐章调用 LLM（DeepSeek / OpenAI 兼容 chat completions，SSE 流式）生成译文（中文书译英、英文书译中，方向由书籍原文语言决定，ADR-003），读者在「中文/英文」模式下阅读。阅读进度使用 **章节 ID + 原文字符 offset**，不保存运行时页码。领域术语和用户可见边界见 **`CONTEXT.md`**；分页窗口的历史决策见 **`docs/ADR-001-window-layout-model.md`**。

## 构建与验证

- 环境为 Windows，仓库使用 `gradlew.bat`，没有 `gradlew` shell 脚本。
- **JAVA_HOME 必须指向 JDK 17**，例如 `C:\Program Files\Microsoft\jdk-17.0.20.8-hotspot`；Android Studio 自带 JBR/JDK 25 不适配当前 Kotlin/Gradle 配置。
- 构建 debug APK：`./gradlew.bat :app:assembleDebug`。
- 单元测试：`./gradlew.bat :app:testDebugUnitTest`。
- 日志约定检查（找出「catch/runCatching 吞异常且没落日志」的疑似点，须人工甄别合法回退用法；含复杂块 `runCatching { ... }.getOrNull()`，单表达式可空探测保留）：`python tools/check_log_convention.py`。改动新增 catch 分支后跑一次，确认没有遗漏 AppLog 落日志。正常兼容回退或日志设施自身失败可在对应块内写 `// log-check: ignore 原因`，必须说明理由，不得整文件忽略；检查器回归：`python -B -m unittest discover -s tools -p test_check_log_convention.py`。
- UI 约定检查（扫描整个 App 源码，先清洗注释/字符串再匹配：禁止直接写 `Color(0x...)`、禁止 `TopAppBar`/`CenterAlignedTopAppBar`/`MediumTopAppBar`/`LargeTopAppBar`、`SettingsDetailScaffold`/`DetailPageHeader` 调用不得带 `subtitle`、App 侧 `ModalBottomSheet` 必须走 `AppBottomSheet`、非 reader 禁止 `OutlinedButton`、原始 `DropdownMenu` 仅允许 `AppContextMenu.kt` 的 `AppDropdownMenu` 定义内与 reader）：`python tools/check_ui_convention.py`。改动 App 侧 UI（`ui/` 下非 `reader` 代码）后跑一次；确属例外在行尾写 `// ui-check: ignore 原因`，必须说明理由；检查器回归：`python -B -m unittest discover -s tools -p test_check_ui_convention.py`。
- 主题色板检查（对比度是否达标 + 10 套 colorScheme 的 M3 角色是否漏填 + 5 套 accent 的亮/暗 primary 各自互不相同 + `FunctionalColors` 非文字图形在 5 套浅/深卡片表面 ≥3:1）：`python tools/check_theme_contrast.py`。**改 `ui/theme/` 下任一配色文件后必须跑**（`Color.kt`、`Theme.kt`、`PaletteSchemes.kt`），它会按「正文 ≥4.5:1、描边与状态图形 ≥3:1」逐对复核，并检查章节状态色的亮/暗两套在阅读器 5 档背景上都能看、Theme.kt 的 5 个 accent 分支接线。漏填角色会静默落回 Material 基线的淡紫调（弹窗、抽屉、下拉菜单首当其冲）。`PaletteSchemes.kt` 里由 `lightPaletteScheme(...)`/`darkPaletteScheme(...)` 构造的方案靠「构造器体内的角色表达式 + 调用点具名参数代入」解析；若改动让脚本解析不出来它会直接报错，**不会**静默跳过。
- CI 门禁：`.github/workflows/ci.yml` 在构建与单测前运行上述三个检查器，并执行 `python -B -m unittest discover -s tools -p 'test_check_*.py'`。
- 词典资产已入库（`app/src/main/assets/dict/ecdict.dict`），日常构建无需重建；如需重建：`python tools/build_dict_db.py`（从 ECDICT 基础版 CSV 裁剪约 50 万词条 → 四列 SQLite → gzip 预压缩，约 18.7MB；`--keep-all` 保留全量 76 万）。asset 扩展名 `.dict` 是刻意的：AGP 会把 `.gz` 资产自动解压，`.dict` + `noCompress` 才能原样打包。
- 每次代码改动后都必须完成：构建 APK → 按 `app/build/outputs/apk/debug/output-metadata.json` 选择设备 ABI → 安装 → 启动。x86_64 模拟器通常使用 `app-x86_64-debug.apk`，没有匹配设备时使用 `app-universal-debug.apk`。
- Android 验证优先使用 android-emulator MCP：`android_preflight` → `android_discover_project` → `android_build_and_run` 或 `build_app` + `install_app` + `launch_app`。涉及 UI 改动后必须安装到模拟器逐页截图验收（含浅色 / 深色与一级 / 二级页面），不要只看构建与单测。
- 单测使用 Robolectric 4.14/NATIVE 真实换行测量；断言结构化结果（offset 范围、切段拼接、双语原子性、页高和位置映射），不要固定易变的像素值。
- 项目为单模块 `:app`，包名 `com.vibereading.app`，minSdk 26，target/compileSdk 35，Kotlin 2.1.0，Compose BOM 2026.06.01（compose 1.11.4 + material3 1.4.0；再往上的 BOM 映射 compose 1.12.x 需 compileSdk 37 + AGP 9.1，暂不跟），Gradle 8.11.1。
- Room schema 通过 KSP 输出到 `app/schemas`；当前数据库版本为 17（基线 schema，**不再兼容旧版本 App**：v2→v17 迁移链与历史 schema JSON 已删除，后续变更从 v17 起写 `MIGRATION_17_18`…），五个实体 `BookEntity`/`ChapterEntity`/`LlmProfileEntity`/`ReadingTimeEntity`/`BookGroupEntity`。实体模型使用 `lastReadOffset`；`chapters.translationRunId` 提供翻译任务的数据库级 stale 防护；书架「已译章节数」由 chapters 表 DONE 状态实时派生，`books.translatedChapters` 冗余列已移除。

## 目录结构

- `app/src/main/java/com/vibereading/app/`
  - `data/` — Room 本地库：`local/entity`（`BookEntity`/`ChapterEntity`/`LlmProfileEntity`/`ReadingTimeEntity`/`BookGroupEntity`）、`local/dao`（`BookDao`/`ChapterDao`/`LlmProfileDao`/`ReadingTimeDao`/`BookGroupDao`，数据库定义在 `local/AppDatabase.kt`）、`remote/`（`TranslationService` 接口 + `LlmApiService` SSE 实现；`RuleTextSource`/`HttpRuleTextSource` 下载网络替换净化规则）、`repository/`（`BookRepository`/`ChapterRepository`/`LlmProfileRepository`/`ReadingTimeRepository`/`BookGroupRepository`；`SettingsRepository` 是偏好组合根，按域拆为 `reading`/`theme`/`bookshelf`/`companion`/`textRules` 五个 facet，各自一个 Store 类）、`dict/`（`DictDatabase` 内嵌词典只读访问）、`image/`（`BookImageStore`：EPUB 插图/封面落盘 `files/books/{id}/images` 与 `files/covers`、用户上传封面降采样 + EXIF 旋正、`loadCover(path, targetWidth)` 统一封面解码入口（内存 LRU + 按目标宽降采样）、删书清理）
  - `domain/model/` — 纯 Kotlin 领域模型：`Book`、`BookShelfItem`、`BookGroup`（书架分组与 `ShelfGroupFilter`）、`Chapter`、`ReadingPosition`、`ReadingSettings`（含 `LlmSettings`，两者同文件）、`LlmProfile`、`ThemeSettings`、`DictEntry`、`WordExplanation`、`ReplaceRule`（替换净化规则，Legado 核心字段移植 + 单分组 `group`）
  - `domain/parser/` — 纯 Kotlin 解析器，包括 `TxtParser`、`ReadingContentParser`、`EpubParser`（EPUB 导入期一次性转纯文本章节，ADR-002）、`IllustrationLink`（插图链接语法唯一数据源）、`SourceLanguageDetector`（导入期原文语言判定，ADR-003）、`TextPurifier`（替换净化引擎：规则按序链式作用于展示文本副本，不改写原文与 offset；插图段豁免）；负责保留原文段落的 UTF-16 起止 offset
  - `domain/translation/` — `TranslationPreflight`（翻译前置判定纯函数：API Key / 章节长度 / 纯插图章节，单点可测）
  - `ui/` — Compose：`bookshelf`（书架、分组筛选与封面）、`stats`（统计 Tab 页）、`settings`（全局设置，含调试/日志入口）、`components`（设计系统共享组件与 LLM 面板）、`log`（日志查看器）、`navigation`（AppShell 三栏导航）、`reader`（阅读器及共享组件）、`theme`
    - `components/AppDesign.kt` — App 侧设计底座：`AppLayout` 刻度 token、`AppControlShape`、`AppSectionCaption`、`AppBottomSheet`、`AppSheetHeader`、`AppSheetActionRow`、`AppSheetDivider`
    - `components/AppContextMenu.kt` — App 侧锚定上下文菜单（`AppContextMenu`/`AppContextMenuRow`/`AppContextMenuSubHeader`/`AppContextMenuOptionRow`/`AppContextMenuDivider`）与统一下拉菜单 `AppDropdownMenu`
    - `components/AppAlertDialog.kt` — iOS 风确认弹窗（`AppAlertDialog`：紧凑居中卡片 + 标题/正文/双按钮，内容过高时标题/正文区滚动，按钮行最小 48dp，危险操作用 error 色）
    - `components/StepperValueInput.kt` — 步进数值输入胶囊（整数/小数，支持负小数与独立草稿状态，失焦/IME 确认归一化）
    - `bookshelf/BookshelfScreen.kt` — 书架页容器：分组管理面板接线、书籍操作菜单（含移动到分组/原文语言内嵌子菜单）与导入/封面/删书对话框
    - `bookshelf/BookshelfViewModel.kt` — 书架聚合流（排序 / 搜索 / 分组筛选）、分组 CRUD 与书籍归属、导入与封面操作
    - `bookshelf/BookshelfComponents.kt` — 书架顶栏、排序行（含分组下拉）、网格/列表与空态
    - `bookshelf/BookshelfGroupSheet.kt` — 分组管理面板（新建/重命名/排序/删除）
    - `bookshelf/BookshelfDialogs.kt` — 书籍长按上下文菜单（含移动到分组/原文语言内嵌子菜单）与删书/原文语言确认对话框
    - `bookshelf/ShelfMetrics.kt` / `ShelfTypography.kt` — 书架版面度量与局部字号刻度
    - `reader/ReaderScreen.kt` — 阅读器容器、五种翻页交互、生命周期 flush、滚动/分页接线（页面协调）
    - `reader/ReaderScroll.kt` — 滚动模式内容项（`ScrollItem`/`buildScrollChunks`/`indexInChunks`）与 `ScrollReader` 列表
    - `reader/ReaderChrome.kt` — 顶栏/底栏/翻译状态面板/章节标签等 chrome 组件
    - `reader/ReaderViewModel.kt` — 初始化恢复、阅读位置状态、串行进度写入、翻译协调器接线、词典查词入口
    - `reader/ReadingTimeTracker.kt` — 阅读时长计时器（口径唯一数据源）：前台 + 2 分钟空闲判定、60 秒心跳落库、ON_STOP/退出 flush；经 sink 函数写 `ReadingTimeRepository`，`ReaderScreen` 根级 Initial 指针观察与 `updateProgress`/`navigateTo` 提供交互信号
    - `reader/LlmEditController.kt` — LLM 配置编辑与连通测试控制器（编辑草稿/测试结果独立状态流，宿主 ReaderViewModel 提供 LLM 上下文，`LlmEditHost` 是接缝）
    - `reader/BookSearchController.kt` — 书内全文搜索会话控制器（独立状态流，`BookSearchHost` 是接缝：逐章扫描原文段落增量发布命中、上下翻跳转、搜索前位置快照与恢复询问三态；纯匹配在 `domain/parser/BookTextSearcher.kt`，结果页 `components/BookSearchSheet.kt`、搜索条 `ReaderSearchBar`）
    - `reader/TranslationCoordinator.kt` — 进程级多任务翻译协调器：按 `bookId + chapterId` 管理运行任务，同章互斥幂等、异章并行，章节级 `translationRunId` 提供数据库 stale 防护
    - `reader/components/ReadingContentRenderer.kt` — 分页与滚动共享的章节标题/正文/双语内容渲染
    - `reader/components/BilingualParagraph.kt` — 英文译文、原文气泡和 Popup
    - `reader/components/TextSelection.kt` — 长按选词：`TextSelectionState`、`SelectableParagraphText`、`findWordBoundary`（BreakIterator 分词）
    - `reader/components/SelectionHandles.kt` — 选词双端拖拽手柄（屏幕级覆盖层，ReaderScreen 层级渲染，拖拽扩展选区）
    - `reader/components/SelectionToolbar.kt` — 选词工具栏（查词/复制/解释）
    - `reader/components/SelectionPopupPositionProvider.kt` — 选词相关弹窗（工具栏/词典/解释）共用的定位策略唯一实现
    - `reader/components/SelectionPopupScaffold.kt` — 选词系弹窗（词典/解释）共用的 Popup 外壳（focusable 独立窗口 + 圆角滚动容器，定位走 SelectionPopupPositionProvider）
    - `reader/components/DictPopup.kt` — 词典查询结果弹窗
    - `reader/components/IllustrationBlock.kt` — 正文插图块（分页固定高/滚动自然高）与全屏预览叠加层（双指缩放）
    - `reader/components/ExplainPopup.kt` — LLM 单词解释结果弹窗（`WordExplanation`）
    - `reader/components/ReaderSettingsSheet.kt` — 阅读器设置面板（字体/字号/行距/段距/翻页/背景/高级排版）
    - `reader/components/LlmSettingsSheet.kt` — 翻译配置面板（多 LLM 配置档案 CRUD + 连接测试）
    - `reader/components/CatalogBottomSheet.kt` — 章节目录底部抽屉
    - `reader/components/PageInfoOverlays.kt` — 分页页眉/页脚浮层（页眉章节名，页脚页码/时间/电量；视觉覆盖层不参与排版）
    - `reader/content/ReadingContent.kt` — 统一章节内容结构（`ReadingContent.fromChapter()`），分页与滚动的共同数据源
    - `reader/ReaderPalette.kt` — 亮/暗语义色板 + `ReaderChromeColors`（阅读器 chrome 固定配色，不随全局主题）
    - `reader/ReaderGeometry.kt` — 页面几何和系统栏扣除公式
    - `reader/ChapterStatusUi.kt` — 章节状态到颜色映射
    - `reader/pagination/TextPaginator.kt` — `PageStyle`、`FlowItem`、`PageUnit`、`TextPage`、`ChapterPaginator`；按当前样式排版并支持 offset→页映射
    - `reader/pagination/CjkJustify.kt` — `CjkJustifier`：两端对齐的唯一数据源（中英通用，对齐 Legado `textFullJustify`），以 Em 级 `SpanStyle.letterSpacing` 均摊行余量（无空格 CJK 行逐字、含空格行逐空格）；span 参与测量，换行/页高/选词/仿真位图全部不受影响
    - `reader/pagination/BookWindow.kt` — 当前章 ±1 的排版窗口和扁平页索引
    - `reader/pagination/PageLayoutPlan.kt` — **一页版面几何的唯一实现**：`PageLayoutPlan`/`PageLayoutPlanner` 把「每块画在哪、多高、块后段距、气泡矩形」算成纯数据，Compose 的 `PageRenderer` 与卷页位图 `renderPageBitmap` 都消费它；口径是**渲染口径**（roundToPx，与 `Modifier.padding` 一致），与排版器的测量口径（浮点 `DP*density`）刻意不同
    - `reader/pagination/BookPager.kt` — HorizontalPager、PageRenderer（按版面计划渲染）、覆盖/卷页位图（按版面计划绘制）
    - `reader/pagination/PageCurl.kt` — Legado 仿真卷页几何移植
    - `reader/pagination/ReaderFonts.kt` — 字体解析单一数据源：内置开源字体目录（多镜像下载）、系统字体映射、SAF 导入 URI 解析；中英槽位按字形过滤
    - `reader/pagination/ReaderMetrics.kt` — 排版、标题、双语 padding、气泡尺寸共享常量
  - `log/` — 三层日志：`AppLog`（内存环形缓冲，最新在前上限 100）、`LogUtils`+`AsyncFileHandler`（`java.util.logging` 异步写 `<externalCacheDir>/logs/`）、`CrashHandler`（全局未捕获异常落盘 `<externalCacheDir>/crash/`，内含 `CrashMark` 标志位）、`CrashLogFiles`（崩溃文件列表/读取/删除）、`LogContext`（进程级 Context + 单线程后台执行器）、`ForegroundServiceSupport`（两个前台服务共用的「提升为前台 / 注册低打扰通知渠道 / 启动服务」样板）
  - `log/TranslationForegroundService.kt` — 翻译前台服务：由活动网络翻译任务集合统一持有；集合从空变非空时启动、最后一个任务结束时停止，伴读服务活跃时由其保活接管；服务提供前台通知 + partial wake lock + WiFi lock，本身不运行翻译逻辑
  - `web/` — Web 伴读服务（ADR-005，局域网网页阅读手机书库）：`CompanionServer.kt`（NanoHTTPD 内嵌服务器：路由分发、Token 校验、静态页与封面/插图二进制响应，suspend 业务经 runBlocking 桥接）、`CompanionApi.kt`（伴读业务处理：书架/章节/正文只读 + 进度回写 + languageMode 切换 + 翻译「开始/重试」触发，不提供导入删书与配置管理）、`CompanionJson.kt`（伴读 JSON DTO 与 `normalizeCompanionOffset` 规范化）、`WebCompanionService.kt`（伴读前台服务：通知栏展示含 Token 地址 + WakeLock/WifiLock + 端口 9700，Token 由 `start()` 生成经 Intent 传入；通知带「停止服务」动作；覆盖 `onTimeout` 处理 Android 15 `dataSync` 前台服务的每日时长上限，到点停服务并发一条可划掉的说明通知）
  - `app/src/main/assets/web/index.html` — 伴读单页前端（无构建原生 JS，随 APK 打包）：书架/阅读/目录抽屉，点击段落展开另一侧文本，进度定位与防抖回写，翻译状态 4s 轮询
  - `MainActivity.kt` — 唯一 Activity，`enableEdgeToEdge` + `VibeReadingTheme { AppNavigation() }`；`singleTop`，`onCreate`/`onNewIntent` 提取外部「打开方式 / 分享」的文件 URI 交给 `AppNavigation`，已处理 intent 指纹存入 `onSaveInstanceState` 防止重建/进程恢复时重复导入
  - `ExternalOpenIntent.kt` — 外部 intent 的 URI 提取（VIEW data / SEND `EXTRA_STREAM` / ClipData 兜底）与去重指纹纯函数
  - `ui/settings/` — 全局设置页与二级页：`TextReplaceRulesScreen` 是替换净化总览（启用开关 + 规则列表入口 + 预览导入/导出），`TextReplaceRuleListScreen` 是独立的规则列表二级页（分组筛选/增删改/排序/启停/右下角 FAB 添加规则），`TextReplaceRuleEditor`/`TextRuleViewModel` 管编辑与状态，`RuleGrouping` 是分组筛选与导入目标分组的纯函数，`TextRuleImportPreviewDialog`/`TextRuleRemoteImportDialog`/`TextRuleGroupManageDialog`/`RuleGroupChips` 是共享弹窗与胶囊件；与阅读器设置面板共用同一路由
  - `ui/log/LogViewerScreen.kt` — 日志查看器：运行日志/崩溃日志双 Tab，清除与复制
  - `VibeReadingApp.kt` — Application，持有 Room 单例；`onCreate` 中先装 `CrashHandler` 再 `AppLog.init`/`LogUtils.init`/`logDeviceInfo`，并注册翻译/伴读两个通知渠道
- `app/src/test/java/` — LLM/SSE、迁移、DAO、设置仓库、解析器、阅读位置、分页窗口、仿真/手势、位图渲染、选词分词、词典查询、翻译状态机、阅读时长采集与伴读 JSON 层单测；`PageGeometryConsistencyTest` 是「Compose 渲染 vs 卷页位图」几何一致性的安全网（改动排版/渲染前先跑它）。共用夹具集中在 `TestFixtures.kt`（`newTextMeasurer`/`testPageStyle`/`newInMemoryDb`/`seedBookAndChapters`/`newPreferenceStore`/`inMemoryPreferenceStore`），`FakeTranslationService.kt` 独立成文件；新增测试不要再手写这些样板
- `docs/` — ADR 文档
- `reference_code/legado-E/` — Legado 开源阅读器参考源码，**只读，禁止修改**。
- `tools/build_dict_db.py` — 词典库构建脚本（CSV → 四列 SQLite → gzip 资产）
- `app/proguard-rules.pro` — R8 保留规则（release `minifyEnabled`）；keep Gson 模型 `data.remote.**` 与 `WordExplanation`、Room 实体 `data.local.entity.**`、伴读 DTO `web.**`，dontwarn OkHttp/okio。新增 Gson 反序列化的数据类必须在此加 keep 规则。

## UI 设计系统（2026-12 · 方案 A 晴空 iOS 极简）

设计语言：**Modern Minimal + iOS-inspired + Soft Card UI**——冷白蓝底、纯白大圆角卡片、柔和低对比投影、系统蓝主强调 + 低饱和绿/橙功能色；强调留白、层级与克制的玻璃质感，避免传统 Android 设置页的密集工具感与满屏小字说明。

- **公共底座（不要另起样式）**：
  - `ui/components/AppDesign.kt`：`AppLayout`（页面左右 20dp、卡片圆角 24dp、分组间距 14dp、行最小高 48dp、行左右 16dp、控件圆角 14dp、弹层顶部圆角 24dp）、`AppControlShape`、`AppSectionCaption`、`AppBottomSheet`、`AppSheetHeader`、`AppSheetActionRow`、`AppSheetDivider`。
  - `ui/components/AppContextMenu.kt`：`AppContextMenu`（长按/更多操作的 iOS 风锚定浮层，靠近触发的书卡/列表行弹出，优先下方、空间不足翻上方并夹在安全区）、`AppContextMenuRow`（直接动作，最小 48dp，仅二级子菜单项传 `showChevron = true`）、`AppContextMenuSubHeader`（子页返回头，返回箭头 + 标题 + 书目，占两行与主菜单书本头同高）、`AppContextMenuOptionRow`（单选行，左 17dp 勾选列与主菜单图标列对齐，可选右侧数量）、`AppContextMenuDivider`、`AppDropdownMenu`（统一圆角与描边的下拉菜单）。
  - `ui/components/AppAlertDialog.kt`：`AppAlertDialog`（居中紧凑确认弹窗，17sp 标题 + 13.5sp 正文 + 底部等宽双按钮；内容过高时标题/正文区滚动，按钮行最小 48dp；危险操作 `destructive = true` 用 error 色）。确认弹窗（含书架删书/修正原文语言/删除分组、规则列表删除等）必须走它；不要再直接用 M3 默认 `AlertDialog` 做确认弹窗。仅剩的 M3 `AlertDialog`（含输入/详情/导入预览）统一 24dp 圆角 + `appCardColor()` + 0 tonal/阴影。
  - `ui/components/AppControls.kt`：`AppPageTitle`（一级页大标题）、`DetailPageHeader`（二级页紧凑导航头）、`GlassCircleButton`、`AppSegmentedControl`、`AppSwitch`、`IconCircle`。
  - `ui/components/StepperValueInput.kt`：步进数值输入胶囊（整数/小数，支持负小数与独立草稿状态，失焦/IME 确认归一化）。
  - `ui/components/AppCards.kt`：`SoftCard`（白卡 + 24dp 圆角 + 柔和投影；列表卡传 `PaddingValues(0)`，由行控制左右 16dp 与通栏分隔线）。
  - **通用控件触控与语义**：分段控件、玻璃圆钮、步进器、菜单行、色点、列表更多、排序胶囊等最小触控目标 48dp；开关行整行 `toggleable`（`Role.Switch`），自定义选项/分段/胶囊具备 `selectable`/`Role` 语义。
  - 新增 App 侧 UI 只能组合这些组件与 `MaterialTheme.colorScheme.*`；禁止直接写 `Color(0x...)`（`ui/theme/` 与 `BookCover` 封面插画色板除外），禁止 `TopAppBar` 及其变体（`CenterAlignedTopAppBar`/`MediumTopAppBar`/`LargeTopAppBar`），`SettingsDetailScaffold`/`DetailPageHeader` 调用不得传 `subtitle`，App 侧底部弹层必须用 `AppBottomSheet`（`ui/reader/` 的暖纸弹层与 `AppDesign.kt` 自身除外），非 reader 禁止 `OutlinedButton`，原始 `DropdownMenu` 只允许出现在 `AppContextMenu.kt` 的 `AppDropdownMenu` 定义内（其余统一用 `AppDropdownMenu`）。以上由 `tools/check_ui_convention.py` 守卫（先清洗注释/字符串再匹配）。
- **一级页（书架 / 统计 / 设置）**：
  - 左上角只放大标题 `AppPageTitle`（34sp 粗体 + 由 `AppPageTitle` 统一），标题下**禁止副标题/说明小字**。
  - 「我的」页每张分组卡片上方允许且只用 `AppSectionCaption` 一行小字（外观 / 翻译与 AI / 阅读与工具），卡片内只放纯列表行（48dp 行高 / 16sp 标题 / 13.5sp 右侧值 / 末端 18dp 箭头），不挂行内说明小字。必须解释的说明收进二级页或弹窗。
  - **「我的」页底部身份卡（关于入口）**：必须复用桌面自适应图标的 `ic_launcher_background` + `ic_launcher_foreground` 图层，按圆角方形（22%）裁切并按中心 72dp 视口取景（108dp 画布放大 108/72 倍，复现桌面图标观感），加极细边界/软投影托底，**禁止用主色渐变块 + 单色书本标另画假图标**（`ic_brand_mark` 已删除，不要恢复）。紧凑行 = 44dp 真实图标 + 16sp 半粗体「译读」+ 右侧 13.5sp「版本 x.y.z」+ 18dp 箭头（与设置行同结构）；关于页品牌头（`showTagline = true`）用 Apple 式居中品牌块：68dp 图标 + 20sp 应用名 + 13sp 标语 + 12sp 版本，不另加渐变装饰。
  - 色板（默认档黛蓝 `IndigoColors`，落进 M3 角色而非硬编码）：背景 #F6F9FC、卡片纯白、主文字 #101828、次级文字 #5C6F8F、分隔线 #E7EDF4、描边 #667A99；主色规范值 #0A84FF 因正文对比度门槛（≥4.5:1）同色相加深为 **#0A6FDE**，次级文字 #667A99 同理加深为 #5C6F8F（先例与理由见 `Color.kt` 注释）。绿/橙功能色用 `FunctionalColors`（仅作非文字图形/图标圆底，不用于正文文字；须在 5 套浅/深卡片表面 ≥3:1，文字改用主题色）；5 套 accent 各有独立深色 colorScheme，浅/深 primary 各自互不相同（`check_theme_contrast.py` 校验）。
  - **书架**：网格与列表共用**同一套无白卡语言**，封面直接落在页面上（无白卡容器、无背景插画）；度量唯一来源 `ShelfMetrics`（页面左右 20dp、列间距 14dp、行间距 18dp、封面宽高比 108:152、封面圆角 12dp、4dp 渐变进度条底槽必须可见；列表行 44×62 封面、最小行高 82dp、文字/封面间距 14dp、分隔线内缩到文字起点）。网格卡片下是书名 + `N/M 章` + 百分比 + 进度条；列表行是平面 inset 行（不套带投影厚卡），只保留书名 16sp / 当前章 13sp / 进度条 + 主色百分比 12sp 三层，行间用极细内缩分隔线，行尾 ⋯ 垂直居中；`ShelfTypography` 局部刻度（网格 12.5sp 书名 / 11sp 次要行与百分比、列表 16sp/13sp/12sp、底栏 10.5sp），替代旧版 8.5–9.5sp 极小字。封面右上角不放浮层 ⋯ 按钮（长按卡片与列表行尾 ⋯ 承担操作入口）。占位封面自适应尺寸：大封面显示书名，小缩略图（列表/统计 <64dp）改用书本图标，不塞被折断的极小书名。排序/分组筛选是**无描边、无投影的浅灰胶囊**（34dp 高），不再用白色浮起药丸。书架滚动区底部余量必须额外让出 `NavFabSize + 16dp`，否则滚到底时最后一本书会被右下角 ＋ 按钮压住。
  - **书架操作菜单（长按 / 列表行尾 ⋯）**：必须用 `AppContextMenu`（锚定浮层，宽 268dp、20dp 圆角），不要做全宽底部设置列表。内容 = 紧凑书本头（26dp 小封面 + 书名 14.5sp + 「N 章 · 已译 M 章」）+ 分组操作行（`AppContextMenuRow`，最小 48dp 行高、图标 17dp + 单行标题 14.5sp）+ `AppContextMenuDivider`；按「开始阅读 / 原文语言 + 移动到分组 / 封面相关 / 删除」分组，行内**不放副标题**，直接动作不带箭头，只有会展开子菜单的「本书原文语言 / 移动到分组」带细右箭头，删除用 error 色。**二级选择必须就地展开**（iOS UIMenu 子菜单）：同一锚点/同一卡片宽度与圆角，不打开底部弹层、不换遮罩；子页内容 = `AppContextMenuSubHeader`（返回箭头 + 子页标题 + 书名）+ `AppContextMenuDivider` + `AppContextMenuOptionRow`（分组：首行「未分组」+ 各分组，右侧 `N 本`；原文语言：中文原版/英文原版；选中项用主色勾选），返回键由 `AppContextMenu` 内容根节点聚焦后拦截 `Key.Back` 并通过调用方 `onBackPress` 回调决定层级：子页回主菜单，主菜单才关闭整个浮层（Popup 自带 `dismissOnBackPress` 无法区分层级，已禁用）。**位置锁定**：同一浮层的主菜单/子菜单必须共用主菜单首次定位的左上角（`ContextMenuPositionProvider` 缓存 `lockedTopLeft`），严禁按子页高度重新计算导致子菜单整卡跳动；仅当子页内容过高超出安全区时才做最小纵向避让。
  - **统计**：头牌卡「本周阅读」在上（31sp 大数字 + `AppSegmentedControl` 7/30 天 + 柱状图 + 今日/累计/日均三列；「本周」= 周一至今天，7 天柱状图为周一至周日自然周，切到 30 天时标题联动「近 30 天阅读」并显示近 30 天滚动柱状图；0 秒显示「0 分」），然后「书库」一行四格（24sp 数字 + 5dp 轻彩圆点），最后「最近阅读」（封面缩略图 + 标题 + 进度说明 + 右侧主色百分比）；无底部统计口径小字。数据全部来自本地真实数据：`readingStatsOf()` 纯函数 + `ReadingTimeSnapshot`，与书架共用 `getShelfItems()` 与已读章节数算法；时长采集自 2026-09 起，此前历史为空、不估算补造。双语覆盖率头牌卡与书库构成卡已按用户决策删除，不要恢复。
- **二级页（设置各子页 / 日志 / 关于）**：必须用 `DetailPageHeader`（38dp 玻璃圆形返回钮 + 22sp 行内标题，即 iOS 从大标题页 push 后的 inline title），不挂副标题；内容用 `SettingsDetailScaffold`（长列表用 `SettingsDetailLazyScaffold` 惰性列表）+ `SettingsSection`（可带 `AppSectionCaption` 标题的白色卡片）与一级页同一套行高、字体、开关、输入框圆角（`AppControlShape`）与分隔线；表单/二级页加 `imePadding`；禁止重写一套大标题落地页头部或旧版 `OutlinedButton`/原始 `DropdownMenu`/粗描边卡片。
- **底部弹层**：App 侧统一 `AppBottomSheet`（白底 + 24dp 顶部圆角，固定 `contentWindowInsets` 仅保留底部安全区，避免 M3 1.4 sheet 测量反馈抖动）+ `AppSheetHeader`（17sp 半粗体 + 12.5sp 说明）+ `AppSheetActionRow`（15.5sp 单行标题，最小 48dp）+ `AppSheetDivider`；分组管理面板（从排序/分组下拉的「管理分组…」进入）行收成单行标题 + 行尾 `N 本` + ⋮ 菜单；不要用默认 M3 `ListItem` 与 16dp 小圆角弹层。书籍长按/更多操作以及其下的移动分组、原文语言选择全部走 `AppContextMenu`（子菜单就地展开），**不要再为这两个二级选择开底部面板**。
- **三栏导航与玻璃底栏**（`ui/navigation/LiquidGlassNav.kt` + `ui/navigation/AppShell.kt`）：Tab 内容铺满整屏，API 31+ 每帧 record 进 `rememberGraphicsLayer`（26–30 不创建离屏录制，直接降级为加深色调、不透出背景），玻璃容器用 `RenderEffect` 把这份离屏内容模糊后垫在自身下面，再叠乳白渐变色调、顶部镜面高光与 1dp 边缘高光；玻璃色调不透明度以「不透出半截书名/进度」为准，投影保持低对比。选中态 = 整体滑动（260ms）的浅蓝半透明胶囊 + 主题蓝图标文字；「＋」上传入口收在 AppShell，是与底栏同材质的蓝色玻璃圆形按钮（54dp，`ShelfMetrics.NavFabSize/NavFabCorner`，图标色用 `onPrimary` 保对比度）。**底部渐隐**：AppShell 在捕获层内部（`AppTabPager` 之上、玻璃栏之下）画一层从透明到 `colorScheme.background` 的底部渐隐，内容在到达玻璃栏前先淡成页面底色，避免书名/进度从玻璃栏后透出半截；该渐隐必须画在捕获层内部，否则玻璃栏取到的离屏内容不含渐隐；渐隐高度与各页 `bottomChromePadding` 对齐（底部系统栏 inset + 12 + 64 + 16）。各页滚动容器以 `bottomChromePadding`（12dp 手势区距 + 64dp 条高 + 16dp 呼吸）预留滚动余量；书架页由 AppShell 额外叠加 `NavFabSize + 16dp` 避开悬浮 ＋ 按钮。三栏内容由 `AppTabPager`（`HorizontalPager`）承载：左右滑动与底栏点按共用同一个 `PagerState`，不要再加第二套 Tab 状态或 `when(selectedTab)` 页面切换。
- **系统栏图标明暗**：统一由 `ui/theme/Theme.kt` 的 `applySystemBarAppearance` + `SystemBarOverride` 管理（`applySystemBars` 负责栏底色与图标明暗，同时写 `WindowCompat` 与 API 30+ `appearance` 位）。阅读器组合中经 `SystemBarOverride` 接管栏底色与图标明暗，其余页面跟随全局主题；`VibeReadingTheme` 在首次组合 attach 后、`ON_START/ON_RESUME` 重写（优先当前 override）；`MainActivity` 在品牌页结束（`brandVisible=false`）且无 override 时补强。不要新增分散的 `systemUiVisibility` 或只写旧标志——部分 Android 15 设备在品牌页结束、切其他 App 返回、`show()` 后会清掉 `appearance` 位，表现为浅底白色图标看不清。
- **阅读器是独立视觉世界（纸面 + 赭色 chrome），不随全局主题 accent 变化**：
  - chrome 表面（顶/底栏表面与文字、目录抽屉、状态面板）用 `ReaderChromeColors`（只跟阅读背景深浅走）；正文卷名（`ReadingChapterTitle` 的 section，滚动/分页/仿真位图三条路径共用）与目录/弹窗/打开过渡的强调色用 `ReaderPalette.accent`（赭色系），**禁止让卷名取 `MaterialTheme.colorScheme.primary` 或经参数另传 accent**——仿真位图 `renderPageBitmap` 只从 `palette.accent` 取色，曾因两条接线取色源不同导致翻页时卷名变色跳变。
  - **交互强调控件例外**：顶栏中英文切换选中态用 `themeAccent`（= `MaterialTheme.colorScheme.primary`，用户选的主题色）——「表面固定、强调个性化」。注意同一主题色在阅读器的**暖米纸面**上比 App 冷白卡片上显深，所以选中胶囊过 `readerControlAccent()`（深色强调色向白提 16%，粉彩与深色阅读底保持原值）再上色。底栏整条（「目录/翻译/重翻/设置」四按钮、章节滑块、上一章/下一章）统一 chrome 次级灰（`ReaderChromeColors.mutedText`），不随主题 accent，保持 chrome 中性。
  - 阅读页内三个大弹窗（目录/阅读设置/翻译配置）整体包在 `ReaderSheetTheme(isDark)` 里：容器与内部 M3 控件全部换成固定的原木暖纸配色；App 侧同组件仍跑 `VibeReadingTheme`，一份代码两套皮肤。阅读器内部弹层不走 `AppBottomSheet` 规则。

## 架构与分层规则

- 无 DI 框架：`VibeReadingApp` 暴露数据库，仓库在 `AppNavigation.kt` 手工构造，经 `viewModel(factory = ...)` 注入。新增依赖沿用此模式。
- ViewModel 使用单个 `MutableStateFlow<UiState>` 作为可变状态源，并通过 `_uiState.update { ... }` 更新；Composable 直接收集只读 `StateFlow`。
- 数据流为 `Repository → ViewModel → Composable`。UI 不直接访问 Room/DAO。
- 阅读位置统一使用 `ReadingPosition(chapterId, offset)`。`Book.lastReadChapterId` 和 `Book.lastReadOffset` 是持久化恢复数据；页码只能是当前 `BookWindow`/`ChapterPaginator` 的派生状态。
- 初始恢复必须是一次性、原子、无副作用的：先读取 Book 位置快照，再等待章节列表；不要通过会写库的普通导航函数恢复默认位置。后续章节 Flow 只刷新当前章节。
- 位置变化统一经过 ViewModel 的进度入口；分页从 `window.offsetOfPage()` 取 offset，滚动从可见 `ScrollItem` 取 offset。写入必须串行，退出前调用 `flushProgress()`。
- 翻译走 `TranslationService` 接口（`LlmApiService` 实现，方法：`translateStream`/`testConnection`）的 `translateStream(settings, chapterTitle, chapterContent, sourceLanguage)`，返回 `Flow<TranslationEvent>`：`Started/Thinking/Chunk/Progress/Done/Error`。`Thinking` 只接收 reasoning 字段，`Chunk` 只接收正式 content，`Done` 只持久化完整正式译文；`sourceLanguage`（书原文语言，ADR-003）决定 prompt 方向。LLM 配置存于 `llm_profiles` 表（多档案，`LlmProfileRepository` 管理，`isActive` 标记当前生效档案）；`LlmSettings` 是翻译/连接测试使用的运行时子集。
- 章节翻译任务集中在 `TranslationCoordinator`（注入 `TranslationService`；经 `TranslationCoordinatorProvider` 以进程级单例提供，`ReaderViewModel`、书架破坏性操作与 Web 伴读服务共用同一实例）。协调器以 `TranslationTaskKey(bookId, chapterId)` 保存活动任务和实时状态：同章 `start` 互斥且幂等，不同章节可并行；阅读焦点只选择展示的 key，不拥有任务生命周期。Room 保存章节耐久终态；开始翻译时写入该章 `translationRunId`，完成/失败/取消必须带同一 runId 才落库（`ChapterDao.*TranslationRun`），旧代际不能污染该章新任务。
- Web 伴读服务遵循 ADR-005：所有 HTTP 接口必须带 Token（`?token=`/`X-Companion-Token`/Cookie 三通道任一）；伴读端只读书籍与共享进度 + 翻译「开始/重试」，不提供导入、删书、LLM 配置管理与 Web 端取消/流式译文；App/Web 共用进程级多任务协调器，同章开始幂等、异章可并行，Web 仍通过 Room 轮询耐久状态；进度以「视口顶部段落 startOffset」回写，服务端 `normalizeCompanionOffset` 按章节内容长度规范化（半开区间）；段落 JSON 由 `ReadingContent.fromChapter()` 派生，offset 计算不出伴读前端；伴读服务活跃时翻译跳过自身的 `TranslationForegroundService`（保活由伴读 WifiLock/WakeLock 覆盖），未开启时走原路径；开关持久化于 DataStore `web_companion_enabled`，但**不随 App 启动自动拉起**：每次启动 App 开关都归为关闭（`AppNavigation` 仅在服务未运行时清标志），由用户在设置页手动开启；开启时（Android 13+）先申请 `POST_NOTIFICATIONS` 再启服务，未授权则提示「服务照跑但通知栏不显示地址」。伴读以常驻前台通知展示含 Token 的地址（点击回 App，附「停止服务」动作，对齐 legado）。Token 持久化于 DataStore `web_companion_token`（`CompanionPrefsStore.ensureToken/regenerateToken`）：首次开启生成后跨服务/进程重启保持不变；设置页「重新生成 Token」手动轮换，运行中的服务经 token Flow 热更新 `CompanionServer.updateToken()` 并刷新通知，不重启服务器，旧地址与浏览器 Cookie 立即失效。通知 contentIntent 必须带 `NEW_TASK | CLEAR_TOP | SINGLE_TOP`：只带 `NEW_TASK` 时 App 已在前台（下拉通知栏时仍是前台任务）会被压入一个重复的 `MainActivity` 实例，返回键只关掉重复层，表现为「有返回动画但仍停在当前页」。

## 阅读内容与五种翻页模式

- `ReadingContentParser` 是原文段落和 `[N]` 翻译标记的领域级单一数据源；不得在其他位置通过 `split("\n\n")` 另建段落索引。展示文本可以 trim，但 `startOffset/endOffset` 必须仍指向原始章节字符串。
- `ReadingContent.fromChapter()` 生成分页和滚动共同使用的内容项，包含章节标题、卷名、原文段落、译文和原文范围。
- 五种翻页类型只负责移动方式，不负责重新定义内容：
  - `scroll`：统一内容项的 LazyColumn 连续滚动。
  - `pager`：HorizontalPager 平移。
  - `cover`：同一 Pager 页施加覆盖滑入。
  - `no_anim`：同一 Pager 页瞬时切换。
  - `simulation`：同一 Pager 页使用 PageCurl 仿真卷页。
- 分页模式的 `BookWindow` 是当前章 ±1 的全量排版窗口；打开书籍/切章首帧只同步排版中心章（`recenterSync(includeNeighbors = false)`），±1 章由 `paginateNeighbors` 后台排版后幂等扩展窗口并保持当前视觉页（`hasNeighbors` 避免重复排版）。窗口页索引是运行时扁平索引，不是持久化进度。窗口重建、样式变化、模式切换和译文更新必须按 `chapterId + offset` 恢复。
- 滚动内容 `scrollChunks` 惰性构建：分页模式不解析全书（打开书籍提速），首次进入滚动模式时构建并跨模式缓存，章节内容变化时重置；滚动模式构建期间显示加载指示。
- 分页 `PageUnit`/`TextPage` 必须携带来源段落范围；长中文段按行切分不能丢字符；段落放不下本页剩余空间时按行边界切分填满当前页（ADR-004），续段顶格无首行缩进（测量与渲染同一口径），所有片段仍绑定同一原文范围，双语对每个带译文的片段段尾都显示中文气泡。
- 标题、正文、段距、双语气泡必须由 `ReadingContentRenderer`、`PageStyle`、`ReaderMetrics` 和 `BilingualParagraph` 共享；不要为滚动或分页新增独立标题字号、段距或段落拆分逻辑。
- 两端对齐（`CjkJustifier`，中英通用）：以 Em 级 `SpanStyle.letterSpacing` 均摊行余量，span 参与测量 → 换行/页高/选词/仿真位图天然一致；含空格行把余量均摊到空格间隙（不再使用平台 inter-word——平台 justify 绘制期加宽词距而 getCursorRect/getBoundingBox 不反映对齐，会导致选词与手柄整体错位），无空格 CJK 行逐字均摊，段末行不拉伸（跨页延续片段 `paragraphContinues` 除外）。span 接管（`annotateDetailed` 返回 `tookOver=true`）后测量与渲染必须用 `textAlign = Start`，未接管才回退平台 justify + `adjustLatinTextStyle`。新增正文渲染点必须给 `SelectableParagraphText` 传 `contentWidthPx`，位图等自测路径必须复用 `CjkJustifier.annotate`，不得另建拉伸算法。分页测量 `ChapterPaginator.measureLayout` / 渲染 `SelectableParagraphText` / 仿真位图 `renderPageBitmap` 三处共用同一口径。选词命中测试 `perCharHitTest` 按字符单元格归属并用 `charStretchPx` 把拉伸间隙按视觉中点切分。

## 领域规则与关键 gotchas

- 替换净化只作用于展示文本：`TextPurifier` 在 `ReadingContent.fromChapter()` 解析出原文范围之后替换 `sourceText`/`translatedText`/章节标题的**副本**，绝不改 `Chapter.content`、`[N]` 译文配对、进度 offset 或翻译 prompt；插图段（`IllustrationLink`）整段豁免。规则存 DataStore JSON（`TextRulePrefsStore`），不升 Room 版本；解析兼容本 App 容器、Legado 裸规则数组与单条规则对象（可空 DTO 补默认值、ID 去重、`order` 重排为 1..N）。文件/粘贴/网络三种导入统一先进入预览（按「功能等价 + 目标分组」标记新增/已存在，默认只勾选新增），确认后**追加到现有规则末尾**，不再整表替换；网络导入支持 HTTP(S) 与 Legado 分享链接（`RuleTextSource`，4 MB 上限、GB18030 回退、可取消）。`ReplaceRule.group` 是单分组（Legado 多分组值取首段），分组由规则派生、只用于浏览筛选与重命名/删除（筛选行另有「启用 / 未启用」状态筛选），不改变全局执行顺序与作用范围；删除分组只把规则移到未分组。规则列表放在独立二级页（`TextReplaceRuleListScreen`），添加规则用右下角常驻 FAB（编辑态隐藏），当前筛选在某分组时新规则默认落到该分组；总览页（`TextReplaceRulesScreen`）只放启用开关、规则列表入口与导入导出，规则再多也不会把导入入口压到页面底部。规则变更指纹必须进入 `ReaderScreen.paginationFingerprint` 与 `rememberReaderScrollSession` 的 key，重建后按 `chapterId + offset` 恢复视觉页。入口在全局设置页与阅读器设置面板；不移植 Legado 的 `@js`/Rhino、超时重启与多分组归属。
- 章节状态只能使用 `Chapter.STATUS_*` 常量：`PENDING=0`、`IN_PROGRESS=1`、`DONE=2`、`FAILED=-1`、`TOO_LONG=3`，禁止魔法数字。
- 原文语言与显示模式分离（ADR-003）：`Book.sourceLanguage`（`zh`/`en`）是书的不变属性，决定翻译方向与段落插槽；`languageMode` 只是显示模式（默认=原文语言，按书持久化）。导入时最多取前 12 章、每章抽前 20 段，剔除 URL/分隔线，跳过语言字符不足 30 的章，全书聚合 CJK 与拉丁字母计数、CJK 占比 ≥50% 判中文（`SourceLanguageDetector.detectBook`，前置版权页/下载站头部不再一锤定音）；书架长按菜单「本书原文语言」可修正，修正会清空全部章节译文并重置显示模式。渲染的「中文侧/英文侧」由 `ReadingParagraph.chineseSide/englishSide` 插槽决定，offset 恒指原文范围。
- 翻译方向随原文语言：`translateStream` 带 `sourceLanguage` 参数，`SYSTEM_PROMPT`/`buildUserPrompt` 按方向生成（中文→英文 / 英文→中文），`[N]` 契约与 `parseBilingualParagraphs` 不变；英文原版书两种显示模式都翻译当前章，开启「提前翻译下一章」档案开关后可在当前章任务仍运行时并行预译下一章，中文书保持仅 en 模式翻译。译文未就绪时 en 模式按单语排版（无气泡），zh 模式回退原文。
- 双语译文必须保留 `[1] [2] ...` 标记，并与原文段落一一对应。无效标记不能静默绑定到其他段落；修改 prompt/解析器时必须更新 offset 对齐测试。
- `ReadingPosition.offset` 是非负 UTF-16 code-unit 偏移，使用半开区间语义；offset 超过章节长度时按当前章节内容长度规范化。
- 运行时页码变化不是数据迁移事件。不要把 page index 写回 `BookEntity`、DAO 或 Room；Room 进度 SQL 只更新章节 ID、原文 offset 和时间。
- 分页/滚动的 `PagerState`/`LazyListState` **不参与跨进程恢复**（`readerProcessGeneration` 作用域 key）：进程被杀后 savedInstanceState 恢复的扁平页索引来自已销毁的窗口（邻居章节数不同则越界），HorizontalPager 首帧布局遇越界索引会回落第 0 页，覆盖 chapterId+offset 的恢复定位并被翻页上报链落库，表现为「回到章节首页」。页码/滚动索引只是当前窗口的派生状态，位置唯一事实源是 DB；同进程内（旋转重建）恢复行为不变。
- 阅读时长口径（术语见 CONTEXT.md「阅读时长」）：`ReadingTimeTracker` 在阅读器前台且最近 2 分钟内有任意交互时计时，满 60 秒心跳落库一次增量，ON_STOP/退出落盘余量，崩溃最多丢一个心跳。增量写 `reading_time_daily` 走「INSERT OR IGNORE 建行 + UPDATE 累加」两步事务，**不要改成 `ON CONFLICT ... DO UPDATE` 一句 upsert**（Robolectric 内置 SQLite 版本过旧不支持该语法，单测会挂）。交互信号 = `ReaderScreen` 根级 Initial 隧道指针观察 + `updateProgress`/`navigateTo`；弹层是独立窗口、其内部触摸不经根观察，由打开按钮的触摸与章节跳转兜底重置。只统计 App 内阅读（Web 伴读无上报通道，刻意不做）；删书随外键 CASCADE 清掉该书时长；`ReadingTimeRepository` 写失败只落 `AppLog` 不抛出。
- 原文气泡和 Popup 是视觉叠加层，不参与分页测量、不触发重排；en 模式每个带译文的英文片段段尾都有气泡，弹窗恒显示整段中文侧文本。
- 排版内容区宽高必须按整像素对齐；PageRenderer、卷页位图和滚动 content padding 的系统栏扣除必须与 `ReaderPageGeometry` 一致。
- `PageRenderer` 使用无界高度的自定义 `Layout`，不要改回会以剩余高度截断末子元素的 `Column`。末段不绘制段距，必须和 `ChapterPaginator.buildPage()` 的 `realUsed` 一致。
- 仿真翻页的手势 key 必须包含系统栏尺寸；手势坐标需要按边到边内容公式校准，卷页位图字体使用真实 px 尺寸。
- 设置入口遵循 `CONTEXT.md`：阅读器内唯一入口；高级选项包含页边距、字间距、首行缩进、两端对齐、页眉/页脚间距；字体有系统字体、内置开源字库（点击下载）和 SAF 导入字体（仅中文槽）。
- 目录只从底部栏中央进入；顶栏不增加目录按钮。
- 全局主题由 `ThemeSettings` 驱动，阅读器背景/正文颜色由 `ReadingSettings`、`ReaderBgPresets`、`ReaderPalette` 独立控制。
- SSE 必须持续拼接所有 `content` chunk 直到 `[DONE]`；`finish_reason="length"`、网络异常、解析异常、取消都不能保存为成功译文；流式状态栏正文不得设置固定 `maxLines` 或省略号。
- 翻译前台保活按活动网络任务集合管理，不绑定“当前阅读章”：首个活动任务开始且伴读服务未运行时启动 `TranslationForegroundService`，任务增减期间保持，最后一个任务结束后停止；伴读服务启停时重新协调所有权，避免并行任务中任一任务结束就过早释放 WakeLock/WifiLock。
- 书架「已译章节数」只能从 `chapters` 表 DONE 状态派生（`BookDao.getBooksWithProgress()` 子查询），`books.translatedChapters` 缓存列已移除，禁止恢复。
- 翻译终态写库必须走 `ChapterRepository.startTranslation/completeTranslation/failTranslation/cancelTranslation`（内部按章节匹配 `translationRunId`）。`cancel(key)` 与 `retry(bookId, chapterId, ...)` 必须定向作用于指定章节，不得影响其他并行任务；切换阅读章节或退出阅读器不得取消合法后台任务。删除书籍、修正书籍原文语言等会删除或重置整书章节数据的破坏性操作，必须先 `cancelBook(bookId)` 并等待该书任务释放，再修改 Room/图片文件。
- 长按选词是瞬时 UI 交互（`TextSelectionState`）：翻页、滚动、切章/切模式、开浮层时清除；长按后的下一次点击只清选区（或关词典弹窗）不翻页。选词用 `SelectableParagraphText`（BreakIterator 分词 + 背景 SpanStyle 高亮，背景不参与测量不触发重排），普通点击不消费事件，外层翻页手势靠 `isConsumed` 跳过。
- EPUB 支持遵循 ADR-002：导入时一次性解包为「`

` 分段纯文本章节」入库，与 TXT 同契约，不保留 `.epub` 原文件；切章 TOC（ncx/nav.xhtml）优先、spine 兜底，同文件多锚点按 fragmentId 切块，TOC 父节点映射 `section`（卷），首个 TOC 条目前的 spine 页归「卷首」、之后归「书末」；检测到 `META-INF/encryption.xml` 直接报 DRM 错误；图片资源 manifest 声明 + zip 扫描兜底（转制书常漏声明）。
- 外部打开导入（微信等「用其他应用打开」/「分享到译读」）：`MainActivity` 以 `singleTop` 注册 `ACTION_VIEW`（content/file + MIME `text/plain`/`application/epub+zip`，以及无 MIME 的 `.*\.txt`/`.*\.epub` 路径兜底）与 `ACTION_SEND`（仅 TXT/EPUB 类型）；URI 经 `ExternalOpenIntent` 提取后由 `AppNavigation` 先 `popBackStack` 回书架、`AppShell` 切回书架 Tab，再复用 `BookshelfViewModel.uploadBook(context, uri, autoOpenAfterImport = true)`——成功后 `pendingOpenBookId` 由 `BookshelfScreen` 消费并自动打开新书，失败则留在书架显示失败横幅。不要再建第二套导入解析；`BookshelfUiState` 的 combine 收集器只能 `update/copy` 书架数据字段，整体替换会清掉 `isLoading`/`shelfMessage`/`pendingOpenBookId` 这些瞬时状态。同一 intent 重建后不得重复导入：`onSaveInstanceState` 保存已处理指纹，`onCreate` 指纹不同才派发。
- 书架分组是**单分组归属**：`books.groupId` 可空外键指向 `book_groups`，删除分组经 `ON DELETE SET NULL` 把书回落到未分组（不删书、不动译文与进度）。筛选唯一判定是 `ShelfGroupFilter.matches`（`0`=全部、`-1`=未分组、正数=分组 id），分组 CRUD/顺序用 `BookGroupRepository`（`orderIndex` 由 DAO 事务整表重写）。`getBooksWithProgress()` 保持不加分组过滤——统计页与 Web 伴读继续展示全部书；筛选只在 `BookshelfViewModel` 内对全量条目做。新导入书默认未分组，导入成功后书架筛选回到「全部」。不做多分组归属、分组封面/显隐与分组独立排序。
- 插图以独立段落嵌入原文，唯一文本表示是插图链接 `![插图](vrimg://{bookId}/{fileName} {w}x{h})`（尺寸导入期解码后写入链接，排版不二次探测）；分页模式整图适配单页不跨页拆条带，滚动模式自然高度；插图块不可拆、不参与选词与原文气泡，双语两侧共用同一张图。
- 翻译 prompt 跳过插图段内容（`buildUserPrompt` 保留编号但剔除链接，编号出现空洞），译文缺失标记由 `parseBilingualParagraphs` 现有兜底接住，解析器零改动；纯插图/空文本章节在 `TranslationCoordinator` 直接 start→complete 落 DONE，不调 API。
- 删除书籍时 `BookImageStore.deleteBookFiles` 同步清理 `files/books/{bookId}` 与 `files/covers/` 下 `{bookId}_` 前缀文件（内嵌 `{id}_embedded.jpg`、用户 `{id}_{哈希}.jpg` 及残留 `.tmp`）；书架封面 `coverPath` 为空回退程序化渐变占位，封面解码统一走 `BookImageStore.loadCover(path, targetWidth)`（内存 LRU + 按目标宽降采样），`BookCover` 不再直接 `decodeFile`。
- 封面来源与命名：EPUB 内嵌封面落 `{id}_embedded.jpg` 且导入后不改写，充当「恢复原封面」的备份；用户上传封面（书架长按菜单，SAF `image/*`，零权限）经最长边 1600 降采样 + EXIF 旋正后落 `{id}_{内容哈希}.jpg`。**文件名带哈希是刻意的**：书架 `BookCover` 的 `produceState` 以 path 为 key，同名覆盖不会重新解码；也因此 `deleteBookFiles` 必须按全名前缀（而非 `nameWithoutExtension` 相等）匹配。「恢复原封面 / 移除封面」的唯一判据是 `BookImageStore.canRestoreEmbeddedCover`（当前是用户封面且备份存在），UI 与 ViewModel 共用；封面位图统一经 `BookImageStore.loadCover` 解码（LRU + 按目标宽降采样，统计页缩略图同样复用）。
- 词典查询走 `DictDatabase.lookup`（IO 线程，`ReaderViewModel.lookupDictWord` 入口）；词条小写存储 + 查询小写归一，`WHERE word = ?` 命中 BINARY 主键。资产 `assets/dict/ecdict.dict` 是 gzip 预压缩 SQLite（AGP 会解压 `.gz`，故用 `.dict` + `noCompress`），首次查词解压到 `databases/ecdict.db`（按 gz 头携带的期望尺寸判断是否需要更新）。

## 复用与内聚

- 共享概念只能有一个定义：颜色用 `ReaderPalette`，**全局主题强调色用 `MaterialTheme.colorScheme.primary`**（禁止按 `AppAccent` 手工重算——深色档会拿到浅色 token；也禁止把 accent 当参数层层穿透），**主题深浅用 `LocalIsDarkTheme`**（不是 `isSystemInDarkTheme()`，themeMode 可能强制），几何用 `ReaderPageGeometry`，排版常量用 `ReaderMetrics`，**页面版面几何用 `PageLayoutPlanner`**，中文两端对齐用 `CjkJustifier`，章节状态颜色/提示用 `chapterStatusColor`/`chapterStatusHint`（必须传「自己所在那层表面」的深浅：阅读器正文与目录抽屉等阅读页内表面按阅读背景深浅（`ReaderBgPresets.isDark` + nightMode 折算），仍挂在 Material 主题上的表面才用 `LocalIsDarkTheme`），圆角与排版刻度用 `MaterialTheme.shapes`/`AppTypography`（**书架 3 列密排卡片的局部字号刻度是刻意的例外，用 `ShelfTypography`**），内容样式用 `PageStyle`，内容结构用 `ReadingContent`，位置用 `ReadingPosition`（offset 归一化走 `ReadingPosition.clampOffset`），书架进度用 `BookShelfItem.progressOf`，**书架版面度量用 `ShelfMetrics`**（列数/列宽/已读章节数/百分比/进度条填充五个纯函数都在这里，不要在 Composable 里另算），书架分组筛选用 `ShelfGroupFilter.matches`、分组 CRUD/顺序用 `BookGroupRepository`，翻译前置判定用 `TranslationPreflight`，翻译状态机用 `TranslationCoordinator`，翻译网络服务用 `TranslationService`，选词状态与分词用 `TextSelectionState`/`findWordBoundary`，选词弹窗定位用 `SelectionPopupPositionProvider`，书内搜索匹配用 `BookTextSearcher`（命中模型/会话用 `BookSearchHit`/`BookSearchController`，禁止在渲染层另算命中区间），词典访问用 `DictDatabase`，插图链接语法用 `IllustrationLink`，插图/封面文件用 `BookImageStore`（封面解码走 `loadCover`），阅读背景档位用 `ReaderBgPresets.all`/`isDark`，前台服务样板用 `log/ForegroundServiceSupport`，设备信息用 `LogUtils.deviceInfoText`，日志用 `AppLog`（内存）/`LogUtils`（文件）/`CrashHandler`（崩溃），App 外壳的设计底座——布局 token/弹层 `AppDesign.kt`（`AppLayout`/`AppSectionCaption`/`AppBottomSheet`）、锚定上下文菜单 `AppContextMenu` 与统一菜单行 `AppContextMenuRow`/下拉菜单 `AppDropdownMenu`、一级大标题 `AppPageTitle`、二级紧凑头 `DetailPageHeader`、内容卡 `SoftCard`、胶囊开关 `AppSwitch`、分段控件 `AppSegmentedControl`、玻璃圆钮 `GlassCircleButton`、图标圆底 `IconCircle`、步进器 `StepperValueInput`（系统栏明暗用 `applySystemBarAppearance` + `SystemBarOverride`），阅读器 chrome 固定配色 `ReaderChromeColors` 与弹窗皮肤 `ReaderSheetTheme`（阅读器强调色 `ReaderPalette.accent`、跟主题的交互强调色 `themeAccent`，底栏控件过 `readerControlAccent` 提亮），统计页聚合 `readingStatsOf`（本周=周一至今天，7 天图为自然周，30 天为近 30 天滚动窗口），阅读时长计时/口径用 `ReadingTimeTracker`（空闲阈值与心跳周期是其伴生常量，不要另建判定），时长展示格式用 `formatReadingDuration`/`formatStatsStartDate`。翻译参数层级约定：思考模式/解释时思考/提前翻译下一章是**一级**行为开关（App 在「翻译与 AI」分区、阅读器弹窗在顶层「翻译行为」），`LlmTranslationParams` 只承载二级的数值类高级参数。
- 错误路径（`catch` / `Result.exceptionOrNull()`）除了写 UI 状态外，应调用 `AppLog.put(msg, throwable)` 落日志，便于用户在「设置 → 调试 → 日志」中定位 bug；不要散落 `android.util.Log` 或 `printStackTrace`。复杂块 `runCatching { ... }.getOrNull()` 同样视为错误路径，单表达式可空探测除外。
- 修改跨组件概念前先搜索其单一数据源；不要在组件内复制常量或重新解析章节文本。
- 共享 Composable 优先复用 `ReadingChapterTitle`、`ReadingParagraphItem`、`BilingualParagraph`；新增视觉差异应通过参数表达，而不是复制组件。

## 代码约定

- 注释和 UI 字符串以中文为主，新增代码保持一致。
- 文案和术语必须与 `CONTEXT.md` 一致；新增概念先更新术语表。
- `ReadingSettings` 只存用户可在面板改的项，使用 `FLIP_*` 字符串常量（标题模式/底部对齐是 `PageStyle` 的排版引擎参数，生产恒左对齐标题+底部对齐，不持久化）；`LlmSettings`（同文件）默认 API base 为 DeepSeek、模型 `deepseek-v4-flash`，API key 与配置档案存于 `llm_profiles` 表，思考模式文案使用通用模型措辞。`nightMode` 不属于 `ReadingSettings`，而是独立存于 `SettingsRepository`（DataStore key）并映射到 `ReaderUiState.nightMode`。
- 单元测试断言结构化结果，不 pin 跨版本易变的像素值；解析器测试必须覆盖原文范围、空行/逐行输入、标记对齐和无效标记。
- Git 提交：直接在当前分支提交，不要主动新建分支；只有用户明确要求时才先建分支。
- `reference_code/legado-E/` 只作对照，禁止改动。
