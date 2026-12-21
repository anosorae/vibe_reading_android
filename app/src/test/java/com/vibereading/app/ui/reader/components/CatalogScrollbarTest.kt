package com.vibereading.app.ui.reader.components

import com.vibereading.app.domain.model.Chapter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 目录滚动条纯逻辑单测：滑块度量、拖动分数与列表索引互转、目录扁平条目与气泡章号。
 */
class CatalogScrollbarTest {

    // ── 滚动条度量 ──

    @Test
    fun `not scrollable when all items fit`() {
        val m = computeScrollbarMetrics(
            totalItems = 8,
            visibleItemCount = 8,
            firstVisibleIndex = 0,
            firstVisibleOffsetPx = 0f,
            firstVisibleSizePx = 40f,
            viewportHeightPx = 400f,
            minThumbHeightPx = 36f,
            trackPaddingPx = 6f
        )
        assertFalse(m.scrollable)
        assertEquals(0f, m.thumbHeightPx)
        assertEquals(0f, m.travelPx)
    }

    @Test
    fun `thumb uses min height for thousand chapter catalog`() {
        val m = computeScrollbarMetrics(
            totalItems = 607,
            visibleItemCount = 8,
            firstVisibleIndex = 0,
            firstVisibleOffsetPx = 0f,
            firstVisibleSizePx = 40f,
            viewportHeightPx = 400f,
            minThumbHeightPx = 36f,
            trackPaddingPx = 6f
        )
        assertTrue(m.scrollable)
        assertEquals(388f, m.trackHeightPx)
        assertEquals(36f, m.thumbHeightPx)
        assertEquals(352f, m.travelPx)
        assertEquals(0f, m.fraction)
        assertEquals(6f, m.thumbTopPx)
    }

    @Test
    fun `top middle bottom fractions follow first visible item progress`() {
        fun metrics(firstIndex: Int, offset: Float) = computeScrollbarMetrics(
            totalItems = 607,
            visibleItemCount = 8,
            firstVisibleIndex = firstIndex,
            firstVisibleOffsetPx = offset,
            firstVisibleSizePx = 40f,
            viewportHeightPx = 400f,
            minThumbHeightPx = 36f,
            trackPaddingPx = 6f
        )
        val middle = metrics(300, -20f)
        // maxFirst = 607 - 8 = 599；firstProgress = 300 + 0.5 = 300.5
        assertEquals(300.5f / 599f, middle.fraction, 0.0001f)
        assertEquals(6f + 352f * middle.fraction, middle.thumbTopPx, 0.01f)

        val bottom = metrics(599, 0f)
        assertEquals(1f, bottom.fraction, 0.0001f)
        assertEquals(358f, bottom.thumbTopPx, 0.01f)

        val clamped = metrics(599, -80f)
        assertEquals(1f, clamped.fraction, 0.0001f)
    }

    @Test
    fun `short list uses proportional thumb larger than min`() {
        val m = computeScrollbarMetrics(
            totalItems = 10,
            visibleItemCount = 4,
            firstVisibleIndex = 0,
            firstVisibleOffsetPx = 0f,
            firstVisibleSizePx = 40f,
            viewportHeightPx = 400f,
            minThumbHeightPx = 36f,
            trackPaddingPx = 6f
        )
        assertEquals(388f * 0.4f, m.thumbHeightPx, 0.01f)
        assertEquals(388f - m.thumbHeightPx, m.travelPx, 0.01f)
    }

    // ── 拖动分数 ↔ 索引 ──

    @Test
    fun `drag fraction maps to clamped first item index`() {
        assertEquals(0, scrollIndexForFraction(0f, totalItems = 607, visibleItemCount = 8))
        assertEquals(599, scrollIndexForFraction(1f, totalItems = 607, visibleItemCount = 8))
        assertEquals(300, scrollIndexForFraction(0.5f, totalItems = 607, visibleItemCount = 8))
        assertEquals(0, scrollIndexForFraction(-1f, totalItems = 607, visibleItemCount = 8))
        assertEquals(599, scrollIndexForFraction(2f, totalItems = 607, visibleItemCount = 8))
        assertEquals(0, scrollIndexForFraction(0.7f, totalItems = 4, visibleItemCount = 8))
        assertEquals(0, scrollIndexForFraction(0.7f, totalItems = 0, visibleItemCount = 0))
    }

    @Test
    fun `thumb top converts back to drag fraction`() {
        assertEquals(0f, fractionForThumbTop(6f, trackTopPx = 6f, travelPx = 352f), 0.0001f)
        assertEquals(0.5f, fractionForThumbTop(182f, trackTopPx = 6f, travelPx = 352f), 0.0001f)
        assertEquals(1f, fractionForThumbTop(400f, trackTopPx = 6f, travelPx = 352f), 0.0001f)
        assertEquals(0f, fractionForThumbTop(100f, trackTopPx = 6f, travelPx = 0f), 0.0001f)
    }

    // ── 目录扁平条目与气泡章号 ──

    private fun chapter(id: Long, index: Int, section: String? = null) = Chapter(
        id = id,
        bookId = 1L,
        title = "第${index + 1}章",
        section = section,
        chapterIndex = index
    )

    private val groups = listOf(
        CatalogGroup("第一卷", listOf(chapter(10, 0, "第一卷"), chapter(11, 1, "第一卷"))),
        CatalogGroup("第二卷", listOf(chapter(20, 2, "第二卷"))),
        CatalogGroup(null, listOf(chapter(30, 3), chapter(31, 4)))
    )

    @Test
    fun `collapsed sections hide chapters but keep global ordinal`() {
        val entries = buildCatalogEntries(groups, expandedSections = setOf("第一卷"))
        assertEquals(6, entries.size)
        assertTrue(entries[0] is CatalogEntry.Section)
        assertEquals("第一卷", (entries[0] as CatalogEntry.Section).section)
        assertEquals(1, (entries[0] as CatalogEntry.Section).firstChapterOrdinal)
        assertEquals(10L, (entries[1] as CatalogEntry.ChapterRow).chapter.id)
        assertEquals(1, (entries[1] as CatalogEntry.ChapterRow).ordinal)
        assertEquals(11L, (entries[2] as CatalogEntry.ChapterRow).chapter.id)
        assertEquals(2, (entries[2] as CatalogEntry.ChapterRow).ordinal)
        val secondSection = entries[3] as CatalogEntry.Section
        assertEquals("第二卷", secondSection.section)
        assertEquals(3, secondSection.firstChapterOrdinal)
        assertEquals(30L, (entries[4] as CatalogEntry.ChapterRow).chapter.id)
        assertEquals(4, (entries[4] as CatalogEntry.ChapterRow).ordinal)
    }

    @Test
    fun `expanding section inserts its chapters in order`() {
        val entries = buildCatalogEntries(groups, expandedSections = setOf("第一卷", "第二卷"))
        assertEquals(7, entries.size)
        assertEquals(20L, (entries[4] as CatalogEntry.ChapterRow).chapter.id)
        assertEquals(3, (entries[4] as CatalogEntry.ChapterRow).ordinal)
        assertEquals(30L, (entries[5] as CatalogEntry.ChapterRow).chapter.id)
        assertEquals(4, (entries[5] as CatalogEntry.ChapterRow).ordinal)
    }

    @Test
    fun `entry keys are stable and label uses global chapter label`() {
        val entries = buildCatalogEntries(groups, expandedSections = setOf("第一卷"))
        assertEquals("section_第一卷", entries[0].key)
        assertEquals(10L, entries[1].key)
        val allChapters = groups.flatMap { it.chapters }
        assertEquals("第1章 / 共5章", catalogEntryLabel(entries[0], allChapters))
        assertEquals("第2章 / 共5章", catalogEntryLabel(entries[2], allChapters))
        assertEquals("第3章 / 共5章", catalogEntryLabel(entries[3], allChapters))
        assertEquals("第4章 / 共5章", catalogEntryLabel(entries[4], allChapters))
        assertEquals(null, catalogEntryLabel(null, allChapters))
        assertEquals(null, catalogEntryLabel(entries[0], emptyList()))
    }

    @Test
    fun `chapter label shows opening chapter for section and appendix name`() {
        val prologue = Chapter(id = 1L, bookId = 1L, title = "序章", chapterIndex = 0)
        val g = listOf(CatalogGroup(null, listOf(prologue, chapter(2, 1))))
        val entries = buildCatalogEntries(g, emptySet())
        assertEquals("序章 / 共2章", catalogEntryLabel(entries[0], listOf(prologue, chapter(2, 1))))
        assertEquals("第2章 / 共2章", catalogEntryLabel(entries[1], listOf(prologue, chapter(2, 1))))
    }
}
