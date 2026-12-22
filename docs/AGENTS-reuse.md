# AGENTS-reuse.md — 复用与单一数据源

> 根硬约束与文档索引见 `AGENTS.md`。共享概念只能有一个定义；修改跨组件概念前先搜索其单一数据源，不要在组件内复制常量或重新解析章节文本。

## 视觉、主题、排版与几何

- 颜色用 `ReaderPalette`；全局主题强调色用 `MaterialTheme.colorScheme.primary`（禁止按 `AppAccent` 手工重算——深色档会拿到浅色 token；也禁止把 accent 当参数层层穿透）；主题深浅用 `LocalIsDarkTheme`（不是 `isSystemInDarkTheme()`）。
- 几何用 `ReaderPageGeometry`；排版常量用 `ReaderMetrics`；**页面版面几何用 `PageLayoutPlanner`**；中文两端对齐用 `CjkJustifier`。
- 圆角与排版刻度用 `MaterialTheme.shapes`/`AppTypography`（书架 3 列密排卡片的局部字号刻度是刻意的例外，用 `ShelfTypography`）；书架版面度量用 `ShelfMetrics`（列数/列宽/已读章节数/百分比/进度文案等纯函数都在这里，不要在 Composable 里另算）；书架进度用 `BookShelfItem.progressOf`。
- 阅读背景档位用 `ReaderBgPresets.all`/`isDark`；阅读器 chrome 固定配色 `ReaderChromeColors` 与弹窗皮肤 `ReaderSheetTheme`（阅读器强调色 `ReaderPalette.accent`、跟主题的交互强调色 `themeAccent`，底栏控件过 `readerControlAccent` 提亮）；章节状态颜色/提示用 `chapterStatusColor`/`chapterStatusHint`（必须传「自己所在那层表面」的深浅：阅读器正文与目录抽屉等阅读页内表面按阅读背景深浅（`ReaderBgPresets.isDark` + nightMode 折算），仍挂在 Material 主题上的表面才用 `LocalIsDarkTheme`）。
- 系统栏明暗用 `applySystemBarAppearance` + `SystemBarOverride`。

## 内容、阅读器与选词

- 内容样式用 `PageStyle`；标题/卷名呈现样式用 `PageStyle.resolvedSectionStyle()`/`resolvedTitleStyle()`（`ReadingChapterTitle`、`ChapterPaginator` 标题块测量与卷页位图共用，标题块不做两端对齐）；内容结构用 `ReadingContent`；位置用 `ReadingPosition`（offset 归一化走 `ReadingPosition.clampOffset`）。
- 目录扁平条目与滚动条映射用 `buildCatalogEntries` / `catalogEntryLabel` / `computeScrollbarMetrics` / `scrollIndexForFraction`（`CatalogBottomSheet.kt` + `CatalogScrollbar.kt`，纯函数有 `CatalogScrollbarTest`）；气泡章号复用底栏 `chapterLabel`，不要另算全局章号。
- 翻译前置判定用 `TranslationPreflight`；翻译状态机用 `TranslationCoordinator`；翻译网络服务用 `TranslationService`。
- 选词状态与分词用 `TextSelectionState`/`findWordBoundary`；选词弹窗定位用 `SelectionPopupPositionProvider`；书内搜索匹配用 `BookTextSearcher`（命中模型/会话用 `BookSearchHit`/`BookSearchController`，禁止在渲染层另算命中区间）。
- 插图链接语法用 `IllustrationLink`；插图/封面文件用 `BookImageStore`（封面解码走 `loadCover`）；词典访问用 `DictDatabase`。
- 前台服务样板用 `log/ForegroundServiceSupport`；设备信息用 `LogUtils.deviceInfoText`；日志用 `AppLog`（内存）/`LogUtils`（文件）/`CrashHandler`（崩溃）。

## 书架、统计与 App 外壳

- 书架分组筛选用 `ShelfGroupFilter.matches`、分组 CRUD/顺序用 `BookGroupRepository`。
- 统计页聚合用 `readingStatsOf`（本周=周一至今天，7 天图为自然周，30 天为近 30 天滚动窗口）；阅读时长计时/口径用 `ReadingTimeTracker`（空闲阈值与心跳周期是其伴生常量，不要另建判定）；时长展示格式用 `formatReadingDuration`/`formatStatsStartDate`。
- App 外壳的设计底座：布局 token/弹层 `AppDesign.kt`（`AppLayout`/`AppSectionCaption`/`AppBottomSheet`）、锚定上下文菜单 `AppContextMenu` 与统一菜单行 `AppContextMenuRow`/下拉菜单 `AppDropdownMenu`、一级大标题 `AppPageTitle`、二级紧凑头 `DetailPageHeader`、内容卡 `SoftCard`、胶囊开关 `AppSwitch`、分段控件 `AppSegmentedControl`、玻璃圆钮 `GlassCircleButton`、图标圆底 `IconCircle`、步进器 `StepperValueInput`、确认弹窗 `AppAlertDialog`。
- 共享 Composable 优先复用 `ReadingChapterTitle`、`ReadingParagraphItem`、`BilingualParagraph`；新增视觉差异应通过参数表达，而不是复制组件。完整 UI 规范见 `app/src/main/java/com/vibereading/app/ui/AGENTS.md`。

## 翻译参数层级

- 翻译参数层级约定：推理强度（翻译/解释）、提前翻译下一章是**一级**行为项（App 概览显示当前档位/开关，阅读器弹窗顶层提供快捷档位与开关），`LlmTranslationParams`/`LlmContextOutputParams`/`LlmAdvancedParams` 只承载二级的数值类参数（上下文窗口、最大输出 Token、单章字符上限、采样温度、Top P）；完整档案编辑统一用 `LlmProfileEditor` + `LlmEditorActions` + 独立选择页 `LlmProviderPickerPanel`/`LlmModelPickerPanel`/`LlmActiveModelPickerPanel`（设置页与阅读器共用；阅读器用 `LocalLlmCardStyle` 提供暖纸哑光卡片、固定标题/编辑栏；新建服务商页不渲染翻译行为与高级参数（模型推理元数据无法确定时例外：仅显示「翻译推理强度」/「解释推理强度」手动输入行）；内置服务商用 `LlmProviderCatalog.profileDisplayName` 取服务商名；模型族推理推断与手动档位在 `LlmProviderCatalog` 收口；自定义服务商用「服务商名称」行直接改名、行尾「更换」切服务商）。设置页「翻译与 AI」概览的「翻译推理强度」/「解释推理强度」行、编辑页与阅读器弹层在元数据可确定时共用 `LlmChoiceRow` 展开选择当前模型支持的档位（不跳转 LLM 配置页；强制思考模型不显示「关闭」），模型固定/不支持时用 `LlmValueRow` 只读说明；元数据无法确定（未知模型/`reasoningSupported=null`）时统一用 `LlmManualReasoningField` 展示模型族推断档位或通用档位单选（含「关闭」/「开启」与标准档位）并保留「自定义…」原值输入（空 = 默认，存 `reasoningEffortCustom`/`explainReasoningEffortCustom`）；可选档位由 `LlmProviderCatalog.reasoningChoices`/`manualReasoningChoicesFor` 统一给出（元数据缺字段时按模型名族推断，如 `qwen3.6`、`qwen4`），UI 不自行推断。档位标签保留 `Minimal/Low/Medium/High/XHigh/Max` 英文原词。
- LLM 预设与请求口径：服务商/模型元数据唯一来源 `LlmProviderCatalog`（数据 `LlmProviderData`）；编辑草稿与切换规则 `LlmProfileDraft`；推理字段映射 `LlmReasoningParams`；上下文预算/裁剪 `LlmTokenBudget`；拉取模型解析 `LlmModelsParser`；API Key 记忆唯一入口 `LlmProfileRepository.savedApiKey/rememberApiKey` + `llm_credentials`（`normalizedCredentialBase` 归一化 Base）；服务商全部模型缓存唯一入口 `LlmProfileRepository.cachedModels/saveCachedModels/availableModels` + `llm_provider_models`（`LlmModelDao`），直接切换活跃模型走 `LlmProfileRepository.switchActiveModel`；不要把服务商端点、模型上限、推理方言、Key 记忆或模型切换规则复制到 UI/服务中。编辑会话、拉模型状态、当前服务商模型快捷列表与凭据串行写入统一由 `LlmEditController` 持有。
