package com.vibereading.app.domain.model

data class ReadingSettings(
    val fontSize: Int = 17,
    val bgColorIndex: Int = 0,
    val lineSpacing: Int = 8,          // extra sp added on top of the base line height
    val paragraphSpacing: Int = 16,    // dp between paragraphs
    val pageFlipMode: String = FLIP_PAGER,
    // ── B 类参数（对齐 Legado ReadBookConfig） ──
    val paddingH: Int = 22,            // 页内左右边距（dp，Legado 微信读书预设 22）
    val paddingV: Int = 20,            // 页内上下边距（dp，正文区上下留白）
    val headerContentGap: Int = 20,    // 页眉与正文内容区间距（dp）
    val footerContentGap: Int = 20,    // 页脚与正文内容区间距（dp）
    val letterSpacing: Float = 0f,     // 字间距（em，-0.5~0.5，与字号成比例；Legado 预设 0.1）
    val justify: Boolean = true,       // 两端对齐（对齐 Legado textFullJustify 全局默认开）
    val indentEm: Float = 2f,          // 首行缩进（em，两全角空格 ≈ 2em）
    val oneHandMode: Boolean = false,  // 单手模式：分页模式下点击左右两侧均翻下一页（默认关）
    val customFontUri: String? = null, // SAF 导入的自定义字体 content:// URI（null=未导入）
    val fontId: String? = null,        // 内置开源字体 id（null=未选）；渲染优先级 customFontUri > fontId
    val enCustomFontUri: String? = null, // 英文字体自定义导入 URI（null=未导入）
    val enFontId: String? = null,      // 英文字体 id（null=跟随中文字体）；区别于中文 fontId，用于中英分体
    // ── 沉浸式（对齐 Legado ReadBookConfig hideStatusBar / hideNavigationBar） ──
    val hideStatusBar: Boolean = true,     // 阅读时隐藏状态栏（默认开）
    val hideNavigationBar: Boolean = true  // 阅读时隐藏导航栏（默认开）
) {
    companion object {
        // 翻页类型（对齐 Legado PageAnim）：上下滚动 / 平移 / 覆盖 / 无动画 / 仿真
        const val FLIP_SCROLL = "scroll"
        const val FLIP_PAGER = "pager"
        const val FLIP_COVER = "cover"
        const val FLIP_NO_ANIM = "no_anim"
        const val FLIP_SIMULATION = "simulation"
    }
}

data class LlmSettings(
    val apiKey: String = "",
    val providerId: String = LlmDefaults.PROVIDER_ID,
    val apiBase: String = LlmDefaults.API_BASE,
    val model: String = LlmDefaults.MODEL,
    val contextWindow: Int = LlmDefaults.CONTEXT_WINDOW,
    val chapterMaxChars: Int = LlmDefaults.CHAPTER_MAX_CHARS,
    val maxOutputTokens: Int = LlmDefaults.MAX_OUTPUT_TOKENS,
    val reasoningEffort: ReasoningEffort = LlmDefaults.DEFAULT_REASONING_EFFORT,
    val explainReasoningEffort: ReasoningEffort = LlmDefaults.DEFAULT_REASONING_EFFORT,
    /** 未知模型手动填写的推理强度原值（空 = 默认；已知模型由枚举档位决定，此字段为空）。 */
    val reasoningEffortCustom: String = "",
    val explainReasoningEffortCustom: String = "",
    val autoTranslateNext: Boolean = LlmDefaults.AUTO_TRANSLATE_NEXT, // 英文阅读时预译下一章
    val temperature: Float = LlmDefaults.TEMPERATURE,
    val topP: Float = LlmDefaults.TOP_P
)
