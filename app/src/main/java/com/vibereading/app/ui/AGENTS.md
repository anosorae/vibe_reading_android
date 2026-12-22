# AGENTS.md — UI 设计系统（App 侧）

作用域：`app/src/main/java/com/vibereading/app/ui/`（`bookshelf` / `stats` / `settings` / `components` / `log` / `navigation` / `reader` / `theme`）。本文件是当前视觉规范唯一来源（2026-12 方案 A · 晴空 iOS 极简）；`docs/ADR-006-bookshelf-visual-baseline.md` 仅作历史记录，不要按旧稿恢复。根硬约束见 `AGENTS.md`；阅读内容 / 分页 / 选词规则见 `docs/AGENTS-reader.md`。

设计语言：**Modern Minimal + iOS-inspired + Soft Card UI**——冷白蓝底、纯白大圆角卡片、柔和低对比投影、系统蓝主强调 + 低饱和绿/橙功能色；强调留白、层级与克制的玻璃质感，避免传统 Android 设置页的密集工具感与满屏小字说明。

## 公共底座（不要另起样式）

- `ui/components/AppDesign.kt`：`AppLayout`（页面左右 20dp、卡片圆角 24dp、分组间距 14dp、行最小高 48dp、行左右 16dp、控件圆角 14dp、弹层顶部圆角 24dp）、`AppControlShape`、`AppSectionCaption`、`AppBottomSheet`、`AppSheetHeader`、`AppSheetActionRow`、`AppSheetDivider`。
- `ui/components/AppContextMenu.kt`：`AppContextMenu`（长按/更多操作的 iOS 风锚定浮层，靠近触发的书卡/列表行弹出，优先下方、空间不足翻上方并夹在安全区）、`AppContextMenuRow`（直接动作，最小 48dp，仅二级子菜单项传 `showChevron = true`）、`AppContextMenuSubHeader`（子页返回头，返回箭头 + 标题 + 书目，占两行与主菜单书本头同高）、`AppContextMenuOptionRow`（单选行，左 17dp 勾选列与主菜单图标列对齐，可选右侧数量）、`AppContextMenuDivider`、`AppDropdownMenu`（统一圆角与描边的下拉菜单）。
- `ui/components/AppAlertDialog.kt`：`AppAlertDialog`（居中紧凑确认弹窗，17sp 标题 + 13.5sp 正文 + 底部等宽双按钮；内容过高时标题/正文区滚动，按钮行最小 48dp；危险操作 `destructive = true` 用 error 色）。确认弹窗（含书架删书/修正原文语言/删除分组、规则列表删除等）必须走它；不要再直接用 M3 默认 `AlertDialog` 做确认弹窗。仅剩的 M3 `AlertDialog`（含输入/详情/导入预览）统一 24dp 圆角 + `appCardColor()` + 0 tonal/阴影。
- `ui/components/AppControls.kt`：`AppPageTitle`（一级页大标题）、`DetailPageHeader`（二级页紧凑导航头）、`GlassCircleButton`、`AppSegmentedControl`、`AppSwitch`、`IconCircle`。
- `ui/components/StepperValueInput.kt`：步进数值输入胶囊（整数/小数，支持负小数与独立草稿状态，失焦/IME 确认归一化）。
- `ui/components/AppCards.kt`：`SoftCard`（白卡 + 24dp 圆角 + 柔和投影；列表卡传 `PaddingValues(0)`，由行控制左右 16dp 与通栏分隔线）。
- **通用控件触控与语义**：分段控件、玻璃圆钮、步进器、菜单行、色点、列表更多、排序胶囊等最小触控目标 48dp；开关行整行 `toggleable`（`Role.Switch`），自定义选项/分段/胶囊具备 `selectable`/`Role` 语义。
- 新增 App 侧 UI 只能组合这些组件与 `MaterialTheme.colorScheme.*`；禁止直接写 `Color(0x...)`（`ui/theme/` 与 `BookCover` 封面插画色板除外），禁止 `TopAppBar` 及其变体（`CenterAlignedTopAppBar`/`MediumTopAppBar`/`LargeTopAppBar`），`SettingsDetailScaffold`/`DetailPageHeader` 调用不得传 `subtitle`，App 侧底部弹层必须用 `AppBottomSheet`（`ui/reader/` 的暖纸弹层与 `AppDesign.kt` 自身除外），非 reader 禁止 `OutlinedButton`，原始 `DropdownMenu` 只允许出现在 `AppContextMenu.kt` 的 `AppDropdownMenu` 定义内（其余统一用 `AppDropdownMenu`）。以上由 `tools/check_ui_convention.py` 守卫（先清洗注释/字符串再匹配）。

## 一级页（书架 / 统计 / 设置）

- 左上角只放大标题 `AppPageTitle`（34sp 粗体 + 由 `AppPageTitle` 统一），标题下**禁止副标题/说明小字**。
- 「设置」页每张分组卡片上方允许且只用 `AppSectionCaption` 一行小字（外观 / 翻译与 AI / 阅读与工具），卡片内只放纯列表行（48dp 行高 / 16sp 标题 / 13.5sp 右侧值 / 末端 18dp 箭头），不挂行内说明小字。必须解释的说明收进二级页或弹窗。
- **「设置」页底部身份卡（关于入口）**：必须复用桌面自适应图标的 `ic_launcher_background` + `ic_launcher_foreground` 图层，按圆角方形（22%）裁切并按中心 72dp 视口取景（108dp 画布放大 108/72 倍，复现桌面图标观感），加极细边界/软投影托底，**禁止用主色渐变块 + 单色书本标另画假图标**（`ic_brand_mark` 已删除，不要恢复）。紧凑行 = 44dp 真实图标 + 16sp 半粗体「译读」+ 右侧 13.5sp「版本 x.y.z」+ 18dp 箭头（与设置行同结构）；关于页品牌头（`showTagline = true`）用 Apple 式居中品牌块：68dp 图标 + 20sp 应用名 + 13sp 标语 + 12sp 版本，不另加渐变装饰。
- 色板（默认档黛蓝 `IndigoColors`，落进 M3 角色而非硬编码）：背景 #F6F9FC、卡片纯白、主文字 #101828、次级文字 #5C6F8F、分隔线 #E7EDF4、描边 #667A99；主色规范值 #0A84FF 因正文对比度门槛（≥4.5:1）同色相加深为 **#0A6FDE**，次级文字 #667A99 同理加深为 #5C6F8F（先例与理由见 `Color.kt` 注释）。绿/橙功能色用 `FunctionalColors`（仅作非文字图形/图标圆底，不用于正文文字；须在 5 套浅/深卡片表面 ≥3:1，文字改用主题色）；5 套 accent 各有独立深色 colorScheme，浅/深 primary 各自互不相同（`check_theme_contrast.py` 校验）。
- **书架**：网格与列表共用**同一套无白卡语言**，封面直接落在页面上（无白卡容器、无背景插画），靠留白与字号层级而非进度条、彩色数字和分隔线组织信息；度量唯一来源 `ShelfMetrics`（页面左右 20dp、列间距 14dp、行间距 26dp、封面宽高比 108:152、封面圆角 10dp；列表行 52dp 宽封面 / 8dp 圆角、上下 14dp 留白、图文间距 16dp、无分隔线）。**网格卡片**下只保留两行书名（14.5sp 中黑）与一行 12sp 次要色进度小字（`N/M 章` / `共 M 章` / `已读完` / `尚未开始`），不画进度条与主色百分比；**列表行**是平面 inset 行（不套带投影厚卡），三行文字（17sp 书名 / 13sp 当前章 / 12sp 进度说明 `已读 N/M 章 · P%`），行尾 ⋯ 垂直居中；封面阴影克制（网格 4dp、列表 2dp）；`ShelfTypography` 局部刻度（网格 14.5sp 书名 + 12sp 次要行、列表 17sp/13sp/12sp、底栏 10.5sp），替代旧版 8.5–9.5sp 极小字。封面右上角不放浮层 ⋯ 按钮（长按卡片与列表行尾 ⋯ 承担操作入口）。占位封面自适应尺寸：大封面显示书名，小缩略图（列表/统计 <64dp）改用书本图标，不塞被折断的极小书名。排序/分组筛选是**无描边、无投影的浅灰胶囊**（34dp 高、48dp 触控热区），展开态顶部留白 7dp + 胶囊居中余量 7dp 使胶囊视觉顶边与统计页首张卡片顶边对齐（距顶栏 14dp）；向下滚动最初 28dp 内整行从 61dp 收紧到 48dp（顶部 7dp 与底部 6dp 留白收掉、胶囊视觉上提 7dp），网格与列表共用同一滚动进度，触控热区保持 48dp 不缩。书架滚动区底部余量必须额外让出 `NavFabSize + 16dp`，否则滚到底时最后一本书会被右下角 ＋ 按钮压住。
- **书架操作菜单（长按 / 列表行尾 ⋯）**：必须用 `AppContextMenu`（锚定浮层，宽 268dp、20dp 圆角），不要做全宽底部设置列表。内容 = 紧凑书本头（26dp 小封面 + 书名 14.5sp + 「N 章 · 已译 M 章」）+ 分组操作行（`AppContextMenuRow`，最小 48dp 行高、图标 17dp + 单行标题 14.5sp）+ `AppContextMenuDivider`；按「开始阅读 / 原文语言 + 移动到分组 / 封面相关 / 删除」分组，行内**不放副标题**，直接动作不带箭头，只有会展开子菜单的「本书原文语言 / 移动到分组」带细右箭头，删除用 error 色。**二级选择必须就地展开**（iOS UIMenu 子菜单）：同一锚点/同一卡片宽度与圆角，不打开底部弹层、不换遮罩；子页内容 = `AppContextMenuSubHeader`（返回箭头 + 子页标题 + 书名）+ `AppContextMenuDivider` + `AppContextMenuOptionRow`（分组：首行「未分组」+ 各分组，右侧 `N 本`；原文语言：中文原版/英文原版；选中项用主色勾选），返回键由 `AppContextMenu` 内容根节点聚焦后拦截 `Key.Back` 并通过调用方 `onBackPress` 回调决定层级：子页回主菜单，主菜单才关闭整个浮层（Popup 自带 `dismissOnBackPress` 无法区分层级，已禁用）。**位置锁定**：同一浮层的主菜单/子菜单必须共用主菜单首次定位的左上角（`ContextMenuPositionProvider` 缓存 `lockedTopLeft`），严禁按子页高度重新计算导致子菜单整卡跳动；仅当子页内容过高超出安全区时才做最小纵向避让。
- **统计**：头牌卡「本周阅读」在上（31sp 大数字 + `AppSegmentedControl` 7/30 天 + 柱状图 + 今日/累计/日均三列；「本周」= 周一至今天，7 天柱状图为周一至周日自然周，切到 30 天时标题联动「近 30 天阅读」并显示近 30 天滚动柱状图；0 秒显示「0 分」），然后「书库」一行四格（24sp 数字 + 5dp 轻彩圆点），最后「最近阅读」（封面缩略图 + 标题 + 进度说明 + 右侧主色百分比）；无底部统计口径小字。数据全部来自本地真实数据：`readingStatsOf()` 纯函数 + `ReadingTimeSnapshot`，与书架共用 `getShelfItems()` 与已读章节数算法；时长采集自 2026-09 起，此前历史为空、不估算补造。删书保留历史时长：删空书库且累计时长 > 0 时仍显示时长头牌卡并隐藏「书库」概览与「最近阅读」，仅无书且无历史时长才显示空态。双语覆盖率头牌卡与书库构成卡已按用户决策删除，不要恢复。

## 二级页（设置各子页 / 日志 / 关于）

必须用 `DetailPageHeader`（38dp 玻璃圆形返回钮 + 22sp 行内标题，即 iOS 从大标题页 push 后的 inline title），不挂副标题；`DetailPageHeader` 固定在顶部不随内容滚动，标题栏 `actions` 槽放页级动作（新建/保存文字动作，48dp 触控）；内容用 `SettingsDetailScaffold`（长列表用 `SettingsDetailLazyScaffold` 惰性列表）+ `SettingsSection`（可带 `AppSectionCaption` 标题的白色卡片）与一级页同一套行高、字体、开关、输入框圆角（`AppControlShape`）与分隔线；表单/二级页加 `imePadding`；禁止重写一套大标题落地页头部或旧版 `OutlinedButton`/原始 `DropdownMenu`/粗描边卡片。LLM 配置的共享分组控件（`LlmGroupSection`/`LlmGroupCard`/`LlmFieldRow`/`LlmChoiceRow`/`LlmActiveModelRow`/`LlmProviderPickerPanel`/`LlmModelPickerPanel`/`LlmActiveModelPickerPanel`）统一在 `LlmPanels.kt`，阅读器弹层经 `LocalLlmCardStyle` 套暖纸哑光卡，不复制第二套表单；新建服务商页只保留服务商/模型/连接凭证/上下文与输出/测试连接，不渲染翻译行为与高级参数；内置服务商直接用服务商名；自定义服务商在「服务商名称」输入行直接改名（行尾「更换」仍打开服务商选择页），不存在单独的「配置名称」行；推理强度在元数据可确定时用 `LlmChoiceRow` 展示档位（元数据缺开关/档位时按模型名族推断补全，强制思考模型不显示「关闭」）；元数据无法确定时（未知模型/未声明支持）统一用 `LlmManualReasoningField` 展示模型族推断档位或通用档位单选（含「默认/关闭/开启/Minimal~Max」）并保留「自定义…」原值输入（编辑页、设置概览、阅读器弹层同口径；新建服务商页仅在元数据无法确定时显示这两个手动推理行，仍隐藏其它翻译行为与高级参数），档位标签 `Minimal/Low/Medium/High/XHigh/Max` 保留英文不翻译。

## 底部弹层

App 侧统一 `AppBottomSheet`（白底 + 24dp 顶部圆角，固定 `contentWindowInsets` 仅保留底部安全区，避免 M3 1.4 sheet 测量反馈抖动）+ `AppSheetHeader`（17sp 半粗体 + 12.5sp 说明）+ `AppSheetActionRow`（15.5sp 单行标题，最小 48dp）+ `AppSheetDivider`；分组管理面板（从排序/分组下拉的「管理分组…」进入）行收成单行标题 + 行尾 `N 本` + ⋮ 菜单；不要用默认 M3 `ListItem` 与 16dp 小圆角弹层。书籍长按/更多操作以及其下的移动分组、原文语言选择全部走 `AppContextMenu`（子菜单就地展开），**不要再为这两个二级选择开底部面板**。

## 三栏导航与玻璃底栏

（`ui/navigation/LiquidGlassNav.kt` + `ui/navigation/AppShell.kt`）Tab 内容铺满整屏，API 31+ 每帧 record 进 `rememberGraphicsLayer`（26–30 不创建离屏录制，直接降级为加深色调、不透出背景），玻璃容器用 `RenderEffect` 把这份离屏内容模糊后垫在自身下面，再叠乳白渐变色调、顶部镜面高光与 1dp 边缘高光；玻璃色调不透明度以「不透出半截书名/进度」为准，投影保持低对比。选中态 = 位置直接跟随 `PagerState` 实时页偏移滑动的浅蓝半透明胶囊 + 主题蓝图标文字；「＋」上传入口收在 AppShell，是与底栏同材质的蓝色玻璃圆形按钮（54dp，`ShelfMetrics.NavFabSize/NavFabCorner`，图标色用 `onPrimary` 保对比度）。**底部渐隐**：AppShell 在捕获层内部（`AppTabPager` 之上、玻璃栏之下）画一层从透明到 `colorScheme.background` 的底部渐隐，内容在到达玻璃栏前先淡成页面底色，避免书名/进度从玻璃栏后透出半截；该渐隐必须画在捕获层内部，否则玻璃栏取到的离屏内容不含渐隐；渐隐高度与各页 `bottomChromePadding` 对齐（底部系统栏 inset + 12 + 52 + 16）。各页滚动容器以 `bottomChromePadding`（12dp 手势区距 + 52dp 条高 + 16dp 呼吸）预留滚动余量；书架页由 AppShell 额外叠加 `NavFabSize + 16dp` 避开悬浮 ＋ 按钮。三栏内容由 `AppTabPager`（`HorizontalPager`）承载：左右滑动与底栏点按共用同一个 `PagerState`，不要再加第二套 Tab 状态或 `when(selectedTab)` 页面切换。

## 系统栏图标明暗

统一由 `ui/theme/Theme.kt` 的 `applySystemBarAppearance` + `SystemBarOverride` 管理（`applySystemBars` 负责栏底色与图标明暗，同时写 `WindowCompat` 与 API 30+ `appearance` 位）。阅读器组合中经 `SystemBarOverride` 接管栏底色与图标明暗，其余页面跟随全局主题；`VibeReadingTheme` 在首次组合 attach 后、`ON_START/ON_RESUME` 重写（优先当前 override）；`MainActivity` 在品牌页结束（`brandVisible=false`）且无 override 时补强。不要新增分散的 `systemUiVisibility` 或只写旧标志——部分 Android 15 设备在品牌页结束、切其他 App 返回、`show()` 后会清掉 `appearance` 位，表现为浅底白色图标看不清。

## 阅读器是独立视觉世界（纸面 + 赭色 chrome），不随全局主题 accent 变化

- chrome 表面（顶/底栏表面与文字、目录抽屉、状态面板）用 `ReaderChromeColors`（只跟阅读背景深浅走）；正文卷名（`ReadingChapterTitle` 的 section，滚动/分页/仿真位图三条路径共用）与目录/弹窗/打开过渡的强调色用 `ReaderPalette.accent`（赭色系），**禁止让卷名取 `MaterialTheme.colorScheme.primary` 或经参数另传 accent**——仿真位图 `renderPageBitmap` 只从 `palette.accent` 取色，曾因两条接线取色源不同导致翻页时卷名变色跳变。标题/卷名样式同样只从 `PageStyle.resolvedSectionStyle()`/`resolvedTitleStyle()` 取（不做两端对齐），禁止在 `ReadingChapterTitle` 里另行 copy textAlign 或复用正文两端对齐。
- **交互强调控件例外**：顶栏中英文切换选中态用 `themeAccent`（= `MaterialTheme.colorScheme.primary`，用户选的主题色）——「表面固定、强调个性化」。注意同一主题色在阅读器的**暖米纸面**上比 App 冷白卡片上显深，所以选中胶囊过 `readerControlAccent()`（深色强调色向白提 16%，粉彩与深色阅读底保持原值）再上色。底栏整条（「目录/翻译/重翻/设置」四按钮、章节滑块、上一章/下一章）统一 chrome 次级灰（`ReaderChromeColors.mutedText`），不随主题 accent，保持 chrome 中性。
- 阅读页内三个大弹窗（目录/阅读设置/翻译配置）整体包在 `ReaderSheetTheme(isDark)` 里：容器与内部 M3 控件全部换成固定的原木暖纸配色；App 侧同组件仍跑 `VibeReadingTheme`，一份代码两套皮肤。阅读器内部弹层不走 `AppBottomSheet` 规则。
- 目录抽屉全展开打开（`rememberModalBottomSheetState(skipPartiallyExpanded = true)`），列表右侧 `CatalogScrollbar` 常驻可拖动；滚动条/气泡只用 `ReaderChromeColors`（`mutedText`/`divider`/`pillBg`/`text`，不取全局 accent），手势热区 24dp 只占右缘，不挡章节行主体点击。

## 共享 UI 概念与入口

- 颜色用 `ReaderPalette`；**全局主题强调色用 `MaterialTheme.colorScheme.primary`**（禁止按 `AppAccent` 手工重算——深色档会拿到浅色 token；也禁止把 accent 当参数层层穿透）；**主题深浅用 `LocalIsDarkTheme`**（不是 `isSystemInDarkTheme()`）。圆角与排版刻度用 `MaterialTheme.shapes`/`AppTypography`（**书架 3 列密排卡片的局部字号刻度是刻意的例外，用 `ShelfTypography`**）。
- 章节状态颜色/提示用 `chapterStatusColor`/`chapterStatusHint`（必须传「自己所在那层表面」的深浅：阅读器正文与目录抽屉等阅读页内表面按阅读背景深浅（`ReaderBgPresets.isDark` + nightMode 折算），仍挂在 Material 主题上的表面才用 `LocalIsDarkTheme`）。
- 书架版面度量用 `ShelfMetrics`（列数/列宽/已读章节数/百分比/进度文案等纯函数都在这里，不要在 Composable 里另算）；书架进度用 `BookShelfItem.progressOf`；书架分组筛选用 `ShelfGroupFilter.matches`。
- 统计页聚合用 `readingStatsOf`（本周=周一至今天，7 天图为自然周，30 天为近 30 天滚动窗口），阅读时长展示格式用 `formatReadingDuration`/`formatStatsStartDate`。
- 阅读背景档位用 `ReaderBgPresets.all`/`isDark`；阅读器 chrome 固定配色 `ReaderChromeColors` 与弹窗皮肤 `ReaderSheetTheme`（阅读器强调色 `ReaderPalette.accent`、跟主题的交互强调色 `themeAccent`，底栏控件过 `readerControlAccent` 提亮）；系统栏明暗用 `applySystemBarAppearance` + `SystemBarOverride`。
- App 外壳设计底座：布局 token/弹层 `AppDesign.kt`（`AppLayout`/`AppSectionCaption`/`AppBottomSheet`）、锚定上下文菜单 `AppContextMenu` 与统一菜单行 `AppContextMenuRow`/下拉菜单 `AppDropdownMenu`、一级大标题 `AppPageTitle`、二级紧凑头 `DetailPageHeader`、内容卡 `SoftCard`、胶囊开关 `AppSwitch`、分段控件 `AppSegmentedControl`、玻璃圆钮 `GlassCircleButton`、图标圆底 `IconCircle`、步进器 `StepperValueInput`、确认弹窗 `AppAlertDialog`。
- 共享 Composable 优先复用 `ReadingChapterTitle`、`ReadingParagraphItem`、`BilingualParagraph`；新增视觉差异应通过参数表达，而不是复制组件。
- 设置入口遵循 `CONTEXT.md`：阅读器内唯一入口；高级选项包含页边距、字间距、首行缩进、两端对齐、页眉/页脚间距；字体有系统字体、内置开源字库（点击下载）和 SAF 导入字体（仅中文槽）。全局设置页只放主题、翻译配置、翻译参数、Web 伴读服务、调试（日志）和关于，不重复阅读排版项。
- 目录只从底部栏中央进入；顶栏不增加目录按钮。
- 全局主题由 `ThemeSettings` 驱动，阅读器背景/正文颜色由 `ReadingSettings`、`ReaderBgPresets`、`ReaderPalette` 独立控制。
