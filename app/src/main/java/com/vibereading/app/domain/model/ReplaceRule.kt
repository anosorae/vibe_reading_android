package com.vibereading.app.domain.model

import com.google.gson.annotations.SerializedName

/**
 * 替换净化规则（移植自 Legado 的 replace_rules，只保留核心字段）。
 *
 * 规则按 [order] 升序链式作用：每条规则消费上一条的输出。作用对象只是展示文本——
 * 不改写章节原文，因此阅读进度的原文 offset 与 `[N]` 译文配对都不受影响。
 */
data class ReplaceRule(
    val id: Long = 0,
    /** 规则名称，同时用于在日志中定位出错规则。 */
    @SerializedName("name", alternate = ["replaceSummary"])
    val name: String = "",
    /**
     * 所属分组（单分组），null 表示未分组。
     *
     * 分组只用于浏览组织，不参与执行顺序与作用范围。Legado 的规则允许用逗号分隔属于多个
     * 分组，本 App 只保留第一个非空分组（见 [normalizeGroup]）。
     */
    val group: String? = null,
    /** 替换内容：正则模式为表达式，纯文本模式为字面串。 */
    @SerializedName("pattern", alternate = ["regex"])
    val pattern: String = "",
    /** 替换为：支持正则模式的 `$1` 等组引用。 */
    val replacement: String = "",
    /** 作用范围（书名子串，多个用逗号/分号分隔）；为空表示所有书。 */
    @SerializedName("scope", alternate = ["useTo"])
    val scope: String? = null,
    /** 排除范围，命中任一子串则该书不应用此规则。 */
    val excludeScope: String? = null,
    val scopeTitle: Boolean = false,
    val scopeContent: Boolean = true,
    @SerializedName("isEnabled", alternate = ["enable"])
    val isEnabled: Boolean = true,
    val isRegex: Boolean = true,
    @SerializedName("order", alternate = ["serialNumber"])
    val order: Int = 0
) {
    val displayName: String
        get() = name.ifBlank { pattern }.ifBlank { "未命名规则" }

    /** 归一化后的分组名；空白分组视为未分组。 */
    val groupName: String?
        get() = normalizeGroup(group)

    /**
     * 两条规则是否功能等价：比较匹配与作用范围字段，忽略 id/名称/顺序/启停/分组。
     *
     * 网络/文件导入用它判断「已存在」；调用方再叠加目标分组判断是否真的重复——
     * 同一条规则放进不同分组是合法的组织方式，不应互相判重。
     */
    fun sameContent(other: ReplaceRule): Boolean =
        pattern == other.pattern &&
            replacement == other.replacement &&
            isRegex == other.isRegex &&
            scope.trimmedOrNull() == other.scope.trimmedOrNull() &&
            excludeScope.trimmedOrNull() == other.excludeScope.trimmedOrNull() &&
            scopeTitle == other.scopeTitle &&
            scopeContent == other.scopeContent

    /**
     * 校验规则是否可执行；返回 null 表示通过。
     *
     * 正则以 `Regex` 编译结果为准；裸 `|` 结尾是 Legado 里常见的坏规则（例如编辑时
     * 误删了最后一个分支），这里提前拒绝，避免把「匹配一切」当成有效规则静默执行。
     */
    fun validationError(): String? {
        if (pattern.isEmpty()) return "替换内容不能为空"
        if (!isRegex) return null
        if (pattern.endsWith('|') && !pattern.endsWith("\\|")) {
            return "正则表达式不能以裸 | 结尾"
        }
        return runCatching {
            // log-check: ignore 编译异常会作为用户可见的校验错误返回并在编辑器中展示，不落日志
            Regex(pattern)
        }.exceptionOrNull()?.let {
            "正则表达式无效：${it.message ?: "语法错误"}"
        }
    }

    fun isValid(): Boolean = validationError() == null

    companion object {
        private val GROUP_SEPARATORS = Regex("[,，;；]")

        /**
         * 分组名归一化：Legado 用逗号分隔多分组，本 App 只保留第一个非空分段。
         * 返回 null 表示未分组。
         */
        fun normalizeGroup(raw: String?): String? =
            raw?.split(GROUP_SEPARATORS)
                ?.firstOrNull { it.isNotBlank() }
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
    }
}

private fun String?.trimmedOrNull(): String? = this?.trim()?.takeIf { it.isNotEmpty() }
