package com.vibereading.app.ui.settings

import com.vibereading.app.domain.model.ReplaceRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RuleGroupingTest {

    @Test
    fun `group names are normalized distinct and sorted`() {
        val rules = listOf(
            ReplaceRule(group = "B", pattern = "1"),
            ReplaceRule(group = " A ", pattern = "2"),
            ReplaceRule(group = "B", pattern = "3"),
            ReplaceRule(group = null, pattern = "4"),
            ReplaceRule(group = "   ", pattern = "5")
        )
        assertEquals(listOf("A", "B"), groupNamesOf(rules))
    }

    @Test
    fun `filters split all ungrouped and named groups`() {
        val rules = listOf(
            ReplaceRule(id = 1L, group = "A", pattern = "a"),
            ReplaceRule(id = 2L, group = null, pattern = "b"),
            ReplaceRule(id = 3L, group = "B", pattern = "c")
        )
        assertEquals(listOf(1L, 2L, 3L), rules.filterByGroup(RuleGroupFilter.All).map { it.id })
        assertEquals(listOf(2L), rules.filterByGroup(RuleGroupFilter.Ungrouped).map { it.id })
        assertEquals(listOf(1L), rules.filterByGroup(RuleGroupFilter.Named("A")).map { it.id })
    }

    @Test
    fun `enabled and disabled filters split by state`() {
        val rules = listOf(
            ReplaceRule(id = 1L, pattern = "a", isEnabled = true),
            ReplaceRule(id = 2L, pattern = "b", isEnabled = false),
            ReplaceRule(id = 3L, pattern = "c", isEnabled = true)
        )
        assertEquals(listOf(1L, 3L), rules.filterByGroup(RuleGroupFilter.Enabled).map { it.id })
        assertEquals(listOf(2L), rules.filterByGroup(RuleGroupFilter.Disabled).map { it.id })
    }

    @Test
    fun `import group target resolves against rule`() {
        val rule = ReplaceRule(group = "自带", pattern = "a")
        assertEquals("自带", ImportGroupTarget.Keep.groupFor(rule))
        assertEquals(null, ImportGroupTarget.None.groupFor(rule))
        assertEquals("目标", ImportGroupTarget.Named(" 目标 ").groupFor(rule))
    }

    @Test
    fun `same content ignores identity and grouping but not scope flags`() {
        val base = ReplaceRule(
            id = 1L, name = "甲", group = "A", pattern = "广告", replacement = "",
            isRegex = true, scope = "书名", scopeTitle = true, scopeContent = true,
            isEnabled = true, order = 1
        )
        val same = base.copy(id = 2L, name = "乙", group = "B", isEnabled = false, order = 9)
        assertTrue(base.sameContent(same))
        assertFalse(base.sameContent(base.copy(scopeTitle = false)))
        assertFalse(base.sameContent(base.copy(scopeContent = false)))
        assertFalse(base.sameContent(base.copy(scope = null)))
        assertFalse(base.sameContent(base.copy(replacement = "推广")))
        assertFalse(base.sameContent(base.copy(isRegex = false)))
    }
}
