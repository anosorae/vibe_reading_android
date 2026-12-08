package com.vibereading.app.domain.parser

import com.vibereading.app.domain.model.ReplaceRule
import com.vibereading.app.log.AppLog

/** 规则编辑器的即时预览结果；[valid] 为 false 时两个文本都保持输入原样。 */
data class TextPurifierPreview(
    val content: String,
    val title: String,
    val valid: Boolean
)

/**
 * 替换净化引擎（Legado `ContentProcessor` + `RegexExtensions.replace` 的核心移植）。
 *
 * 只作用于**展示文本副本**：`ReadingContent` 在解析器给出原文范围之后调用本类，
 * 原文范围、译文 `[N]` 配对、阅读进度 offset 与送去 LLM 的文本都不改变。
 * 不移植 `@js:` 脚本与超时重启：正则编译失败的规则跳过并落日志，单条替换失败
 * 保留该条输入继续后续规则，避免一条坏规则毁掉整段正文。
 */
class TextPurifier(
    rules: List<ReplaceRule>,
    private val bookTitle: String
) {
    private val contentRules: List<CompiledRule>
    private val titleRules: List<CompiledRule>

    init {
        val applicable = rules.filter { it.isEnabled && it.pattern.isNotEmpty() && appliesTo(it) }
            .sortedWith(compareBy({ it.order }, { it.id }))
        contentRules = applicable.filter { it.scopeContent }.mapNotNull(::compile)
        titleRules = applicable.filter { it.scopeTitle }.mapNotNull(::compile)
    }

    /** 净化正文段落；插图段（整段是 vrimg 链接）保持原样，否则图片无法渲染。 */
    fun purge(text: String): String {
        if (IllustrationLink.parse(text) != null) return text
        return contentRules.fold(text) { current, rule -> apply(current, rule) }
    }

    /** 净化章节标题；结果为空时保留原标题，避免出现空白章名。 */
    fun purgeTitle(title: String): String {
        val result = titleRules.fold(title) { current, rule -> apply(current, rule) }
        return result.ifBlank { title }
    }

    private fun appliesTo(rule: ReplaceRule): Boolean {
        if (scopeTokens(rule.excludeScope).any { bookTitle.contains(it, ignoreCase = true) }) return false
        val included = scopeTokens(rule.scope)
        return included.isEmpty() || included.any { bookTitle.contains(it, ignoreCase = true) }
    }

    private fun compile(rule: ReplaceRule): CompiledRule? {
        val error = rule.validationError()
        if (error != null) {
            AppLog.put("替换净化规则「${rule.displayName}」$error，已跳过")
            return null
        }
        val regex = if (rule.isRegex) runCatching { Regex(rule.pattern) }.getOrNull() else null
        if (rule.isRegex && regex == null) {
            AppLog.put("替换净化规则「${rule.displayName}」正则编译失败，已跳过")
            return null
        }
        return CompiledRule(rule, regex)
    }

    private fun apply(input: String, rule: CompiledRule): String = try {
        if (rule.isRegex) {
            rule.regex!!.replace(input, rule.replacement)
        } else {
            input.replace(rule.pattern, rule.replacement)
        }
    } catch (e: Exception) {
        // 非法替换串（如结尾的单个 $）只跳过该条规则，保留当前文本继续后续规则。
        AppLog.put("替换净化规则「${rule.rule.displayName}」执行失败，已跳过", e)
        input
    }

    private data class CompiledRule(
        val rule: ReplaceRule,
        val regex: Regex?
    ) {
        val isRegex: Boolean get() = rule.isRegex
        val pattern: String get() = rule.pattern
        val replacement: String get() = rule.replacement
    }

    companion object {
        private val SCOPE_SEPARATOR = Regex("[,;，；]")

        private fun scopeTokens(value: String?): List<String> =
            value?.takeIf { it.isNotBlank() }
                ?.split(SCOPE_SEPARATOR)
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                ?: emptyList()

        /**
         * 规则编辑器的即时预览：只跑当前草稿规则，忽略作用范围（预览的是规则本身的效果，
         * 而不是它是否命中某本书）。停用的规则也照常预览，方便确认后再启用。
         */
        fun preview(rule: ReplaceRule, content: String, title: String): TextPurifierPreview {
            if (!rule.isValid()) return TextPurifierPreview(content, title, valid = false)
            val purifier = TextPurifier(
                rules = listOf(rule.copy(scope = null, excludeScope = null, isEnabled = true)),
                bookTitle = ""
            )
            return TextPurifierPreview(
                content = purifier.purge(content),
                title = purifier.purgeTitle(title),
                valid = true
            )
        }

        /**
         * 规则集的稳定版本标识：供阅读器在规则变更后重建滚动/分页缓存。
         * 每个字符串带长度前缀，避免内容里的分隔符造成指纹碰撞。
         */
        fun fingerprint(rules: List<ReplaceRule>, bookTitle: String): String = buildString {
            appendPart(bookTitle)
            rules.sortedWith(compareBy({ it.order }, { it.id })).forEach { rule ->
                appendPart(rule.id.toString())
                appendPart(rule.name)
                appendPart(rule.pattern)
                appendPart(rule.replacement)
                appendPart(rule.scope.orEmpty())
                appendPart(rule.excludeScope.orEmpty())
                appendPart(rule.order.toString())
                append(if (rule.isEnabled) '1' else '0')
                append(if (rule.isRegex) '1' else '0')
                append(if (rule.scopeTitle) '1' else '0')
                append(if (rule.scopeContent) '1' else '0')
                append('|')
            }
        }

        private fun StringBuilder.appendPart(value: String) {
            append(value.length).append(':').append(value).append('|')
        }
    }
}
