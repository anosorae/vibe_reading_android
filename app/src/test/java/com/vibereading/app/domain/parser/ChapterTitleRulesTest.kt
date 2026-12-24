package com.vibereading.app.domain.parser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 章节标题章号解析与重复标题身份判定。 */
class ChapterTitleRulesTest {

    @Test
    fun `解析中文与阿拉伯章号`() {
        assertEquals(1, ChapterTitleRules.parseChapterNumber("一"))
        assertEquals(10, ChapterTitleRules.parseChapterNumber("十"))
        assertEquals(11, ChapterTitleRules.parseChapterNumber("十一"))
        assertEquals(20, ChapterTitleRules.parseChapterNumber("二十"))
        assertEquals(102, ChapterTitleRules.parseChapterNumber("一百零二"))
        assertEquals(204, ChapterTitleRules.parseChapterNumber("两百零四"))
        assertEquals(2004, ChapterTitleRules.parseChapterNumber("两千零四"))
        assertEquals(1351, ChapterTitleRules.parseChapterNumber("一千三百五十一"))
        assertEquals(1380, ChapterTitleRules.parseChapterNumber("一千三百八十"))
        assertEquals(11, ChapterTitleRules.parseChapterNumber("壹拾壹"))
        assertEquals(138, ChapterTitleRules.parseChapterNumber("138"))
        assertEquals(1380, ChapterTitleRules.parseChapterNumber("1千3百8十"))
        assertEquals(10001, ChapterTitleRules.parseChapterNumber("一万零一"))
        assertEquals(100000, ChapterTitleRules.parseChapterNumber("十万"))
        assertEquals(1230000, ChapterTitleRules.parseChapterNumber("一百二十三万"))
    }

    @Test
    fun `非法章号返回空`() {
        assertNull(ChapterTitleRules.parseChapterNumber(""))
        assertNull(ChapterTitleRules.parseChapterNumber("abc"))
        assertNull(ChapterTitleRules.parseChapterNumber("一亿"))
    }

    @Test
    fun `提取显式编号标题身份并比较标题相容性`() {
        val id = ChapterTitleRules.numberedChapterTitle("第一千四百零二章 曹洋的离开")
        assertEquals("章", id?.unit)
        assertEquals(1402, id?.number)
        assertEquals("曹洋的离开", id?.titleRest)
        assertTrue(ChapterTitleRules.isCompatibleTitleRest("死讯传播", "死讯"))
        assertTrue(ChapterTitleRules.isCompatibleTitleRest("会议提前开启", "会议提前"))
        assertFalse(ChapterTitleRules.isCompatibleTitleRest("甲", "乙"))
        assertNull(ChapterTitleRules.numberedChapterTitle("Chapter 29 Birth"))
    }
}
