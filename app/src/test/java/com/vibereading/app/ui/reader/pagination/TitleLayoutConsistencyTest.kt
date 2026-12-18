package com.vibereading.app.ui.reader.pagination

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.vibereading.app.domain.model.Chapter
import com.vibereading.app.domain.model.ReadingSettings
import com.vibereading.app.newTextMeasurer
import com.vibereading.app.ui.reader.ReaderPageGeometry
import com.vibereading.app.ui.reader.ReaderPalette
import com.vibereading.app.ui.reader.components.ReadingChapterTitle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

/**
 * 回归测试：卷名 / 章节标题的排版布局必须与静止页 Compose 渲染逐行一致，仿真卷页位图
 * 直接绘制该布局，因此不会再出现翻页瞬间卷名文字字距跳变（「卷名标题文字抖动」）。
 *
 * Bug 背景：`ChapterPaginator` 曾用正文的 `measureBodyLayout` 测量标题块。生产默认
 * `justify=true` 时 `style.cn.textAlign == Justify`，`CjkJustifier` 会给折行卷名的
 * 非末行施加字距 span 把首行拉伸到内容宽；静止页 `ReadingChapterTitle` 却按
 * `titleMode` 正对齐且无 span 绘制。仿真卷页切到位图（直接绘制 `sectionLayout`）时
 * 卷名字距瞬间被拉宽，翻完又跳回。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h914dp-420dpi")
class TitleLayoutConsistencyTest {

    @get:Rule
    val compose = createComposeRule()

    private val density = 2.625f
    private val densityObj = Density(density)
    private val measurer: TextMeasurer = newTextMeasurer(densityObj)

    // 真实书例：「我把现实制作成恋爱喜剧」第二卷第 73 章（卷名恰好折行）
    private val section = "第二卷：《世界末日前有你在我身边》（2011——2012）"
    private val title = "第七十三章：我只要我只要对我笑对我好（二合一）"

    // 320dp @2.625 = 840px：卷名折行且首行余量落在 CjkJustifier 拉伸预算内，复现旧缺陷
    private val widthDp = 320.dp
    private val contentWidthPx = 840f

    private val style = PageStyle.of(ReadingSettings(), densityObj, "zh")
    private val palette = ReaderPalette.of(isDark = false)

    private fun chapter() = Chapter(
        id = 1L,
        bookId = 1,
        title = title,
        section = section,
        chapterIndex = 0,
        content = "正文段落。"
    )

    private fun titleUnit(): PageUnit.Title {
        val paginator = ChapterPaginator(
            chapterId = 1L,
            items = BookWindow.buildChapterItems(chapter(), "zh"),
            style = style,
            mode = "zh",
            contentWidthPx = contentWidthPx,
            contentHeightPx = 2400f,
            measurer = measurer,
            density = density
        )
        return paginator.pageUnits(0).filterIsInstance<PageUnit.Title>().single()
    }

    @Test
    fun resolvedHeadingStyles_neverInheritBodyJustify() {
        assertEquals("回归前提：生产默认正文开启两端对齐", TextAlign.Justify, style.cn.textAlign)
        assertEquals("卷名只按标题模式左对齐", TextAlign.Start, style.resolvedSectionStyle().textAlign)
        assertEquals("章节名只按标题模式左对齐", TextAlign.Start, style.resolvedTitleStyle().textAlign)
        val centered = style.copy(titleMode = PageStyle.TITLE_MODE_CENTER)
        assertEquals(TextAlign.Center, centered.resolvedSectionStyle().textAlign)
        assertEquals(TextAlign.Center, centered.resolvedTitleStyle().textAlign)
    }

    @Test
    fun headingLayouts_areNotJustified_matchingPlainMeasurement() {
        val unit = titleUnit()
        val storedSection = requireNotNull(unit.sectionLayout)
        val storedTitle = requireNotNull(unit.titleLayout)

        // 复现条件自检：旧口径（正文两端对齐）确实会把卷名首行拉伸
        val legacyJustified = CjkJustifier.annotateDetailed(
            section,
            style.cn,
            contentWidthPx.toInt(),
            measurer
        )
        assertFalse(
            "回归前提：旧口径会在卷名首行注入拉伸字距 span",
            legacyJustified.annotated.spanStyles.isEmpty()
        )

        assertTrue("卷名测量不得带两端对齐字距 span", storedSection.layoutInput.text.spanStyles.isEmpty())
        assertTrue("章节名测量不得带两端对齐字距 span", storedTitle.layoutInput.text.spanStyles.isEmpty())

        val expectedSection = measurer.measure(
            AnnotatedString(section),
            style.resolvedSectionStyle(),
            constraints = Constraints(minWidth = contentWidthPx.toInt(), maxWidth = contentWidthPx.toInt())
        )
        val expectedTitle = measurer.measure(
            AnnotatedString(title),
            style.resolvedTitleStyle(),
            constraints = Constraints(minWidth = contentWidthPx.toInt(), maxWidth = contentWidthPx.toInt())
        )
        assertTrue("卷名应折行（复现条件）", expectedSection.lineCount >= 2)
        assertTrue(
            "回归前提：卷名首行自然右缘应明显小于内容宽（旧缺陷会拉伸这一段）",
            contentWidthPx - expectedSection.getLineRight(0) > 5f
        )
        assertLayoutSame("卷名", expectedSection, storedSection)
        assertLayoutSame("章节名", expectedTitle, storedTitle)
    }

    @Test
    fun liveComposeTitle_matchesPaginatorLayout_lineByLine() {
        val unit = titleUnit()
        val storedSection = requireNotNull(unit.sectionLayout)
        val storedTitle = requireNotNull(unit.titleLayout)

        compose.setContent {
            Box(
                Modifier
                    .requiredSize(widthDp, 240.dp)
                    .background(Color(0xFFE8E3D0))
            ) {
                ReadingChapterTitle(
                    section = section,
                    title = title,
                    palette = palette,
                    pageStyle = style
                )
            }
        }
        compose.waitForIdle()

        assertLayoutSame("卷名（静止页 Compose vs 排版器）", liveLayout(section), storedSection)
        assertLayoutSame("章节名（静止页 Compose vs 排版器）", liveLayout(title), storedTitle)
    }

    @Test
    fun curlBitmapSectionWidth_matchesRestingComposePage() {
        val unit = titleUnit()
        val geometry = ReaderPageGeometry.of(
            screenWidthPx = 1200,
            screenHeightPx = 2000,
            statusBarPx = 0,
            navBarPx = 0,
            padHPx = 180, // contentWidthPx = 1200 - 2*180 = 840
            padVPx = 60
        )
        assertEquals(contentWidthPx, geometry.contentWidthPx.toFloat(), 0f)
        val window = BookWindow(
            chapters = listOf(chapter()),
            style = style,
            mode = "zh",
            contentWidthPx = geometry.contentWidthPx,
            contentHeightPx = geometry.contentHeightPx,
            measurer = measurer,
            backgroundMeasurer = { measurer },
            displayDensity = density
        ).also { it.recenterSync(1L) }
        val bitmap = requireNotNull(
            renderPageBitmap(
                window = window,
                page = 0,
                mode = "zh",
                pageStyle = style,
                geometry = geometry,
                palette = palette,
                density = densityObj,
                bgColorArgb = 0xFFE8E3D0.toInt(),
                measurer = measurer
            )
        )

        compose.setContent {
            Box(
                Modifier
                    .requiredSize(widthDp, 240.dp)
                    .background(Color(0xFFE8E3D0))
            ) {
                ReadingChapterTitle(
                    section = section,
                    title = title,
                    palette = palette,
                    pageStyle = style
                )
            }
        }
        compose.waitForIdle()
        val liveSection = liveLayout(section)
        val sectionHeight = requireNotNull(unit.sectionLayout).size.height
        val topPx = with(densityObj) { ReaderMetrics.TITLE_TOP_DP.dp.roundToPx() }
        val bitmapInkRight = firstTextBandInkRight(
            bitmap,
            contentTopPx = geometry.statusBarPx + geometry.padVPx + topPx,
            bandHeightPx = sectionHeight
        )
        val liveInkRight = renderInkRight(liveSection, geometry, topPx)
        assertEquals(
            "仿真卷页位图的卷名首行墨迹右缘必须与静止页 Compose 渲染一致",
            liveInkRight,
            bitmapInkRight,
            1.5f
        )
        assertTrue("位图应渲染出卷名文字", bitmapInkRight - geometry.padHPx > 0f)
        // 静默保障：排版器布局与静止页布局一致（位图消费的是 sectionLayout）
        assertLayoutSame("卷名", liveSection, requireNotNull(unit.sectionLayout))
    }

    // ── 辅助 ──

    private fun liveLayout(text: String): TextLayoutResult {
        val node = compose.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode()
        val action = node.config[SemanticsActions.GetTextLayoutResult]
        val results = mutableListOf<TextLayoutResult>()
        val ok = action.action?.invoke(results) ?: false
        assertTrue("Compose Text 节点应返回 TextLayoutResult", ok && results.size == 1)
        return results.single()
    }

    private fun assertLayoutSame(label: String, expected: TextLayoutResult, actual: TextLayoutResult) {
        assertEquals("$label 行数", expected.lineCount, actual.lineCount)
        assertEquals("$label 高度", expected.size.height.toFloat(), actual.size.height.toFloat(), 1.5f)
        for (line in 0 until expected.lineCount) {
            assertEquals("$label 第 $line 行起点", expected.getLineStart(line), actual.getLineStart(line))
            assertTrue(
                "$label 第 $line 行右缘 expected=${expected.getLineRight(line)} actual=${actual.getLineRight(line)}",
                abs(expected.getLineRight(line) - actual.getLineRight(line)) <= 1.5f
            )
        }
    }

    /** 以静止页 Compose 布局绘制同样的卷名，返回其墨迹右缘 x（与位图同坐标系）。 */
    private fun renderInkRight(layout: TextLayoutResult, geometry: ReaderPageGeometry, topPx: Int): Float {
        val image = ImageBitmap(geometry.screenWidthPx, geometry.screenHeightPx, hasAlpha = true)
        val canvas = androidx.compose.ui.graphics.Canvas(image)
        canvas.drawRect(
            androidx.compose.ui.geometry.Rect(
                0f, 0f, geometry.screenWidthPx.toFloat(), geometry.screenHeightPx.toFloat()
            ),
            androidx.compose.ui.graphics.Paint().apply { color = Color(0xFFE8E3D0) }
        )
        canvas.save()
        canvas.translate(
            geometry.padHPx.toFloat(),
            (geometry.statusBarPx + geometry.padVPx + topPx).toFloat()
        )
        layout.multiParagraph.paint(canvas = canvas, color = palette.accent)
        canvas.restore()
        return firstTextBandInkRight(
            image.asAndroidBitmap(),
            contentTopPx = geometry.statusBarPx + geometry.padVPx + topPx,
            bandHeightPx = layout.size.height
        )
    }

    /** 首个文字带（卷名）的墨迹右缘 x（位图坐标系）。 */
    private fun firstTextBandInkRight(bitmap: Bitmap, contentTopPx: Int, bandHeightPx: Int): Float {
        val w = bitmap.width
        val h = bitmap.height
        val px = IntArray(w * h)
        bitmap.getPixels(px, 0, w, 0, 0, w, h)
        val bg = 0xFFE8E3D0.toInt()
        val top = contentTopPx
        val bottom = (contentTopPx + bandHeightPx).coerceAtMost(h)
        var maxX = -1
        for (y in top until bottom) {
            for (x in 0 until w) {
                val v = px[y * w + x]
                val dr = abs((v shr 16 and 0xFF) - (bg shr 16 and 0xFF))
                val dg = abs((v shr 8 and 0xFF) - (bg shr 8 and 0xFF))
                val db = abs((v and 0xFF) - (bg and 0xFF))
                if (dr + dg + db > 60) maxX = maxOf(maxX, x)
            }
        }
        return (maxX + 1).toFloat()
    }
}
