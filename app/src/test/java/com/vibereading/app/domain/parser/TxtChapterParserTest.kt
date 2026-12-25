package com.vibereading.app.domain.parser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** TXT 章节解析：句号/问号标题召回、页间重复标题合并与不吞正文契约。 */
class TxtChapterParserTest {

    private fun parse(text: String): List<TxtParser.ChapterDict> =
        TxtParser.parseText(text.trimIndent() + "\n")

    @Test
    fun `无分隔符句号和问号收尾的编号章名可识别`() {
        val chapters = parse(
            """
            第一章论坛里的鬼故事。
            内容甲。
            第二章临时讲课
            内容乙。
            第三章鬼域。
            内容丙。
            第二十五章你哪来的爸？
            内容丁。
            第六十七章你想多了。
            内容戊。
            第两百八十六章交个朋友吧。
            内容己。
            """
        )
        assertEquals(
            listOf(
                "第一章论坛里的鬼故事。",
                "第二章临时讲课",
                "第三章鬼域。",
                "第二十五章你哪来的爸？",
                "第六十七章你想多了。",
                "第两百八十六章交个朋友吧。"
            ),
            chapters.map { it.title }
        )
        assertEquals(
            listOf("内容甲。", "内容乙。", "内容丙。", "内容丁。", "内容戊。", "内容己。"),
            chapters.map { it.content }
        )
    }

    @Test
    fun `句号问号收尾的叙述性正文行仍判正文`() {
        val chapters = parse(
            """
            第一章 唯一

            第一场大雪纷纷扬扬落下…
            第七场。
            第二章的故事讲完了。
            第二章讲完了？
            2.能量传输系统线路升级…

            正文结束。
            """
        )
        val chapter = chapters.single()
        assertEquals("第一章 唯一", chapter.title)
        listOf(
            "第一场大雪纷纷扬扬落下…",
            "第七场。",
            "第二章的故事讲完了。",
            "第二章讲完了？",
            "2.能量传输系统线路升级…",
            "正文结束。"
        ).forEach { assertTrue("应保留正文：$it", chapter.content.contains(it)) }
    }

    @Test
    fun `纯符号数字行不再拆章且保留为正文`() {
        val chapters = parse(
            """
            第一章 开端

            12000——13000——14000——
            20000——
            138.......
            数字飙升的非常迅猛。
            """
        )
        val chapter = chapters.single()
        assertEquals("第一章 开端", chapter.title)
        listOf("12000——13000——14000——", "20000——", "138.......", "数字飙升的非常迅猛。").forEach {
            assertTrue("应保留正文：$it", chapter.content.contains(it))
        }
    }

    @Test
    fun `带文字内容的数字标题仍可识别`() {
        val chapters = parse(
            """
            039：你愿意战斗吗?
            内容甲。

            1. Good Morning Brother
            内容乙。
            """
        )
        assertEquals(listOf("039：你愿意战斗吗?", "1. Good Morning Brother"), chapters.map { it.title })
        assertEquals(listOf("内容甲。", "内容乙。"), chapters.map { it.content })
    }

    @Test
    fun `同章页间重复标题合并并清除标记`() {
        val chapters = parse(
            """
            第一章 甲
            第一段。
            林北也意识(本章未完！)
            第一章 甲
            到了后面。
            """
        ).single()
        assertEquals("第一章 甲", chapters.title)
        assertEquals("第一段。\n\n林北也意识\n\n到了后面。", chapters.content)
        assertFalse(chapters.content.contains("本章未完"))
    }

    @Test
    fun `截短标题与段末重复标题仍按同章合并`() {
        val chapters = parse(
            """
            第一千三百八十章死讯传播

            第一段。

            第一千三百八十章死讯

            第二段。

            第一千三百八十九章会议提前开启

            第三段。

            第一千三百八十九章会议提前

            第四段。
            """
        )
        assertEquals(
            listOf("第一千三百八十章死讯传播", "第一千三百八十九章会议提前开启"),
            chapters.map { it.title }
        )
        assertEquals(listOf("第一段。\n\n第二段。", "第三段。\n\n第四段。"), chapters.map { it.content })
    }

    @Test
    fun `中文与阿拉伯章号混写的重复标题合并`() {
        val chapters = parse(
            """
            第一千三百五十一章红色的武器

            ，！

            第1351章红色的武器

            内容继续。
            """
        ).single()
        assertEquals("第一千三百五十一章红色的武器", chapters.title)
        assertEquals("，！\n\n内容继续。", chapters.content)
    }

    @Test
    fun `同章号不同标题不合并`() {
        val chapters = parse(
            """
            第一百章 甲
            内容甲。
            第一百章 乙
            内容乙。
            """
        )
        assertEquals(listOf("第一百章 甲", "第一百章 乙"), chapters.map { it.title })
        assertEquals(listOf("内容甲。", "内容乙。"), chapters.map { it.content })
    }

    @Test
    fun `悬空重复标题不产生空章`() {
        val chapters = parse(
            """
            第一章 甲
            内容甲。
            第一章 甲
            第二章 乙
            内容乙。
            """
        )
        assertEquals(listOf("第一章 甲", "第二章 乙"), chapters.map { it.title })
        assertEquals(listOf("内容甲。", "内容乙。"), chapters.map { it.content })

        val eof = parse("第一章 甲\n内容甲。\n第一章 甲\n")
        assertEquals(1, eof.size)
        assertEquals("内容甲。", eof.single().content)
    }

    @Test
    fun `多次重复标题只保留一章`() {
        val chapter = parse(
            """
            第一章 甲
            一。
            第一章 甲
            二。
            第一章 甲
            三。
            """
        ).single()
        assertEquals("第一章 甲", chapter.title)
        assertEquals("一。\n\n二。\n\n三。", chapter.content)
    }

    @Test
    fun `跨卷重编号不误合并`() {
        val chapters = parse(
            """
            第一卷 上
            第一章 开始
            内容甲。
            第二卷 下
            第一章 开始
            内容乙。
            """
        )
        assertEquals(2, chapters.size)
        assertEquals(listOf("第一卷 上", "第二卷 下"), chapters.map { it.section })
        assertEquals(listOf("内容甲。", "内容乙。"), chapters.map { it.content })
    }

    @Test
    fun `特殊章名重复不参与合并`() {
        val chapters = parse(
            """
            番外
            内容甲。
            番外
            内容乙。
            """
        )
        assertEquals(listOf("番外", "番外"), chapters.map { it.title })
        assertEquals(listOf("内容甲。", "内容乙。"), chapters.map { it.content })
    }

    @Test
    fun `非重复标题处的防盗标记保留正文`() {
        val chapters = parse(
            """
            第一章 甲
            内容甲。(本章未完！)
            第二章 乙
            内容乙。
            """
        )
        assertEquals("内容甲。(本章未完！)", chapters[0].content)
        assertEquals("内容乙。", chapters[1].content)
    }

    @Test
    fun `前置正文仍保存为序章且句号标题不吞序章`() {
        val chapters = parse(
            """
            版权信息。
            第一章论坛里的鬼故事。
            内容甲。
            """
        )
        assertEquals(listOf("序章", "第一章论坛里的鬼故事。"), chapters.map { it.title })
        assertEquals("版权信息。", chapters[0].content)
        assertEquals("内容甲。", chapters[1].content)
    }

    @Test
    fun `重复标题合并只删除重复标题与标记其余正文行全部保留`() {
        val input = """
            第一章 甲
            第一段。
            138.......
            林北也意识(本章未完！)
            第一章 甲
            到了后面。
            第二章 乙
            内容乙。
        """.trimIndent() + "\n"
        val chapters = TxtParser.parseText(input)
        assertEquals(listOf("第一章 甲", "第二章 乙"), chapters.map { it.title })
        assertEquals("第一段。\n\n138.......\n\n林北也意识\n\n到了后面。", chapters[0].content)
        assertEquals("内容乙。", chapters[1].content)
        // 输入中除被删除的重复标题行与标记片段外，每个非空行都必须出现在输出中
        val outputText = chapters.joinToString("\n") { "${it.title}\n${it.content}" }
        listOf("第一段。", "138.......", "林北也意识", "到了后面。", "内容乙。").forEach {
            assertTrue("不得吞正文：$it", outputText.contains(it))
        }
    }

    @Test
    fun `卷目录枚举行不误判为卷名且保留正文`() {
        val chapters = parse(
            """
            全书共七卷，目录如下：
            　　第壹卷、第贰卷、第叁卷、第肆卷、第伍卷、第陆卷、第柒卷
            第一章 童年
            内容甲。
            """
        )
        assertEquals(listOf("序章", "第一章 童年"), chapters.map { it.title })
        assertTrue(chapters[0].content.contains("第壹卷、第贰卷、第叁卷、第肆卷、第伍卷、第陆卷、第柒卷"))
        assertNull(chapters[1].section)
        assertEquals("内容甲。", chapters[1].content)
    }

    @Test
    fun `装饰卷头与书名前缀卷头可解析为卷名`() {
        val chapters = parse(
            """
            ·第壹卷·
            明朝那些事儿第壹卷
            前言
            内容甲。
            明朝那些事儿第壹卷·朱元璋篇
            第一章 童年
            内容乙。
            ·第贰卷·
            明朝那些事儿第贰卷·朱棣篇
            第一章 帝王的烦恼
            内容丙。
            """
        )
        assertEquals(listOf("前言", "第一章 童年", "第一章 帝王的烦恼"), chapters.map { it.title })
        assertEquals(
            listOf("第壹卷", "第壹卷·朱元璋篇", "第贰卷·朱棣篇"),
            chapters.map { it.section }
        )
        assertEquals(listOf("内容甲。", "内容乙。", "内容丙。"), chapters.map { it.content })
        val contentText = chapters.joinToString("\n") { it.content }
        assertFalse(contentText.contains("·第壹卷·"))
        assertFalse(contentText.contains("明朝那些事儿"))
    }

    @Test
    fun `书名号结尾的合法卷名不回归`() {
        val chapters = parse(
            """
            第三卷《泱泱大唐》
            第一章 起
            内容甲。
            """
        )
        assertEquals("第三卷《泱泱大唐》", chapters.single().section)
        assertEquals("第一章 起", chapters.single().title)
        assertEquals("内容甲。", chapters.single().content)

        val second = parse(
            """
            第五卷《只是情窦初开刚好遇到你》（2017——2018）
            第一章 起
            内容乙。
            """
        )
        assertEquals("第五卷《只是情窦初开刚好遇到你》（2017——2018）", second.single().section)
        assertEquals("内容乙。", second.single().content)
    }

    @Test
    fun `卷尾说明与成就标题不再被误吞为卷名`() {
        val chapter = parse(
            """
            第一卷 起
            第一章 甲
            内容甲。
            （第一卷完）
            第一卷已达成恋爱喜剧成就一览
            内容乙。
            """
        ).single()
        assertEquals("第一卷 起", chapter.section)
        listOf("（第一卷完）", "第一卷已达成恋爱喜剧成就一览", "内容乙。").forEach {
            assertTrue("不得吞正文：$it", chapter.content.contains(it))
        }
    }
}
