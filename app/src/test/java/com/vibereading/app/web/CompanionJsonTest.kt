package com.vibereading.app.web

import com.vibereading.app.domain.model.Book
import com.vibereading.app.domain.model.BookShelfItem
import com.vibereading.app.domain.model.Chapter
import com.vibereading.app.domain.model.ReplaceRule
import com.vibereading.app.domain.parser.TextPurifier
import com.vibereading.app.ui.reader.content.ReadingContent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Web 伴读 JSON 层单测：统一内容模型到伴读段落的映射
 * （offset 半开区间、插图段、无原文范围哨兵 -1）。
 * offset 归一化语义由 `ReadingPositionTest#clampOffset` 覆盖（已收敛到 domain 单一入口）。
 */
class CompanionJsonTest {

    // ── 段落映射：单语章节 ──

    @Test
    fun `paragraph mapping keeps source offsets for monolingual chapter`() {
        val content = "第一段内容。\n\n第二段内容。"
        val chapter = Chapter(bookId = 1, title = "章", chapterIndex = 0, content = content)
        val mapped = CompanionChapterContent.from(ReadingContent.fromChapter(chapter))

        assertEquals(2, mapped.paragraphs.size)
        assertEquals("p", mapped.paragraphs[0].type)
        val p0 = mapped.paragraphs[0]
        assertEquals(content.indexOf("第一段内容。"), p0.start)
        assertEquals(content.indexOf("第一段内容。") + "第一段内容。".length, p0.end)
        // 半开区间：start 指向段首字符，end 不含
        assertTrue(p0.start < p0.end)
        assertNull(p0.trans)
        assertNull(p0.imgUrl)
    }

    @Test
    fun `paragraph mapping carries translation for bilingual chapter`() {
        val original = "Hello world.\n\nSecond paragraph."
        val translation = "[1] 你好，世界。\n\n[2] 第二段。"
        val chapter = Chapter(
            bookId = 1, title = "章", chapterIndex = 0,
            content = original, translatedContent = translation,
            status = Chapter.STATUS_DONE
        )
        val mapped = CompanionChapterContent.from(ReadingContent.fromChapter(chapter))

        val withTrans = mapped.paragraphs.filter { it.trans != null }
        assertEquals(2, withTrans.size)
        // 中文书的译文侧是英文…反过来：中文书原文是中文侧；这里原文是英文书场景
        // 关键断言：每段都保留原文范围，供 Web 端进度定位
        withTrans.forEach { p ->
            assertTrue(p.start >= 0)
            assertTrue(p.end > p.start)
        }
    }

    @Test
    fun `illustration paragraph maps to img type with url and size`() {
        val content = "正文段落。\n\n![插图](vrimg://7/abc123.jpg 400x300)\n\n尾段。"
        val chapter = Chapter(bookId = 7, title = "章", chapterIndex = 0, content = content)
        val mapped = CompanionChapterContent.from(ReadingContent.fromChapter(chapter))

        val img = mapped.paragraphs.first { it.type == "img" }
        assertEquals("/img/7/abc123.jpg", img.imgUrl)
        assertEquals(400, img.imgW)
        assertEquals(300, img.imgH)
        assertNull(img.src) // 插图段不吐文本
    }

    @Test
    fun `purified paragraphs keep original offsets for web progress sync`() {
        val content = "第一段内容。\n\n第二段内容。"
        val chapter = Chapter(bookId = 1, title = "章", chapterIndex = 0, content = content)
        val purifier = TextPurifier(
            listOf(ReplaceRule(pattern = "第一段", replacement = "净化段")), "任意书"
        )
        val mapped = CompanionChapterContent.from(ReadingContent.fromChapter(chapter, purifier))

        assertEquals("净化段内容。", mapped.paragraphs[0].src)
        assertEquals(content.indexOf("第一段内容。"), mapped.paragraphs[0].start)
        assertEquals(content.indexOf("第一段内容。") + 6, mapped.paragraphs[0].end)
    }

    @Test
    fun `companion chapter and shelf titles use the purifier`() {
        val purifier = TextPurifier(
            listOf(
                ReplaceRule(
                    pattern = "第",
                    replacement = "Chapter ",
                    scopeTitle = true,
                    scopeContent = false
                )
            ),
            "书"
        )
        val chapter = Chapter(bookId = 1, title = "第一章", section = "第一卷", chapterIndex = 0)
        val mapped = CompanionChapter.from(chapter, purifier)
        assertEquals("Chapter 一章", mapped.title)
        // 卷名不是章节标题，保持原样
        assertEquals("第一卷", mapped.section)

        val item = BookShelfItem(
            book = Book(title = "书"),
            lastReadChapterTitle = "第一章"
        )
        assertEquals("Chapter 一章", CompanionBook.from(item, purifier).lastReadChapterTitle)
    }

    @Test
    fun `companion chapter list keeps status constants`() {
        val c = CompanionChapter.from(
            Chapter(bookId = 1, title = "t", chapterIndex = 0, status = Chapter.STATUS_FAILED, errorMessage = "超时")
        )
        assertEquals(-1, c.status)
        assertEquals("超时", c.errorMessage)
        assertTrue(CompanionResult.success(null).ok)
        assertFalse(CompanionResult.failure("e").ok)
    }
}
