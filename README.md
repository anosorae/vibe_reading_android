<div align="center">
  <img width="120" height="120" src="app/src/main/res/mipmap-xxxhdpi/ic_launcher.png" alt="译读 / VibeReading" />
  <h1>译读 / VibeReading</h1>
  <p><strong>为英语学习而生的双语 TXT / EPUB 阅读器</strong></p>
  <p>导入本地书籍，逐章调用你自己的 LLM 生成译文（中文书译英、英文书译中），在中文 / 英文模式间自由切换。</p>
  <p>
    <img alt="Android" src="https://img.shields.io/badge/Android-API%2026%2B-3DDC84?logo=android&logoColor=white" />
    <img alt="Kotlin" src="https://img.shields.io/badge/Kotlin-2.1-7F52FF?logo=kotlin&logoColor=white" />
    <img alt="Compose" src="https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?logo=jetpackcompose&logoColor=white" />
    <img alt="License" src="https://img.shields.io/badge/License-CC%20BY--NC%204.0-lightgrey.svg" />
  </p>
  <p>
    <a href="#features">功能特性</a> ·
    <a href="#screenshots">界面截图</a> ·
    <a href="#build">快速开始</a> ·
    <a href="#tech">技术栈</a> ·
    <a href="#privacy">隐私与免责声明</a> ·
    <a href="#thanks">致谢</a>
  </p>
</div>

> **免费 · 无广告 · 无追踪 · 本地优先**：没有开屏、推送与账号系统，书库、进度、词典与 LLM 配置都保存在本机；翻译和解释能力由你自己配置的 LLM API Key 提供，成本透明可控。

<a id="features"></a>
## ✨ 功能特性

### 双语阅读与 LLM 翻译

- **TXT / EPUB 导入** — 通过系统文件选择器导入本地 TXT 或 EPUB 书籍，自动按章拆分；也可从微信等其它应用用「用其他应用打开 / 分享」直接交给译读导入，成功后自动开始阅读。
- **多服务商 LLM** — 内置 DeepSeek、OpenAI、Anthropic Claude、Google Gemini、OpenRouter、Groq、xAI、Mistral，以及 OpenCode / 国内主流 Coding Plan 与开放平台预设；支持自定义 OpenAI 兼容端点、自动拉取模型列表、按服务商记忆 API Key、设置上下文窗口与最大输出 Token、配置翻译 / 解释推理强度。
- **SSE 流式翻译** — 逐章调用 LLM 流式接口（OpenAI 兼容 Chat Completions / Anthropic Messages），实时显示思考过程与译文进度；`finish_reason="length"`、网络异常或取消都不会被保存为成功译文；支持章节重译、取消与「提前翻译下一章」。
- **方向随原文语言** — 译文方向由书籍原文语言决定（中文书译英、英文书译中），可与显示模式独立切换；英文原版书在两种模式下都翻译当前章。
- **双语对照** — 中文 / 英文双模式自由切换；英文模式点击段落尾部气泡弹出中文侧文本（中文书=原文，英文书=译文），逐段与原文精确对应。
- **替换净化** — 正则 / 纯文本规则按序净化展示文本，支持分组浏览与重命名；文件、粘贴、网络链接（含 Legado 分享链接）导入都会先预览勾选再追加，不覆盖现有规则；规则只影响展示文本，不破坏原文偏移。

### 阅读体验与排版

- **五种翻页** — 滚动、平移、覆盖、无动画、仿真卷页（拖拽跟手 + 点按自动卷页）。
- **自研排版引擎** — 基于 `TextMeasurer` 的行级整页排版，中文逐字拉伸、英文调整词间距，底部对齐；仿真卷页位图与 Compose 页面视觉一致。
- **阅读定制** — 字号、行距、段距、页边距、字间距、首行缩进、两端对齐、5 种背景预设、夜间模式、单手模式；中/英文字体分体选择（系统默认、内置开源字库按需下载、自定义导入 TTF/OTF）。
- **EPUB 插图** — 正文插图内嵌展示，点击进入全屏预览（双指缩放 / 拖动），参与段落排版但不参与翻译与选词。
- **书内全文搜索** — 逐章增量返回结果、可随时停止，支持正则表达式与净化后文本搜索，命中内容高亮并可跳转到对应位置。
- **稳定进度锚点** — 阅读位置统一使用「章节 ID + 原文 UTF-16 偏移」，窗口重建、样式 / 模式切换、译文更新后都能精确恢复。

### 查词与学习

- **长按选词** — 长按定位词边界，拖动双端手柄扩展选区。
- **离线词典** — 内嵌 ECDICT 约 50 万词条的离线词典，无需联网即可查词。
- **AI 单词解释** — 结合上下文让 LLM 解释单词与短语，支持配置解释推理强度。

### 书架与统计

- **书架** — 列表 / 网格视图自由切换，按最近阅读 / 书名 / 上传时间排序与搜索，支持分组管理；书籍封面来自 EPUB 内嵌封面或用户上传图片，可随时恢复内置封面。
- **阅读统计** — 统计页汇总本周 / 近 30 天阅读时长、书库概览与最近阅读；阅读时长在阅读器前台且最近 2 分钟内有交互时按天累计（60 秒心跳落库，退出 / 切后台落盘余量），删除书籍后历史阅读时长仍保留在统计中。
- **本地数据** — 书籍、章节、译文、替换规则、阅读进度、分组、时长统计、LLM 配置与模型缓存全部保存在本机 Room / DataStore。

### 局域网伴读（Web 伴读）

- **手机开服务，电脑浏览器读** — 同一 Wi-Fi 下的电脑浏览器打开手机提供的地址，即可阅读手机书库中的书籍：书架、双语正文、插图、封面、目录与显示模式切换。
- **网页导入与进度同步** — 可在网页端拖入或选择 TXT / EPUB 导入手机书库（与 App 共用同一套流式导入链路，无单本容量上限）；阅读进度实时回写手机并与 App 共享；可在网页端对章节发起「翻译 / 重试」，不提供删书和 LLM 配置管理。
- **Token 鉴权** — 所有接口需要 Token（URL 参数、请求头或 Cookie 任一通道），首次开启自动生成并持久化，设置页可手动重新生成，旧地址立即失效。
- **轻量省电** — 内置 NanoHTTPD 服务默认监听 9700 端口；仅在浏览器访问或翻译进行时保持保活锁并使用低功耗 WiFi 锁，空闲约 2 分钟自动释放；JSON/HTML 支持 gzip 压缩，首页、封面、插图支持 ETag / 304 缓存，状态轮询按阅读场景自适应。

### 个性化与界面

- **主题系统** — 跟随系统 / 浅色 / 深色 × 黛蓝 / 苔绿 / 原木 / 藕荷 / 墨白 5 套强调色。
- **现代界面** — Modern Minimal 设计语言：大留白、无白卡平面列表、iOS 风格控件、液态玻璃悬浮底栏与三栏导航；阅读器拥有独立的暖纸哑光视觉与可收起工具栏。
- **纯本地无打扰** — 无广告、无推送、无统计 SDK、无账号系统。

<a id="screenshots"></a>
## 📱 界面截图

<table>
  <tr>
    <td><img src="docs/screenshots/bookshelf.png" width="200" alt="书架页" /></td>
    <td><img src="docs/screenshots/reader-zh.png" width="200" alt="双语阅读页" /></td>
    <td><img src="docs/screenshots/reader-toolbar.png" width="200" alt="阅读工具栏" /></td>
    <td><img src="docs/screenshots/statistic.png" width="200" alt="统计页" /></td>
    <td><img src="docs/screenshots/settings.png" width="200" alt="设置页" /></td>
  </tr>
  <tr>
    <td align="center">书架页</td>
    <td align="center">双语阅读页</td>
    <td align="center">阅读工具栏</td>
    <td align="center">统计页</td>
    <td align="center">设置页</td>
  </tr>
</table>

<a id="build"></a>
## 🚀 快速开始

### 环境要求

- **JDK 17**（必须；Android Studio 自带的 JBR/JDK 25 不适配当前 Gradle 配置）
- **Android SDK**：compileSdk 35，minSdk 26
- **Git**：版本号从 git tag 自动推导，确保仓库有 tag（如 `v0.1.6`）；无 tag 时回退为 `0.0.0-dev`

### Debug 构建

```bash
./gradlew.bat :app:assembleDebug
```

Debug APK 输出在 `app/build/outputs/apk/debug/`，按设备 ABI 选择安装（例如 x86_64 模拟器使用 `app-x86_64-debug.apk`，没有匹配设备时使用 `app-universal-debug.apk`）。

### Release 构建

Release APK 需要签名。签名信息优先从环境变量读取（CI），其次从 `local.properties` 读取（本地）。

**1. 生成签名密钥（首次）**

```bash
keytool -genkey -v -keystore release.keystore -alias vibereading \
  -keyalg RSA -keysize 2048 -validity 10000
```

将生成的 `release.keystore` 放到项目根目录。

**2. 配置签名信息**

在项目根目录 `local.properties`（已 gitignore）中添加：

```properties
keystore.path=release.keystore
keystore.password=你的密钥库密码
key.alias=vibereading
key.password=你的密钥密码
```

**3. 打版本 tag**

```bash
git tag v1.2.3
```

tag 格式为 `v` + 语义版本号。构建时会自动将 `v1.2.3` 转为 `versionName = "1.2.3"`、`versionCode = 10203`。

推送 tag 前先在本地跑完整门禁（含 Release 专属的 R8/ProGuard/lint/签名路径）：

```bash
python tools/ci_local.py --release
```

该脚本按 CI 顺序执行三项静态检查、检查器单测、Debug 构建、全量单测与 Release 构建；版本号由最近 git tag 推导，脚本会打印当前 tag 供核对。

**4. 构建 Release APK**

```bash
./gradlew.bat :app:assembleRelease
```

输出按架构拆分（开启 ProGuard 混淆）：

```
app/build/outputs/apk/release/app-arm64-v8a-release.apk
app/build/outputs/apk/release/app-armeabi-v7a-release.apk
app/build/outputs/apk/release/app-x86_64-release.apk
app/build/outputs/apk/release/app-x86-release.apk
app/build/outputs/apk/release/app-universal-release.apk
```

### 测试与静态检查

```bash
# 单元测试（Robolectric + JUnit）
./gradlew.bat :app:testDebugUnitTest

# 日志 / UI / 主题对比度约定检查
python tools/check_log_convention.py
python tools/check_ui_convention.py
python tools/check_theme_contrast.py

# 检查器自身回归测试
python -B -m unittest discover -s tools -p 'test_check_*.py'
```

CI（`.github/workflows/ci.yml`）在推送到 `main` 或 PR 时会依次运行三项静态检查、检查器单测、Debug 构建与全量单元测试；Release 由 tag 触发。本地可用 `python tools/ci_local.py` 一键复刻同一顺序，发版前加 `--release`。公开仓库日志需登录查看，workflow 失败时会把失败单测与 Release 构建日志尾部写成 check-run 注解，并支持在 Actions 页面手动重新触发 CI。本地与 CI 差异排查准则见 `docs/AGENTS-build.md`「本地与 CI 一致性」。

<a id="tech"></a>
## 🛠️ 技术栈与架构

| 层 | 技术 |
|---|---|
| UI | Jetpack Compose + Material 3 |
| 架构 | 单 Activity，MVVM（手工依赖注入） |
| 本地存储 | Room（当前 schema v22）+ DataStore Preferences |
| 网络 | OkHttp + SSE（自研流式解析）+ NanoHTTPD（Web 伴读） |
| 分页与渲染 | 自研行级排版引擎（`ReadingContent` / `ChapterPaginator` / `BookWindow`） |
| 异步 | Kotlin Coroutines + Flow |
| 解析 | jsoup（EPUB）+ 自研 TXT/EPUB 解析器 |
| 测试 | JUnit 4 + Robolectric + Compose UI Test + MockWebServer |

**核心设计**：

- `ReadingContent.fromChapter()` 是段落、标题、卷名、译文与原文范围的唯一来源，分页 / 滚动 / 渲染 / 位图共用同一套 `PageStyle`、`ReaderMetrics` 与 `BilingualParagraph`。
- 章节翻译任务由进程级 `TranslationCoordinator` 统一管理：同章互斥幂等、异章并行，切换章节或退出阅读器不会取消合法后台任务；流式状态与终态落库分离，数据库以 `translationRunId` 防止迟到写入污染新任务。
- 阅读进度只持久化 `chapterId + offset`，运行时页码仅由当前排版派生，不写回数据库。
- Web 伴读与 App 共用同一套内容解析、翻译协调器与进度语义，网页端无独立书库。

**开发文档**：

- [CONTEXT.md](CONTEXT.md) — 领域术语与用户可见边界
- [AGENTS.md](AGENTS.md) — 开发约束、构建与验证流程总览
- [docs/ADR-001-window-layout-model.md](docs/ADR-001-window-layout-model.md) — 分页窗口与排版模型
- [docs/ADR-005-web-companion-service.md](docs/ADR-005-web-companion-service.md) — Web 伴读服务
- [docs/AGENTS-build.md](docs/AGENTS-build.md) / [docs/AGENTS-architecture.md](docs/AGENTS-architecture.md) / [docs/AGENTS-reader.md](docs/AGENTS-reader.md) — 构建、架构与阅读器细则

<a id="privacy"></a>
## 🔒 隐私与免责声明

### 隐私与数据

- **本地优先**：书库、阅读进度、词典、统计与 LLM 配置均保存在设备本地，不设账号系统，也不收集阅读记录或使用行为数据。
- **API Key**：保存在本机 Room 数据库（按服务商 + API Base 记忆），不会上传到任何第三方服务器。
- **网络请求**：仅在用户触发翻译、单词解释、模型列表拉取、替换规则下载或内置字体下载时由设备直接访问对应的 LLM 服务商或下载源；选择的服务商或下载源适用其各自的隐私政策与服务条款。
- **Web 伴读**：仅在同一局域网内提供 HTTP 服务，所有接口需 Token 鉴权；服务由用户在设置页手动开启，可随时通过设置页或通知栏停止。

### 免责声明

- LLM 生成的译文、单词解释与推理内容由第三方模型产生，可能存在错误、遗漏或不准确之处，仅供学习参考；重要内容请核对原文，请自行判断并承担使用风险。
- 使用 LLM 服务产生的费用、配额以及需要遵守的服务条款由用户与所选服务商自行约定；请勿在配置中泄露你的 API Key。
- 本软件不提供、不内置任何书籍内容；用户应确保导入、翻译的书籍拥有合法使用权，并遵守所在地法律法规与版权规范。
- 文中提及的第三方服务商、模型与开源项目名称归各自权利人所有。

<a id="thanks"></a>
## ❤️ 致谢

感谢以下开源项目与社区提供的灵感与技术支持：

- [gedoor/legado](https://github.com/gedoor/legado) — 本地阅读、替换净化、阅读交互与内置 Web 服务的设计参考
- [Jetpack Compose](https://developer.android.com/jetpack/compose) / [Material 3](https://m3.material.io/) — 现代 Android UI 工具链
- [Room](https://developer.android.com/training/data-storage/room) / [DataStore](https://developer.android.com/topic/libraries/architecture/datastore) — 本地持久化
- [OkHttp](https://square.github.io/okhttp/) — 网络与 SSE 流式请求
- [Gson](https://github.com/google/gson) / [jsoup](https://jsoup.org/) / [NanoHTTPD](https://github.com/NanoHttpd/nanohttpd) — JSON、HTML/XML 解析与内嵌 HTTP 服务
- [ECDICT](https://github.com/skywind3000/ECDICT) — 离线英汉词典数据基础
- [Robolectric](https://robolectric.org/) / [JUnit](https://junit.org/junit4/) / [MockWebServer](https://github.com/square/okhttp/tree/master/mockwebserver) — 单元测试基础设施
- 内置字体（思源宋体、霞鹜文楷、Tinos）采用各自的开源字体许可（OFL）

<a id="license"></a>
## 📄 License

[CC BY-NC 4.0](https://creativecommons.org/licenses/by-nc/4.0/) — 自由使用、修改和分享，但不可用于商业目的。
