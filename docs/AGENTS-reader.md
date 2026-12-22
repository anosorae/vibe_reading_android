# AGENTS-reader.md — 阅读内容、排版与翻页

> 根硬约束与文档索引见 `AGENTS.md`；领域术语见 `CONTEXT.md`；分页窗口历史决策见 `docs/ADR-001-window-layout-model.md`；段落跨页续排见 `docs/ADR-004-paragraph-split-fill.md`；选词手柄见 `docs/ADR-007-selection-handles.md`。

## 统一内容模型

- `ReadingContentParser` 是原文段落和 `[N]` 翻译标记的领域级单一数据源；不得在其他位置通过 `split("\n\n")` 另建段落索引。展示文本可以 trim，但 `startOffset/endOffset` 必须仍指向原始章节字符串。
- `ReadingContent.fromChapter()` 生成分页和滚动共同使用的内容项，包含章节标题、卷名、原文段落、译文和原文范围。
- 五种翻页类型只负责移动方式，不负责重新定义内容：
  - `scroll`：统一内容项的 LazyColumn 连续滚动。
  - `pager`：HorizontalPager 平移。
  - `cover`：同一 Pager 页施加覆盖滑入。
  - `no_anim`：同一 Pager 页瞬时切换。
  - `simulation`：同一 Pager 页使用 PageCurl 仿真卷页。
- 标题、正文、段距、双语气泡必须由 `ReadingContentRenderer`、`PageStyle`、`ReaderMetrics` 和 `BilingualParagraph` 共享；不要为滚动或分页新增独立标题字号、段距或段落拆分逻辑。共享 Composable 优先复用 `ReadingChapterTitle`、`ReadingParagraphItem`、`BilingualParagraph`；新增视觉差异应通过参数表达，而不是复制组件。

## 分页窗口与滚动

- 分页模式的 `BookWindow` 是当前章 ±1 的全量排版窗口；打开书籍/切章首帧只同步排版中心章（`recenterSync(includeNeighbors = false)`），±1 章由 `paginateNeighbors` 后台排版后幂等扩展窗口并保持当前视觉页（`hasNeighbors` 避免重复排版）。窗口页索引是运行时扁平索引，不是持久化进度。窗口重建、样式变化、模式切换和译文更新必须按 `chapterId + offset` 恢复。
- 滚动内容 `scrollChunks` 惰性构建：分页模式不解析全书（打开书籍提速），首次进入滚动模式时构建并跨模式缓存，章节内容变化时重置；滚动模式构建期间显示加载指示。
- 分页 `PageUnit`/`TextPage` 必须携带来源段落范围；长中文段按行切分不能丢字符；段落放不下本页剩余空间时按行边界切分填满当前页（ADR-004），续段顶格无首行缩进（测量与渲染同一口径），所有片段仍绑定同一原文范围，双语对每个带译文的片段段尾都显示中文气泡。
- 进程重建与恢复：分页/滚动的 `PagerState`/`LazyListState` **不参与跨进程恢复**（`readerProcessGeneration` 作用域 key）。进程被杀后 savedInstanceState 恢复的扁平页索引来自已销毁的窗口（邻居章节数不同则越界），HorizontalPager 首帧布局遇越界索引会回落第 0 页，覆盖 chapterId+offset 的恢复定位并被翻页上报链落库，表现为「回到章节首页」。页码/滚动索引只是当前窗口的派生状态，位置唯一事实源是 DB；同进程内（旋转重建）恢复行为不变。

## 排版与几何

- 两端对齐（`CjkJustifier`，中英通用）：以 Em 级 `SpanStyle.letterSpacing` 均摊行余量，span 参与测量 → 换行/页高/选词/仿真位图天然一致；含空格行把余量均摊到空格间隙（不再使用平台 inter-word——平台 justify 绘制期加宽词距而 getCursorRect/getBoundingBox 不反映对齐，会导致选词与手柄整体错位），无空格 CJK 行逐字均摊，段末行不拉伸（跨页延续片段 `paragraphContinues` 除外）。span 接管（`annotateDetailed` 返回 `tookOver=true`）后测量与渲染必须用 `textAlign = Start`，未接管才回退平台 justify + `adjustLatinTextStyle`。新增正文渲染点必须给 `SelectableParagraphText` 传 `contentWidthPx`，位图等自测路径必须复用 `CjkJustifier.annotate`，不得另建拉伸算法。分页正文测量 `ChapterPaginator.measureBodyLayout` / 渲染 `SelectableParagraphText` / 仿真位图 `renderPageBitmap` 三处共用同一口径。选词命中测试 `perCharHitTest` 按字符单元格归属并用 `charStretchPx` 把拉伸间隙按视觉中点切分。
- 标题块（卷名 / 章节名）**不做两端对齐**：`PageStyle.resolvedSectionStyle()` / `resolvedTitleStyle()`（只按 `titleMode` 取 Start/Center，不继承 `style.cn/body` 的 Justify）是 `ReadingChapterTitle` 渲染与 `ChapterPaginator.measureHeadingLayout` 标题块测量/仿真卷页位图的唯一样式口径；禁止拿正文的 `measureBodyLayout`/`CjkJustifier` 测标题——折行卷名会被字距 span 拉伸到内容宽，而静止页是自然字距，仿真翻页位图与静止页字距跳变（「卷名标题文字抖动」）。回归测试 `TitleLayoutConsistencyTest`（逐行比对排版器、静止页 Compose 与卷页位图墨迹）。
- 页面版面几何：`PageLayoutPlan`/`PageLayoutPlanner` 是「一页版面几何的唯一实现」：把「每块画在哪、多高、块后段距、气泡矩形」算成纯数据，Compose 的 `PageRenderer` 与卷页位图 `renderPageBitmap` 都消费它；口径是**渲染口径**（`roundToPx`，与 `Modifier.padding` 一致），与排版器的测量口径（浮点 `DP*density`）刻意不同。
- 排版内容区宽高必须按整像素对齐；PageRenderer、卷页位图和滚动 content padding 的系统栏扣除必须与 `ReaderPageGeometry` 一致。
- `PageRenderer` 使用无界高度的自定义 `Layout`，不要改回会以剩余高度截断末子元素的 `Column`。末段不绘制段距，必须和 `ChapterPaginator.buildPage()` 的 `realUsed` 一致。
- 仿真翻页的手势 key 必须包含系统栏尺寸；手势坐标需要按边到边内容公式校准，卷页位图字体使用真实 px 尺寸。
- 原文气泡和 Popup 是视觉叠加层，不参与分页测量、不触发重排；en 模式每个带译文的英文片段段尾都有气泡，弹窗恒显示整段中文侧文本。
- 分页页眉/页脚浮层（`PageInfoOverlays`：页眉章节名，页脚页码/时间/电量）是视觉覆盖层，不参与排版测量；卷页位图不渲染，滚动模式无页眉页脚（用户可见规则见 `CONTEXT.md`）。页脚右侧电量用 `BatteryIcon` 长方形电池图形（系统电池样式：外框 + 正极头 + 按比例填充），不显示百分比文字，避免与页码进度混淆；颜色跟随页脚 `tipColor`。
- 字体解析单一数据源是 `ReaderFonts`：内置开源字体目录（多镜像下载）、系统字体映射、SAF 导入 URI 解析；中英槽位按字形过滤。
- 书籍标题 / 正文 / 双语 / 排版常量的共享定义索引见 `docs/AGENTS-reuse.md`。

## 目录抽屉

- `CatalogBottomSheet` 按 `expandedSections` 把卷与章节展开为扁平 `CatalogEntry` 列表（`buildCatalogEntries`）：卷头占一项、展开卷追加章节行，折叠卷仍累计全书章序号。打开定位当前章与滚动条共用这一索引空间，不要再维护第二套索引计算。
- 列表可滚动时右侧覆盖显示 `CatalogScrollbar`：滑块高度按可见项/总项比例并钳制最小 36dp，常驻可见（拖动时加宽、出现轨道与气泡）；拖动滑块保留抓取偏移，点按轨道让滑块中心跳到手指位置；`computeScrollbarMetrics` / `scrollIndexForFraction` / `fractionForThumbTop` 是纯函数（有单测），映射到 LazyColumn 首项索引后 `scrollToItem`。手势热区只占右侧 24dp，不挡章节行主体点击。
- 气泡文案 `catalogEntryLabel` 用全书章序（`chapterLabel`，与底栏「第N章 / 共M章」同口径）。目录 `ModalBottomSheet` 必须 `rememberModalBottomSheetState(skipPartiallyExpanded = true)`，否则半展开会把列表底部与停在底部的滚动条滑块裁掉；滚动条颜色只用 `ReaderChromeColors`（thumb=mutedText、track=divider、气泡=pillBg/text/divider），不取全局主题 accent。

## 章节状态

- 章节状态只能使用 `Chapter.STATUS_*` 常量：`PENDING=0`、`IN_PROGRESS=1`、`DONE=2`、`FAILED=-1`、`TOO_LONG=3`，禁止魔法数字。
- 章节状态颜色/提示用 `chapterStatusColor`/`chapterStatusHint`；必须传「自己所在那层表面」的深浅（阅读器正文与目录抽屉等阅读页内表面按阅读背景深浅 `ReaderBgPresets.isDark` + nightMode 折算，仍挂在 Material 主题上的表面才用 `LocalIsDarkTheme`）。

## 选词、搜索与瞬时状态

- 长按选词是瞬时 UI 交互（`TextSelectionState`）：翻页、滚动、切章/切模式、开浮层时清除；长按后的下一次点击只清选区（或关词典弹窗）不翻页。选词用 `SelectableParagraphText`（BreakIterator 分词 + 背景 SpanStyle 高亮，背景不参与测量不触发重排），普通点击不消费事件，外层翻页手势靠 `isConsumed` 跳过。选区高亮是视觉叠加，不参与文本测量。
- 选词相关弹窗（工具栏/词典/解释）共用 `SelectionPopupPositionProvider` 定位；词典/解释弹窗共用 `SelectionPopupScaffold`（focusable 独立窗口 + 圆角滚动容器）。`SelectionHandles` 为屏幕级覆盖层（`ReaderScreen` 层级渲染），拖拽扩展选区并支持手柄反转；选区限制在单一段落内，预览与工具栏行为按 `CONTEXT.md`「交互规则」。
- 书内全文搜索：纯匹配 `BookTextSearcher`（`domain/parser/`）是唯一匹配实现；会话由 `BookSearchController`（独立状态流，`BookSearchHost` 接缝）管理：逐章扫描原文段落增量发布命中、上下翻跳转、搜索前位置快照与恢复询问三态；结果页 `components/BookSearchSheet.kt`、搜索条 `ReaderSearchBar`。禁止在渲染层另算命中区间。

## 阅读时长

- `ReadingTimeTracker` 是阅读时长口径唯一数据源：在阅读器前台且最近 2 分钟内有任意交互时计时，满 60 秒心跳落库一次增量，`ON_STOP`/退出落盘余量，崩溃最多丢一个心跳（空闲阈值与心跳周期是其伴生常量，不要另建判定）。
- 增量写 `reading_time_daily` 走 `ReadingTimeDao` 的「INSERT OR IGNORE 建行 + UPDATE 累加」两步事务，不要改成 `ON CONFLICT ... DO UPDATE` 一句 upsert（Robolectric 内置 SQLite 版本过旧不支持，单测会挂）；`ReadingTimeRepository` 写失败只落 `AppLog` 不抛出。
- 交互信号 = `ReaderScreen` 根级 Initial 隧道指针观察 + `updateProgress`/`navigateTo`；弹层是独立窗口、其内部触摸不经根观察，由打开按钮的触摸与章节跳转兜底重置。
- 只统计 App 内阅读（Web 伴读无上报通道，刻意不做）；删书保留历史时长并继续计入按天/累计统计，不进入书库计数与最近阅读。统计页展示格式用 `formatReadingDuration`/`formatStatsStartDate`；口径细节见 `CONTEXT.md`「阅读时长」。
