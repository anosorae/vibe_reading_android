package com.vibereading.app.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 服务商预设目录与模型元数据/草稿回填单测。 */
class LlmProviderCatalogTest {

    @Test
    fun `catalog contains OpenCode Go and domestic subscription plans`() {
        val requiredSubscriptions = mapOf(
            "opencode-go" to "https://opencode.ai/inference/go/openai/v1",
            "zhipu-coding-plan" to "https://open.bigmodel.cn/api/coding/paas/v4",
            "kimi-for-coding" to "https://api.kimi.com/coding/v1",
            "qwen-coding-plan" to "https://coding.dashscope.aliyuncs.com/v1",
            "ark-coding-plan" to "https://ark.cn-beijing.volces.com/api/coding/v3",
            "minimax-coding-plan" to "https://api.minimax.cn/v1",
            "tencent-coding-plan" to "https://api.lkeap.cloud.tencent.com/coding/v3",
            "stepfun-step-plan" to "https://api.stepfun.com/step_plan/v1",
            "xiaomi-token-plan" to "https://token-plan-cn.xiaomimimo.com/v1"
        )
        requiredSubscriptions.forEach { (id, base) ->
            val preset = LlmProviderCatalog.provider(id)
            assertEquals(id, preset.id)
            assertEquals(LlmProviderCategory.SUBSCRIPTION, preset.category)
            assertEquals(base, preset.defaultApiBase)
            assertTrue("$id 应有默认模型", preset.defaultModel.isNotBlank())
            assertTrue("$id 应有内置模型目录", preset.models.isNotEmpty())
            assertTrue("$id 默认模型应在目录内", preset.models.any { it.id == preset.defaultModel })
        }

        val domestic = listOf(
            "deepseek", "zhipuai", "moonshotai", "alibaba-dashscope", "volcengine-ark",
            "minimax", "siliconflow", "tencent-tokenhub", "stepfun", "sensenova"
        )
        domestic.forEach { id ->
            val preset = LlmProviderCatalog.provider(id)
            assertEquals(id, preset.id)
            assertEquals(LlmProviderCategory.CHINA, preset.category)
            assertTrue("$id 应有模型", preset.models.isNotEmpty())
        }

        val global = listOf("opencode-zen", "openai", "anthropic", "google", "openrouter", "groq", "xai", "mistral")
        global.forEach { id ->
            assertEquals(LlmProviderCategory.GLOBAL, LlmProviderCatalog.provider(id).category)
        }
        assertEquals(LlmProviderCategory.CUSTOM, LlmProviderCatalog.provider("custom-openai").category)
        assertEquals(LlmProtocol.ANTHROPIC_MESSAGES, LlmProviderCatalog.provider("anthropic").protocol)
        assertEquals(LlmAuthStyle.X_GOOG_API_KEY, LlmProviderCatalog.provider("google").modelsAuth)
        assertNotNull(LlmProviderCatalog.provider("google").modelsUrl)
    }

    @Test
    fun `unknown provider falls back to custom preset`() {
        val preset = LlmProviderCatalog.provider("no-such-provider")
        assertEquals(LlmProviderCatalog.CUSTOM_PROVIDER_ID, preset.id)
        assertNull(LlmProviderCatalog.providerOrNull("no-such-provider"))
    }

    @Test
    fun `findModel resolves provider models, case-insensitive and vendor prefixed ids`() {
        val goGlm = LlmProviderCatalog.findModel("opencode-go", "glm-5.3")
        assertNotNull(goGlm)
        assertEquals(1_000_000, goGlm!!.contextWindow)
        assertEquals(131_072, goGlm.maxOutputTokens)
        assertEquals(listOf(ReasoningEffort.LOW, ReasoningEffort.HIGH, ReasoningEffort.MAX), goGlm.efforts)
        assertTrue(goGlm.reasoningSupported == true)

        val caseInsensitive = LlmProviderCatalog.findModel("deepseek", "DEEPSEEK-V4-FLASH")
        assertNotNull(caseInsensitive)
        assertEquals("deepseek-v4-flash", caseInsensitive!!.id)

        // 厂商前缀模型（SiliconFlow）与跨服务商后缀匹配
        val silicon = LlmProviderCatalog.findModel("siliconflow", "deepseek-ai/DeepSeek-V4.1-Flash")
        assertNotNull(silicon)
        assertEquals(1_000_000, silicon!!.contextWindow)

        val suffix = LlmProviderCatalog.findModel("custom-openai", "zhipuai/glm-5.3")
        assertNotNull(suffix)
        assertEquals("glm-5.3", suffix!!.id)
        assertNull(LlmProviderCatalog.findModel("deepseek", "   "))
    }

    @Test
    fun `reasoning effort levels keep canonical english labels`() {
        assertEquals("默认", ReasoningEffort.DEFAULT.label)
        assertEquals("关闭", ReasoningEffort.OFF.label)
        assertEquals("开启", ReasoningEffort.ON.label)
        assertEquals("Minimal", ReasoningEffort.MINIMAL.label)
        assertEquals("Low", ReasoningEffort.LOW.label)
        assertEquals("Medium", ReasoningEffort.MEDIUM.label)
        assertEquals("High", ReasoningEffort.HIGH.label)
        assertEquals("XHigh", ReasoningEffort.XHIGH.label)
        assertEquals("Max", ReasoningEffort.MAX.label)
    }

    @Test
    fun `reasoning effort input accepts aliases and normalizes`() {
        assertEquals(ReasoningEffort.OFF, ReasoningEffort.fromInput("none"))
        assertEquals(ReasoningEffort.OFF, ReasoningEffort.fromInput("关闭"))
        assertEquals(ReasoningEffort.OFF, ReasoningEffort.fromInput("disabled"))
        assertEquals(ReasoningEffort.ON, ReasoningEffort.fromInput("开启"))
        assertEquals(ReasoningEffort.DEFAULT, ReasoningEffort.fromInput("默认"))
        assertEquals(ReasoningEffort.HIGH, ReasoningEffort.fromInput(" High "))
        assertEquals(null, ReasoningEffort.fromInput("ultra"))

        assertEquals("none", ReasoningEffort.normalizeInput(" 关闭 "))
        assertEquals("none", ReasoningEffort.normalizeInput(" OFF "))
        assertEquals("", ReasoningEffort.normalizeInput("默认"))
        assertEquals("high", ReasoningEffort.normalizeInput(" High "))
        assertEquals("ultra", ReasoningEffort.normalizeInput(" ULTRA "))
        assertEquals("关闭", ReasoningEffort.displayLabel("none"))
        assertEquals("High", ReasoningEffort.displayLabel("high"))
        assertEquals("默认", ReasoningEffort.displayLabel("  "))
        assertEquals("ultra", ReasoningEffort.displayLabel("ultra"))
    }

    @Test
    fun `unknown model manual reasoning choices include off and follow model family`() {
        val generic = LlmProviderCatalog.manualReasoningChoices
        assertEquals(
            listOf(
                ReasoningEffort.DEFAULT, ReasoningEffort.OFF, ReasoningEffort.ON,
                ReasoningEffort.MINIMAL, ReasoningEffort.LOW, ReasoningEffort.MEDIUM,
                ReasoningEffort.HIGH, ReasoningEffort.XHIGH, ReasoningEffort.MAX
            ),
            generic
        )
        // Qwen3.6 原生仅思考开关（enable_thinking），不虚构 Low/Medium/High 档位
        assertEquals(
            listOf(
                ReasoningEffort.DEFAULT, ReasoningEffort.OFF, ReasoningEffort.ON
            ),
            LlmProviderCatalog.manualReasoningChoicesFor("Qwen3.6")
        )
        assertEquals(
            listOf(
                ReasoningEffort.DEFAULT, ReasoningEffort.OFF, ReasoningEffort.ON
            ),
            LlmProviderCatalog.manualReasoningChoicesFor("Qwen/Qwen3.6-35B-A3B")
        )
        // Qwen4 系列推断为可关闭 + Low/High/XHigh（与目录 qwen4-35b-a3b 一致）
        assertEquals(
            listOf(
                ReasoningEffort.DEFAULT, ReasoningEffort.OFF,
                ReasoningEffort.LOW, ReasoningEffort.HIGH, ReasoningEffort.XHIGH
            ),
            LlmProviderCatalog.manualReasoningChoicesFor("qwen4-35b-a3b")
        )
        assertEquals(
            LlmProviderCatalog.manualReasoningChoices,
            LlmProviderCatalog.manualReasoningChoicesFor("acme-private-model")
        )
    }

    @Test
    fun `reasoningChoices infers off and efforts for custom family models`() {
        // 远程元数据只声明了档位、没声明 toggle：Qwen 模型仍应提供「关闭」
        val qwenRemote = LlmModelInfo(
            id = "qwen3.6",
            reasoningSupported = true,
            reasoningToggle = false,
            efforts = listOf(ReasoningEffort.LOW, ReasoningEffort.HIGH, ReasoningEffort.MAX)
        )
        assertEquals(
            listOf(
                ReasoningEffort.DEFAULT, ReasoningEffort.OFF,
                ReasoningEffort.LOW, ReasoningEffort.HIGH, ReasoningEffort.MAX
            ),
            LlmProviderCatalog.reasoningChoices(qwenRemote)
        )

        // 远程元数据未给出档位：Qwen3.6 只补原生思考开关（默认/关闭/开启）
        val qwenBare = LlmModelInfo(id = "qwen3.6", reasoningSupported = true)
        assertEquals(
            listOf(
                ReasoningEffort.DEFAULT, ReasoningEffort.OFF, ReasoningEffort.ON
            ),
            LlmProviderCatalog.reasoningChoices(qwenBare)
        )
        val qwen36Catalog = LlmProviderCatalog.findModel("alibaba-dashscope", "qwen3.6-plus")!!
        assertEquals(
            listOf(
                ReasoningEffort.DEFAULT, ReasoningEffort.OFF, ReasoningEffort.ON
            ),
            LlmProviderCatalog.reasoningChoices(qwen36Catalog)
        )
        // Qwen3.6-35B-A3B 原生支持混合思考开关
        val qwen36_35b = LlmProviderCatalog.findModel("siliconflow", "Qwen/Qwen3.6-35B-A3B")!!
        assertEquals(true, qwen36_35b.reasoningSupported)
        assertEquals(
            listOf(
                ReasoningEffort.DEFAULT, ReasoningEffort.OFF, ReasoningEffort.ON
            ),
            LlmProviderCatalog.reasoningChoices(qwen36_35b)
        )

        // 内置目录里已有的 qwen4-35b-a3b（通过自定义服务商匹配全局目录）：精确档位
        val qwen4 = LlmProviderCatalog.findModel("custom-openai", "qwen4-35b-a3b")!!
        assertEquals(
            listOf(
                ReasoningEffort.DEFAULT, ReasoningEffort.OFF,
                ReasoningEffort.LOW, ReasoningEffort.HIGH, ReasoningEffort.XHIGH
            ),
            LlmProviderCatalog.reasoningChoices(qwen4)
        )

        // GLM-5.3 强制思考推断不补关闭
        val glmBare = LlmModelInfo(id = "glm-5.3", reasoningSupported = true)
        assertEquals(
            listOf(
                ReasoningEffort.DEFAULT,
                ReasoningEffort.LOW, ReasoningEffort.HIGH, ReasoningEffort.MAX
            ),
            LlmProviderCatalog.reasoningChoices(glmBare)
        )
    }

    @Test
    fun `unknown model reasoning uses manual custom value and known model clears it`() {
        val draft = LlmProfileDraft(
            providerId = "custom-openai",
            apiBase = "https://api.example.com/v1",
            model = "Qwen3.6",
            reasoningEffort = ReasoningEffort.HIGH,
            explainReasoningEffort = ReasoningEffort.OFF,
            reasoningEffortCustom = " High ",
            explainReasoningEffortCustom = "None"
        )
        val profile = draft.toProfile()
        assertEquals("未知模型不保留猜测的枚举档位", ReasoningEffort.DEFAULT, profile.reasoningEffort)
        assertEquals(ReasoningEffort.DEFAULT, profile.explainReasoningEffort)
        assertEquals("high", profile.reasoningEffortCustom)
        assertEquals("none", profile.explainReasoningEffortCustom)
        assertEquals("high", profile.toLlmSettings().reasoningEffortCustom)
        assertEquals("none", profile.toLlmSettings().explainReasoningEffortCustom)

        val known = draft.selectModel(LlmProviderCatalog.findModel("deepseek", "deepseek-v4-flash")!!)
        assertEquals("", known.reasoningEffortCustom)
        assertEquals("", known.explainReasoningEffortCustom)
    }

    @Test
    fun `reasoningChoices follows model metadata`() {
        // 未知模型 / 推理支持未知：不猜测档位，交给用户手动填写
        assertTrue(LlmProviderCatalog.isReasoningUnknown(null))
        assertTrue(
            LlmProviderCatalog.isReasoningUnknown(
                LlmModelInfo(id = "x", reasoningSupported = null)
            )
        )
        assertTrue(LlmProviderCatalog.reasoningChoices(null).isEmpty())
        assertTrue(
            LlmProviderCatalog.reasoningChoices(
                LlmModelInfo(id = "x", reasoningSupported = null)
            ).isEmpty()
        )

        assertEquals(
            listOf(ReasoningEffort.DEFAULT),
            LlmProviderCatalog.reasoningChoices(LlmModelInfo(id = "x", reasoningSupported = false))
        )

        // DeepSeek V4 Flash：可关闭，档位 low/high/max
        val deepseek = LlmProviderCatalog.findModel("deepseek", "deepseek-v4-flash")!!
        assertEquals(
            listOf(
                ReasoningEffort.DEFAULT, ReasoningEffort.OFF,
                ReasoningEffort.LOW, ReasoningEffort.HIGH, ReasoningEffort.MAX
            ),
            LlmProviderCatalog.reasoningChoices(deepseek)
        )

        // GLM-5.3：强制思考，不提供关闭档位
        val glm = LlmProviderCatalog.findModel("opencode-go", "glm-5.3")!!
        assertEquals(
            listOf(
                ReasoningEffort.DEFAULT,
                ReasoningEffort.LOW, ReasoningEffort.HIGH, ReasoningEffort.MAX
            ),
            LlmProviderCatalog.reasoningChoices(glm)
        )

        // 仅支持开关
        val toggleOnly = LlmModelInfo(
            id = "toggle",
            reasoningSupported = true,
            reasoningToggle = true
        )
        assertEquals(
            listOf(ReasoningEffort.DEFAULT, ReasoningEffort.OFF, ReasoningEffort.ON),
            LlmProviderCatalog.reasoningChoices(toggleOnly)
        )

        // 支持推理但无可调档位（恒定思考）
        val fixedReasoning = LlmModelInfo(id = "fixed", reasoningSupported = true)
        assertEquals(
            listOf(ReasoningEffort.DEFAULT),
            LlmProviderCatalog.reasoningChoices(fixedReasoning)
        )
    }

    @Test
    fun `enrichRemote merges remote metadata over catalog fallback`() {
        val remote = LlmModelInfo(
            id = "claude-sonnet-5-5",
            name = "claude-sonnet-5-5",
            contextWindow = 200_000,
            maxOutputTokens = null,
            reasoningSupported = null,
            efforts = emptyList()
        )
        val merged = LlmProviderCatalog.enrichRemote("anthropic", remote)
        assertEquals("Claude Sonnet 5.5", merged.name)
        assertEquals("远程上下文优先", 200_000, merged.contextWindow)
        assertEquals("目录输出上限补齐", 128_000, merged.maxOutputTokens)
        assertEquals(true, merged.reasoningSupported)
        assertTrue(merged.efforts.contains(ReasoningEffort.HIGH))
        assertEquals(false, merged.supportsTemperature)
        assertEquals(false, merged.supportsTopP)

        // 目录中不存在时原样返回
        val unknown = LlmModelInfo(id = "totally-unknown", name = "Totally Unknown", contextWindow = 12345)
        assertEquals(unknown, LlmProviderCatalog.enrichRemote("anthropic", unknown))
    }

    @Test
    fun `draft forNewProfile uses default provider and model metadata`() {
        val draft = LlmProfileDraft.forNewProfile()
        assertEquals("内置服务商默认使用服务商名", "DeepSeek", draft.name)
        assertEquals("deepseek", draft.providerId)
        assertEquals("https://api.deepseek.com", draft.apiBase)
        assertEquals("deepseek-v4-flash", draft.model)
        assertEquals(1_048_576, draft.contextWindow)
        assertEquals(LlmDefaults.MAX_OUTPUT_TOKENS, draft.maxOutputTokens)
        assertEquals(ReasoningEffort.OFF, draft.reasoningEffort)
        assertEquals(ReasoningEffort.OFF, draft.explainReasoningEffort)
    }

    @Test
    fun `draft selectProvider resets endpoint model and clears api key only when provider changes`() {
        val original = LlmProfileDraft.forNewProfile().copy(apiKey = "sk-old")
        val switched = original.selectProvider(LlmProviderCatalog.provider("opencode-go"))
        assertEquals("opencode-go", switched.providerId)
        assertEquals("OpenCode Go", switched.name)
        assertEquals("https://opencode.ai/inference/go/openai/v1", switched.apiBase)
        assertEquals("glm-5.3", switched.model)
        assertEquals("切换服务商清空旧 Key", "", switched.apiKey)
        assertEquals(1_000_000, switched.contextWindow)
        assertEquals(ReasoningEffort.DEFAULT, switched.reasoningEffort)

        val same = switched.copy(apiKey = "sk-new").selectProvider(LlmProviderCatalog.provider("opencode-go"))
        assertEquals("同一服务商保留 Key", "sk-new", same.apiKey)
        assertEquals("glm-5.3", same.model)
        assertEquals("OpenCode Go", same.name)

        // 切换服务商可回填该服务商已记住的 Key（controller 传入）
        val withRemembered = original.selectProvider(
            LlmProviderCatalog.provider("opencode-go"),
            rememberedApiKey = "  sk-saved-go  "
        )
        assertEquals("sk-saved-go", withRemembered.apiKey)
        assertEquals("opencode-go", withRemembered.providerId)

        // 切到自定义服务商保留当前模型与 Key 清除规则（自定义 defaultModel 为空）
        val custom = switched.copy(apiKey = "sk-x", name = "旧名称").selectProvider(
            LlmProviderCatalog.provider("custom-openai")
        )
        assertEquals("custom-openai", custom.providerId)
        assertEquals("自定义服务商允许自定义名称，切入时清空旧名称", "", custom.name)
        assertEquals("https://api.openai.com/v1", custom.apiBase)
        assertEquals("glm-5.3", custom.model)
        assertEquals("", custom.apiKey)
    }

    @Test
    fun `built-in provider profile name is always provider name while custom provider keeps custom name`() {
        val builtIn = LlmProfileDraft(
            name = "我的 DeepSeek",
            providerId = "deepseek",
            apiBase = "https://api.deepseek.com",
            model = "deepseek-v4-flash"
        )
        assertEquals("DeepSeek", builtIn.toProfile().name)
        assertEquals("DeepSeek", builtIn.withName("再改一次").name)
        assertEquals("DeepSeek", builtIn.toProfile(fallbackName = "自定义回退").name)
        assertEquals("DeepSeek", LlmProviderCatalog.profileDisplayName("deepseek", "旧名称"))

        val custom = builtIn.copy(providerId = "custom-openai", name = " 我的中转 ")
        assertEquals("我的中转", custom.toProfile().name)
        assertEquals("我的中转", custom.withName("我的中转").name)
        assertEquals("我的中转", LlmProviderCatalog.profileDisplayName("custom-openai", " 我的中转 "))
        assertEquals(
            "未命名",
            custom.copy(name = "  ").toProfile(fallbackName = "未命名").name
        )
        assertEquals(
            "自定义（OpenAI 兼容）",
            LlmProviderCatalog.profileDisplayName("custom-openai", " ")
        )
    }

    @Test
    fun `draft selectModel fills context clamps output and normalizes reasoning`() {
        val draft = LlmProfileDraft(
            providerId = "deepseek",
            model = "old",
            contextWindow = 4096,
            maxOutputTokens = 500_000,
            reasoningEffort = ReasoningEffort.MAX,
            explainReasoningEffort = ReasoningEffort.OFF
        )
        val info = LlmProviderCatalog.findModel("deepseek", "deepseek-v4-flash")!!
        val next = draft.selectModel(info)
        assertEquals("deepseek-v4-flash", next.model)
        assertEquals(1_048_576, next.contextWindow)
        assertEquals("输出上限夹取到模型上限", 393_216, next.maxOutputTokens)
        assertEquals(ReasoningEffort.MAX, next.reasoningEffort)
        assertEquals(ReasoningEffort.OFF, next.explainReasoningEffort)

        // 选择模型只更新模型与元数据，不应清空服务商 API Key
        val keyed = draft.copy(apiKey = "sk-keep")
        assertEquals("切换模型保留 API Key", "sk-keep", keyed.selectModel(info).apiKey)
        assertEquals("手改模型保留 API Key", "sk-keep", keyed.withModelText("custom-model").apiKey)

        // GLM-5.3 强制思考无关闭档位：explain 的 OFF 回退默认；MAX 仍为合法档位
        val glmDraft = next.selectModel(LlmProviderCatalog.findModel("opencode-go", "glm-5.3")!!)
        assertEquals(ReasoningEffort.MAX, glmDraft.reasoningEffort)
        assertEquals(ReasoningEffort.DEFAULT, glmDraft.explainReasoningEffort)
        assertEquals(1_000_000, glmDraft.contextWindow)
    }

    @Test
    fun `draft validation rejects invalid api base and blank model`() {
        assertEquals("API Base 需为 http(s) 地址", LlmProfileDraft(apiBase = "ftp://x").validate())
        assertEquals("API Base 需为 http(s) 地址", LlmProfileDraft(apiBase = "").validate())
        assertEquals("请填写模型名称", LlmProfileDraft(model = "  ").validate())
        assertNull(LlmProfileDraft(apiBase = "https://api.deepseek.com", model = "deepseek-v4-flash").validate())
    }

    @Test
    fun `draft toProfile trims fields clamps params and falls back name`() {
        val profile = LlmProfileDraft(
            name = "  ",
            providerId = "unknown-id",
            apiKey = "  key  ",
            apiBase = " https://example.com/v1/ ",
            model = " model-x ",
            contextWindow = 10,
            maxOutputTokens = 1,
            temperature = 3f,
            topP = 2f
        ).toProfile(id = 7, fallbackName = "未命名")
        assertEquals(7, profile.id)
        assertEquals("未命名", profile.name)
        assertEquals(LlmProviderCatalog.CUSTOM_PROVIDER_ID, profile.providerId)
        assertEquals("key", profile.apiKey)
        assertEquals("https://example.com/v1", profile.apiBase)
        assertEquals("model-x", profile.model)
        assertEquals(1024, profile.contextWindow)
        assertEquals(256, profile.maxOutputTokens)
        assertEquals(2f, profile.temperature, 0.0001f)
        assertEquals(1f, profile.topP, 0.0001f)
        assertFalse(profile.autoTranslateNext)
    }
}
