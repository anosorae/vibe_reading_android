package com.vibereading.app.domain.parser

import com.vibereading.app.domain.model.ReplaceRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TextPurifierTest {

    private fun rule(
        pattern: String,
        replacement: String,
        isRegex: Boolean = true,
        order: Int = 1,
        scope: String? = null,
        excludeScope: String? = null,
        scopeTitle: Boolean = false,
        scopeContent: Boolean = true,
        enabled: Boolean = true,
        id: Long = order.toLong()
    ) = ReplaceRule(
        id = id,
        name = "规则$order",
        pattern = pattern,
        replacement = replacement,
        scope = scope,
        excludeScope = excludeScope,
        scopeTitle = scopeTitle,
        scopeContent = scopeContent,
        isEnabled = enabled,
        isRegex = isRegex,
        order = order
    )

    @Test
    fun `regex rule replaces globally and supports group reference`() {
        val p = TextPurifier(listOf(rule("请收藏(本站|本书)", "[广告:$1]")), "测试书")
        assertEquals("甲[广告:本站]乙[广告:本书]", p.purge("甲请收藏本站乙请收藏本书"))
    }

    @Test
    fun `plain rule replaces all literal occurrences`() {
        val p = TextPurifier(listOf(rule("^", "", isRegex = false)), "测试书")
        assertEquals("abc", p.purge("^a^b^c^"))
    }

    @Test
    fun `rules are chained in order and consume previous output`() {
        val rules = listOf(
            rule("A", "B", order = 1),
            rule("B", "C", order = 2)
        )
        assertEquals("CCC", TextPurifier(rules, "测试书").purge("AAA"))
        // 引擎按 order 升序执行，与传入列表顺序无关
        assertEquals("CCC", TextPurifier(rules.reversed(), "测试书").purge("AAA"))
    }

    @Test
    fun `scope and excludeScope match book title substrings`() {
        val scoped = listOf(rule("甲", "乙", scope = "书名A，书名B"))
        assertEquals("乙", TextPurifier(scoped, "书名A 第一卷").purge("甲"))
        assertEquals("甲", TextPurifier(scoped, "别的书").purge("甲"))

        val excluded = listOf(rule("甲", "乙", excludeScope = "禁书"))
        assertEquals("甲", TextPurifier(excluded, "禁书传").purge("甲"))
        assertEquals("乙", TextPurifier(excluded, "普通书").purge("甲"))
    }

    @Test
    fun `title and content rules are applied to their own surface`() {
        val rules = listOf(
            rule("第", "Chapter ", scopeTitle = true, scopeContent = false, order = 1),
            rule("广告", "", scopeContent = true, scopeTitle = false, order = 2)
        )
        val p = TextPurifier(rules, "任意书")
        assertEquals("Chapter 一章", p.purgeTitle("第一章"))
        assertEquals("正文", p.purge("正文广告"))
    }

    @Test
    fun `invalid regex and disabled rules are skipped without crashing`() {
        val rules = listOf(
            rule("[", "x", order = 1),                 // 非法正则
            rule("|", "x", order = 2),                 // 裸尾 |
            rule("甲", "乙", enabled = false, order = 3)
        )
        val p = TextPurifier(rules, "任意书")
        assertEquals("甲", p.purge("甲"))
    }

    @Test
    fun `illustration paragraphs keep the vrimg token untouched`() {
        val link = IllustrationLink.build("1/a.jpg", 100, 50)
        val p = TextPurifier(listOf(rule("a", "b")), "任意书")
        assertEquals(link, p.purge(link))
    }

    @Test
    fun `blank title result falls back to original title`() {
        val p = TextPurifier(listOf(rule(".*", "", scopeTitle = true, scopeContent = false)), "任意书")
        assertEquals("原章名", p.purgeTitle("原章名"))
    }

    @Test
    fun `preview applies a scoped rule to both content and title`() {
        val rule = ReplaceRule(
            name = "预览",
            pattern = "广告",
            replacement = "",
            scope = "某本不存在的书",
            scopeTitle = true,
            scopeContent = true
        )
        val preview = TextPurifier.preview(rule, "正文广告", "第一章 广告")
        assertTrue(preview.valid)
        assertEquals("正文", preview.content)
        assertEquals("第一章 ", preview.title)
    }

    @Test
    fun `preview keeps input when the rule is invalid`() {
        val rule = ReplaceRule(pattern = "[", replacement = "x")
        val preview = TextPurifier.preview(rule, "正文", "标题")
        assertTrue(!preview.valid)
        assertEquals("正文", preview.content)
        assertEquals("标题", preview.title)
    }

    @Test
    fun `validation reports empty and malformed regex patterns`() {
        assertEquals("替换内容不能为空", ReplaceRule(pattern = "").validationError())
        assertTrue(ReplaceRule(pattern = "[").validationError()!!.contains("正则表达式无效"))
        assertTrue(ReplaceRule(pattern = "a|").validationError()!!.contains("裸 |"))
        assertEquals(null, ReplaceRule(pattern = "a|", isRegex = false).validationError())
        assertEquals(null, ReplaceRule(pattern = "a\\|").validationError())
    }

    @Test
    fun `fingerprint is stable and changes with rule content and book title`() {
        val rules = listOf(rule("甲", "乙"))
        val first = TextPurifier.fingerprint(rules, "书名")
        assertEquals(first, TextPurifier.fingerprint(rules, "书名"))
        assertNotEquals(first, TextPurifier.fingerprint(rules, "别的书"))
        assertNotEquals(first, TextPurifier.fingerprint(listOf(rule("甲", "丙")), "书名"))
        assertTrue(first.contains("书名"))
    }
}
