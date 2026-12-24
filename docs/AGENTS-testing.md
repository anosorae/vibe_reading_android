# AGENTS-testing.md — 单元测试与夹具约定

> 根硬约束与文档索引见 `AGENTS.md`；构建命令与检查器细则见 `docs/AGENTS-build.md`。

## 基本原则

- 单测使用 Robolectric 4.14/NATIVE 真实换行测量；断言结构化结果（offset 范围、切段拼接、双语原子性、页高和位置映射），不要固定易变的像素值。
- 解析器测试必须覆盖原文范围、空行/逐行输入、标记对齐和无效标记。
- 改动排版/渲染前先跑 `PageGeometryConsistencyTest`：它是「Compose 渲染 vs 卷页位图」几何一致性的安全网。

## 确定性与 CI 可重复性

CI 是 Linux、`en_US` / UTC、冷缓存；本地 Windows 常是 `zh_CN` / Asia/Shanghai、热缓存。测试必须与机器时区、Locale、运行顺序和缓存状态无关：

- 不依赖默认 Locale / TimeZone / 系统当前时间；需要时显式传 `Locale`、`ZoneId` 或注入时钟（沿用 `nowMs` / `clockMs` 等参数）。跨午夜、日期切换类断言等待目标状态（`withTimeout` + `first { ... }`），不要只等固定虚拟时间或直接读当前快照。
- 异步/Flow/协程断言必须可观察地等待目标状态（`advanceUntilIdle` / `first { ... }`）；禁止固定 `Thread.sleep`；协程测试收尾统一走 `teardownRoomAndMain` 等夹具，不要在测试里并发 `resetMain`。
- 隔离全局状态：`CrashHandler` 相关测试用 `withIsolatedExternalCacheDir` 并恢复全局默认处理器；临时文件、目录、端口用完清理；不要假设测试按固定顺序执行。
- 不访问真实网络或外部服务；伴读测试用假 session / 本地 mock；Robolectric 依赖走 `copyRobolectricDeps` 离线供给，不依赖运行时从 Maven 拉取。
- 不依赖路径大小写、换行格式或 Windows 盘符；测试路径用临时目录 + 相对路径拼接。
- **禁止用 retry 掩盖 flaky**：同 SHA 重跑通过不代表可以忽略；出现偶发失败必须定位竞态/时序/全局状态根因并修复，修复后保留稳定断言或夹具（历史问题类型：协程收尾竞态、跨午夜日期快照、`CrashHandler` 全局处理器残留、Compose 冷启动 harness 不稳定）。

## 共用夹具与现有测试

- `app/src/test/java/` 覆盖 LLM/SSE、迁移、DAO、设置仓库、解析器、阅读位置、分页窗口、仿真/手势、位图渲染、选词分词、词典查询、翻译状态机、阅读时长采集与伴读 JSON 层等单测。
- 共用夹具集中在 `app/src/test/java/com/vibereading/app/TestFixtures.kt`（`newTextMeasurer`/`testPageStyle`/`newInMemoryDb`/`seedBookAndChapters`/`newPreferenceStore`/`inMemoryPreferenceStore` 等）；`FakeTranslationService.kt` 独立成文件。新增测试不要再手写这些样板，并在 `@After` 按既有约定收尾（见夹具 KDoc）。
- 数据库测试使用内存 Room；`reading_time_daily` 的增量写测试依赖「两步事务」口径，不要把实现改成单句 upsert（Robolectric 内置 SQLite 不支持）；删书时长保留由 `ReadingTimeDaoTest`/`BookshelfViewModelTest` 与统计空书库界面测试覆盖。v17→v18→v19→v20→v21→v22 迁移回归在 `AppDatabaseMigrationTest`：用真实 SQLite 文件库构造 v17/v18/v19/v21 schema + 历史行，分别校验字段转换、服务商/推理档位（未知模型旧档位迁移为手动原值）、`llm_credentials` 回填（活跃优先、归一化、脏行过滤）、`llm_provider_models` 建表、v21 自定义推理强度列与 v22 阅读时长外键解耦后历史行保留；`LlmCredentialDaoTest`/`LlmModelDaoTest` 覆盖复合主键 REPLACE、隔离、删除、排序与整体替换。
- LLM 配置回归：服务商预设与模型元数据在 `LlmProviderCatalogTest`；推理字段映射 `LlmReasoningParamsTest`；上下文预算 `LlmTokenBudgetTest`；`/models` 解析 `LlmModelsParserTest`；OpenAI/Anthropic 协议与拉模型 `LlmApiServiceTest`/`LlmApiServiceAnthropicTest`/`LlmApiServiceModelsTest`；凭据记忆/切换模型保留 Key/切换服务商回填/跨控制器无负缓存/改 Base 不误绑/取消补写与保存落库在 `LlmEditControllerTest`、`LlmProfileRepositoryTest`、`SettingsViewModelTest`；模型缓存读写/缓存替换/isolation、直接切换活跃模型不新建配置且保留 Key/服务商/采样参数在 `LlmProfileRepositoryTest`、`LlmEditControllerTest`、`SettingsViewModelTest`；阅读器参数串行落库保留 Key 在 `ReaderViewModelParamUpdateTest`；内置服务商用服务商名/自定义服务商保留自定义名/档位英文标签/强制思考无关闭/模型族推理推断（`qwen3.6` 仅关闭/开启不虚构档位、`Qwen/Qwen3.6-35B-A3B` 目录支持混合思考、`qwen4` 含关闭与 Low/High/XHigh、远程缺 toggle 补关闭）/手动输入别名与规范化/未知模型手动原值在 `LlmProviderCatalogTest`、`LlmReasoningParamsTest`、`LlmProfileRepositoryTest`；iOS 分组表单/选择器/字段回调/新建服务商页隐藏翻译行为与高级参数/自定义服务商仅显示「服务商名称」行改名与「更换」/概览推理强度行直接展开选择并回调/未知模型手动推理行展开选择「关闭」与「自定义…」原值输入/新建服务商未知模型显示手动推理行且仍隐藏提前翻译与高级参数在 `SettingsSectionsTest`，阅读器暖纸弹层（浅/深、编辑栏、选择页、当前模型直接切换、主题深浅传递）在 `LlmSettingsSheetTest`。改预设目录、推理方言、上下文预算、凭据/模型缓存语义或迁移时必须同步这些测试。
- 测试配置由 `app/build.gradle.kts` 管理：Robolectric `android-all` 由 `copyRobolectricDeps` 离线供给（`robolectric.offline=true`），改动依赖版本时保持该配置一致。

## 静态检查器回归

- 修改 `tools/check_*.py` 后运行对应单测与全量检查器回归：`python -B -m unittest discover -s tools -p 'test_check_*.py'`。
- 新增检查规则须同时添加 `test_check_*.py` 用例覆盖正/反例与豁免/误报边界（参考 `tools/test_check_ui_convention.py`、`tools/test_check_log_convention.py`、`tools/test_check_theme_contrast.py`）。
