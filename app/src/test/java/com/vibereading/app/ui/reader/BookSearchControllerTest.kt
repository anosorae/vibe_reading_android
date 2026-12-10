package com.vibereading.app.ui.reader

import com.vibereading.app.domain.model.Chapter
import com.vibereading.app.domain.model.ReadingPosition
import com.vibereading.app.domain.model.ReplaceRule
import com.vibereading.app.domain.parser.IllustrationLink
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class BookSearchControllerTest {

    private class FakeHost(
        var chapters: List<Chapter>,
        var position: ReadingPosition? = ReadingPosition(11L, 0),
        var mode: String = "zh",
        var sourceLanguage: String = "zh",
        var rules: List<ReplaceRule> = emptyList()
    ) : BookSearchHost {
        val navigations = mutableListOf<Pair<Long, Int>>()
        val modeSwitches = mutableListOf<String>()

        override suspend fun loadAllChapters(): List<Chapter> = chapters
        override fun currentPosition(): ReadingPosition? = position
        override fun currentMode(): String = mode
        override fun currentSourceLanguage(): String = sourceLanguage
        override fun bookTitle(): String = "测试书"
        override fun replaceRules(): List<ReplaceRule> = rules
        override fun navigateToPosition(chapterId: Long, offset: Int) {
            navigations += chapterId to offset
        }
        override fun switchDisplayMode(mode: String) {
            modeSwitches += mode
            this.mode = mode
        }
    }

    private val scope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
    private lateinit var host: FakeHost
    private lateinit var controller: BookSearchController

    private fun chapter(
        id: Long,
        index: Int,
        content: String,
        translated: String? = null,
        title: String = "第${index + 1}章"
    ) = Chapter(
        bookId = 1L, id = id, title = title, chapterIndex = index,
        content = content, translatedContent = translated
    )

    @Before
    fun setUp() {
        host = FakeHost(
            chapters = listOf(
                chapter(
                    11L, 0,
                    "甲段苹果乙段\n\n丙苹果丁\n\n" + IllustrationLink.build("1/a.jpg", 100, 50) +
                        "\n\n尾段无命中"
                ),
                chapter(12L, 1, "苹果苹果")
            )
        )
        controller = BookSearchController(scope, host, Dispatchers.Unconfined)
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun `submit scans original paragraphs across chapters in order and skips illustrations`() {
        controller.submitSearch("苹果", isRegex = false, usePurifiedText = false)
        val state = controller.state.value
        assertFalse(state.isSearching)
        // 第1章 2 处 + 第2章 2 处（非重叠），插图段不计
        assertEquals(4, state.hits.size)
        assertEquals(listOf(11L, 11L, 12L, 12L), state.hits.map { it.chapterId })
        assertEquals(listOf(0, 1, 0, 0), state.hits.map { it.paragraphIndex })
        // sourceOffset 指向章节原文中的命中起点（独立来源：content.indexOf）
        val ch1Content = host.chapters[0].content
        assertEquals(ch1Content.indexOf("苹果"), state.hits[0].sourceOffset)
        assertEquals(ch1Content.indexOf("苹果", ch1Content.indexOf("苹果") + 1), state.hits[1].sourceOffset)
        // 无净化时展示区间即原文段内区间
        assertEquals(2..3, state.hits[0].displayRange)
        assertEquals("甲段苹果乙段", state.hits[0].snippet)
        assertEquals(2, state.hits[0].snippetHitStart)
        assertEquals(2, state.hits[0].snippetHitLength)
        assertEquals("第1章", state.hits[0].chapterTitle)
    }

    @Test
    fun `regex submit and invalid regex error state`() {
        controller.submitSearch("苹.", isRegex = true, usePurifiedText = false)
        assertEquals(4, controller.state.value.hits.size)
        assertNull(controller.state.value.errorMessage)

        controller.submitSearch("[未闭合", isRegex = true, usePurifiedText = false)
        val state = controller.state.value
        assertEquals("正则表达式无效", state.errorMessage)
        assertTrue(state.hits.isEmpty())
        assertFalse(state.isSearching)
    }

    @Test
    fun `purified corpus hides text removed by rules while raw corpus finds it with remapped highlight`() {
        // 规则把「苹果」整体删掉：展示文本里命中词不存在
        host.rules = listOf(
            ReplaceRule(id = 1, name = "删词", pattern = "苹果", replacement = "", isRegex = false, order = 1)
        )
        // 原文搜索：找得到，但展示文本里重定位失败 → displayRange 为 null（只导航不高亮）
        controller.submitSearch("苹果", isRegex = false, usePurifiedText = false)
        assertEquals(4, controller.state.value.hits.size)
        assertTrue(controller.state.value.hits.all { it.displayRange == null })

        // 净化后搜索：搜的是展示文本，命中词已被删 → 零命中
        controller.submitSearch("苹果", isRegex = false, usePurifiedText = true)
        assertTrue(controller.state.value.hits.isEmpty())

        // 净化后搜索一个删剩下的词：命中区间即展示坐标
        controller.submitSearch("甲段", isRegex = false, usePurifiedText = true)
        val hit = controller.state.value.hits.single()
        assertEquals(0..1, hit.displayRange)
        assertEquals("甲段乙段", hit.snippet)
    }

    @Test
    fun `jump captures pre-search position once and navigates to hit offset`() {
        controller.submitSearch("苹果", isRegex = false, usePurifiedText = false)
        controller.jumpToHit(2)
        var state = controller.state.value
        assertTrue(state.active)
        assertTrue(state.barVisible)
        assertFalse(state.sheetVisible)
        assertEquals(2, state.currentIndex)
        assertEquals(ReadingPosition(11L, 0), state.preSearchPosition)
        assertEquals(listOf(12L to 0), host.navigations)

        // 再次跳转（上一处）不得覆盖最初的快照
        host.position = ReadingPosition(12L, 0)
        controller.prevHit()
        state = controller.state.value
        assertEquals(1, state.currentIndex)
        assertEquals(ReadingPosition(11L, 0), state.preSearchPosition)
        assertEquals(11L to host.chapters[0].content.indexOf("苹果", 3), host.navigations.last())
    }

    @Test
    fun `prev and next wrap around at bounds`() {
        controller.submitSearch("苹果", isRegex = false, usePurifiedText = false)
        controller.jumpToHit(0)
        // 首处点上一处 → 回绕到最后一处
        controller.prevHit()
        assertEquals(controller.state.value.hits.lastIndex, controller.state.value.currentIndex)
        // 末处点下一处 → 回绕到首处
        controller.nextHit()
        assertEquals(0, controller.state.value.currentIndex)
        controller.nextHit(); controller.nextHit(); controller.nextHit()
        assertEquals(controller.state.value.hits.lastIndex, controller.state.value.currentIndex)
        controller.nextHit()
        assertEquals(0, controller.state.value.currentIndex)
    }

    @Test
    fun `jump to translated-paragraph hit in foreign mode switches to source mode`() {
        // 英文原书、中文显示模式、该段已有译文：原文（英文）不在正文，必须先切 en 模式
        host.sourceLanguage = "en"
        host.mode = "zh"
        host.chapters = listOf(
            chapter(
                21L, 0,
                "An apple falls.\n\nAnother apple rises.",
                translated = "[1]苹果落下。\n[2]另一个苹果升起。"
            )
        )
        controller.submitSearch("apple", isRegex = false, usePurifiedText = false)
        assertEquals(2, controller.state.value.hits.size)
        assertTrue(controller.state.value.hits.all { it.translatedPresent })

        controller.jumpToHit(0)
        assertEquals(listOf("en"), host.modeSwitches)
        assertEquals(listOf(21L to 3), host.navigations)

        // 无译文段：异模式下正文回退原文，不切模式
        host.mode = "zh"
        host.modeSwitches.clear()
        host.navigations.clear()
        host.chapters = listOf(chapter(22L, 0, "Only apple here."))
        controller.submitSearch("apple", isRegex = false, usePurifiedText = false)
        assertFalse(controller.state.value.hits.single().translatedPresent)
        controller.jumpToHit(0)
        assertTrue(host.modeSwitches.isEmpty())
    }

    @Test
    fun `originalInBody matrix covers modes and translation fallback`() {
        // 中文书
        assertTrue(originalInBody("zh", "zh", translatedPresent = true))
        assertFalse(originalInBody("zh", "en", translatedPresent = true))
        assertTrue(originalInBody("zh", "en", translatedPresent = false))
        // 英文书
        assertTrue(originalInBody("en", "en", translatedPresent = true))
        assertFalse(originalInBody("en", "zh", translatedPresent = true))
        assertTrue(originalInBody("en", "zh", translatedPresent = false))
    }

    @Test
    fun `back handle state machine asks once then honors the answer`() {
        // 无会话时不拦截
        assertFalse(controller.handleBack())

        controller.submitSearch("苹果", isRegex = false, usePurifiedText = false)
        controller.jumpToHit(1)

        // 首次返回：退出搜索态并弹窗（消费返回），快照保留
        assertTrue(controller.handleBack())
        var state = controller.state.value
        assertFalse(state.active)
        assertTrue(state.restorePromptVisible)
        assertNotNull(state.preSearchPosition)

        // 答「恢复」：静默恢复后快照清空，三态记住 true
        controller.confirmRestore()
        state = controller.state.value
        assertEquals(true, state.restoreConfirmed)
        assertNull(state.preSearchPosition)
        assertFalse(state.restorePromptVisible)
        assertEquals(11L to 0, host.navigations.last())
        // 快照已消费：再次返回不拦截
        assertFalse(controller.handleBack())
    }

    @Test
    fun `decline restore clears snapshot and later back leaves`() {
        controller.submitSearch("苹果", isRegex = false, usePurifiedText = false)
        controller.jumpToHit(0)
        assertTrue(controller.handleBack())
        controller.declineRestore()
        val state = controller.state.value
        assertEquals(false, state.restoreConfirmed)
        assertNull(state.preSearchPosition)
        assertFalse(controller.handleBack())
    }

    @Test
    fun `exit search keeps snapshot so next back still asks`() {
        controller.submitSearch("苹果", isRegex = false, usePurifiedText = false)
        controller.jumpToHit(0)
        controller.exitSearch()
        val state = controller.state.value
        assertFalse(state.active)
        assertFalse(state.barVisible)
        assertNotNull(state.preSearchPosition)
        // 快照还在 → 返回仍被拦截并弹窗
        assertTrue(controller.handleBack())
        assertTrue(controller.state.value.restorePromptVisible)
    }

    @Test
    fun `reopen reuses session hits without rescanning while selection query submits`() {
        controller.submitSearch("苹果", isRegex = false, usePurifiedText = false)
        controller.jumpToHit(1)
        controller.dismissSheet()
        controller.open(null)
        // 复用：hits 与 currentIndex 不变（open(null) 不触发新提交）
        assertEquals(4, controller.state.value.hits.size)
        assertEquals(1, controller.state.value.currentIndex)
        assertTrue(controller.state.value.sheetVisible)

        // 选词入口带词 → 以新词提交
        controller.open("甲段")
        assertEquals("甲段", controller.state.value.query)
        assertEquals(1, controller.state.value.hits.size)
    }

    @Test
    fun `setOptions with existing query resubmits`() {
        host.rules = listOf(
            ReplaceRule(id = 1, name = "删词", pattern = "苹果", replacement = "", isRegex = false, order = 1)
        )
        controller.submitSearch("苹果", isRegex = false, usePurifiedText = false)
        assertEquals(4, controller.state.value.hits.size)
        controller.setOptions(isRegex = false, usePurifiedText = true)
        assertTrue(controller.state.value.usePurifiedText)
        assertTrue(controller.state.value.hits.isEmpty())
    }
}
