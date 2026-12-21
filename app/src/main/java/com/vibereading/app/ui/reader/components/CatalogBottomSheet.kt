package com.vibereading.app.ui.reader.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vibereading.app.domain.model.Chapter
import com.vibereading.app.domain.parser.TextPurifier
import com.vibereading.app.ui.reader.ReaderChromeColors
import com.vibereading.app.ui.reader.chapterLabel
import com.vibereading.app.ui.reader.chapterStatusColor
import com.vibereading.app.ui.reader.readerChromeColors

data class CatalogGroup(
    val section: String?,
    val chapters: List<Chapter>
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CatalogBottomSheet(
    groups: List<CatalogGroup>,
    activeChapterId: Long?,
    accentColor: Color,
    isDark: Boolean,
    onChapterClick: (Long) -> Unit,
    onDismiss: () -> Unit,
    purifier: TextPurifier? = null
) {
    // 目录抽屉属于阅读器视觉世界：配色取阅读器固定 chrome 色板（跟阅读背景深浅走），
    // 不随全局主题 accent 变化
    val chrome = readerChromeColors(isDark)
    // 预展开当前章节所在卷
    val activeSection = remember(activeChapterId, groups) {
        groups.find { it.chapters.any { ch -> ch.id == activeChapterId } }?.section
    }
    val expandedSections = remember {
        mutableStateOf(setOf<String>() + (activeSection?.let { setOf(it) } ?: emptySet()))
    }
    val listState = rememberLazyListState()
    val allChapters = remember(groups) { groups.flatMap { it.chapters } }
    val entries = remember(groups, expandedSections.value) {
        buildCatalogEntries(groups, expandedSections.value)
    }

    // 打开目录后自动滚动到当前章节
    LaunchedEffect(activeChapterId) {
        if (activeChapterId != null) {
            val index = entries.indexOfFirst {
                it is CatalogEntry.ChapterRow && it.chapter.id == activeChapterId
            }
            if (index >= 0) {
                listState.scrollToItem(index)
            }
        }
    }

    // 目录随章节列表高度（上限 400dp）展开：半展开会裁掉列表底部与滚动条滑块
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = chrome.sheetBg,
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "目录",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = chrome.text
                )
                Text(
                    "${groups.sumOf { it.chapters.size }} 章",
                    style = MaterialTheme.typography.bodySmall,
                    color = chrome.mutedText
                )
            }

            Divider(thickness = 0.5.dp, color = chrome.divider)

            // Chapter list + 常驻滚动条（可拖动/点按轨道快速跳转，气泡显示目标章号）
            Box(modifier = Modifier.fillMaxWidth()) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 400.dp)
                ) {
                    items(entries, key = { it.key }) { entry ->
                        when (entry) {
                            is CatalogEntry.Section -> SectionHeader(
                                section = entry.section,
                                chapterCount = entry.chapterCount,
                                expanded = entry.section in expandedSections.value,
                                accentColor = accentColor,
                                chrome = chrome,
                                onToggle = {
                                    expandedSections.value = if (entry.section in expandedSections.value) {
                                        expandedSections.value - entry.section
                                    } else {
                                        expandedSections.value + entry.section
                                    }
                                }
                            )
                            is CatalogEntry.ChapterRow -> ChapterItem(
                                chapter = entry.chapter,
                                isActive = entry.chapter.id == activeChapterId,
                                accentColor = accentColor,
                                chrome = chrome,
                                isDark = isDark,
                                purifier = purifier,
                                onClick = {
                                    onChapterClick(entry.chapter.id)
                                    onDismiss()
                                }
                            )
                        }
                    }
                }
                CatalogScrollbar(
                    listState = listState,
                    chrome = chrome,
                    labelForIndex = { index ->
                        catalogEntryLabel(entries.getOrNull(index), allChapters)
                    },
                    modifier = Modifier.matchParentSize()
                )
            }
        }
    }
}

@Composable
private fun SectionHeader(
    section: String,
    chapterCount: Int,
    expanded: Boolean,
    accentColor: Color,
    chrome: ReaderChromeColors,
    onToggle: () -> Unit
) {
    val rotation by animateFloatAsState(
        targetValue = if (expanded) 90f else 0f,
        label = "chevron"
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onToggle() }
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            "›",
            style = MaterialTheme.typography.titleMedium,
            color = accentColor,
            modifier = Modifier.rotate(rotation)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            section,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = accentColor,
            modifier = Modifier.weight(1f)
        )
        Text(
            "($chapterCount)",
            style = MaterialTheme.typography.labelSmall,
            color = chrome.mutedText
        )
    }
}

@Composable
private fun ChapterItem(
    chapter: Chapter,
    isActive: Boolean,
    accentColor: Color,
    chrome: ReaderChromeColors,
    isDark: Boolean,
    purifier: TextPurifier?,
    onClick: () -> Unit
) {
    // 目录抽屉属于阅读器视觉世界：状态色按**阅读背景深浅**取（不是全局主题深浅），
    // 与顶栏圆点、阅读正文同一层表面
    val statusColor = chapterStatusColor(chapter.status, isDark)

    val bgColor = if (isActive) {
        accentColor.copy(alpha = 0.08f)
    } else {
        Color.Transparent
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .background(bgColor, RoundedCornerShape(4.dp))
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Status dot
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(statusColor)
        )
        Spacer(Modifier.width(12.dp))
        Text(
            purifier?.purgeTitle(chapter.title) ?: chapter.title,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            color = if (isActive) accentColor else chrome.text,
            modifier = Modifier.weight(1f)
        )
    }
}

/** 目录列表的扁平条目：卷头与章节行共用同一索引空间（供滚动条定位）。 */
internal sealed interface CatalogEntry {
    val key: Any

    data class Section(
        val section: String,
        val chapterCount: Int,
        /** 本卷第一章在全书的 1-based 章序号（折叠时气泡也显示卷起始章）。 */
        val firstChapterOrdinal: Int
    ) : CatalogEntry {
        override val key: Any get() = "section_$section"
    }

    data class ChapterRow(val chapter: Chapter, val ordinal: Int) : CatalogEntry {
        override val key: Any get() = chapter.id
    }
}

/**
 * 按当前展开状态展开目录：卷头占一项，展开的卷追加章节行；折叠的卷仍累计章序号，
 * 保证气泡里的「第 N 章」始终是全书的全局章号。
 */
internal fun buildCatalogEntries(
    groups: List<CatalogGroup>,
    expandedSections: Set<String>
): List<CatalogEntry> {
    val entries = ArrayList<CatalogEntry>()
    var ordinal = 0
    for (group in groups) {
        val section = group.section
        if (section != null) {
            entries += CatalogEntry.Section(
                section = section,
                chapterCount = group.chapters.size,
                firstChapterOrdinal = ordinal + 1
            )
            val expanded = section in expandedSections
            for (chapter in group.chapters) {
                ordinal++
                if (expanded) entries += CatalogEntry.ChapterRow(chapter, ordinal)
            }
        } else {
            for (chapter in group.chapters) {
                ordinal++
                entries += CatalogEntry.ChapterRow(chapter, ordinal)
            }
        }
    }
    return entries
}

/** 滚动条气泡文案：拖动到卷头时显示该卷起始章，与底部栏「第N章 / 共M章」同口径。 */
internal fun catalogEntryLabel(entry: CatalogEntry?, allChapters: List<Chapter>): String? {
    if (allChapters.isEmpty()) return null
    val ordinal = when (entry) {
        is CatalogEntry.ChapterRow -> entry.ordinal
        is CatalogEntry.Section -> entry.firstChapterOrdinal
        null -> return null
    }.coerceIn(1, allChapters.size)
    return "${chapterLabel(allChapters, ordinal - 1)} / 共${allChapters.size}章"
}
