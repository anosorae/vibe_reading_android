# ADR-005: Web 伴读服务（局域网网页阅读）

日期：2026-08-29
状态：已接受

## 背景

用户希望在电脑浏览器上阅读同 WiFi 下手机 App 书库里的书籍。手机是唯一书库与配置源（书籍、译文、进度都在 Room 库里），电脑端不导入、不管理。参考了两条既有路径：前身项目 vibe_reading（FastAPI + 无构建 Jinja/Alpine 网页，已验证「网页读本地书 + 流式翻译」交互）与 legado 的 Web 服务（NanoHTTPD + 前台 Service + assets 内 Vue SPA，完全无鉴权）。

## 决策

### 1. 形态：App 内嵌 HTTP 服务器 + 前台 Service

- 引入 **NanoHTTPD 2.3.1**（legado 同款，单 jar，Android 运行时无 JDK `com.sun.net.httpserver`），路由在 `serve()` 内分发，阻塞式线程模型。
- 服务器由独立前台 Service（dataSync 类型，对齐现有 `TranslationForegroundService` 模式）托管：通知栏展示含 Token 的服务地址，持 WifiLock/WakeLock，App 退后台/息屏后服务存活。
- 开关只在全局设置页（「Web 伴读服务」），展示地址 + 复制按钮；端口固定可配，默认 **9700**。
- 否决的替代方案：
  - Ktor Server CIO：协程路由优雅，但引入约 5MB 传递依赖，现有数据层 suspend 包一层即可桥接，不值。
  - 手写 ServerSocket：HTTP 解析/并发/分包全要自己来，不值。
  - 只在 App 前台时可用：与「人在电脑前、手机在旁边充电」的使用场景冲突。

### 2. 鉴权：随机 Token（否决无鉴权与密码）

- 服务每次开启生成随机 Token，地址形如 `http://IP:9700/?token=xxx`，复制地址即携带凭据；无 Token 请求一律 401。
- legado 的零鉴权意味着同网段任何人可翻书架、改它的库；Token 成本一个 header 校验，消掉该风险。
- 否决密码：多一个设置项多一份心智负担，Token 已覆盖威胁模型（家庭局域网、防蹭网窥探，不防定向攻击）。

### 3. 前端：assets 内无构建单页 HTML（否决 Vue SPA 与纯 API）

- 单页 HTML + 原生 JS/Alpine 风格，打包进 `assets/web/`，由服务器吐出。零 Node 构建链，风格对齐前身项目已验证的轻量做法。
- Web 端只做滚动阅读，**不移植分页引擎与 `CjkJustifier`**：两端对齐用 CSS `text-align: justify` 表达，段落结构由服务端下发的统一内容模型保证。
- 否决 Vue/Vite SPA：双语段落配对、点击展开原文等交互用几十行 JS 即可表达，不值得引入前端工程链。
- 否决纯 JSON API：没有可用的第三方前端，页面是需求的一部分。

### 4. 双语交互：点击段落展开原文（否决气泡移植）

- 对齐前身项目：点击正文段落在其下方展开该段中文侧文本（中文书=中文原文，英文书=中文译文），再次点击收起。不实现中文气泡（气泡是 App 触屏语境的叠加层设计）。
- 选词/查词/解释等 App 深度交互不在伴读端范围。

### 5. 进度：双向共享、段落级 offset（否决章节级与实时推送）

- 伴读端打开书籍先定位到手机当前 `ReadingPosition(chapterId, offset)`；阅读中按「视口顶部段落」的 `startOffset` 防抖回写 `lastReadChapterId + lastReadOffset`。
- 两端共享同一 Room 库，后写覆盖即语义，无合并问题；否决 WebSocket 实时跟读（无真实双端同时阅读场景）与章节级粗粒度（与 App 内细粒度进度不对齐）。
- 服务端用 `ReadingContent.fromChapter()` 下发带 `startOffset/endOffset` 的段落，offset 计算不出伴读端。

### 6. 翻译联动：Web 触发「开始/重试」，Coordinator 提升为进程级单例

- 伴读端可对 PENDING / FAILED / TOO_LONG 章节发起翻译（重试 = `resetChapter` + 重新开始）；可查看章节翻译状态。
- `TranslationCoordinator` 从 `ReaderViewModel` 提升为 Application 级单例，ViewModel 与 Web 服务注入同一实例——单任务状态机全局生效，`translationRunId` stale 防护不变。
- 否决 Web 端取消（场景少，App 内做更自然）与 Web 端 SSE 流式显示译文（只会在 Done 落库，看一半体验割裂）。
- 状态刷新用 HTTP 轮询（3~5 秒），否决 SSE/WebSocket 推送：NanoHTTPD 阻塞线程模型下长连接占用线程且需断连清理，轮询粒度对「看翻译进度」足够。

### 7. 服务共存与显示模式

- 伴读服务活跃时翻译不再单独启动 `TranslationForegroundService`（伴读服务的锁已覆盖保活）；伴读未开启时翻译走原路径。
- 伴读端可切换 `languageMode`（zh/en），走 `BookRepository.updateLanguageMode()` 持久化，App 端跟随；无译文段落的降级（单语回退）与 App 同语义。

## 修订：章节级并发翻译（2026-09-16）

本节覆盖第 6 节中“单任务状态机全局生效”的原决策；其余 Web 伴读边界不变。

- App 与 Web 伴读共用同一个进程级 `TranslationCoordinator`，但共享的是**章节任务集合**，不是全局唯一任务。任务以 `bookId + chapterId` 识别：不同章节可以并行，同一章节重复开始互斥且幂等。
- 阅读器当前显示的章节只决定 App 展示哪一个运行期状态，不拥有任务生命周期；切章、退出阅读器或由另一端启动其他章节，都不取消已在运行的章节任务。
- `translationRunId` 仍是章节级 stale 防护。重试只替换目标章节的代际，取消也只作用于目标章节；旧代际的完成、失败或取消写入不能覆盖该章当前代际。
- Web 端能力边界不扩大：仍只提供单章“开始/重试”，不提供取消，也不展示 SSE 流式译文。网页继续轮询 Room 中的章节耐久状态；准备、思考、流式文本等进程内实时状态不作为 Web API 契约。
- 伴读服务活跃时仍由其 WakeLock/WifiLock 覆盖翻译保活；伴读未开启时，独立翻译前台服务按全部活动网络任务的集合启停，而不是随任一单章任务结束即停止。

## 修订：伴读 Token 持久化与手动轮换（2026-12-09）

本节覆盖第 2 节中“服务每次开启生成随机 Token”的原决策；鉴权方式（随机 Token、query/header/Cookie 三通道校验）不变。

- Token 首次开启时生成并持久化到 DataStore（`web_companion_token`），跨服务重启、App 进程重启保持不变；地址仍为 `http://IP:9700/?token=xxx`。
- 设置页提供「重新生成 Token」：新值落库后，运行中的服务通过 Token Flow 热切换到新值（`CompanionServer.updateToken()`，不重启服务器），旧地址与浏览器 Cookie 立即失效；服务未运行时下次开启生效。

## 修订：网页导入书籍（2026-12-24）

本节覆盖开头的「电脑端不导入」与第 7 节「只读书籍」边界；鉴权（Token 三通道）、不删书、不改 LLM 配置、滚动阅读与进度口径均不变。

- **定位**：人在电脑前读到一半想导入新书时，不必回到手机操作。网页只增加「导入书籍」，不增加删书、分组或翻译配置管理。
- **单一导入入口（长期结构成本）**：把原先写在 `BookshelfViewModel.uploadBook` 里的解析/判语言/落盘/回滚抽为 `domain/importer/BookImportUseCase`，书架「＋」、外部打开、Web 上传三条渠道全部调用它，不再出现第二套导入链路。
- **流式读入、无单本容量上限**：导入先把输入流落到临时文件；TXT 流式严格解码（UTF-8 失败回退 GB18030），EPUB 由 `ZipFile` 按需读取条目，内存随单章/单图走而非随整书走。因此不设 100 MB 之类拍脑袋的单本上限，手机与网页规矩一致；只限制单批上传文件数（20）约束单次请求时长。
- **协议**：`POST /api/import` 沿用 `multipart/form-data`（NanoHTTPD 原生解析为临时文件）；字段 `file0..fileN` 与 `name0..nameN` 一一对应传递原文件名（NanoHTTPD 不保留 Content-Disposition 的 filename）。逐本独立调用 `BookImportUseCase`、逐本返回结果（书名、章节数、原文语言或明确失败原因），请求结束后删除全部临时文件。
- **保活**：导入期间 `CompanionServer` 通知 `CompanionPowerPolicy.onImportActivity(true/false)`，与翻译任务共用「活跃期间不按空闲释放锁」语义。
- **判重口径**：与 App 外部打开导入一致——重复导入仍新建一本，同名仅给非阻断提示；未来若需真正判重，只在 `BookImportUseCase` 内增加内容哈希，三条渠道同步生效，不改 UI 与 HTTP 契约。

## 后果

- 新增依赖仅 NanoHTTPD 一个；权限（INTERNET/WAKE_LOCK/前台服务）与 cleartext 已具备。
- `TranslationCoordinator` 归属进程级组合根，App 与 Web 共用章节任务集合；章节级并发是产品行为，不再维持原“全局单任务”语义。
- 伴读端排版与 App 不逐像素一致（无分页、CSS justify），这是接受的取舍：伴读端的价值是「在电脑上接着读」，不是复刻 App 的排版保真度。
- 局域网明文 HTTP + Token 是接受的取舍；如未来需要公网访问，应走反代 + HTTPS，而非在 App 内做 TLS。
