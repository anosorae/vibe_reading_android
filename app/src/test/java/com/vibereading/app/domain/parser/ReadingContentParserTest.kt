package com.vibereading.app.domain.parser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadingContentParserTest {

    @Test
    fun `paragraph ranges point at exact source text`() {
        val content = "  第一段  \n\n第二段\n\n第三段  "

        val paragraphs = ReadingContentParser.parseParagraphs(content)

        assertEquals(listOf("第一段", "第二段", "第三段"), paragraphs.map { it.text })
        assertTrue(paragraphs.all { it.isFrom(content) })
        assertEquals("第一段", content.substring(paragraphs[0].startOffset, paragraphs[0].endOffset))
        assertEquals("第二段", content.substring(paragraphs[1].startOffset, paragraphs[1].endOffset))
        assertEquals("第三段", content.substring(paragraphs[2].startOffset, paragraphs[2].endOffset))
        assertEquals(2, paragraphs[0].startOffset)
        assertEquals(content.length - 2, paragraphs.last().endOffset)
    }

    @Test
    fun `without blank lines each non blank line is a paragraph`() {
        val paragraphs = ReadingContentParser.parseParagraphs("第一行\n\n")

        assertEquals(listOf("第一行"), paragraphs.map { it.text })
        assertEquals(listOf("第一行"), ReadingContentParser.parseParagraphs("第一行").map { it.text })
    }

    @Test
    fun `crlf cr and whitespace-only lines use the same paragraph boundaries`() {
        val lf = ReadingContentParser.parseParagraphs("甲\n\n乙\n丙").map { it.text }
        val crlf = ReadingContentParser.parseParagraphs("甲\r\n\r\n乙\r\n丙").map { it.text }
        val cr = ReadingContentParser.parseParagraphs("甲\r\r乙\r丙").map { it.text }
        val whitespace = ReadingContentParser.parseParagraphs("甲\r\n \t\r\n乙\r\n丙").map { it.text }

        fun normalize(text: String) = text.replace("\r\n", "\n").replace('\r', '\n')
        assertEquals(lf, lf)
        assertEquals(lf.map(::normalize), crlf.map(::normalize))
        assertEquals(lf.map(::normalize), cr.map(::normalize))
        assertEquals(lf.map(::normalize), whitespace.map(::normalize))
    }

    @Test
    fun `source ranges exclude separators but preserve internal whitespace`() {
        val content = "  甲  \r\n\r\n乙  丙  "
        val paragraphs = ReadingContentParser.parseParagraphs(content)

        assertEquals(listOf("甲", "乙  丙"), paragraphs.map { it.text })
        assertTrue(paragraphs.all { it.isFrom(content) })
        assertEquals("乙  丙", content.substring(paragraphs[1].startOffset, paragraphs[1].endOffset))
    }

    @Test
    fun `缩进逐行正文与空行混排时每段保留准确原文范围`() {
        val content = "　　其实钟彧昨天说它是一个体力活。\r\n" +
            "　　而到了眼保健操的时间呢，他们又得完成检查。\r\n\r\n" +
            "　　后面的段落也应独立。\r\n"
        val paragraphs = ReadingContentParser.parseTxtParagraphs(content)
        assertEquals(
            listOf("其实钟彧昨天说它是一个体力活。", "而到了眼保健操的时间呢，他们又得完成检查。", "后面的段落也应独立。"),
            paragraphs.map { it.text }
        )
        assertTrue(paragraphs.all { it.isFrom(content) })
        assertEquals(content.indexOf("而到了"), paragraphs[1].startOffset)
        assertEquals(content.indexOf("后面的"), paragraphs[2].startOffset)
    }

    @Test
    fun `半角空格和制表缩进分段但保留未缩进的段内换行`() {
        val content = "  第一段开头\n同段续行  保留空格\n\t第二段开头\n同段继续\n\n第三段。"
        val paragraphs = ReadingContentParser.parseTxtParagraphs(content)
        assertEquals(
            listOf("第一段开头\n同段续行  保留空格", "第二段开头\n同段继续", "第三段。"),
            paragraphs.map { it.text }
        )
        assertTrue(paragraphs.all { it.isFrom(content) })
        assertEquals(content.indexOf("第二段"), paragraphs[1].startOffset)
    }

    @Test
    fun `TXT导入忽略首尾空行但保留UTF16段落范围`() {
        val content = "\n\n甲😀\n乙\n丙\n\n"
        val paragraphs = ReadingContentParser.parseTxtParagraphs(content)
        assertEquals(listOf("甲😀", "乙", "丙"), paragraphs.map { it.text })
        assertTrue(paragraphs.all { it.isFrom(content) })
        assertEquals(content.indexOf("乙"), paragraphs[1].startOffset)
    }

    @Test
    fun `已有章节的缩进续行和首尾空行不改变既有译文标记对应关系`() {
        val content = "甲\n  乙\n\n丙"
        val pairs = ReadingContentParser.parseBilingualParagraphs("[1] one\n[2] two", content)
        assertEquals(listOf("甲\n  乙", "丙"), pairs.map { it.original?.text.orEmpty() })
        assertEquals(listOf("one", "two"), pairs.map { it.translatedText })
        assertEquals(content.indexOf("丙"), pairs[1].original!!.startOffset)
        assertTrue(pairs.all { it.original!!.isFrom(content) })

        val edgeBlanks = "\n甲\n乙\n"
        val legacyPairs = ReadingContentParser.parseBilingualParagraphs("[1] one", edgeBlanks)
        assertEquals(listOf("甲\n乙"), legacyPairs.map { it.original?.text.orEmpty() })
        assertTrue(legacyPairs.single().original!!.isFrom(edgeBlanks))
    }

    @Test
    fun `marked translations preserve marker and source offset`() {
        val original = "甲\n\n乙"

        val pairs = ReadingContentParser.parseBilingualParagraphs("[1] one\n[2] two", original)

        assertEquals(listOf(1, 2), pairs.map { it.marker })
        assertEquals(listOf("one", "two"), pairs.map { it.translatedText })
        assertEquals(listOf("甲", "乙"), pairs.map { it.original?.text.orEmpty() })
        assertEquals(0, pairs[0].original?.startOffset)
        assertEquals(3, pairs[1].original?.startOffset)
    }

    @Test
    fun `invalid marker does not silently bind another source paragraph`() {
        val pair = ReadingContentParser.parseBilingualParagraphs("[9] orphan", "原文").single()

        assertEquals(9, pair.marker)
        assertEquals("orphan", pair.translatedText)
        assertFalse(pair.original != null)
        assertEquals("", pair.original?.text.orEmpty())
    }

    @Test
    fun `missing legal marker keeps original paragraph`() {
        val pairs = ReadingContentParser.parseBilingualParagraphs("[1] one\n[3] three", "甲\n\n乙\n\n丙")

        assertEquals(listOf(1, 2, 3), pairs.map { it.marker })
        assertEquals(listOf("one", "", "three"), pairs.map { it.translatedText })
        assertEquals(listOf("甲", "乙", "丙"), pairs.map { it.original?.text.orEmpty() })
        assertEquals(3, pairs[1].original?.startOffset)
    }

    @Test
    fun `invalid marked translation is retained without fake offset`() {
        val content = com.vibereading.app.domain.model.Chapter(
            id = 7L,
            bookId = 1L,
            title = "测试",
            chapterIndex = 0,
            content = "甲\n\n乙",
            translatedContent = "[1] one\n[9] orphan"
        )
        val reading = com.vibereading.app.ui.reader.content.ReadingContent.fromChapter(content)

        assertEquals(listOf("one", "", "orphan"), reading.paragraphs.map { it.translatedText.orEmpty() })
        assertEquals(listOf(0, 3, -1), reading.paragraphs.map { it.sourceStartOffset })
    }
}
