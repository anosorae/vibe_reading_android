package com.vibereading.app.ui.reader.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.vibereading.app.ui.reader.BookSearchHit
import com.vibereading.app.ui.reader.ReaderPalette
import com.vibereading.app.ui.reader.originalInBody
import com.vibereading.app.ui.reader.pagination.PageStyle
import com.vibereading.app.ui.reader.pagination.ReaderMetrics
import com.vibereading.app.ui.reader.content.ReadingParagraph
import java.util.Locale

@Composable
fun ReadingChapterTitle(
    section: String?,
    title: String,
    palette: ReaderPalette,
    pageStyle: PageStyle
) {
    if (pageStyle.titleMode == PageStyle.TITLE_MODE_HIDDEN) return
    val align = when (pageStyle.titleMode) {
        PageStyle.TITLE_MODE_CENTER -> TextAlign.Center
        else -> TextAlign.Start
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = ReaderMetrics.TITLE_TOP_DP.dp)
    ) {
        if (section != null) {
            Text(
                text = section,
                style = pageStyle.cn.copy(textAlign = align),
                // 卷名色单一来源 ReaderPalette.accent（阅读世界固定赭色，不随全局主题）；
                // 仿真位图 renderPageBitmap 同源取色，两侧不设第二条接线
                color = palette.accent,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = ReaderMetrics.SECTION_TITLE_GAP_DP.dp)
            )
        }
        Text(
            text = title,
            style = pageStyle.title.copy(textAlign = align),
            color = palette.titleText,
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = ReaderMetrics.TITLE_BOTTOM_DP.dp)
        )
    }
}

@Composable
fun ReadingParagraphItem(
    paragraph: ReadingParagraph,
    mode: String,
    sourceLanguage: String,
    pageStyle: PageStyle,
    palette: ReaderPalette,
    showSpacer: Boolean = true,
    selectionState: TextSelectionState? = null,
    paragraphKey: Any? = null,
    paddingH: Int = 0,
    contentWidthPx: Int = 0,
    bubbleEnabled: Boolean = true,
    searchHit: BookSearchHit? = null
) {
    // ADR-003 插槽：中文侧/英文侧由书籍原文语言决定
    val chinese = paragraph.chineseSide(sourceLanguage)
    val english = paragraph.englishSide(sourceLanguage)
    // 书内搜索高亮：仅命中段、且原文侧在当前模式正文中时才给区间（判定同控制器跳转的切模式逻辑）
    val paraKey = paragraphKey as? ParagraphKey
    val hitForParagraph = searchHit?.takeIf {
        paraKey != null && it.chapterId == paraKey.chapterId && it.paragraphIndex == paragraph.index
    }
    val searchRange = if (
        hitForParagraph != null &&
        originalInBody(sourceLanguage, mode, paragraph.translatedText?.isNotBlank() == true)
    ) {
        hitForParagraph.displayRange
    } else {
        null
    }
    if (mode == "en" && english != null && chinese != null) {
        BilingualParagraph(
            englishText = english,
            chineseText = chinese,
            pageStyle = pageStyle,
            palette = palette,
            showSpacer = showSpacer,
            selectionState = selectionState,
            paragraphKey = paragraphKey,
            // 气泡触控区右向延伸到屏幕右缘：段落右缘到屏幕右缘 = 用户右边距，再补偿触控区自身 end padding
            bubbleEdgeExtendDp = (paddingH + ReaderMetrics.BUBBLE_END_DP).toFloat(),
            contentWidthPx = contentWidthPx,
            bubbleEnabled = bubbleEnabled,
            searchRange = searchRange
        )
    } else {
        // zh 模式显示中文侧，英文模式在双语未就绪时回退存在的一侧
        // （中文书=中文原文，英文书=英文原文）。中文正文按中文分词选词
        // （词典为英→中，查词会提示仅支持英文）
        SelectableParagraphText(
            text = if (mode == "en") english ?: chinese ?: "" else chinese ?: english ?: "",
            style = pageStyle.body,
            color = palette.bodyText,
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = if (showSpacer) {
                    with(androidx.compose.ui.platform.LocalDensity.current) { pageStyle.paragraphSpacingPx.toDp() }
                } else 0.dp),
            selectionState = selectionState,
            paragraphKey = paragraphKey,
            locale = Locale.CHINESE,
            highlightColor = palette.selectionHighlight,
            // 中文两端对齐（英文文本被 CjkJustify 门控跳过）；滚动模式段落不跨页切分，末行不拉伸
            contentWidthPx = contentWidthPx,
            searchRange = searchRange,
            searchForeground = palette.accent,
            searchBackground = palette.selectionHighlight
        )
    }
}
