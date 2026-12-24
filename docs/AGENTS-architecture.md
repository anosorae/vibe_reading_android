# AGENTS-architecture.md — 架构、分层与跨模块协作

> 根硬约束与文档索引见 `AGENTS.md`；领域规则见 `docs/AGENTS-domain.md`；阅读器细节见 `docs/AGENTS-reader.md`；单一数据源索引见 `docs/AGENTS-reuse.md`。

## 分层与依赖

- 无 DI 框架：`VibeReadingApp` 暴露数据库，仓库在 `AppNavigation.kt` 手工构造，经 `viewModel(factory = ...)` 注入。新增依赖沿用此模式。
- ViewModel 使用单个 `MutableStateFlow<UiState>` 作为可变状态源，并通过 `_uiState.update { ... }` 更新；Composable 直接收集只读 `StateFlow`。
- 数据流为 `Repository → ViewModel → Composable`。UI 不直接访问 Room/DAO。
- `SettingsRepository` 是偏好组合根，按域拆为 `reading`/`theme`/`bookshelf`/`companion`/`textRules` 五个 facet，各自一个 Store 类。
- 进程级控制器 / 接缝：
  - `TranslationCoordinator` 经 `TranslationCoordinatorProvider` 以进程级单例提供；`ReaderViewModel`、书架破坏性操作与 Web 伴读服务共用同一实例。
  - `LlmEditController`：LLM 配置编辑、模型拉取与连通测试控制器（完整草稿/远程模型/测试结果独立状态流，`LlmEditHost` 是接缝）；设置页 `SettingsViewModel` 与阅读器 `ReaderViewModel` 共用同一实例逻辑，避免保存与校验分叉。
  - `BookSearchController`：书内全文搜索会话控制器（独立状态流，`BookSearchHost` 是接缝；纯匹配在 `domain/parser/BookTextSearcher.kt`，结果页 `components/BookSearchSheet.kt`、搜索条 `ReaderSearchBar`）。

## 日志架构

- 三层日志：`AppLog`（内存环形缓冲，最新在前上限 100）、`LogUtils` + `AsyncFileHandler`（`java.util.logging` 异步写 `<externalCacheDir>/logs/`）、`CrashHandler`（全局未捕获异常落盘 `<externalCacheDir>/crash/`，内含 `CrashMark` 标志位）。
- 辅助组件：`CrashLogFiles`（崩溃文件列表/读取/删除）、`LogContext`（进程级 Context + 单线程后台执行器）、`ForegroundServiceSupport`（翻译/伴读两个前台服务共用的「提升为前台 / 注册低打扰通知渠道 / 启动服务」样板）、`LogUtils.deviceInfoText`（设备信息）。
- 初始化顺序：`VibeReadingApp.onCreate` 中先装 `CrashHandler`，再 `AppLog.init`/`LogUtils.init`/`logDeviceInfo`，并注册翻译/伴读两个通知渠道。
- 错误路径：所有 `catch` / `Result.exceptionOrNull()` 路径除写 UI 状态外，应调用 `AppLog.put(msg, throwable)` 落日志；不要散落 `android.util.Log` 或 `printStackTrace`。崩溃由 `CrashHandler` 全局捕获落盘，下次启动经 `CrashMark` 弹窗提示查看。
- 用户经「设置 → 调试 → 日志」进入 `LogViewerScreen`（运行日志/崩溃日志双 Tab，清除与复制），日志查看器不参与阅读排版。
- 内存日志、文件日志、崩溃日志的单一定义见 `docs/AGENTS-reuse.md`。

## 数据层与 Room 基线

- Room schema 通过 KSP 输出到 `app/schemas`；当前数据库版本为 22（基线 schema 为 17，**不再兼容旧版本 App**：v2→v17 迁移链与历史 schema JSON 已删除；v17→v18 `MIGRATION_17_18` 重建 `llm_profiles` 表并转换旧思考开关；v18→v19 `MIGRATION_18_19` 新增 `llm_credentials` 并从已有非空 Key 回填（活跃档案优先、Base 去尾斜杠、空 provider/Base/Key 跳过）；v19→v20 `MIGRATION_19_20` 新增 `llm_provider_models` 模型缓存表；v20→v21 `MIGRATION_20_21` 为 `llm_profiles` 增加 `reasoningEffortCustom` / `explainReasoningEffortCustom`；v21→v22 `MIGRATION_21_22` 重建 `reading_time_daily` 去掉级联外键并保留历史行，后续变更从 v22 起写 `MIGRATION_22_23`…）。
- 七个实体：`BookEntity`/`ChapterEntity`/`LlmProfileEntity`/`ReadingTimeEntity`/`BookGroupEntity`/`LlmCredentialEntity`/`LlmProviderModelEntity`；实体模型使用 `lastReadOffset`；DAO 定义在 `data/local/AppDatabase.kt`（含 `LlmCredentialDao`/`LlmModelDao`）。
- `chapters.translationRunId` 提供翻译任务的数据库级 stale 防护；`ChapterDao.*TranslationRun` 按 runId 匹配写入。
- 书架「已译章节数」只能从 `chapters` 表 DONE 状态实时派生（`BookDao.getBooksWithProgress()` 子查询），`books.translatedChapters` 缓存列已移除，禁止恢复。
- Repository：`BookRepository`/`ChapterRepository`/`LlmProfileRepository`/`ReadingTimeRepository`/`BookGroupRepository`；`SettingsRepository` 是偏好组合根（见上）。
- 外部数据源：`data/remote/`（`TranslationService` 接口 + `LlmApiService` SSE 实现；`RuleTextSource`/`HttpRuleTextSource` 下载网络替换净化规则）；`data/dict/`（`DictDatabase` 内嵌词典只读访问）；`data/image/`（`BookImageStore`，见 `docs/AGENTS-domain.md`）。
- `reading_time_daily` 增量写必须走「INSERT OR IGNORE 建行 + UPDATE 累加」两步事务，**不要改成 `ON CONFLICT ... DO UPDATE` 一句 upsert**（Robolectric 内置 SQLite 版本过旧不支持该语法，单测会挂）；写失败只落 `AppLog` 不抛出。该表不设到 `books` 的外键：删书保留历史时长，已删除书行继续参与按天/累计统计，`bookTotals` 仅由现存书卡片按键读取。

## 阅读位置与进度写入

- 阅读位置统一使用 `ReadingPosition(chapterId, offset)`；`Book.lastReadChapterId` 和 `Book.lastReadOffset` 是持久化恢复数据；页码只能是当前 `BookWindow`/`ChapterPaginator` 的派生状态。
- 初始恢复必须是一次性、原子、无副作用的：先读取 Book 位置快照，再等待章节列表；不要通过会写库的普通导航函数恢复默认位置。后续章节 Flow 只刷新当前章节。
- 位置变化统一经过 ViewModel 的进度入口；分页从 `window.offsetOfPage()` 取 offset，滚动从可见 `ScrollItem` 取 offset。写入必须串行，退出前调用 `flushProgress()`（页面 `ON_STOP`、销毁和返回导航前）。
- `ReadingPosition.offset` 是非负 UTF-16 code-unit 偏移，使用半开区间语义；offset 超过章节长度时按当前章节内容长度规范化（`ReadingPosition.clampOffset`）。
- 运行时页码变化不是数据迁移事件。不要把 page index 写回 `BookEntity`、DAO 或 Room；Room 进度 SQL 只更新章节 ID、原文 offset 和时间。
- 分页 / 滚动的运行时状态不参与跨进程恢复：详见 `docs/AGENTS-reader.md`「进程重建与恢复」。

## 翻译链路

- 翻译走 `TranslationService`（继承 `LlmModelsService`；`LlmApiService` 实现，方法：`translateStream`/`testConnection`/`fetchModels`）的 `translateStream(settings, chapterTitle, chapterContent, sourceLanguage)`，返回 `Flow<TranslationEvent>`：`Started`/`Thinking`/`Chunk`/`Progress`/`Done`/`Error`。`Thinking` 只接收 reasoning 字段（`reasoning_content`/`reasoning`/`thinking`/`reasoning_text`/`reasoning_details`），`Chunk` 只接收正式 content，`Done` 只持久化完整正式译文；`sourceLanguage`（书原文语言，ADR-003）决定 prompt 方向。
- LLM 配置存于 `llm_profiles` 表（多档案，`LlmProfileRepository` 管理，`isActive` 标记当前生效档案）；`LlmSettings` 是翻译/连接测试使用的运行时子集。档案字段含 `providerId`、`apiBase`、`model`、`contextWindow`、`chapterMaxChars`、`maxOutputTokens`、`reasoningEffort`、`explainReasoningEffort`、`autoTranslateNext`、采样参数；默认服务商为 DeepSeek（`https://api.deepseek.com`）、默认模型 `deepseek-v4-flash`。服务商预设/模型目录唯一来源为 `domain/model/LlmProviderCatalog.kt` + `LlmProviderData.kt`（OpenCode Go、国产订阅套餐、国内厂商、海外聚合、自定义；切换服务商回填端点与默认模型，并按 `providerId + 归一化 apiBase` 回填已记忆的 Key，未记忆则留空）。
- API Key 按 `providerId + 归一化 apiBase` 记忆于 `llm_credentials`（复合主键；Base 归一化为 trim 后去尾 `/`）：同一服务商只需填写一次，切换模型/新建同服务商配置/切回相同端点自动回填；不同服务商或不同 Base 不复用。`LlmProfileRepository.savedApiKey/rememberApiKey` 是唯一读写入口；活跃档案 Key 为空时 `activeLlmSettings` 回退同组合记忆，`ensureDefaultProfile` 创建默认档案时也带出记忆 Key。`LlmEditController` 以「串行写入队列 + 无长期负缓存」维护一致性：仅手动输入 Key 防抖写入；切换服务商/取消编辑只补写本次实际改过的 Key 或原始配置 Key；改 API Base 不自动把旧 Key 绑到新主机（仅显式保存时写入），Base 改变且 Key 为空时按新 Base 查询回填；异步回填校验 `sessionId + providerId + apiBase + 初始 Key 未被用户改动`，保存/测试在 profile 落库成功后持久化凭据。
- `LlmApiService` 按预设协议分流：OpenAI 兼容 Chat Completions（多数服务商）与 Anthropic 原生 Messages API（`x-api-key` + `anthropic-version`）；请求体最大输出字段由预设 `maxTokensField` 决定（OpenAI 用 `max_completion_tokens`），推理强度字段由 `domain/llm/LlmReasoningParams.kt` 统一映射（OpenAI `reasoning_effort` / OpenRouter `reasoning` / DeepSeek·GLM·Kimi·火山 `thinking`+`reasoning_effort` / Qwen `enable_thinking` / Anthropic `thinking`+`output_config.effort`）；未知模型的手动原值（`reasoningEffortCustom` / `explainReasoningEffortCustom`）按同方言下发（`none/off/disabled/关闭`、`on/enabled/开启`、`default/默认` 等别名先映射为标准语义，`默认` 不发送；非标准原值原样下发），空则不发送，模型元数据标记不支持的 temperature/top_p 省略；OpenCode Go 附带 `User-Agent` 与按 Key 稳定的 `x-opencode-session`。发请求前经 `domain/llm/LlmTokenBudget.kt` 估算输入 token：超出 `contextWindow` 直接失败并落日志，不截断章节，可用时输出 Token 裁剪到剩余预算。
- 模型列表拉取：`LlmModelsParser.kt` 解析 OpenAI/Anthropic/Google 原生与 OpenCode 富元数据（上下文/输出/推理档位/采样支持），并与内置目录合并（远程优先、目录兜底）；`LlmEditController` 在填写 API Key 后防抖自动拉取并支持手动刷新，失败只写 `modelsError` 不阻塞手填模型。拉取结果按 `providerId + 归一化 apiBase` 持久化到 `llm_provider_models`（`LlmModelDao.replaceModels` 整体替换、`sortIndex` 保序）；`cachedModels/availableModels` 优先缓存、无缓存回退目录。
- 一个服务商全部模型直接可用：`LlmProfileRepository.switchActiveModel(info)` 只切换活跃档案的 `model` 并按元数据回填 `contextWindow`、夹取 `maxOutputTokens`、校准推理档位（服务商/Key/API Base/采样等其余字段原样保留）；`LlmEditController.activeModels` 暴露当前服务商全部模型并在拉取成功后同步缓存；设置页与阅读器通过 `LlmActiveModelRow`/`LlmActiveModelPickerPanel` 直接切换，不需要新建配置或进入编辑保存。`LlmEditController.reloadActiveModels` 对同一 provider/base 保留正在进行的拉取，不重置已拉到的模型；`selectActiveModel` 更新运行时并同步草稿（非编辑态）。
- LLM 配置 UI（`ui/components/LlmPanels.kt` + 设置页/阅读器共用）：iOS 分组卡片 + 行内输入行（`LlmGroupSection`/`LlmGroupCard`/`LlmFieldRow`/`LlmRowDivider`）；服务商与模型选择为独立选择页内容（`LlmProviderPickerPanel`/`LlmModelPickerPanel`/`LlmActiveModelPickerPanel`，支持搜索/自定义模型 ID/获取模型），由宿主切换标题栏与返回/保存（设置页固定 `DetailPageHeader` + 顶栏动作，阅读器弹层固定标题/编辑栏并用 `LocalLlmCardStyle` 切暖纸哑光卡片）；推理强度用展开式单选行 `LlmChoiceRow`（行尾对勾，不用淡色选中底），元数据缺开关/档位时由 `LlmProviderCatalog.reasoningChoices` 按模型名族推断补全（如 Qwen 补「关闭」与常用档位）；元数据无法确定时 `LlmManualReasoningField` 同样以行内单选展示模型族推断档位或通用档位（含「关闭」），并保留「自定义…」原值输入与中文/别名提示；新建服务商页（`LlmEditState.isNewProfile || startedAsNew`）隐藏「翻译行为」与「高级参数」卡片，测试连接落库后仍保持隐藏；例外：模型推理元数据无法确定（`LlmProviderCatalog.isReasoningUnknown`）时，新建页显示「翻译行为」组内的「翻译推理强度」/「解释推理强度」手动推理行（按模型名族推断/通用档位单选 + 自定义原值，仍隐藏提前翻译与高级参数）；内置服务商固定展示/保存为服务商预设名（`LlmProviderCatalog.profileDisplayName`）；`CUSTOM` 类服务商的「服务商名称」输入行直接编辑自定义服务商名（行尾「更换」仍打开服务商选择页），不再有单独的「配置名称」行；设置页概览的「翻译推理强度」/「解释推理强度」行直接用 `LlmChoiceRow` 展开选择活跃档位（不跳转 LLM 配置页；可选档位由元数据决定，强制思考模型不含「关闭」），模型固定/不支持时显示只读说明，元数据无法确定时改用 `LlmManualReasoningField` 展示模型族推断/通用档位单选（含「关闭」）并保留「自定义…」原值输入（编辑页/阅读器弹层同口径）；`ReaderSheetTheme` 同时提供 `LocalIsDarkTheme = isDark`，保证阅读器弹层内开关等共享组件与暖纸皮肤一致。
- 阅读器翻译参数落库：`ReaderViewModel.updateActiveProfile` 用互斥锁串行读取最新 profile，仅写本次变化的参数列（不复制旧快照的 apiKey/providerId/model），避免切换活跃配置后旧 Key 覆盖新配置。
- 翻译方向随原文语言：`SYSTEM_PROMPT`/`buildUserPrompt` 按 `sourceLanguage` 生成（中文→英文 / 英文→中文），`[N]` 契约与 `parseBilingualParagraphs` 不变；英文原版书两种显示模式都翻译当前章，开启「提前翻译下一章」档案开关后可在当前章任务仍运行时并行预译下一章，中文书保持仅 en 模式翻译。译文未就绪时 en 模式按单语排版（无气泡），zh 模式回退原文。
- SSE 必须持续拼接所有 `content` chunk 直到 `[DONE]`；`finish_reason="length"`、网络异常、解析异常、取消都不能保存为成功译文；流式状态栏正文不得设置固定 `maxLines` 或省略号。
- 章节翻译任务集中在 `TranslationCoordinator`（注入 `TranslationService`；经 `TranslationCoordinatorProvider` 进程级单例提供）：以 `TranslationTaskKey(bookId, chapterId)` 保存活动任务和实时状态，同章 `start` 互斥且幂等，不同章节可并行；阅读焦点只选择展示的 key，不拥有任务生命周期。Room 保存章节耐久终态；开始翻译时写入该章 `translationRunId`，完成/失败/取消必须带同一 runId 才落库（`ChapterDao.*TranslationRun`），旧代际不能污染该章新任务。
- 翻译终态写库必须走 `ChapterRepository.startTranslation/completeTranslation/failTranslation/cancelTranslation`（内部按章节匹配 `translationRunId`）。`cancel(key)` 与 `retry(bookId, chapterId, ...)` 必须定向作用于指定章节，不得影响其他并行任务；切换阅读章节或退出阅读器不得取消合法后台任务。删除书籍、修正书籍原文语言等会删除或重置整书章节数据的破坏性操作，必须先 `cancelBook(bookId)` 并等待该书任务释放，再修改 Room/图片文件。
- 翻译前置判定是纯函数 `TranslationPreflight`（API Key / 章节长度 / 纯插图章节，单点可测）。纯插图 / 空文本章节在 `TranslationCoordinator` 直接 start→complete 落 DONE，不调 API；翻译 prompt 跳过插图段内容（`buildUserPrompt` 保留编号但剔除链接，编号出现空洞），译文缺失标记由 `parseBilingualParagraphs` 现有兜底接住，解析器零改动。
- 翻译前台保活按活动网络任务集合管理，不绑定“当前阅读章”：首个活动任务开始且伴读服务未运行时启动 `TranslationForegroundService`，任务增减期间保持，最后一个任务结束后停止；伴读服务启停时重新协调所有权，避免并行任务中任一任务结束就过早释放 WakeLock/WifiLock。`TranslationForegroundService` 由活动任务集合统一持有，本身不运行翻译逻辑，提供前台通知 + partial wake lock + WiFi lock。

## Web 伴读服务（ADR-005）

- 局域网网页阅读手机书库：`CompanionServer.kt`（NanoHTTPD 内嵌服务器：路由分发、Token 校验、静态页与封面/插图二进制响应、multipart 导入临时文件管理，suspend 业务经 `runBlocking` 桥接）、`CompanionApi.kt`（伴读业务：书架/章节/正文只读 + 进度回写 + `languageMode` 切换 + 翻译「开始/重试」触发 + 网页导入逐本编排，不提供删书与配置管理）、`CompanionJson.kt`（伴读 JSON DTO）、`CompanionPowerPolicy.kt`（锁与活跃任务策略）、`WebCompanionService.kt`（伴读前台服务）、`app/src/main/assets/web/index.html`（无构建原生 JS 单页前端：书架/阅读/目录抽屉 + 网页导入面板与拖放，点击段落展开另一侧文本，进度定位与防抖回写，翻译状态自适应轮询）。
- 所有 HTTP 接口必须带 Token（`?token=`/`X-Companion-Token`/Cookie 三通道任一）；伴读端读书籍与共享进度、可翻译「开始/重试」、可导入 TXT/EPUB（`POST /api/import`，与 App 共用 `domain/importer/BookImportUseCase.kt`，流式读入、无单本容量上限、单批最多 20 本），不提供删书、LLM 配置管理与 Web 端取消/流式译文；导入期间由 `CompanionPowerPolicy.onImportActivity` 保持保活锁。
- App/Web 共用进程级多任务协调器，同章开始幂等、异章可并行，Web 仍通过 Room 轮询耐久状态；进度以「视口顶部段落 startOffset」回写，服务端 `ReadingPosition.clampOffset` 按章节内容长度规范化（半开区间）；段落 JSON 由 `ReadingContent.fromChapter()` 派生，offset 计算不由伴读前端承担。
- 保活与前台服务：伴读服务活跃时翻译跳过自身的 `TranslationForegroundService`（保活由伴读 WifiLock/WakeLock 覆盖），未开启时走原路径；`WebCompanionService` 端口 9700，通知栏展示含 Token 地址 + WakeLock/WifiLock，通知带「停止服务」动作；覆盖 `onTimeout` 处理 Android 15 `dataSync` 前台服务的每日时长上限，到点停服务并发一条可划掉的说明通知。
- 开关持久化于 DataStore `web_companion_enabled`，但**不随 App 启动自动拉起**：每次启动 App 开关都归为关闭（`AppNavigation` 仅在服务未运行时清标志），由用户在设置页手动开启；开启时（Android 13+）先申请 `POST_NOTIFICATIONS` 再启服务，未授权则提示「服务照跑但通知栏不显示地址」。
- Token 持久化于 DataStore `web_companion_token`（`CompanionPrefsStore.ensureToken/regenerateToken`）：首次开启生成后跨服务/进程重启保持不变；`WebCompanionService.start()` 经 `ensureToken()` 取得 Token 并通过 Intent 传入服务；设置页「重新生成 Token」手动轮换，运行中的服务经 token Flow 热更新 `CompanionServer.updateToken()` 并刷新通知，不重启服务器，旧地址与浏览器 Cookie 立即失效。
- 通知 contentIntent 必须带 `NEW_TASK | CLEAR_TOP | SINGLE_TOP`：只带 `NEW_TASK` 时 App 已在前台（下拉通知栏时仍是前台任务）会被压入一个重复的 `MainActivity` 实例，返回键只关掉重复层，表现为「有返回动画但仍停在当前页」。
