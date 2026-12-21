# AGENTS-testing.md — 单元测试与夹具约定

> 根硬约束与文档索引见 `AGENTS.md`；构建命令与检查器细则见 `docs/AGENTS-build.md`。

## 基本原则

- 单测使用 Robolectric 4.14/NATIVE 真实换行测量；断言结构化结果（offset 范围、切段拼接、双语原子性、页高和位置映射），不要固定易变的像素值。
- 解析器测试必须覆盖原文范围、空行/逐行输入、标记对齐和无效标记。
- 改动排版/渲染前先跑 `PageGeometryConsistencyTest`：它是「Compose 渲染 vs 卷页位图」几何一致性的安全网。

## 共用夹具与现有测试

- `app/src/test/java/` 覆盖 LLM/SSE、迁移、DAO、设置仓库、解析器、阅读位置、分页窗口、仿真/手势、位图渲染、选词分词、词典查询、翻译状态机、阅读时长采集与伴读 JSON 层等单测。
- 共用夹具集中在 `app/src/test/java/com/vibereading/app/TestFixtures.kt`（`newTextMeasurer`/`testPageStyle`/`newInMemoryDb`/`seedBookAndChapters`/`newPreferenceStore`/`inMemoryPreferenceStore` 等）；`FakeTranslationService.kt` 独立成文件。新增测试不要再手写这些样板，并在 `@After` 按既有约定收尾（见夹具 KDoc）。
- 数据库测试使用内存 Room；`reading_time_daily` 的增量写测试依赖「两步事务」口径，不要把实现改成单句 upsert（Robolectric 内置 SQLite 不支持）。v17→v18 迁移回归在 `AppDatabaseMigrationTest`：用真实 SQLite 文件库构造旧 schema + 历史行，再经 `AppDatabase.MIGRATION_17_18` 打开校验新列与服务商/推理档位转换。
- LLM 配置回归：服务商预设与模型元数据在 `LlmProviderCatalogTest`；推理字段映射 `LlmReasoningParamsTest`；上下文预算 `LlmTokenBudgetTest`；`/models` 解析 `LlmModelsParserTest`；OpenAI/Anthropic 协议与拉模型 `LlmApiServiceTest`/`LlmApiServiceAnthropicTest`/`LlmApiServiceModelsTest`；编辑/自动拉模型/保存测试 `LlmEditControllerTest` 与 `SettingsViewModelTest`；表单与概览 UI 在 `SettingsSectionsTest`。改预设目录、推理方言、上下文预算或迁移时必须同步这些测试。
- 测试配置由 `app/build.gradle.kts` 管理：Robolectric `android-all` 由 `copyRobolectricDeps` 离线供给（`robolectric.offline=true`），改动依赖版本时保持该配置一致。

## 静态检查器回归

- 修改 `tools/check_*.py` 后运行对应单测与全量检查器回归：`python -B -m unittest discover -s tools -p 'test_check_*.py'`。
- 新增检查规则须同时添加 `test_check_*.py` 用例覆盖正/反例与豁免/误报边界（参考 `tools/test_check_ui_convention.py`、`tools/test_check_log_convention.py`、`tools/test_check_theme_contrast.py`）。
