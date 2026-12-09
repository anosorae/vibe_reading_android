package com.vibereading.app.ui.settings

import com.vibereading.app.domain.model.ReplaceRule

/** 规则列表的分组/状态筛选；筛选只是浏览维度，不影响规则执行顺序。 */
sealed interface RuleGroupFilter {
    data object All : RuleGroupFilter

    /** 只看已启用的规则（与分组归属无关）。 */
    data object Enabled : RuleGroupFilter

    /** 只看已停用的规则（与分组归属无关）。 */
    data object Disabled : RuleGroupFilter

    data object Ungrouped : RuleGroupFilter
    data class Named(val name: String) : RuleGroupFilter
}

/** 导入时对目标分组的处理方式。 */
sealed interface ImportGroupTarget {
    /** 保留导入内容自带的规则分组。 */
    data object Keep : ImportGroupTarget

    /** 全部导入为未分组。 */
    data object None : ImportGroupTarget

    /** 全部导入到指定分组（可新建）。 */
    data class Named(val name: String) : ImportGroupTarget
}

/** 规则集里出现过的分组名，按字典序稳定排序。 */
internal fun groupNamesOf(rules: List<ReplaceRule>): List<String> =
    rules.mapNotNull { it.groupName }.distinct().sorted()

internal fun List<ReplaceRule>.filterByGroup(filter: RuleGroupFilter): List<ReplaceRule> =
    when (filter) {
        RuleGroupFilter.All -> this
        RuleGroupFilter.Enabled -> filter { it.isEnabled }
        RuleGroupFilter.Disabled -> filter { !it.isEnabled }
        RuleGroupFilter.Ungrouped -> filter { it.groupName == null }
        is RuleGroupFilter.Named -> filter { it.groupName == filter.name }
    }

/** 导入目标分组落到某条规则上的最终分组。 */
internal fun ImportGroupTarget.groupFor(rule: ReplaceRule): String? = when (this) {
    ImportGroupTarget.Keep -> rule.groupName
    ImportGroupTarget.None -> null
    is ImportGroupTarget.Named -> ReplaceRule.normalizeGroup(name)
}
