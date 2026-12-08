package com.vibereading.app.domain.parser

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * SourceLanguageDetector 单测（ADR-003）：按章抽样、全书聚合 CJK/拉丁字母计数，
 * CJK 占语言字符 ≥50% 判中文；标点、数字、空白、URL 不影响判定；空样本保守归中文。
 */
class SourceLanguageDetectorTest {

    @Test
    fun `chinese dominant text detected as zh`() {
        val text = """
            第一章
            夜幕缓缓降临，城市的灯火次第亮起。
            他站在窗前，望着远方沉默不语。
        """.trimIndent()
        assertEquals(SourceLanguageDetector.ZH, SourceLanguageDetector.detect(text))
    }

    @Test
    fun `english dominant text detected as en`() {
        val text = """
            Chapter One
            The night fell slowly, and the city lights came on one by one.
            He stood by the window, silent, staring into the distance.
        """.trimIndent()
        assertEquals(SourceLanguageDetector.EN, SourceLanguageDetector.detect(text))
    }

    @Test
    fun `mixed text with low cjk ratio detected as en`() {
        // 英文为主夹杂少量中文（书名/人名），占比低于阈值
        val text = "The story of 张三 begins with a long journey across the mountains and rivers."
        assertEquals(SourceLanguageDetector.EN, SourceLanguageDetector.detect(text))
    }

    @Test
    fun `empty sample defaults to zh`() {
        assertEquals(SourceLanguageDetector.ZH, SourceLanguageDetector.detect(""))
        assertEquals(SourceLanguageDetector.ZH, SourceLanguageDetector.detect("   \n\n  "))
    }

    @Test
    fun `only first sample paragraphs are considered`() {
        // 前 20 段中文、其后一大段英文：只按样本判定
        val sample = (0 until 20).joinToString("\n\n") { "第${it}段中文内容。" }
        val tail = (0 until 50).joinToString("\n\n") { "This is English paragraph number $it with enough words." }
        assertEquals(SourceLanguageDetector.ZH, SourceLanguageDetector.detect("$sample\n\n$tail"))
    }

    // ── 段落边界走 ReadingContentParser（不再自建 split("\n\n")） ──

    @Test
    fun `crlf separated text samples first paragraphs`() {
        // CRLF 正文：旧实现 split("\n\n") 对 "\r\n\r\n" 不生效，整章被当成一段
        val sample = (0 until 20).joinToString("\r\n\r\n") { "第${it}段中文内容。" }
        val tail = (0 until 50).joinToString("\r\n\r\n") {
            "This is English paragraph number $it with enough words."
        }
        assertEquals(SourceLanguageDetector.ZH, SourceLanguageDetector.detect("$sample\r\n\r\n$tail"))
    }

    @Test
    fun `whitespace only separator line splits paragraphs`() {
        val sample = (0 until 20).joinToString("\n \n") { "第${it}段中文内容。" }
        val tail = (0 until 50).joinToString("\n \n") {
            "This is English paragraph number $it with enough words."
        }
        assertEquals(SourceLanguageDetector.ZH, SourceLanguageDetector.detect("$sample\n \n$tail"))
    }

    // ── detectBook：跨章聚合，前置噪音章不能一锤定音 ──

    @Test
    fun `empty first chapter falls through to english second chapter`() {
        // EPUB 卷首：空章节（纯封面页）→ 首个有文本的章节是英文 → 判 en
        val lang = SourceLanguageDetector.detectBook(
            listOf(
                "",
                "Information\nTable of Contents URL: https://www.royalroad.com/fiction/21220/mother-of-learning",
                "Good morning, brother. He said the words softly, almost to himself."
            )
        )
        assertEquals(SourceLanguageDetector.EN, lang)
    }

    @Test
    fun `whitespace first chapter falls through to chinese chapter`() {
        val lang = SourceLanguageDetector.detectBook(
            listOf("   \n\n  ", "第一章\n夜幕降临，城市灯火次第亮起。")
        )
        assertEquals(SourceLanguageDetector.ZH, lang)
    }

    @Test
    fun `tiny sample falls through to next qualified chapter`() {
        // 首章只有一行短英文（不足最小样本量）→ 继续取下一章判定
        val lang = SourceLanguageDetector.detectBook(
            listOf("Cover", "The night fell slowly and the city lights came on one by one.")
        )
        assertEquals(SourceLanguageDetector.EN, lang)
    }

    @Test
    fun `all chapters blank defaults to zh`() {
        assertEquals(SourceLanguageDetector.ZH, SourceLanguageDetector.detectBook(emptyList()))
        assertEquals(SourceLanguageDetector.ZH, SourceLanguageDetector.detectBook(listOf("", "  ")))
    }

    @Test
    fun `web novel download site preamble does not override chinese body`() {
        // 真实误判（《唐醉》）：「下载自搜书吧 + 两行网址 + 书名 + 分隔线」被 TxtParser
        // 存成独立「序章」，旧实现只看首个 ≥60 字符的章 → 判 en；URL/分隔线剔除后
        // 头部本身不再贡献英文证据，后面的中文正文也参与判定
        val preamble = """
            下载自搜书吧：www.soushu2024.com
            备用地址：www.soushu2025.com
            《唐醉》唐远
            
            --------------------------------------------------
        """.trimIndent()
        val body = (0 until 8).joinToString("\n\n") {
            "第${it}段中文内容，夜幕缓缓降临，城市的灯火次第亮起，他站在窗前望着远方沉默不语。"
        }
        assertEquals(SourceLanguageDetector.ZH, SourceLanguageDetector.detect(preamble))
        assertEquals(
            SourceLanguageDetector.ZH,
            SourceLanguageDetector.detectBook(listOf(preamble, "第一章 大唐麟德二年\n\n$body"))
        )
    }

    @Test
    fun `english copyright preamble does not override chinese chapters`() {
        val copyright = "Copyright 2024. All rights reserved. No part of this book may be " +
            "reproduced in any form without permission from the publisher."
        val chinese = (0 until 6).joinToString("\n\n") {
            "第${it}章中文正文，夜幕缓缓降临，城市的灯火次第亮起，他站在窗前望着远方沉默不语。"
        }
        assertEquals(SourceLanguageDetector.ZH, SourceLanguageDetector.detectBook(listOf(copyright, chinese)))
    }

    @Test
    fun `english book with chinese title line detected as en`() {
        val english = (0 until 8).joinToString("\n\n") {
            "The night fell slowly, and the city lights came on one by one. " +
                "He stood by the window, silent and still."
        }
        assertEquals(
            SourceLanguageDetector.EN,
            SourceLanguageDetector.detectBook(listOf("哈利波特与魔法石\n\n$english"))
        )
    }

    @Test
    fun `punctuation and spaced chinese text detected as zh`() {
        // 全角标点与字间空格不计入分母，不会再稀释中文占比
        val text = "他 ， 说 ： “ 你 好 ？ ” 她 ， 答 ： “ 我 来 了 。 ”"
        assertEquals(SourceLanguageDetector.ZH, SourceLanguageDetector.detect(text))
        assertEquals(SourceLanguageDetector.ZH, SourceLanguageDetector.detectBook(listOf(text)))
    }

    @Test
    fun `tie between cjk and latin defaults to zh`() {
        assertEquals(SourceLanguageDetector.ZH, SourceLanguageDetector.detect("你好ab"))
    }

    @Test
    fun `chapters beyond detection cap do not affect verdict`() {
        val chinese = (0 until SourceLanguageDetector.MAX_DETECTION_CHAPTERS).map {
            (0 until 3).joinToString("\n\n") {
                "第${it}段中文内容，夜幕降临城市的灯火次第亮起，他站在窗前沉默不语。"
            }
        }
        val englishAfterCap = (0 until 10).joinToString("\n\n") {
            "English paragraph $it with plenty of letters and words to qualify."
        }
        assertEquals(SourceLanguageDetector.ZH, SourceLanguageDetector.detectBook(chinese + englishAfterCap))
    }
}
