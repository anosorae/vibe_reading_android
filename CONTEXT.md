# CONTEXT.md — Vibe Reading 领域术语表

本文件记录 VibeReading 的领域词汇、用户可见行为和跨模块边界。实现细节与架构约束见 **`AGENTS.md`**；分页窗口的历史决策见 **`docs/ADR-001-window-layout-model.md`**。修改阅读逻辑前必须同时阅读这三处文档。

## 术语

| 术语 | 定义 | 反义/相关 |
|---|---|---|
| **书籍 (Book)** | 一次 TXT 或 EPUB 导入形成的阅读单元，含若干章节和书架元数据 | 章节 |
| **书籍格式 (Book Format)** | 书籍的来源格式（`txt`/`epub`），只决定导入解析方式和封面来源，不影响阅读器内部行为与阅读体验 | 内容还原度 |
| **书籍原文语言 (Book Source Language)** | 书籍原始文字的语言（`zh`/`en`）；导入时按多章聚合 CJK/拉丁字母占比判定、可按书修正，决定翻译方向与段落插槽；独立于显示模式 | 阅读模式 |
| **EPUB 书籍 (EPUB Book)** | 以 EPUB 容器导入的书籍；导入时一次性转换为与 TXT 相同契约的章节纯文本入库，不保留 `.epub` 原文件；加密（DRM）EPUB 不支持，导入时报明确错误 | 按需解压原文件 |
| **章节 (Chapter)** | 书籍的最小内容单元，有原文、译文、翻译状态和失败原因 | 书籍 |
| **原文偏移 (Source Offset)** | 章节原文字符串中的 UTF-16 字符偏移，使用半开区间坐标；是跨重排、跨阅读模式恢复位置的稳定锚点 | 运行时页码 |
| **阅读位置 (Reading Position)** | `chapterId + sourceOffset`；唯一持久化的阅读进度。章节不存在时回退到首章 offset=0 | 页码 |
| **运行时页码 (Derived Page Index)** | 当前字体、字号、页边距、屏幕尺寸、阅读模式和内容排版下，由 `sourceOffset` 动态反查得到的章内页索引；不持久化 | 原文偏移 |
| **原文段落 (Source Paragraph)** | 章节原文中的一段文字，带 `startOffset/endOffset` 精确范围；展示文本可清理空白，但不能改变范围 | 双语段落 |
| **双语段落 (Bilingual Paragraph)** | 同一段落原文与译文的跨语言配对，方向由书籍原文语言决定；英文侧段尾可显示中文气泡 | 单语段落 |
| **中文气泡 (Chinese Bubble)** | 正文为英文时段尾的半透明色块（18×6dp），点击后弹窗显示该段中文侧文本（中文书=中文原文，英文书=中文译文）；视觉叠加层，不参与排版测量 | 弹窗 |
| **插图 (Illustration)** | 独立成段的正文图片内容单元；双语两侧共用同一张图，无原文气泡，不参与翻译、选词和两端对齐 | 行内图片、富文本 |
| **插图链接 (Image Link)** | 插图在章节原文中的唯一文本表示：类 markdown 图片链接，携带包内资源键和导入期解码的像素尺寸；分页、渲染、全屏预览均由它派生，不存在独立的图片尺寸数据源 | 独立图片表、运行时探测 |
| **书籍封面 (Book Cover)** | 书架展示的封面图：来自 EPUB 内置封面或用户上传的本地图片（用户上传优先）；TXT 或封面缺失时回退程序化渐变占位。封面位图统一经 `BookImageStore.loadCover`（内存 LRU + 按目标宽降采样）解码。用户上传的封面可移除，EPUB 有内置封面备份时可恢复原封面 | 格式徽标（已否决） |
| **统一章节内容 (Reading Content)** | 分页和滚动共同消费的章节标题、卷名、原文段落、译文和原文范围结构；由 `ReadingContent` 表示 | 分叉渲染数据 |
| **替换净化规则 (Replace Rule)** | 用户可编辑的「替换内容→替换为」规则（正则/纯文本、书名作用范围、作用标题/正文、启用、顺序、单分组），从 Legado 移植核心字段；全局存于 DataStore JSON，在阅读展示时按序链式作用于展示文本 | 导入时永久改写原文（已否决） |
| **规则分组 (Rule Group)** | 替换净化规则的浏览组织维度：一条规则只属于一个分组（Legado 多分组值只保留首段），分组由规则自动派生；列表可按分组或「启用 / 未启用」状态筛选，分组可重命名、删除（删除只把规则移到未分组），不参与执行顺序、作用范围或翻译 | 多分组归属、独立分组表 |
| **展示文本净化 (Display-time Purification)** | `TextPurifier` 在 `ReadingContent.fromChapter()` 解析出原文范围后只改 `sourceText`/`translatedText` 副本；`chapter.content`、`[N]` 译文配对、阅读进度 offset 与 LLM 翻译输入全部保持原样；插图段豁免 | 改写书库原文、翻译输入净化（均不做） |
| **统一阅读项 (Reading Item)** | 章节标题项或带原文范围的段落项；滚动列表按项定位，分页器按项排版为页 | 整章嵌套内容 |
| **阅读模式 (Reading Mode)** | `zh`（中文侧正文）或 `en`（英文侧正文，段尾中文气泡）；默认=书籍原文语言，按书持久化 | 书籍原文语言 |
| **翻页类型 (Page Flip Mode)** | `scroll` 上下连续滚动、`pager` 平移、`cover` 覆盖、`no_anim` 无动画、`simulation` 仿真卷页 | — |
| **整页排版 (Page Pagination)** | 按当前页面几何把统一章节内容流排成页；标题和段落来自同一内容模型，页只是运行时布局结果 | 连续滚动 |
| **段落跨页续排 (Paragraph Split Fill)** | 段落放不下页面剩余空间时按行边界切分填满当前页，剩余文本顶格（无首行缩进）续排到下一页；所有片段绑定同一原文范围 | 整段挪页、双语原子性（已废止，ADR-004） |
| **章窗口 (Chapter Window)** | 分页模式下当前章及前后邻章的排版窗口；索引是窗口内扁平页列表，不是全书全局页号 | 全书一次性排版 |
| **偏移到页映射 (Offset-to-Page Mapping)** | `ChapterPaginator.pageForOffset()` / `BookWindow.indexOf(chapterId, sourceOffset)` 根据当前排版把稳定原文位置映射到运行时页 | 固定页码恢复 |
| **底部对齐 (Bottom Justify)** | 非末页把剩余高度分配到各行使末行沉底；末页豁免，避免短页行距被拉大 | 顶部对齐 |
| **首行缩进 (First-line Indent)** | 段落首行缩进（em，默认 2em 约等于两全角空格） | 顶格 |
| **两端对齐 (Justify)** | 仅作用于正文段落：左右两端对齐（默认开启，接近 Legado `textFullJustify`），全部由 `CjkJustifier` 以 span 字距接管——无空格的中文行逐字均摊余量，含空格的行（中英皆然）把余量均摊到空格间隙（视觉对齐平台 inter-word）；span 接管后测量与渲染用 Start 对齐（不走平台 justify），段末行不拉伸。卷名与章节标题不参与两端对齐，只按标题模式左对齐/居中，避免拉伸折行标题 | 左对齐 |
| **页边距 (Page Margin)** | 内容区与屏幕边缘的用户留白；分页、滚动和五种翻页类型共用 | — |
| **页眉页脚 (Page Header/Footer)** | 分页模式阅读页的顶部章节名与底部页码/时间/电量条带；页脚电量显示为系统电池样式的长方形图标（外框 + 正极头 + 按电量填充，不显示百分比数字，避免与阅读进度混淆）；视觉覆盖层不参与排版测量，卷页位图不渲染，与正文的间距可在阅读器设置调整；滚动模式无页眉页脚 | 正文排版 |
| **自定义字体 (Custom Font)** | 通过 SAF 导入 TTF/OTF，持久化 `content://` URI 并取得持久权限 | 系统字体、内置字体 |
| **内置字体 (Built-in Font)** | 字体选择器内置的开源字库（OFL 协议），未下载时点击即从镜像源下载到本地；中英槽位按字形过滤 | 系统字体、自定义字体 |
| **边到边 (Edge-to-Edge)** | 内容延伸到系统栏区域；排版、渲染、滚动 padding 和仿真手势统一扣除状态栏/导航栏 | 系统栏 |
| **夜间模式 (Night Mode)** | 阅读背景在当前预设与深夜背景之间的快捷切换，独立于全局主题和背景设置；不归属 `ReadingSettings`，存于 `SettingsRepository`（DataStore）并映射到 `ReaderUiState.nightMode` | 背景预设 |
| **背景色 (Background Preset)** | 阅读器背景预设：暖米（默认 `#E8E3D0`）、纸白、浅绿、浅蓝、深夜（`#262626`），取色对齐参考阅读页截图；不等同于全局主题 | 夜间模式 |
| **主题模式 (Theme Mode)** | 全局主题：跟随系统/浅色/深色 × 原木/黛蓝/苔绿/藕荷/墨白；5 套 accent 各有独立深/浅 colorScheme（浅/深 primary 互不相同），`FunctionalColors` 仅作非文字图形/图标圆底（卡片表面 ≥3:1），正文文字用主题色；阅读页面配色独立控制 | 阅读背景 |
| **章节滑块 (Chapter Slider)** | 阅读器底部控件，显示章节位置并支持拖动跨章跳转；跳转到目标章节原文起点 | 上一章/下一章 |
| **单手模式 (One-hand Mode)** | 分页类模式开启后左右两侧均翻下一页；滚动模式没有页概念，不生效 | 三段点按 |
| **章节状态 (Chapter Status)** | `0=待翻译 1=翻译中 2=已翻译 -1=失败 3=过长`；章节翻译结果的耐久、粗粒度状态 | 翻译阶段 |
| **章节翻译任务 (Chapter Translation Task)** | 针对一本书中某一章节生成译文的工作单元，以「书籍 + 章节」唯一识别；同章重复发起互斥且幂等，不同章节可以并行。阅读焦点只决定展示哪个任务，不决定任务的开始、继续或结束 | 当前阅读章节、全局单任务（已废止） |
| **翻译阶段 (Translation Phase)** | 章节翻译任务的运行时阶段：准备、等待首 token、思考、流式输出、失败、取消；是瞬时状态，不替代章节的耐久状态 | 章节状态 |
| **翻译任务代际 (Translation Run)** | 同一章节每次实际重启翻译形成的新代际，以章节级 `translationRunId` 区分；只有当前代际可以写入该章终态，旧代际的迟到结果必须被拒绝 | 全局任务代际（已废止） |
| **已译章节数 (Translated Count)** | 一本书的 DONE 状态章节数，由 chapters 表实时派生（书架展示），不持久化缓存 | 缓存冗余列（已移除） |
| **书架 (Bookshelf)** | App 首屏与书库入口：大标题「书架」+ 搜索/布局玻璃圆钮、排序与分组胶囊、封面网格 / 列表；导入书籍、设置封面、修正原文语言、删除都从这里进入 | 阅读器 |
| **书架分组 (Shelf Group)** | 书架的浏览组织维度：一本书最多属于一个分组（单分组归属），排序筛选行（顶部与统计页首张卡片对齐，向下滚动时由 61dp 向上收紧到 48dp）可选择「全部 / 未分组 / 某分组」筛选；分组可新建、重命名、排序、删除，删除分组把书移回「未分组」而不删书、不影响译文与进度；只作用于 App 书架浏览，统计页与 Web 伴读仍展示全部书籍 | 多分组归属、分组封面/显隐（不做） |
| **外部打开导入 (External Open Import)** | 从其它应用「用其他应用打开」或「分享到译读」把 TXT/EPUB 交给 App：回到书架执行与「＋」选择文件相同的解析/入库流程，成功后自动打开新书，失败留在书架显示横幅；同一 intent 不重复导入 | 另建一套外部导入解析、多文件批量导入（不做） |
| **书架卡片 (Shelf Card)** | 书架上一本书的展示单元：封面直接落在页面底色上（无白卡容器），靠留白与字号层级组织信息，不画进度条、不用主色百分比；网格卡片为两行书名 + 一行次要色进度小字，列表行为 52dp 宽封面 + 书名 / 当前章 / 进度说明三行文字、行间无分隔线，不再每行套白色厚卡；网格封面右上角不加徽标或 ⋯ 浮层 | 列表套白色厚卡（已否决）、书架进度条 |
| **书架布局模式 (Shelf Layout Mode)** | 书架的两种排布：`grid` 三列封面网格（主形态）与 `list` 平面 inset 列表行（52dp 宽封面 + 上下 14dp 留白，无卡片容器、无分隔线）；默认 `grid`，按用户选择持久化 | 翻页类型 |
| **已读章节数 (Read Chapter Count)** | 书架卡片与统计页共用的已读章节序号 `N`（「已读 N / M 章」「N/M 章」）：最后阅读章节的 1-based 序号；有阅读进度即至少 1，与 `M` 同为章节粒度（不是页数） | 已译章节数 |
| **书架进度摘要 (Shelf Progress Summary)** | 书架卡片上的次要色进度小字（`gridProgressLabel` / `listProgressLabel`）：网格单行显示 `N/M 章` / `共 M 章` / `已读完` / `尚未开始`，列表补上百分比与总章数；与统计页共用 `readChapters` 口径 | 运行时页码、书架进度条（已移除） |
| **App 底栏 (App Bottom Bar)** | 书架 / 统计 / 设置 三个 Tab 的液态玻璃悬浮胶囊导航条（Liquid Glass 风格）：真实背景模糊 + 半透明色调 + 边缘高光，选中态是滑动浅蓝胶囊；加号按钮为同材质蓝色玻璃（真实折射未实现，采用近似方案） | 阅读器底栏 |
| **统计页 (Statistics Tab)** | 「统计」Tab 的书库全景：本周阅读头牌卡（大数字 + 7/30 天分段 + 柱状图 + 今日/累计/日均三列；本周=周一至今天、7 天柱状图为周一至周日自然周，切到 30 天联动「近 30 天阅读」与近 30 天滚动柱状图，0 秒显示「0 分」）、书库一行四格（藏书/在读/读到末章/章节总量，轻彩圆点）、最近阅读（封面缩略图 + 标题 + 进度说明 + 主色百分比）；藏书计数与时长分别由书架条目和 `reading_time_daily` 聚合，与书架同数据源、已读章节数同口径；删空书库但存在历史时长时仍展示时长头牌卡并隐藏书库概览/最近阅读，仅无书且无历史时长时显示空态 | 双语覆盖率头牌卡、书库构成卡、底部统计口径小字（已删除） |
| **阅读时长 (Reading Time)** | 按天 × 按书累计的阅读秒数（Room `reading_time_daily`，主键 bookId+epochDay，增量累加）：阅读器前台且最近 2 分钟内有任意交互时计时，每满 60 秒心跳落库一次，退出/切后台落盘余量，崩溃最多丢一个心跳；只统计 App 内阅读，Web 伴读不计入；删书保留历史时长（表不设到 books 的外键），已删除书仍计入按天/累计统计但不进入书库计数与最近阅读；2026-09 起采集，此前历史为空、不估算补造 | 虚构/估算的历史时长 |
| **视觉基线 (Visual Baseline)** | 当前视觉规范唯一来源是 2026-12 方案 A（`app/src/main/java/com/vibereading/app/ui/AGENTS.md`「UI 设计系统」与 `ui/components/AppDesign.kt` 等共享组件）；`docs/ADR-006` 仅作历史记录（旧密排 / 背景插画已废止） | 随手调色/字号、按旧设计稿恢复插画 |
| **思考过程 (Thinking / Reasoning)** | SSE 中的 `reasoning_content`、`reasoning`、`thinking`、`reasoning_text` 或 `reasoning_details` 增量；是否请求与展示由配置的「推理强度」决定（默认跟随模型），不混入正式译文 | 正式回复 |
| **正式回复 (Final Content)** | SSE `delta.content` 按顺序拼接形成的正式译文；`Done.text` 才能持久化 | 思考过程 |
| **流式翻译状态栏 (Streaming Status Bar)** | 翻译面板顶部固定显示阶段和字符数；思考内容与正式回复在下方独立滚动 | 流式内容区 |
| **输出长度截断 (Length Truncation)** | `finish_reason="length"` 表示模型未完整生成；即使收到 `[DONE]` 也必须失败，不能保存为已翻译 | 正常停止 |
| **选词 (Word Selection)** | 长按正文触发：`TextLayoutResult.getOffsetForPosition` 命中字符 → `BreakIterator` 分词 → 高亮选区 + 工具栏（查词/复制）。瞬时 UI 状态，翻页/滚动/切章/开浮层时清除 | 选区高亮 |
| **选择手柄 (Selection Handle)** | 选区两端显示的竖线+圆点拖拽控件（iOS 风格）：START 在手选区首字符左边缘，END 在末字符右边缘。拖拽手柄扩展或收缩选区范围，松开弹出工具栏 | 选区扩展 |
| **选区扩展 (Selection Expansion)** | 拖拽选择手柄将单词级选区扩展为多词短语级选区；选区始终限制在单一段落内，不跨段 | 单次选词 |
| **手柄反转 (Handle Reverse)** | 拖拽手柄越过对面手柄时自动交换角色：START 变为 END、END 变为 START，原拖拽手势不中断，用户拖拽的始终是活动端 | 固定手柄 |
| **查词 (Dict Lookup)** | 工具栏「查词」→ 离线查询内嵌 ECDICT 库 → 弹窗显示音标/词性/中文释义；未收录时提示（中文词提示"仅支持英文查词"） | 选词 |
| **词典库 (Dict Database)** | 内嵌 ECDICT 精简版 SQLite（约 50 万常用词条，只含 word/phonetic/translation/pos 四列）；构建时 gzip 预压缩为 `assets/dict/ecdict.dict`，首次查词解压到内部存储 | 在线词典 |
| **词条名 (Word vs Lemma)** | 两个模型刻意不合并：`DictEntry.word` 是 ECDICT **精确查得的词形**（用户选中的那个形式）；`WordExplanation.lemma` 是 LLM 给出的**规范化词条**（基本形式，词组场景保留完整词组）。同理 `DictEntry.phonetic/pos` 可为空（源数据可能缺失），`WordExplanation` 的对应字段非空（prompt 要求未知填空串）——nullability 差异是语义差异，不是重复定义 | 统一为一个词典模型（已否决） |
| **单词解释 (Word Explanation)** | 选词工具栏「解释」按钮调用 LLM（非流式）返回 `WordExplanation`（音标/词性/释义/例句等 JSON）；与离线「查词」并列，依赖已配置的 API Key | 查词 |
| **全文搜索 (Full-Text Search)** | 阅读器内按关键词在全书**原文侧段落**中逐章扫描（不搜译文/插图段/章节标题），结果页增量出条、点击跳到命中并高亮（强调色前景 + 选区底色）；支持正则与「净化后搜索」两开关（净化关时搜原文、导航 offset 精确，高亮在展示文本中按段内第 N 次命中重定位）；入口为顶栏搜索按钮与选词工具栏「全文搜索」 | 书内搜索、查找 |
| **搜索命中 (Search Hit)** | `BookSearchHit`：章节 id + 段落序号 + 章节原文 offset（导航坐标）+ 展示文本中的高亮区间（可为空，被净化规则改没时只导航不高亮）+ 上下文片段（命中左右各 20 字） | 搜索结果页码 |
| **搜索前位置 (Pre-Search Position)** | 首次跳转到命中前捕获的 `ReadingPosition`，仅内存会话态不落库；退出搜索后保留，系统返回时弹窗询问是否恢复——恢复则静默回该位置、选留则停在当前命中，两答复后快照清除且选择在本次阅读会话内记住 | 搜索前进度 |
| **LLM 服务商配置 (LLM Provider Profile)** | `llm_profiles` 表中的翻译服务连接配置（名称/服务商 `providerId`/API Key/API Base/当前模型/上下文窗口 `contextWindow`/单章字符上限/最大输出 Token/推理与解释推理强度及未知模型手动原值 `reasoningEffortCustom`/`explainReasoningEffortCustom`/提前翻译下一章/采样温度/Top P），支持多条服务商配置共存，`isActive` 标记当前生效条目；`LlmSettings` 是其翻译/连接测试使用的运行时子集。一个服务商配置配好 Key 后，其下全部模型可直接切换，不需要为每个模型新建配置（列表/弹层统一称「服务商」） | 单一全局配置、布尔思考开关；每个模型一份配置 |
| **API Key 记忆 (Provider Credentials)** | `llm_credentials` 表按 `(providerId, apiBase)` 唯一键记住 API Key：同一服务商填写一次后，切换模型、新建同服务商配置或切回相同端点自动回填；清空 Key 即删除该记录；删除服务商配置不删除 API Key 记忆；不同服务商或不同 API Base 不复用（避免 Key 误发往其他主机）。v19 迁移从已有档案回填（活跃档案优先）；活跃档案自身 Key 为空时运行时回退该记忆 | 每次换模型/新建配置重复填写、跨服务商复用 Key |
| **服务商模型缓存与直接切换 (Provider Models Cache & Quick Switch)** | `llm_provider_models` 表按 `(providerId, apiBase, modelId)` 缓存 `/models` 拉取到的全部模型及元数据（上下文/输出/推理支持与档位/采样支持，保留拉取顺序）；无缓存回退内置目录。设置页与阅读器翻译弹层都展示「当前模型」快捷入口，点开即可看到该服务商全部模型并直接切换（支持搜索、自定义模型 ID、刷新），切换立即持久化当前档案的模型/上下文/输出/推理档位并更新运行时，不改服务商/Key/其它参数、不需要新建或编辑配置 | 每个模型新建配置、切换模型需编辑保存 |
| **服务商预设 (Provider Preset)** | `LlmProviderCatalog` 内置的服务商目录（数据在 `LlmProviderData`）：按订阅套餐 / 国内厂商 / 海外与聚合 / 自定义分组，声明默认 API Base、协议（OpenAI 兼容或 Anthropic Messages）、推理字段方言、最大输出字段与默认模型；切换服务商回填端点与默认模型，并按 `(providerId, apiBase)` 回填已记忆的 Key（未记忆则留空，绝不沿用旧服务商 Key）。内置 OpenCode Go、智谱 Coding Plan、Kimi For Coding、百炼/火山 Coding Plan、MiniMax/腾讯/阶跃/小米 Token Plan 与 DeepSeek、智谱、Kimi、百炼、火山、MiniMax、硅基流动、TokenHub、StepFun、商汤、OpenAI、Anthropic、Gemini、OpenRouter、Groq、xAI、Mistral 与自定义 OpenAI 兼容 | 只有手填 API Base、按厂商写死请求 |
| **推理强度 (Reasoning Effort)** | `ReasoningEffort` 档位：默认 / 关闭 / 开启 / Minimal / Low / Medium / High / XHigh / Max（档位名保留英文原词，不翻译）；档案分别保存 `reasoningEffort`（翻译）与 `explainReasoningEffort`（选词解释），未知模型另存手动原值 `reasoningEffortCustom` / `explainReasoningEffortCustom`（空 = 默认）。可选档位由元数据决定；元数据未声明开关/档位时按模型名族推断补全（参考 Cherry Studio 的模型族规则，如 `qwen3.6` → 默认/关闭/开启（Qwen3.6 原生仅 `enable_thinking` 开关，网关额外档位用自定义原值）、`qwen4` → 默认/关闭/Low/High/XHigh），强制思考模型（如 GLM-5.3 系列）不显示「关闭」；元数据无法确定（未知模型或 `reasoningSupported=null`）时用 `LlmManualReasoningField` 提供模型族推断档位或通用档位单选（含「默认/关闭/开启/Minimal~Max」）并保留「自定义…」原值输入；手动输入支持 `none/off/disabled/关闭`、`on/enabled/开启`、`default/默认` 等别名并按标准值规范化保存；请求字段映射由 `LlmReasoningParams` 收口（OpenAI 兼容 `reasoning_effort`、OpenRouter `reasoning` 对象、DeepSeek/GLM/Kimi/火山 `thinking`+`reasoning_effort`、Qwen `enable_thinking`、Anthropic `thinking`+`output_config.effort`） | 布尔思考开关、全局固定参数 |
| **模型拉取与元数据 (Model Fetch & Metadata)** | 通过服务商 `/models` 拉取模型（兼容 OpenAI / Anthropic / Google 原生格式与 OpenCode 富元数据），解析后与 `LlmProviderCatalog` 内置目录合并（上下文窗口、最大输出、推理支持与档位、temperature/top_p 支持）；填写 API Key 后防抖自动拉取，也可在编辑页或当前模型选择页手动刷新并持久化到 `llm_provider_models`。选中模型回填上下文/输出上限并校推理档位；手动输入未知模型时推理强度按模型名族推断展示可选档位（含「关闭」）并保留「自定义…」原值输入。内置服务商直接用服务商名（不显示名称输入，仅自定义 API URL/模型的自定义服务商在「服务商名称」行修改自定义服务商名，行尾「更换」可切换服务商）；新建服务商页只放服务商/模型、连接凭证、上下文与输出、测试连接，不出现翻译行为与高级参数 | 手填模型名猜参数、无模型列表、内置服务商改服务商名、单独的「配置名称」行 |
| **上下文配置 (Context Window)** | 档案保存 `contextWindow`（tokens）；请求前由 `LlmTokenBudget` 估算输入 token（CJK 1 token/字、其余 4 字符/token）并预留协议安全余量：超出窗口直接失败并落日志，不静默截断章节；可用时把最大输出 Token 裁剪到剩余预算。模型元数据/拉取结果自动回填，也可手动调整 | 只靠单章字符数硬拒绝、忽略模型上下文 |
| **应用日志 (App Log)** | 运行时事件日志：内存环形缓冲（`AppLog`，上限 100 条）+ 异步文件日志（`LogUtils`，`<externalCacheDir>/logs/`）；错误路径统一调用 `AppLog.put` 落日志，用户经「设置 → 调试 → 日志」查看 | 崩溃日志 |
| **Web 伴读服务 (Web Companion)** | 手机 App 内嵌的局域网网页阅读服务：同一 WiFi 下的电脑浏览器可阅读手机库中的书籍（书架、双语正文、插图、封面），进度与手机共享，也可在网页导入 TXT/EPUB 到手机书库（与 App 共用 `BookImportUseCase`）；手机是唯一书库与配置源，伴读端不承担删书和翻译配置管理 | 多端账户同步 |
| **伴读 Token (Companion Token)** | 访问 Web 伴读服务的随机凭据，服务地址自带 Token；无 Token 的请求一律拒绝。首次开启生成后持久化，跨服务/进程重启保持不变；用户在设置页点「重新生成 Token」时才轮换，旧地址与浏览器 Cookie 立即失效 | 无鉴权（已否决，ADR-005） |
| **段落展开原文 (Paragraph Expand Source)** | Web 伴读端的双语交互：点击正文段落在其下方展开该段中文侧文本（中文书=中文原文，英文书=中文译文），再次点击收起；替代 App 内的中文气泡弹窗，不实现气泡 | 中文气泡 |
| **伴读进度共享 (Companion Progress Sync)** | Web 伴读端与 App 共享同一阅读位置（章节 + 原文偏移）：伴读端打开书籍时先定位到手机当前进度，阅读中按视口顶部段落的 `startOffset` 防抖回写；两端共享同一数据库，后写覆盖，无实时推送与合并 | 章节级粗粒度进度 |
| **崩溃日志 (Crash Log)** | 全局未捕获异常由 `CrashHandler` 落盘到 `<externalCacheDir>/crash/crash-<time>.log`（含设备信息头 + 完整堆栈），并设置 `CrashMark` 让下次启动弹窗提示查看 | 应用日志 |

## 共享实现概念

| 概念 | 单一数据源 |
|---|---|
| 阅读位置 | `ReadingPosition` + `Book.lastReadChapterId/lastReadOffset` |
| 替换净化规则 | `TextPurifier`（规则集→展示文本的唯一净化入口）+ `TextRulePrefsStore`（DataStore JSON）+ `ReplaceRule`；`ReadingContent.fromChapter(chapter, purifier)` 是三个展示面的唯一接入点 |
| 规则分组与导入判重 | `RuleGrouping`（分组派生/筛选/导入目标分组的纯函数）+ `ReplaceRule.sameContent`（功能等价判定，分组不参与）；导入预览的「已存在」= 功能等价且目标分组相同 |
| 原文和翻译段落范围 | `ReadingContentParser`、UI 层 `ReadingContent.fromChapter()`；TXT 导入复用解析器规范化段落，已存章节保持既有口径以保护 `[N]` 对应关系 |
| 章节标题编号 | `ChapterTitleRules`；TXT 标题与页眉共用中文/阿拉伯数字、章节单位与包裹括号口径，页眉不重复前置已有章号 |
| 统一章节标题和正文视觉 | `ReadingContentRenderer`、`PageStyle`、`ReaderMetrics` |
| 双语段落和中文气泡 | `BilingualParagraph` |
| 正文插图与封面文件 | 插图链接语法 + `BookImageStore`（私有目录解析、内存位图缓存、删书清理、封面命名与降采样/EXIF 旋正的唯一落点；封面解码统一走 `loadCover`：内存 LRU + 按目标宽降采样） |
| 阅读器亮暗语义色 | `ReaderPalette.of(isDark)` |
| 页面几何 | `ReaderPageGeometry.of(...)` |
| 章节状态颜色 | `chapterStatusColor(status)` |
| 排版共享常量 | `ReaderMetrics` |
| 章节翻译任务 | 以「书籍 + 章节」识别的共享任务集合；App 与 Web 伴读观察同一组任务状态 |
| 内嵌 HTTP 服务 | `web/` 包（`CompanionServer` 路由 + `WebCompanionService` 前台服务托管）+ `assets/web/`（无构建单页前端） |
| 书籍导入 | `BookImportUseCase`（书架「＋」/ 外部打开 / Web 伴读三条渠道的唯一导入入口：流式读入临时文件 → TXT 解码或 EPUB ZipFile 按需解析 → 原文语言判定 → 入库与失败清理）；无单本容量上限 |
| 翻译网络服务 | `TranslationService` + `LlmModelsService`（`LlmApiService` 实现；OpenCode Go 订阅端点含稳定会话头与 User-Agent） |
| 选词状态与分词 | `TextSelectionState` + `SelectableParagraphText` + `findWordBoundary` |
| 书内搜索匹配与会话 | 纯匹配 `BookTextSearcher`（domain/parser）；命中模型、逐章扫描、跳转与恢复状态机 `BookSearchController` + `BookSearchHost`（ReaderViewModel 实现）；结果页 `BookSearchSheet`、搜索条 `ReaderSearchBar` |
| 选择手柄 | `SelectionHandles`（双端拖拽手柄，覆盖层渲染）+ `TextSelectionState`（双端选区） |
| 词典数据访问 | `DictDatabase`（只读 SQLite，asset 解压后打开） |
| 单词解释 | `LlmApiService.explainWord()` → `WordExplanation`（`ReaderViewModel.explainWord` 入口） |
| LLM 服务商配置 | `LlmProfileEntity`/`LlmProfileDao`/`LlmProfileRepository`（Room v22：v17→v18→v19→v20→v21 迁移 `MIGRATION_17_18`/`MIGRATION_18_19`/`MIGRATION_19_20`/`MIGRATION_20_21`，v22 `MIGRATION_21_22` 解耦阅读时长外键）；`LlmSettings` 为运行时子集；`LlmProfileDraft` 为设置页/阅读器共用的编辑草稿 |
| API Key 记忆 | `LlmCredentialEntity`/`LlmCredentialDao`（表 `llm_credentials`，主键 `providerId + apiBase`）+ `LlmProfileRepository.savedApiKey/rememberApiKey/effectiveSettings`（Base 去空白与尾斜杠归一）；`LlmEditController` 负责切换服务商/新建/改 Base 回填、防抖写入与取消时补写 |
| 服务商模型缓存与直接切换 | `LlmProviderModelEntity`/`LlmModelDao`（表 `llm_provider_models`，主键 `providerId + apiBase + modelId`，`sortIndex` 保序）+ `LlmProfileRepository.cachedModels/saveCachedModels/availableModels/switchActiveModel`；`LlmEditController.activeModels/fetchActiveModels/selectActiveModel` 供设置页与阅读器共享当前模型列表与快捷切换 |
| 服务商预设与模型元数据 | `LlmProviderCatalog.kt`（查询与推理档位规则）+ `LlmProviderData.kt`（内置服务商/模型目录，远程 `/models` 元数据优先、目录兜底）；请求字段映射 `LlmReasoningParams`；上下文预算 `LlmTokenBudget`；模型响应解析 `LlmModelsParser` |
| LLM 配置编辑会话 | `LlmEditController`（设置页与阅读器共用：完整草稿、服务商/模型切换、防抖自动拉模型、当前服务商全部模型快捷切换、保存/测试互斥、凭据串行写入）；UI 共享组件 `LlmProfileEditor`/`LlmProfileList`/`LlmActiveModelRow`/`LlmActiveModelPickerPanel`/`LlmProviderPickerPanel`/`LlmModelPickerPanel`/`LlmChoiceRow`/`LlmTranslationParams`（`LlmPanels.kt`，iOS 分组卡片 + 独立选择页；新建服务商页隐藏翻译行为与高级参数；阅读器弹层用 `LocalLlmCardStyle` 暖纸哑光卡配色） |
| 应用与崩溃日志 | `AppLog`（内存）/ `LogUtils`+`AsyncFileHandler`（文件）/ `CrashHandler`+`CrashMark`（崩溃） |
| 书架版面度量 | `ui/bookshelf/ShelfMetrics.kt`（方案 A 留白/间距/圆角/封面比例，以及列数、已读章节数、百分比、进度文案等纯函数） |
| App 侧设计底座 | `ui/components/AppDesign.kt`（`AppLayout` 刻度、`AppControlShape`、`AppSectionCaption`、`AppBottomSheet` 系列，底部弹层固定 `contentWindowInsets` 仅保留底部安全区）+ `AppContextMenu.kt`（`AppContextMenu`/`AppContextMenuRow`/`AppContextMenuSubHeader`/`AppContextMenuOptionRow`/`AppDropdownMenu`）+ `AppAlertDialog.kt`（`AppAlertDialog`：内容可滚动、按钮最小 48dp）+ `AppControls.kt`（`AppPageTitle`/`DetailPageHeader`/`GlassCircleButton`/`AppSegmentedControl`/`AppSwitch`/`StepperValueInput`）+ `AppCards.kt`（`SoftCard`）；通用控件最小触控目标 48dp；系统栏明暗由 `applySystemBarAppearance` + `SystemBarOverride` 统一管理；约定检查 `tools/check_ui_convention.py` |
| App 图标 | 唯一源为 `tools/build_launcher_icon.py` 生成的 `ic_launcher_background`/`ic_launcher_foreground`（adaptive icon）；设置身份卡按圆角方形裁切并取中心 72dp 视口（108dp 画布放大 108/72 倍）复用这两层，确保与桌面 App 图标一致，不再另行绘制单色/主色代替标 |
| 书架分组 | `Book.groupId`（单分组归属）+ `ShelfGroupFilter.matches`（全部/未分组/指定分组的唯一判定）+ `BookGroupRepository`（分组 CRUD 与顺序）；筛选结果只由 `BookshelfViewModel` 从全量书架条目派生 |
| 书架字号刻度 | `ui/bookshelf/ShelfTypography.kt`（局部刻度，刻意不并进 `AppTypography`） |

## 关键边界（决策摘要）

- **TXT 段落规范化**：空白行与段首缩进（全角空格、制表符或至少两个半角空格）表示新段，未缩进的续行仍保留在段内；两种分段信号都没有时逐行分段，首尾空行不改变判定。导入后用双换行保存段落，手工段首缩进由阅读样式统一替代，避免重复缩进。旧导入中已被去掉的缩进和丢失的章节边界不会自动重建。
- **TXT 章节解析**：显式「第N章」中无分隔符且句号/问号收尾的短标题（如「第一章论坛里的鬼故事。」「第七十章有人在说我？」）按保守规则识别为章名，叙述性正文行（如「第二章的故事讲完了。」）仍判正文；纯符号/数字行（如「138.......」）不作章名并保留在正文。卷名要求卷号后为行尾或明确分隔符（空白、冒号、装饰点、书名号等），目录枚举行（如「第壹卷、第贰卷…」）不误判为卷名；支持「·第壹卷·」装饰卷头与「书名+第X卷[·篇名]」前缀卷头（装饰符与书名前缀规范化剥离，卷内「篇」保留为分节名）。同卷内章号相同且标题相同或为前缀的重复标题行按页间重复标题合并回当前章，仅在合并点清理纯防盗标记（如「(本章未完！)」），其余正文逐字保留；同章号不同标题、跨卷重编号、特殊章不参与合并。旧导入不重解析。

- **外部打开导入复用书架导入链路**：`ACTION_VIEW` / `ACTION_SEND` 只取一个文件 URI（`EXTRA_STREAM` → ClipData → data 兜底），经 `MainActivity` → `AppNavigation` 回到书架后调用 `BookshelfViewModel.uploadBook(autoOpenAfterImport = true)`；解析、原文语言判定、入库与封面落盘全部复用「＋」上传路径。不申请存储权限：靠 intent 的 content URI 临时读授权即时整读；纯文本分享（无文件）与 PDF 等其它类型忽略。导入成功自动打开新书，失败留在书架显示失败横幅；Activity 重建/进程恢复靠已处理 intent 指纹避免重复导入，同一文件被用户重复打开仍会新建一本（不做判重）。

- **替换净化只改展示文本**：规则按 `order` 链式作用于 `ReadingContent` 的段落/译文/标题展示副本，不改写 `Chapter.content`，因此阅读进度的原文 offset、`[N]` 译文配对与 LLM 翻译输入都不受影响；插图段（整段 `vrimg://` 链接）豁免。规则变更作为排版指纹的一部分触发滚动与分页缓存重建，并按 `chapterId + offset` 恢复当前视觉页。导入兼容本 App 容器、Legado 裸规则数组与单条规则对象（缺失字段按 Legado 默认值补齐），按 `serialNumber` 排序后重排为 1..N；文件/粘贴/网络三种导入统一先预览勾选（按「功能等价 + 目标分组」标记新增/已存在，默认只选新增），确认后追加到现有规则末尾，不再整表替换；网络导入支持 HTTP(S) 与 Legado 分享链接。分组由规则派生，只用于浏览筛选与重命名/删除，不改变执行顺序或作用范围。不移植 Legado 的 `@js` 脚本、超时自动禁用重启、多分组归属与「替换后文本即进度坐标系」的口径。
- **进度只保存章节 + 原文 offset**：页码会随字体、字号、边距、屏幕、翻译内容和排版模式变化，不能作为持久化数据。切换五种翻页类型、中文/英文模式或阅读样式后，必须按同一 `ReadingPosition` 重新定位。
- **原文语言与显示模式分离**：`Book.sourceLanguage`（`zh`/`en`）是书的不变属性，决定翻译方向与段落插槽（原文侧/译文侧 → 英文侧/中文侧）；`languageMode` 只是显示模式，默认=原文语言，切换按书持久化。改变原文语言是破坏性操作：清空本书全部章节译文并重置 PENDING，显示模式重置为新原文语言，确认框明示后果。
- **原文语言判定**：导入时最多取前 12 章、每章抽前 20 段（剔除 URL 与纯分隔线），跳过语言字符不足 30 的章节（空章/纯插图章/短章），全书聚合计数后 CJK 占「CJK + 拉丁字母」比例 ≥50% 判 `zh`、否则 `en`（平局归中文）；TXT/EPUB 同路径。前置英文版权页/目录/下载站头部不再单独定案，后续中文正文参与判定。日韩等非中英书不支持，按占比归入中文分支并接受方向误判。误判在书架长按菜单修正。
- **翻译门控**：英文书两种显示模式都翻译当前章（气泡与中文模式共用同一份中文译文），开启「提前翻译下一章」后可在当前章仍在翻译时并行预译下一章；中文书保持仅 en 模式翻译。未译回退对称：中文书 en 模式→中文原文、英文书 zh 模式→英文原文，均自动翻译自愈；英文书 en 模式下译文到达不触发重排。
- **初始化恢复只执行一次**：ViewModel 先取得 Book 进度快照，再等待首个有效章节列表；恢复不应调用会把默认位置写回数据库的普通导航路径。后续章节 Flow 更新只能刷新当前章节，不能重复恢复。
- **位置写入统一且有序**：分页当前页和滚动可见项都转换为 `ReadingPosition`，通过统一进度写入入口保存；快速翻页、跨章和退出不能让旧异步写覆盖新位置。页面 `ON_STOP`、销毁和返回导航前执行 `flushProgress()`。
- **五种翻页类型只改变移动方式**：`scroll` 使用统一内容项的 LazyColumn；其他四种使用同一 `BookWindow` 页列表，分别应用平移、覆盖、无动画或仿真卷页。标题、段落、双语结构、样式和原文范围不能在容器之间另起一套。
- **统一内容模型**：章节标题、卷名、段落、译文和原文范围由 `ReadingContent` 提供。禁止在滚动模式、分页模式或翻译 prompt 中各自用 `split("\n\n")` 重新拆分并建立不同索引。
- **分页窗口**：当前章 ±1 章全量排版常驻；打开书籍/切章首帧仅同步排版中心章，邻居章后台排版后扩展窗口并保持当前视觉页，目录/章节滑块远跳重建窗口 O(1)，但恢复依据始终是 `chapterId + sourceOffset`。滚动内容全书解析惰性化：分页模式不构建，首次进入滚动模式时构建并缓存。
- **段落跨页续排**：段落放不下页面剩余空间时按行边界切分填满当前页（ADR-004），剩余文本续排到下一页且顶格无首行缩进；所有片段仍绑定同一个原文范围，双语对每个带译文的英文片段段尾都显示中文气泡，点任一气泡弹出整段中文侧文本。
- **视觉叠加不参与排版**：中文气泡、Popup、状态提示等不能进入文本测量或改变分页；末段不渲染段距，排版器和真实页面/卷页位图必须保持同一高度口径。
- **设置入口**：字体、字号、行距、段距、翻页类型、背景和高级排版参数的唯一入口是阅读器设置面板。高级选项包括页边距、字间距、首行缩进、两端对齐、页眉/页脚间距。全局设置页（`SettingsScreen`）只放主题、翻译配置、翻译参数、Web 伴读服务、调试（日志）和关于，不重复阅读排版项。
- **Web 伴读定位**：伴读端读书籍与共享进度，并可通过网页导入 TXT/EPUB 到手机书库（走 `BookImportUseCase`，与 App「＋」和「外部打开」同口径：流式读入、无单本容量上限、重复导入不判重仅提示同名）；不提供删书和 LLM 配置管理；翻译联动仅「开始/重试」单章，取消与流式译文显示只在 App 内。伴读端是滚动阅读，不移植分页引擎与 `CjkJustifier`（两端对齐用 CSS justify 表达）；双语交互用段落展开原文，不用气泡。所有伴读 HTTP 接口必须带 Token 校验，导入期间由 `CompanionPowerPolicy` 保持保活锁。
- **书架版面只有一个度量来源**：页面留白、列/行间距、封面圆角与比例全取 `ShelfMetrics`。列数由可用宽度推（手机保底 3 列），封面高度按列宽 × 书封比例推出，**不按屏高反推**（那会让平板上的封面变成方块）。
- **书架字号是局部刻度**：改书架字号动 `ShelfTypography`，不要动 `AppTypography` —— 后者是全局共享刻度，压小会连带缩小设置页分区标题、阅读器章节标签和各类对话框。
- **「已读章节数」只有一个算法**：书架网格卡片「N/M 章」与统计页共用同一个派生函数（`readChapters`），不要在卡片内各算一遍；网格与列表的进度文案分别走 `gridProgressLabel` / `listProgressLabel`，不要在 Composable 里另拼字符串。
- **书架分组只做浏览组织**：一本书最多一个分组（`books.groupId` 可空外键，删除分组 `ON DELETE SET NULL` 把书回落到未分组），分组不参与阅读进度、译文与导出。筛选只在 `BookshelfViewModel` 内对全量书架条目做，`getBooksWithProgress()` 保持不加分组过滤——统计页与 Web 伴读继续看到全部书籍；新书默认未分组，导入成功后书架筛选回到「全部」。
- **视觉规范唯一来源**：2026-12 方案 A（`app/src/main/java/com/vibereading/app/ui/AGENTS.md`「UI 设计系统」）取代旧版书架视觉基线；ADR-006 仅保留为历史决策记录（旧 15dp 边距 / 密排小字 / 背景插画均不再使用），不要按旧稿恢复。
- **配色冲突以本项目门槛为准**：稿子的强调色当正文文字只有 3.2:1，低于本项目 4.5:1 的硬约束，改色而不是改门槛（ADR-006 D2）。
- **主题深色方案与功能色**：5 套 accent 各有独立深色 colorScheme，浅/深 primary 互不相同；`FunctionalColors` 仅作非文字图形/图标圆底（在 5 套浅/深卡片表面 ≥3:1），正文文字改用主题色。由 `tools/check_theme_contrast.py` 校验，不达标改色而不是降门槛。
- **统计口径**：本周 = 周一至今天（7 天柱状图为周一至周日自然周）；切到 30 天时头牌卡联动「近 30 天阅读」与近 30 天滚动柱状图；0 秒显示「0 分」。
- **伴读进度口径**：伴读端定位与回写都以段落级原文偏移表达——服务端用统一内容模型把章节切成带 `startOffset/endOffset` 的段落下发，Web 端定位到「包含 offset 的段落」，回写「视口顶部段落」的 `startOffset`；与 App 滚动模式的可见项取 offset 口径同构。
- **翻译前台服务与伴读共存**：伴读服务活跃时，翻译不再单独启动 `TranslationForegroundService`（保活由伴读服务的 WakeLock/WifiLock 覆盖）；伴读未开启时翻译仍走原有前台服务路径。
- **边到边一致性**：排版几何、PageRenderer、滚动 content padding、卷页覆盖层和仿真手势必须使用同一系统栏扣除公式；内容区宽高按整像素对齐。
- **目录入口与快速定位**：阅读器目录唯一入口在底部栏中央，顶栏不放目录按钮；目录以全展开高度打开，章节列表可滚动时右侧常驻可拖动滚动条——点按轨道或拖动滑块按展开后的条目快速跳转，拖动时显示「第N章 / 共M章」气泡（章号与底部栏同为全书章序，非卷内编号）。
- **主题独立性**：全局 `ThemeSettings` 的 dark/light 与配色只控制应用主题；阅读器页面背景、正文和气泡颜色由阅读设置及 `ReaderPalette` 控制。
- **翻译流可靠性**：持续拼接所有 `content` chunk 直到 `[DONE]`；思考字段单独生成 `Thinking`；网络、解析、取消和长度截断不得静默保存为成功译文。
- **LLM 请求协议与上下文预算**：`LlmApiService` 按服务商预设协议分流（OpenAI 兼容 Chat Completions / Anthropic 原生 Messages），推理强度按 `LlmReasoningParams` 方言下发，OpenAI 服务商自动选用 `max_tokens` 或 `max_completion_tokens`，模型不支持的 temperature/top_p 省略；OpenCode Go 附带 `User-Agent` 与按 Key 稳定的 `x-opencode-session`。发请求前必须经 `LlmTokenBudget` 估算输入 token 并按剩余上下文裁剪输出上限；超出上下文窗口直接失败，不截断章节也不调 API；拉取模型失败只写入编辑态 `modelsError`，不阻塞手填模型与翻译。
- **API Key 按服务商记忆与安全边界**：`llm_credentials` 以 `(providerId, 归一化 apiBase)` 存储 Key，新建同服务商配置、切换模型或切回已填服务商自动回填；不同服务商/不同 Base 不得复用 Key。仅手动输入 Key 时防抖写入；修改 API Base 不自动把旧 Key 写到新主机，需显式保存才绑定新 Base；取消编辑只补写本次实际改过的 Key。切换服务商与异步回填均校验 `sessionId + providerId + apiBase + 用户未改输入`，防旧值覆盖新草稿。
- **服务商模型全部直接可用**：一个服务商配置 + Key 后，该服务商下全部模型（`llm_provider_models` 缓存优先、目录兜底）都可从设置页/阅读器「当前模型」入口直接切换，切换即写回活跃档案并更新上下文窗口、输出上限与推理档位，不得要求用户新建/添加配置或进入编辑页保存；切换模型不得改动服务商、API Key、API Base 或采样参数。设置页/阅读器打开模型选择前按当前 provider/base 刷新缓存，正在拉取时不得被刷新打断。新建服务商页只负责连接服务商与选择初始模型，不展示翻译行为与高级参数（测试连接落库后仍保持新建页口径）；例外：模型推理元数据无法确定时，新建服务商页显示「翻译推理强度」/「解释推理强度」两个手动输入行（不显示提前翻译与高级参数）。内置服务商名称固定为服务商名（列表、删除确认与弹层都按服务商名展示，历史自定义名称不生效），仅自定义服务商（`custom-openai`）可在「服务商名称」行修改自定义服务商名（行尾「更换」仍可切换服务商），不存在单独的「配置名称」行。设置页「翻译与 AI」概览里的「翻译推理强度」/「解释推理强度」行在模型元数据可确定时直接用 `LlmChoiceRow` 展开选择档位并写入活跃档案（不跳转 LLM 配置页）；模型固定或不支持推理时显示只读说明；元数据无法确定时显示 `LlmManualReasoningField`（按模型名族推断/通用档位单选含「关闭」，并保留「自定义…」原值输入），与编辑页/阅读器弹层一致。可选档位由元数据决定，元数据缺字段时按模型名族推断补全，强制思考模型（如 GLM-5.3 系列）不显示「关闭」；`LlmReasoningParams` 对历史/外部传入的 GLM-5.3 OFF 省略 `thinking` 字段而不发送 `disabled`（避免服务端报错）。
- **章节翻译任务并发边界**：同一章节同时只有一个有效任务，重复开始视为同一任务；不同章节互不排斥，可以并行。切换阅读章节、退出阅读器或从 App/Web 的另一入口发起其他章节，只改变关注对象，不终止已有任务。重试与取消只针对指定章节；删除书籍、修正原文语言等会使整本书任务失效的操作，必须先停止该书全部任务。
- **翻译状态的耐久边界**：章节的成功、失败、待翻译等耐久终态以本地书库为准；准备、思考、流式文本等实时状态按「书籍 + 章节」区分，仅服务运行期展示。`translationRunId` 是章节级代际防护，旧代际的迟到结果不能覆盖该章当前任务。
- **选词是瞬时交互**：选区/工具栏/词典弹窗不持久化；翻页、滚动、切换章节或模式、打开浮层时清除。长按后的下一次点击只清除选区（或关闭词典弹窗）不翻页，再点才正常翻页。长按命中后 consume 本次手势剩余事件，防止外层把抬起当作点按翻页。
- **选词支持双端手柄扩展**：选中词后出现左右两个选择手柄，拖拽手柄扩展选区到多词短语。选区限制在单一段落内，不跨段。拖拽手柄越过对面手柄时自动反转角色。拖拽结束松开时在选区几何中心上方弹出工具栏。手柄为屏幕级覆盖层（ReaderScreen 层级），自然拦截触摸优先于翻页手势。
- **词典库构建与打包**：`tools/build_dict_db.py` 从 ECDICT 基础版 CSV 裁剪（词频存在或词长≤14）构建四列 SQLite，统一小写存储（BINARY 主键 + 查询小写归一覆盖大小写，无 NOCASE 索引）；gzip 预压缩（自定义头携带解压尺寸）为 `assets/dict/ecdict.dict`，APK `noCompress` 原样打包（约 18.7MB）；运行时首次查词解压到 `databases/ecdict.db` 后只读打开，之后按 gz 头声明的尺寸判断是否需要更新。
- **选词高亮是视觉叠加**：选区背景 SpanStyle 不参与文本测量，不改变分页/滚动排版结果。
- **错误落日志**：所有 `catch` 与 `Result.exceptionOrNull()` 路径除写 UI 状态外，应调用 `AppLog.put(msg, throwable)` 落日志；不在各组件散落 `android.util.Log` 或 `printStackTrace`。崩溃由 `CrashHandler` 全局捕获落盘，下次启动经 `CrashMark` 弹窗提示查看。
- **日志入口**：用户经「设置 → 调试 → 日志」进入 `LogViewerScreen`（运行日志/崩溃日志双 Tab），日志查看器不参与阅读排版。
- **EPUB 导入即转换**：导入时一次性解包并转换为「`\n\n` 分段纯文本章节」入库，与 TXT 共用同一内容契约；章节切分 TOC 优先、spine 兜底，TOC 父节点映射为卷；不保留 `.epub` 原文件，不做阅读期随机访问解压。内容全空的结构章（纯封面页产生的空卷首）导入时剔除；「卷首/书末」占位标题随书籍原文语言本地化（英文书显示 Front Matter / Back Matter）。
- **插图是独立段落**：插图以链接形式独占一个段落嵌入原文，参与 `[N]` 编号但翻译 prompt 跳过其内容（编号出现空洞），译文缺失标记由现有兜底逻辑处理；插图块排版不可拆、不参与选词，渲染失败显示占位框。
- **插图尺寸口径**：分页模式整图适配单页内容区（超高整体缩小，不跨页拆条带）；滚动模式按内容宽等比缩放取自然高度。点击插图进入全屏预览（双指缩放/拖动），预览是视觉叠加层不参与排版。
- **删书清理图片**：删除书籍时同步删除其私有目录下的插图和封面文件；已累计阅读时长保留在统计中。封面按 `{bookId}_` 全名前缀匹配清理，覆盖内嵌备份 `{id}_embedded.jpg`、用户封面 `{id}_{哈希}.jpg` 与残留 `.tmp`。
- **封面文件名承载来源与刷新**：`{id}_embedded.jpg` 是导入期内嵌封面且导入后不再改写，充当「恢复原封面」的备份；用户上传封面存为 `{id}_{内容哈希}.jpg`，靠路径变化触发书架 `BookCover`（以 path 为 key 的 `produceState`）重新解码——同名覆盖不会刷新。是否显示「恢复原封面」由 `BookImageStore.canRestoreEmbeddedCover` 判定（当前是用户封面且备份存在），UI 与 ViewModel 共用这一判据。封面位图统一经 `BookImageStore.loadCover` 解码（内存 LRU + 按目标宽降采样），`BookCover` 不再直接 `decodeFile`。

## 交互规则

- 分页类模式（平移/覆盖/无动画/仿真）左右 1/3 点按翻运行时页，中间 1/3 开关工具栏；窗口边界自动跨章。
- 滚动模式上下连续滚动，章节和段落项共享原文 offset；左右 1/3 不翻页，中间 1/3 开关工具栏。
- 仿真模式支持拖拽跟手、超过阈值完成翻页、未超过阈值回弹，以及点按自动卷页。
- 章节滑块和目录跳转到目标章节起点；下一章从 offset=0，上一章按 Legado 语义定位到目标章节末尾。
- 点击正文插图打开全屏预览，支持双指缩放和拖动，关闭返回正文；插图块上的长按不触发选词。
- 夜间模式只翻转阅读配色，不修改用户选择的背景预设。
