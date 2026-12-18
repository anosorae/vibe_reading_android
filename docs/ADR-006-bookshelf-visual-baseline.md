# ADR-006 — 书架视觉基线

- 状态：已被取代（2026-12 方案 A · 晴空 iOS 极简；当前视觉规范见 `app/src/main/java/com/vibereading/app/ui/AGENTS.md`「UI 设计系统」）
- 日期：2026-09-16
- 触发：按设计稿重做书架页与 App 底栏的视觉；需要一份可复核的度量/取色来源，以及「设计稿要求」与「本项目硬约束」冲突时的裁决记录。

## 背景

设计稿是一张 821×1916 的整机效果图，画的是书架页（品牌头、排序行、3 列书卡、页脚引文+插画、悬浮底栏）。它是**图像模型出的稿**，不是可导出标注的 Figma 文件，因此有两类问题必须先处理：

1. **度量只能反推。** 稿子没有标注。但它是按真实机型框出图的 —— 用系统手势条这个硬常量（108×4dp）反推得到 **2.0 px/dp**，与其他独立线索（3 列宽度守恒、卡片圆角轮廓、CJK 字形墨迹宽高比）互相印证，于是每个尺寸都能写成「设计稿像素 ÷ 2」。
2. **稿子本身不自洽。** 证据：三列实测宽度 245/232/237px（等宽网格应为同一值）；6 张卡片里 5 张有「作者：xxx」而行首那张没有；封面里的书名小字是乱码（`NORRELDVIGE`）。所以「1 比 1」被定义为**结构 + 配色 + 比例对齐**，而不是逐像素复刻：网格归一化为等宽，稿子的笔误不跟。

另有一处**硬冲突**：稿子的强调色 `#1091D2` 当正文文字用只有 **3.2:1**，而本项目 `Color.kt` 把「强调色会被当文字用（排序栏、分区标题、选中态标签）」写成了 ≥4.5:1 的硬约束。设计稿的观感要求与本项目的可访问性门槛不能同时满足，必须选一边。

## 决策

### D1 度量取实测值，网格按可用宽度推列

所有版面常量集中在 `ui/bookshelf/ShelfMetrics.kt`，每个值都标注了它在设计稿上的像素来源。列数由可用宽度推（手机保底 3 列），410dp 屏上落到 3 列 × 118.7dp，与设计稿实测 119dp 吻合；封面高度 = 列宽 ÷ 0.6919（设计稿 238×344）。**不按屏高反推封面高度** —— 平板上一屏 3 行会把封面拉成方块。

### D1b 设计稿的页脚插画改作书架常驻背景

设计稿把引文与插画放在书卡之后（要滑到列表末尾才看得见）。改为**固定在内容区底部的通栏背景**：书卡从上面滚过去，插画始终可见；引文文字（三行中文 + 短横线 + 英文副题）整块删掉。410dp 屏上它占 219dp 高，正好是设计稿里页脚那一带的尺寸，且 6 本书（两行）时插画完整不被遮挡。

三个必须记住的点：

- **不能用 `ContentScale.Crop` 铺满整屏。** 资产宽高比 1.87、屏幕 0.45，按屏高缩放后横向只剩中间约 24%，而书和植物都在画面右侧，会被裁光。贴底通栏是唯一保住构图的做法。
- **高度要夹在 160–260dp。** 所有尺寸都由宽度推出，横屏（宽 ~900dp）通栏会推出 480dp，吃掉一半屏幕。
- **锚点是「内容区底部」，不是「屏幕底部」。** AppShell 的 Scaffold 会把悬浮底栏的高度作为 innerPadding 传给书架页，所以插画停在底栏上沿——这与设计稿一致（稿子里插画带的下边界 1754px 正好是底栏上沿 1755px）。**不要**为了让插画钻到底栏下面而让它绕开这份 padding。

插画的上下缘做了 alpha 渐隐，所以它能只存一份位图就跟着 6 套强调色走；深色模式不画插画（一张浅色水彩套在深底上只会变成发白的矩形）。

### D2 强调色不照抄设计稿，其余取实测值

黛蓝（默认档）浅色改 `IndigoColors`：`Cream` `#F4F8FC→#EEF6FE`（页面底色）、`ContainerLow →#F6FAFE`（卡片/悬浮底栏）、`ContainerHigh →#E4EEF8`（圆钮/进度槽）、`Charcoal →#0A1E33`（主文字墨色：设计稿是深藏青，不是暖黑），全部取自设计稿实测。

唯一偏离的是 `Accent`：设计稿的 `#1091D2` 在 `#EEF6FE` 上只有 3.2:1，取 `#08759F`（4.75:1）—— 比原 `#0879AD` 只深 4%，肉眼几乎同色，但当 `primary` 被当正文文字用时达标。**这张稿子以后若再改配色，同样的冲突会重现，按此例处理。**

### D3 书架有独立的字号刻度

新增 `ui/bookshelf/ShelfTypography.kt`。字号是**从字形墨迹反推**的（拿纯汉字标题按「n 个汉字 = n em、墨迹约 0.92 em」解 em，再用墨迹高度交叉验证），得到卡片标题 ≈9.4sp、次要行 ≈8.5sp、品牌名 ≈28.6sp，统一向上取整半档。

刻意不并进 `AppTypography`：那 10sp/9sp 两档是为了 3 列密排卡片，而 `AppTypography` 是全局共享刻度 —— 把 `titleSmall`/`labelSmall` 压下去会连带缩小设置页分区标题、阅读器章节标签和各类对话框。共享刻度只承载「全 App 应一致」的字号，书架这种密度驱动的局部刻度单独放。

### D4 不加作者行

设计稿 6 张卡片有 5 张显示「作者：xxx」，但 `Book`/`BookEntity` 没有 author 列，且 **ADR-002（EPUB 导入）D6 明确否决过作者列**（OPF `dc:creator` 丢弃）。本轮不碰数据层，卡片版面即设计稿中行首那张**无作者卡**的形态。新增 author 列（Room v15→v16 + EPUB 读 `dc:creator` + TXT 修正入口）是独立任务，可另开 ADR 推翻 ADR-002 D6。

### D5 顶栏两个圆钮，导入仍是 FAB

稿子右上只有「搜索」和「列表切换」两个圆钮，且没有 FAB。设置圆钮删掉（它就是底部「我的」Tab，两个入口重复）；FAB 保留（导入是 App 主入口，稿子里没有更像漏画而不是决策）。布局切换图标画的是「切过去会变成什么」。

### D6 底栏是自绘悬浮胶囊，不是 M3 `NavigationBar`

设计稿的选中态是**包住图标和文字**的浅蓝胶囊，而 M3 `NavigationBarItem.indicator` 只包图标；底栏本身也是左右留白 + 圆角 + 投影的浮动条，不是通栏。自绘能同时拿到两点，且不必和 `NavigationBarItem` 的固定高度博弈。底部留白用 `LocalStableSystemBarInsets` 而不是 `WindowInsets.navigationBars`：从阅读器（沉浸式，系统栏归零）返回时后者会先塌成 0 再弹回，底栏会跳一下。

### D7 顺带修掉两处既有布局 bug（与视觉基线无关，但挡住 1:1 对齐）

1. `BookshelfTopBar` 用整份 `stableInsets` 做 `windowInsetsPadding`，**把导航栏高度也算进了 topBar**；Scaffold 拿 topBar 的实测高度当 `innerPadding.top`，于是整个书架下推一个导航栏（实测 53dp）。改为只吃 `Top + Horizontal`。
2. `AppShell` 的 Scaffold 用默认 `contentWindowInsets`，与各 Tab 页面自己的 `stableInsets` 叠加 —— 顶部多算一个状态栏（实测书架品牌名被顶到 134dp，基线是状态栏 + 22dp）。改为 `WindowInsets(0)`，顶部留白统一由各 Tab 页面处理。

### D8 `check_theme_contrast.py` 覆盖 PaletteSchemes.kt（补盲区）

脚本原先只能解析 `Theme.kt` 里 4 套直接写 `lightColorScheme(...)` 的方案，而 `PaletteSchemes.kt` 里的 8 套（黛蓝/苔绿/藕荷/青简 的亮暗）走的是 `lightPaletteScheme(...)` 构造器，**一直是检查盲区**。扩展后立刻暴露一处既有不达标：黛蓝 `secondary` 只有 4.17:1（`#547B91` 在浅底上当文字），改为 `#4A6F85`（4.93:1）。现在 12 套方案的角色完整性与全部对比度对都纳入 CI 前的例行检查。

## 后果

- 改 `IndigoColors` 会影响**使用黛蓝档的所有页面**（黛蓝是默认档），不只书架。
- 书架新增字号改 `ShelfTypography`，不要动 `AppTypography`；两者刻意分开，改错会把别的页面一起缩了。
- 页脚插画是仓库里唯一一张位图资产（`res/drawable-nodpi/shelf_backdrop.webp`，10KB），依赖脚本外的裁切流程：从设计稿裁 821×438、按行左右插值抹掉烧进图里的引文文字、上下加 alpha 渐隐。设计稿若更新，这张图要按同样步骤重做。
- 底栏样式改动影响三个 Tab（共享 chrome），不只书架。
- 稿子里的乱码封面字、`《》`外的作者行、不等宽列都**不要**去「修」成设计稿的样子 —— 那是图像模型的笔误，不是规格。

## 附记（2026-09 全局设计规范取代本稿取色）

书架**度量基线**（15dp 边距、3 列密排、卡片/徽标/底栏刻度、`ShelfTypography` 字号）继续有效；但本稿记录的**取色**已被全局设计规范（Modern Minimal + iOS-inspired + Soft Card UI，见 `app/src/main/java/com/vibereading/app/ui/AGENTS.md`「UI 设计系统」）取代：黛蓝档改为背景 `#F6F9FC`、卡片纯白、主文字 `#101828`、分隔线 `#E7EDF4`、主色 `#0A84FF`（按 D1 同一先例加深为 `#0A6FDE`）。书架与底栏经 colorScheme 自动继承新取色，无需单独调整。

## 附记（2026-12 工程门禁与口径同步）

- 当前视觉规范仍以 `app/src/main/java/com/vibereading/app/ui/AGENTS.md` 方案 A 为准；旧密排 / 背景插画不再恢复。
- `tools/check_ui_convention.py` 改为源码清洗（注释/字符串）后匹配，并新增 `TopAppBar` 变体、`DetailPageHeader` subtitle、非 reader `OutlinedButton`、原始 `DropdownMenu` 守卫；通用控件最小触控目标 48dp，`AppAlertDialog` 内容可滚动/按钮 48dp，`AppBottomSheet` 固定 `contentWindowInsets`，二级页/表单加 `imePadding`。
- `tools/check_theme_contrast.py` 新增 5 套 accent 浅/深 primary 互不相同、`FunctionalColors` 非文字图形在 5 套浅/深卡片表面 ≥3:1（淡色档作图标圆底另核对前景）与 `Theme.kt` accent 分支接线校验；`tools/check_log_convention.py` 补充复杂 `runCatching { ... }.getOrNull()` 守卫。
- CI（`.github/workflows/ci.yml`）在构建与单测前运行三个检查器及 `python -B -m unittest discover -s tools -p 'test_check_*.py'`。
