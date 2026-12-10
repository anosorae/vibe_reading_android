package com.vibereading.app.domain.parser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BookTextSearcherTest {

    @Test
    fun `plain search finds non-overlapping ranges in order`() {
        // 非重叠：步进为模式长度，第二个命中从第一个末尾之后开始数
        assertEquals(
            listOf(0..1, 2..3),
            BookTextSearcher.findRanges("苹果苹果", "苹果", isRegex = false).getOrThrow()
        )
        assertEquals(
            listOf(0..1),
            BookTextSearcher.findRanges("aaa", "aa", isRegex = false).getOrThrow()
        )
    }

    @Test
    fun `plain search is case sensitive and empty query yields no ranges`() {
        assertEquals(
            listOf(6..10),
            BookTextSearcher.findRanges("Apple apple", "apple", isRegex = false).getOrThrow()
        )
        assertTrue(BookTextSearcher.findRanges("abc", "", isRegex = false).getOrThrow().isEmpty())
        assertTrue(BookTextSearcher.findRanges("", "a", isRegex = false).getOrThrow().isEmpty())
    }

    @Test
    fun `regex search returns match ranges and skips empty matches`() {
        assertEquals(
            listOf(1..1, 3..4, 6..8),
            BookTextSearcher.findRanges("a1b22c333", "[0-9]+", isRegex = true).getOrThrow()
        )
        // 零宽匹配被过滤，不产出零长度高亮
        val zeroWidth = BookTextSearcher.findRanges("bbb", "a*", isRegex = true).getOrThrow()
        assertTrue(zeroWidth.all { it.first <= it.last })
    }

    @Test
    fun `invalid regex surfaces as failure`() {
        assertTrue(BookTextSearcher.findRanges("abc", "[未闭合", isRegex = true).isFailure)
    }

    @Test
    fun `findNthRange indexes occurrences and returns null out of range`() {
        assertEquals(2..3, BookTextSearcher.findNthRange("苹果苹果", "苹果", false, 1))
        assertNull(BookTextSearcher.findNthRange("苹果苹果", "苹果", false, 2))
    }

    @Test
    fun `snippet clamps context at both ends`() {
        val text = "0123456789ABCDEFGHIJ"
        val (snippet, hitStart) = BookTextSearcher.snippet(text, 10..12, context = 20)
        assertEquals(text, snippet)
        assertEquals(10, hitStart)

        val short = "短苹果尾"
        val (snippet2, hitStart2) = BookTextSearcher.snippet(short, 1..2, context = 20)
        assertEquals(short, snippet2)
        assertEquals(1, hitStart2)
    }

    @Test
    fun `snippet keeps twenty chars of context each side in the middle`() {
        val text = "甲".repeat(30) + "苹果" + "乙".repeat(30)
        val (snippet, hitStart) = BookTextSearcher.snippet(text, 30..31)
        assertEquals("甲".repeat(20) + "苹果" + "乙".repeat(20), snippet)
        assertEquals(20, hitStart)
    }

    @Test
    fun `intersectFragment clips ranges to fragment coordinates`() {
        val range = 10..15
        // 片段从整段 8 开始、长 10：命中落在片段内 2..7
        assertEquals(2..7, BookTextSearcher.intersectFragment(range, 8, 10))
        // 跨片段边界：只留片段内的部分
        assertEquals(2..4, BookTextSearcher.intersectFragment(range, 8, 5))
        assertEquals(0..3, BookTextSearcher.intersectFragment(range, 12, 10))
        // 完全在片段外
        assertNull(BookTextSearcher.intersectFragment(range, 20, 5))
        assertNull(BookTextSearcher.intersectFragment(range, 0, 5))
    }
}
