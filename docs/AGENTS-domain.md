# AGENTS-domain.md — 领域规则与关键 gotchas

> 根硬约束与文档索引见 `AGENTS.md`；术语与用户可见边界见 `CONTEXT.md`；翻译任务与数据层见 `docs/AGENTS-architecture.md`；阅读/排版/选词见 `docs/AGENTS-reader.md`。

## 替换净化

- 替换净化只作用于展示文本：`TextPurifier` 在 `ReadingContent.fromChapter()` 解析出原文范围之后替换 `sourceText`/`translatedText`/章节标题的**副本**，绝不改 `Chapter.content`、`[N]` 译文配对、进度 offset 或翻译 prompt；插图段（`IllustrationLink`）整段豁免。
- 规则存 DataStore JSON（`TextRulePrefsStore`），不升 Room 版本；解析兼容本 App 容器、Legado 裸规则数组与单条规则对象（可空 DTO 补默认值、ID 去重、`order` 重排为 1..N）。
- 文件/粘贴/网络三种导入统一先进入预览（按「功能等价 + 目标分组」标记新增/已存在，默认只勾选新增），确认后**追加到现有规则末尾**，不再整表替换；网络导入支持 HTTP(S) 与 Legado 分享链接（`RuleTextSource`，4 MB 上限、GB18030 回退、可取消）。
- `ReplaceRule.group` 是单分组（Legado 多分组值取首段），分组由规则派生、只用于浏览筛选与重命名/删除（筛选行另有「启用 / 未启用」状态筛选），不改变全局执行顺序与作用范围；删除分组只把规则移到未分组。
- 规则列表放在独立二级页（`TextReplaceRuleListScreen`），添加规则用右下角常驻 FAB（编辑态隐藏），当前筛选在某分组时新规则默认落到该分组；总览页（`TextReplaceRulesScreen`）只放启用开关、规则列表入口与导入导出，规则再多也不会把导入入口压到页面底部；`TextReplaceRuleEditor`/`TextRuleViewModel` 管编辑与状态，`RuleGrouping` 是分组筛选与导入目标分组的纯函数，`TextRuleImportPreviewDialog`/`TextRuleRemoteImportDialog`/`TextRuleGroupManageDialog`/`RuleGroupChips` 是共享弹窗与胶囊件；与阅读器设置面板共用同一路由。
- 规则变更指纹必须进入 `ReaderScreen.paginationFingerprint` 与 `rememberReaderScrollSession` 的 key，重建后按 `chapterId + offset` 恢复视觉页；入口在全局设置页与阅读器设置面板。
- 不移植 Legado 的 `@js`/Rhino、超时重启与多分组归属。

## TXT 导入与章节解析

- 解码/分章门面 `TxtParser`；标题分类、卷归属、页间重复标题合并与段落装配在 `TxtChapterParser`（纯 Kotlin），段落仍复用 `ReadingContentParser.parseTxtParagraphs`。
- 无分隔符、句号/问号收尾的显式「第N章」短标题经保守叙述性排除后识别为章名；数字标题尾段必须含文字字符（`138.......` 保留正文）。
- 卷名解析：普通卷头要求卷号后为行尾或明确分隔符（空白、冒号、装饰点、书名号等），拒绝「第壹卷、第贰卷…」目录枚举行；支持「·第X卷·」装饰卷头（规范化为 `第X卷`）与「书名+第X卷[·YYY篇]」前缀卷头（返回 `第X卷` 或 `第X卷·YYY篇` 作为 section，书名页重复卷名归同一卷）。
- 同卷内同编号单位、同章号且标题相同/前缀相容的重复标题行视为页间重复标题：丢弃标题行、仅从紧邻前一行末尾剥离声明的纯防盗标记，不拼接/改写其它正文；同章号不同标题、跨卷重编号、特殊章不合并；章号无法解析时仅比较规范化标题。
- 合并只发生在导入期，已导入书不重解析；段落/`[N]` offset 契约不变。

## 原文语言与显示模式

- 原文语言与显示模式分离（ADR-003）：`Book.sourceLanguage`（`zh`/`en`）是书的不变属性，决定翻译方向与段落插槽；`languageMode` 只是显示模式（默认=原文语言，按书持久化）。
- 导入时最多取前 12 章、每章抽前 20 段，剔除 URL/分隔线，跳过语言字符不足 30 的章，全书聚合 CJK 与拉丁字母计数、CJK 占比 ≥50% 判中文（`SourceLanguageDetector.detectBook`，前置版权页/下载站头部不再一锤定音）。
- 书架长按菜单「本书原文语言」可修正，修正会清空全部章节译文并重置显示模式。渲染的「中文侧/英文侧」由 `ReadingParagraph.chineseSide/englishSide` 插槽决定，offset 恒指原文范围。
- 翻译方向与门控（英文书两种模式翻译当前章、提前翻译下一章、中文书仅 en 模式翻译、未译回退）见 `docs/AGENTS-architecture.md`「翻译链路」。

## 双语标记契约

- 双语译文必须保留 `[1] [2] ...` 标记，并与原文段落一一对应。无效标记不能静默绑定到其他段落；修改 prompt/解析器时必须更新 offset 对齐测试。
- `ReadingPosition.offset` 语义与进度写入约束见 `docs/AGENTS-architecture.md`「阅读位置与进度写入」。

## 设置模型与持久化

- `ReadingSettings` 只存用户可在面板改的项，使用 `FLIP_*` 字符串常量（标题模式/底部对齐是 `PageStyle` 的排版引擎参数，生产恒左对齐标题+底部对齐，不持久化）；`LlmSettings`（同文件）是翻译/连接测试的运行时子集，默认服务商 DeepSeek（`https://api.deepseek.com`）、模型 `deepseek-v4-flash`，并经 `LlmProfileDraft` 与 `LlmProviderCatalog` 管理服务商预设、上下文窗口和推理强度；档案存于 `llm_profiles` 表（v18 新增 `providerId`/`contextWindow`/`reasoningEffort`/`explainReasoningEffort`），API Key 按 `(providerId, 归一化 apiBase)` 另存于 `llm_credentials`（v19；新配置/切模型自动回填，同服务商只填一次，不跨服务商/主机复用），远程模型列表按 `(providerId, apiBase, modelId)` 缓存在 `llm_provider_models`（v20；无缓存回退内置目录）；`llm_profiles` 于 v21 新增 `reasoningEffortCustom` / `explainReasoningEffortCustom`（未知模型手动推理强度原值，空 = 默认，已知模型为空）。服务商配置好 Key 后其下全部模型可直接切换（`switchActiveModel` 不新建配置、不改 Key/服务商/采样参数）；新建服务商页不展示翻译行为与高级参数；模型推理元数据无法确定时例外，仅显示「翻译推理强度」/「解释推理强度」手动推理行（模型族推断/通用档位单选含「关闭」+ 自定义原值）。推理档位由模型元数据决定，元数据缺开关/档位时按模型名族推断补全（强制思考模型如 GLM-5.3 不显示「关闭」）；`LlmProviderCatalog.isReasoningUnknown` 为真时用 `LlmManualReasoningField` 按模型名族推断档位或通用档位单选（含「关闭」/「开启」与标准档位）并保留自定义原值输入，手动原值支持 `关闭/none/off`、`开启/on`、`默认/default` 等别名并规范化存储，经 `LlmReasoningParams` 按方言下发；`LlmReasoningParams` 对历史/外部传入的 GLM-5.3 OFF 省略 `thinking` 字段而不下发 `disabled`；档位标签 `Minimal/Low/Medium/High/XHigh/Max` 不翻译。内置服务商（非 `LlmProviderCategory.CUSTOM`）名称恒为服务商预设名：草稿 `withName`/`toProfile` 忽略改名，列表与删除确认按 `profileDisplayName` 展示；仅自定义服务商（`custom-openai`）保留用户填写的自定义服务商名（编辑页「服务商名称」行内直接修改，无单独「配置名称」行）。
- `nightMode` 不属于 `ReadingSettings`，而是独立存于 `SettingsRepository`（DataStore key）并映射到 `ReaderUiState.nightMode`。

## EPUB 导入（ADR-002）

- 导入时一次性解包为「`\n\n` 分段纯文本章节」入库，与 TXT 同契约，不保留 `.epub` 原文件；切章 TOC（ncx/nav.xhtml）优先、spine 兜底，同文件多锚点按 fragmentId 切块，TOC 父节点映射 `section`（卷），首个 TOC 条目前的 spine 页归「卷首」、之后归「书末」；检测到 `META-INF/encryption.xml` 直接报 DRM 错误；图片资源 manifest 声明 + zip 扫描兜底（转制书常漏声明）。
- 内容全空的结构章（纯封面页产生的空卷首）导入时剔除；「卷首/书末」占位标题随书籍原文语言本地化（见 `CONTEXT.md`）。

## 外部打开导入

- `MainActivity` 以 `singleTop` 注册 `ACTION_VIEW`（content/file + MIME `text/plain`/`application/epub+zip`，以及无 MIME 的 `.*\.txt`/`.*\.epub` 路径兜底）与 `ACTION_SEND`（仅 TXT/EPUB 类型）；`ExternalOpenIntent` 负责 URI 提取（VIEW data / SEND `EXTRA_STREAM` / ClipData 兜底）与去重指纹纯函数。
- URI 经 `ExternalOpenIntent` 提取后由 `AppNavigation` 先 `popBackStack` 回书架、`AppShell` 切回书架 Tab，再复用 `BookshelfViewModel.uploadBook(context, uri, autoOpenAfterImport = true)`——成功后 `pendingOpenBookId` 由 `BookshelfScreen` 消费并自动打开新书，失败则留在书架显示失败横幅。不要再建第二套导入解析。
- `BookshelfUiState` 的 combine 收集器只能 `update/copy` 书架数据字段，整体替换会清掉 `isLoading`/`shelfMessage`/`pendingOpenBookId` 这些瞬时状态。
- 同一 intent 重建后不得重复导入：`onSaveInstanceState` 保存已处理指纹，`onCreate` 指纹不同才派发。详见 `CONTEXT.md`「关键边界」。

## 书架分组

- 单分组归属：`books.groupId` 可空外键指向 `book_groups`，删除分组经 `ON DELETE SET NULL` 把书回落到未分组（不删书、不动译文与进度）。
- 筛选唯一判定是 `ShelfGroupFilter.matches`（`0`=全部、`-1`=未分组、正数=分组 id），分组 CRUD/顺序用 `BookGroupRepository`（`orderIndex` 由 DAO 事务整表重写）。
- `getBooksWithProgress()` 保持不加分组过滤——统计页与 Web 伴读继续展示全部书；筛选只在 `BookshelfViewModel` 内对全量条目做。新导入书默认未分组，导入成功后书架筛选回到「全部」。
- 不做多分组归属、分组封面/显隐与分组独立排序。

## 插图

- 插图以独立段落嵌入原文，唯一文本表示是插图链接 `![插图](vrimg://{bookId}/{fileName} {w}x{h})`（尺寸导入期解码后写入链接，排版不二次探测）；分页模式整图适配单页不跨页拆条带，滚动模式自然高度；插图块不可拆、不参与选词与原文气泡，双语两侧共用同一张图；渲染失败显示占位框，点击进入全屏预览（双指缩放/拖动，视觉叠加层不参与排版）。
- 插图尺寸口径与「卷首/书末」等用户可见规则见 `CONTEXT.md`。
- 翻译 prompt 跳过插图段内容（`buildUserPrompt` 保留编号但剔除链接，编号出现空洞），纯插图/空文本章节在 `TranslationCoordinator` 直接 start→complete 落 DONE，不调 API（详见 `docs/AGENTS-architecture.md`）。

## 封面与图片文件

- `BookImageStore` 负责 EPUB 插图/封面落盘（`files/books/{id}/images` 与 `files/covers`）、用户上传封面降采样 + EXIF 旋正、删书清理；封面解码统一走 `BookImageStore.loadCover(path, targetWidth)`（内存 LRU + 按目标宽降采样），`BookCover` 不再直接 `decodeFile`；统计页缩略图同样复用。
- 删除书籍时 `BookImageStore.deleteBookFiles` 同步清理 `files/books/{bookId}` 与 `files/covers/` 下 `{bookId}_` 前缀文件（内嵌 `{id}_embedded.jpg`、用户 `{id}_{哈希}.jpg` 及残留 `.tmp`）；书架封面 `coverPath` 为空回退程序化渐变占位。删书保留 `reading_time_daily` 历史行（统计仍计入累计/按天，书架计数与最近阅读只看现存书），不要加回级联外键或删时长逻辑。
- 封面来源与命名：EPUB 内嵌封面落 `{id}_embedded.jpg` 且导入后不改写，充当「恢复原封面」的备份；用户上传封面（书架长按菜单，SAF `image/*`，零权限）经最长边 1600 降采样 + EXIF 旋正后落 `{id}_{内容哈希}.jpg`。**文件名带哈希是刻意的**：书架 `BookCover` 的 `produceState` 以 path 为 key，同名覆盖不会重新解码；也因此 `deleteBookFiles` 必须按全名前缀（而非 `nameWithoutExtension` 相等）匹配。
- 「恢复原封面 / 移除封面」的唯一判据是 `BookImageStore.canRestoreEmbeddedCover`（当前是用户封面且备份存在），UI 与 ViewModel 共用。

## 词典

- 词典查询走 `DictDatabase.lookup`（IO 线程，`ReaderViewModel.lookupDictWord` 入口）；词条小写存储 + 查询小写归一，`WHERE word = ?` 命中 BINARY 主键。
- 资产 `assets/dict/ecdict.dict` 是 gzip 预压缩 SQLite：AGP 会解压 `.gz`，故用 `.dict` + `noCompress` 原样打包；首次查词解压到 `databases/ecdict.db`（按 gz 头携带的期望尺寸判断是否需要更新）。词典库构建与 `--keep-all` 见 `docs/AGENTS-build.md`。
